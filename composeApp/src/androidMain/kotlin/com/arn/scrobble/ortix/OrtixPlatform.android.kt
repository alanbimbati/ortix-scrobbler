package com.arn.scrobble.ortix

import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.core.net.toUri
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.AndroidSQLiteDriver
import com.arn.scrobble.utils.AndroidStuff
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

actual fun ortixPrivateDir(): File = AndroidStuff.applicationContext.noBackupFilesDir

actual fun ortixDbBuilder(): RoomDatabase.Builder<OrtixDb> =
    Room.databaseBuilder<OrtixDb>(
        context = AndroidStuff.applicationContext,
        name = File(ortixPrivateDir(), "ortix.db").absolutePath
    )
        .setDriver(AndroidSQLiteDriver())
        .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
        .setQueryCoroutineContext(Dispatchers.IO.limitedParallelism(1))

actual fun openSyncFolder(uri: String): SyncFolder = TreeSyncFolder(uri.toUri())

actual fun defaultDeviceName(): String = Build.MODEL

/** A folder the user picked with the system picker. */
private class TreeSyncFolder(private val tree: Uri) : SyncFolder {
    private val resolver = AndroidStuff.applicationContext.contentResolver
    private val rootId = DocumentsContract.getTreeDocumentId(tree)
    private val ids = mutableMapOf<String, String>()

    override fun list(): List<FolderFile> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, rootId)
        val cursor = try {
            // some providers answer with an empty list when the folder itself is gone
            resolver.query(
                DocumentsContract.buildDocumentUriUsingTree(tree, rootId),
                arrayOf(Document.COLUMN_DOCUMENT_ID), null, null, null
            )?.use { if (!it.moveToFirst()) throw IOException("The folder does not exist") }
                ?: throw IOException("The folder does not exist")

            resolver.query(
                children,
                arrayOf(
                    Document.COLUMN_DOCUMENT_ID,
                    Document.COLUMN_DISPLAY_NAME,
                    Document.COLUMN_SIZE,
                    Document.COLUMN_LAST_MODIFIED,
                    Document.COLUMN_MIME_TYPE,
                ),
                null, null, null
            ) ?: throw IOException("The folder can't be listed")
        } catch (e: Exception) {
            // SecurityException when revoked, IllegalArgumentException when deleted
            throw FolderUnavailableException(e.message ?: e.javaClass.simpleName, e)
        }

        ids.clear()
        return cursor.use {
            buildList {
                while (it.moveToNext()) {
                    if (it.getString(4) == Document.MIME_TYPE_DIR) continue
                    val name = it.getString(1) ?: continue
                    ids[name] = it.getString(0)
                    add(FolderFile(name, it.getLong(2), it.getLong(3)))
                }
            }
        }
    }

    private fun find(name: String): Uri? {
        if (ids.isEmpty()) list()
        return ids[name]?.let { DocumentsContract.buildDocumentUriUsingTree(tree, it) }
    }

    private fun require(name: String) = find(name) ?: throw IOException("$name not found")

    override fun read(name: String): ByteArray =
        resolver.openInputStream(require(name))?.use { it.readBytes() }
            ?: throw IOException("Can't open $name")

    override fun lastByte(name: String): Byte? =
        resolver.openFileDescriptor(require(name), "r")?.use { pfd ->
            FileInputStream(pfd.fileDescriptor).use {
                if (pfd.statSize <= 0) return null
                it.channel.position(pfd.statSize - 1)
                it.read().toByte()
            }
        } ?: throw IOException("Can't open $name")

    override fun append(name: String, bytes: ByteArray) {
        val uri = find(name) ?: create(name)
        resolver.openFileDescriptor(uri, "wa")?.use { pfd ->
            FileOutputStream(pfd.fileDescriptor).use {
                it.write(bytes)
                it.fd.sync()
            }
        } ?: throw IOException("Can't write to $name")
    }

    private fun create(name: String): Uri {
        val uri = DocumentsContract.createDocument(
            resolver,
            DocumentsContract.buildDocumentUriUsingTree(tree, rootId),
            "application/octet-stream", // with a known type, the provider may change the extension
            name
        ) ?: throw IOException("Can't create $name")

        val created = resolver.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        if (created != null && created != name) {
            // it appeared in the meantime, or the provider has its own ideas
            DocumentsContract.deleteDocument(resolver, uri)
            throw IOException("Can't create $name: got $created")
        }
        return uri
    }

    /** "primary:Music/Ortix" -> "Music/Ortix" */
    override fun displayName() = rootId.substringAfter(':').ifEmpty { rootId }
}
