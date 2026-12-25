package com.arn.scrobble.ortix

import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.Base64
import androidx.core.net.toUri
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.AndroidSQLiteDriver
import com.arn.scrobble.utils.AndroidStuff
import com.arn.scrobble.utils.PlatformStuff
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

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

private val primaryStorage by lazy { Environment.getExternalStorageDirectory().path }

private val primaryAliases = listOf("/sdcard", "/mnt/sdcard", "/storage/self/primary", "/data/media/0")

actual fun canonicalPath(path: String): String {
    val clean = path.trimEnd('/')
    val alias = primaryAliases.firstOrNull { SyncthingJudge.isInside(clean, it) } ?: return clean
    return primaryStorage + clean.removePrefix(alias)
}

// the shared storage does not tell "Music" from "music"
actual val pathsIgnoreCase = true

actual fun secretBox(): SecretBox? = KeystoreBox

/** AES-GCM with a key of the Android Keystore: the file alone is useless, on this device and elsewhere. */
private object KeystoreBox : SecretBox {
    private const val ALIAS = "ortix_syncthing"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_SIZE = 12

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(
                    ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
        }.generateKey()
    }

    override fun lock(text: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(cipher.iv + cipher.doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    override fun open(locked: String): String? = runCatching {
        val bytes = Base64.decode(locked, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV_SIZE))
        cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE).decodeToString()
    }.getOrNull()
}

actual fun syncthingConfigFiles(): List<File> = emptyList()

/** also in the <queries> of the manifest */
private val syncthingPackages = listOf(
    "com.github.catfriend1.syncthingfork",
    "com.github.catfriend1.syncthingandroid",
    "com.nutomic.syncthingandroid",
)

private fun syncthingIntent() = syncthingPackages.firstNotNullOfOrNull {
    AndroidStuff.applicationContext.packageManager.getLaunchIntentForPackage(it)
}

actual fun isSyncthingInstalled() = syncthingIntent() != null

actual fun openSyncthing(address: String?) {
    val intent = syncthingIntent()
    if (intent != null)
        AndroidStuff.applicationContext.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    else
        PlatformStuff.openInBrowser("https://f-droid.org/packages/${syncthingPackages.first()}/")
}

private val clipboard
    get() = AndroidStuff.applicationContext.getSystemService(ClipboardManager::class.java)

actual fun readClipboard(): String? =
    clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()

actual fun clearClipboard() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
        clipboard?.clearPrimaryClip()
    else
        clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("", ""))
}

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

    /** "primary:Music/Ortix" -> "/storage/emulated/0/Music/Ortix" */
    override fun path(): String? {
        if (tree.authority != "com.android.externalstorage.documents") return null
        val inside = rootId.substringAfter(':', "")
        val volume = when (val name = rootId.substringBefore(':')) {
            "primary" -> primaryStorage
            "home" -> Environment
                .getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS).path

            else -> "/storage/$name"
        }
        return "$volume/$inside".trimEnd('/')
    }

    private val parents: List<File>
        get() {
            val root = path() ?: return emptyList()
            val volumes = if (root.startsWith(primaryStorage)) primaryStorage
            else root.split('/').take(3).joinToString("/")
            return generateSequence(File(root).parentFile) { it.parentFile }
                .takeWhile { SyncthingJudge.isInside(it.path, volumes) }
                .toList()
        }

    // The permission is for the picked folder only. Above it, the system still answers whether a
    // given name exists, but not what is inside.
    override val canLookAbove: Boolean
        get() = path() != null && parents.all { runCatching { it.isDirectory }.getOrDefault(false) }

    override fun findMarker(): SyncthingMarker? {
        val here = runCatching { children(rootId) }.getOrDefault(emptyMap())[SyncthingMarker.NAME]
        if (here != null) {
            val id = runCatching {
                children(here).filterKeys(SyncthingMarker::mayHaveId).values.firstNotNullOfOrNull {
                    resolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, it))
                        ?.use { input ->
                            val buffer = ByteArray(SyncthingMarker.MAX_SIZE.toInt())
                            val n = input.read(buffer)
                            if (n > 0) SyncthingMarker.parseId(buffer.decodeToString(0, n)) else null
                        }
                }
            }.getOrNull()
            return SyncthingMarker(path(), above = false, folderId = id)
        }
        return parents
            .firstOrNull { runCatching { File(it, SyncthingMarker.NAME).exists() }.getOrDefault(false) }
            ?.let { SyncthingMarker(it.path, above = true, folderId = null) }
    }

    /** name -> document id */
    private fun children(parentId: String): Map<String, String> = resolver.query(
        DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId),
        arrayOf(Document.COLUMN_DISPLAY_NAME, Document.COLUMN_DOCUMENT_ID),
        null, null, null
    )?.use {
        buildMap { while (it.moveToNext()) it.getString(0)?.let { name -> put(name, it.getString(1)) } }
    }.orEmpty()
}
