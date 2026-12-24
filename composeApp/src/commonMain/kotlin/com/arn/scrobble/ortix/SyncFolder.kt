package com.arn.scrobble.ortix

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile

data class FolderFile(val name: String, val size: Long, val modified: Long)

/** The folder that Syncthing (or anything else) keeps in sync. All calls block and may throw [IOException]. */
interface SyncFolder {
    /** throws if the folder is gone or the permission was revoked: never returns an empty list for that */
    fun list(): List<FolderFile>

    fun read(name: String): ByteArray

    fun lastByte(name: String): Byte?

    /** creates the file if needed */
    fun append(name: String, bytes: ByteArray)

    fun displayName(): String
}

class FolderUnavailableException(message: String, cause: Throwable? = null) :
    IOException(message, cause)

class FileSyncFolder(private val dir: File) : SyncFolder {
    override fun list(): List<FolderFile> {
        val files = dir.listFiles()
            ?: throw FolderUnavailableException("Cannot read $dir")
        if (!dir.canWrite())
            throw FolderUnavailableException("Cannot write to $dir")
        return files
            .filter { it.isFile }
            .map { FolderFile(it.name, it.length(), it.lastModified()) }
    }

    override fun read(name: String) = File(dir, name).readBytes()

    override fun lastByte(name: String): Byte? =
        RandomAccessFile(File(dir, name), "r").use {
            if (it.length() == 0L) return null
            it.seek(it.length() - 1)
            it.readByte()
        }

    override fun append(name: String, bytes: ByteArray) {
        if (!dir.isDirectory)
            throw FolderUnavailableException("$dir is not a folder")
        FileOutputStream(File(dir, name), true).use {
            it.write(bytes)
            it.fd.sync()
        }
    }

    override fun displayName(): String = dir.absolutePath
}
