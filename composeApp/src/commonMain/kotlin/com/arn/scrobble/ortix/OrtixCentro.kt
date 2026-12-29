package com.arn.scrobble.ortix

/** What the Ortix app says about the folder it gave to this app. Ortix holds the Syncthing side: no key here. */
data class CentroState(
    val code: String,
    /** Ready to show, written by Ortix. */
    val explanation: String,
    /** True only if right now another device has everything. */
    val upToDate: Boolean,
    val path: String?,
    val uri: String?,
    val devices: List<CentroDevice>,
    val conflicts: Int,
    val ignored: Int,
) {
    val assigned get() = path != null

    /** The state speaks of [path]: it means something here only if the listens are written there. */
    fun covers(folderUri: String?, folderPath: String?, ignoreCase: Boolean): Boolean {
        if (folderUri == null || path == null) return false
        if (folderUri == uri) return true
        val ours = folderPath?.trimEnd('/') ?: return false
        val theirs = path.trimEnd('/')
        return ours.equals(theirs, ignoreCase) || ours.startsWith("$theirs/", ignoreCase)
    }

    companion object {
        /** Documents given by Ortix itself, for apps without access to the shared storage. */
        const val FOLDER_PREFIX = "content://it.ortix.file.cartelle/"
    }
}

data class CentroDevice(val name: String, val connected: Boolean, val upToDate: Boolean)

/** null without an Ortix app that knows this one. Talks to another process: not on the main thread. */
expect fun ortixCentroState(): CentroState?

/** The access Ortix gave to its folder, made to last; null if there is none. */
expect fun ortixCentroFolder(): String?

/** Ortix asks the user, on its own screen. False if it can't. */
expect fun ortixCentroRequest(activity: Any?, share: Boolean): Boolean
