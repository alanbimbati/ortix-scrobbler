package com.arn.scrobble.ortix

import androidx.room3.RoomDatabase
import com.arn.scrobble.utils.PlatformStuff
import java.io.File

/** Never included in backups: a device id restored on another device would mean two writers for one file. */
expect fun ortixPrivateDir(): File

expect fun ortixDbBuilder(): RoomDatabase.Builder<OrtixDb>

expect fun openSyncFolder(uri: String): SyncFolder

expect fun defaultDeviceName(): String

/** One spelling for the paths that lead to the same place, so that they can be compared. */
expect fun canonicalPath(path: String): String

expect val pathsIgnoreCase: Boolean

/** null where there is no safe place for a secret */
expect fun secretBox(): SecretBox?

/** Syncthing's own configuration, where it is ours to read. Empty on Android, where apps are separated. */
expect fun syncthingConfigFiles(): List<File>

expect fun isSyncthingInstalled(): Boolean

/** Opens Syncthing, or its page in the store if it is not installed. */
expect fun openSyncthing(address: String?)

/** Called only when the user asks to paste. */
expect fun readClipboard(): String?

expect fun clearClipboard()

object Ortix {
    val syncthingAccess by lazy {
        SyncthingAccessStore(File(ortixPrivateDir(), "syncthing.json"), secretBox())
    }

    val store by lazy {
        OrtixStore(
            db = ortixDbBuilder().build(),
            lockFile = File(PlatformStuff.filesDir, "ortix.lock"),
            defaultDeviceName = defaultDeviceName(),
            openFolder = ::openSyncFolder,
        )
    }
}
