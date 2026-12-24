package com.arn.scrobble.ortix

import androidx.room3.RoomDatabase
import com.arn.scrobble.utils.PlatformStuff
import java.io.File

/** Never included in backups: a device id restored on another device would mean two writers for one file. */
expect fun ortixPrivateDir(): File

expect fun ortixDbBuilder(): RoomDatabase.Builder<OrtixDb>

expect fun openSyncFolder(uri: String): SyncFolder

expect fun defaultDeviceName(): String

object Ortix {
    val store by lazy {
        OrtixStore(
            db = ortixDbBuilder().build(),
            lockFile = File(PlatformStuff.filesDir, "ortix.lock"),
            defaultDeviceName = defaultDeviceName(),
            openFolder = ::openSyncFolder,
        )
    }
}
