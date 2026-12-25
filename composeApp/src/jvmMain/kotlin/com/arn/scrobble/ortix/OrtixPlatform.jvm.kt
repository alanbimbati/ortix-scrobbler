package com.arn.scrobble.ortix

import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.arn.scrobble.utils.PlatformStuff
import kotlinx.coroutines.Dispatchers
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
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


actual fun canonicalPath(path: String): String {
    val expanded = if (path == "~" || path.startsWith("~/") || path.startsWith("~\\"))
        System.getProperty("user.home") + path.drop(1)
    else
        path
    return runCatching { File(expanded).canonicalPath }.getOrDefault(expanded)
}

actual val pathsIgnoreCase = System.getProperty("os.name").orEmpty().startsWith("Windows")

// A file next to its key would only look encrypted. See SyncthingAccessStore.
actual fun secretBox(): SecretBox? = null

actual fun syncthingConfigFiles(): List<File> {
    val home = System.getProperty("user.home")
    return listOfNotNull(
        System.getenv("STHOMEDIR"),
        System.getenv("STCONFDIR"),
        System.getenv("LOCALAPPDATA")?.let { "$it/Syncthing" },
        "$home/Library/Application Support/Syncthing",
        (System.getenv("XDG_STATE_HOME") ?: "$home/.local/state") + "/syncthing",
        (System.getenv("XDG_CONFIG_HOME") ?: "$home/.config") + "/syncthing",
    )
        .map { File(it, "config.xml") }
        .filter { it.isFile }
}

actual fun isSyncthingInstalled() = syncthingConfigFiles().isNotEmpty()

actual fun openSyncthing(address: String?) = PlatformStuff.openInBrowser(
    if (isSyncthingInstalled() || address != null)
        address ?: "http://${SyncthingClient.DEFAULT_ADDRESS}"
    else
        "https://syncthing.net/downloads/"
)

actual fun readClipboard(): String? = runCatching {
    Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor) as? String
}.getOrNull()

actual fun clearClipboard() {
    runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(""), null) }
}
