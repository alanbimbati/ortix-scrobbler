package com.arn.scrobble.ortix

import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.arn.scrobble.utils.PlatformStuff
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.net.InetAddress
import java.net.URI

actual fun ortixPrivateDir(): File = PlatformStuff.filesDir

actual fun ortixDbBuilder(): RoomDatabase.Builder<OrtixDb> =
    Room.databaseBuilder<OrtixDb>(name = File(ortixPrivateDir(), "ortix.db").absolutePath)
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)

actual fun openSyncFolder(uri: String): SyncFolder =
    FileSyncFolder(if (uri.startsWith("file:")) File(URI(uri)) else File(uri))

actual fun defaultDeviceName(): String =
    runCatching { InetAddress.getLocalHost().hostName }.getOrNull()
        ?: System.getProperty("os.name").orEmpty()
