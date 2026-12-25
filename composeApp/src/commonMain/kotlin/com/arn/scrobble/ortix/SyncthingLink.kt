package com.arn.scrobble.ortix

/**
 * The hidden `.stfolder`. It only proves that the folder was added to Syncthing at some point: it may
 * stay when the folder is removed from Syncthing, and it is copied along with the files.
 *
 * @property folderId only when Syncthing itself created the marker: Syncthing-Fork leaves no id there
 */
data class SyncthingMarker(val path: String?, val above: Boolean, val folderId: String?) {
    companion object {
        const val NAME = ".stfolder"
        const val MAX_SIZE = 4096L

        fun mayHaveId(fileName: String) =
            fileName.startsWith("syncthing-folder-") && fileName.endsWith(".txt")

        fun parseId(text: String): String? = text.lineSequence()
            .firstOrNull { it.startsWith("folderID:") }
            ?.substringAfter(':')?.trim()?.ifEmpty { null }
    }
}

/** What the folder says about Syncthing, without asking it anything. */
data class SyncthingTraces(val conflicts: Int, val incoming: Int) {
    companion object {
        fun of(names: Collection<String>) = SyncthingTraces(
            conflicts = names.count { ".sync-conflict-" in it && !isTemporary(it) },
            incoming = names.count(::isTemporary)
        )

        private fun isTemporary(name: String) =
            (name.startsWith(".syncthing.") || name.startsWith("~syncthing~")) && name.endsWith(".tmp")
    }
}

/** The states shared by all the Ortix apps. */
enum class LinkState { NOT_LINKED, LINKED, SYNCING, UP_TO_DATE, UNREACHABLE }

enum class LinkReason {
    MARKER_HERE,
    MARKER_ABOVE,
    NO_MARKER,
    CANT_LOOK_ABOVE,

    /** the marker is there, but this Syncthing does not have the folder */
    MARKER_LEFT_BEHIND,
    NOT_IN_SYNCTHING,
    WRONG_KEY,
    CERTIFICATE_CHANGED,
    STRANGE_ANSWER,
    PAUSED,
    FOLDER_ERROR,
    RECEIVE_ONLY,
    NOT_SHARED,

    /** Syncthing has not indexed our last file as it is now, or ignores it */
    LAST_LISTENS_NOT_SEEN,
    NO_LISTENS_YET,

    /** count: items this device still has to receive */
    TO_RECEIVE,

    // about a device
    DEVICE_UP_TO_DATE,
    DEVICE_MISSING,
    DEVICE_OFFLINE,
    DEVICE_OFFLINE_MISSING,
    DEVICE_NOT_ACCEPTED,

    /** has everything Syncthing knows of, but not our last file: it may ignore it */
    DEVICE_UNCONFIRMED,
    DEVICE_CONNECTED,

    /**
     * always with [LinkState.UP_TO_DATE]: a device that ignores a file still counts as having it, both in
     * db/completion and in the availability of db/file (seen with 2.1.7), and nothing else in the API tells
     */
    IGNORED_FILES_CAVEAT,
}

data class LinkDetail(val reason: LinkReason, val name: String = "", val count: Int = 0)

data class SyncthingLink(
    val state: LinkState,
    val details: List<LinkDetail>,
    /** the devices that confirmed, only for [LinkState.UP_TO_DATE] */
    val devices: List<String> = emptyList(),
)

data class StFolder(
    val id: String,
    val path: String,
    val type: String,
    val paused: Boolean,
    val devices: List<String>,
)

data class StFolderStatus(val state: String, val needItems: Int, val error: String)

data class StCompletion(val needItems: Int, val remoteState: String)

/** What Syncthing knows of a file. [availableOn]: devices connected now that have its current version. */
data class StFile(val localSize: Long, val globalSize: Long, val usable: Boolean, val availableOn: Set<String>)

data class StDevice(val id: String, val name: String, val connected: Boolean)

/** All that is needed to judge a folder that Syncthing has. */
data class StFolderView(
    val folder: StFolder,
    val status: StFolderStatus?,
    val devices: List<StDevice>,
    val completion: Map<String, StCompletion>,
    val file: StFile?,
)

object SyncthingJudge {
    fun withoutSyncthing(marker: SyncthingMarker?, canLookAbove: Boolean): SyncthingLink =
        if (marker != null)
            SyncthingLink(
                LinkState.LINKED,
                listOf(
                    if (marker.above)
                        LinkDetail(LinkReason.MARKER_ABOVE, name = marker.path.orEmpty())
                    else
                        LinkDetail(LinkReason.MARKER_HERE)
                )
            )
        else
            SyncthingLink(
                LinkState.NOT_LINKED,
                buildList {
                    add(LinkDetail(LinkReason.NO_MARKER))
                    if (!canLookAbove) add(LinkDetail(LinkReason.CANT_LOOK_ABOVE))
                }
            )

    /** The innermost folder of Syncthing that contains [path]. The id counts only when the path is unknown. */
    fun locate(
        folders: List<StFolder>,
        path: String?,
        markerId: String?,
        normalize: (String) -> String,
    ): StFolder? {
        if (path == null) return folders.firstOrNull { it.id == markerId }
        val ours = normalize(path)
        return folders
            .map { it to normalize(it.path) }
            .filter { (_, theirs) -> isInside(ours, theirs) }
            .maxByOrNull { (_, theirs) -> theirs.length }
            ?.first
    }

    fun isInside(path: String, parent: String): Boolean {
        val p = parent.trimEnd('/', '\\')
        return path == p || path.startsWith("$p/") || path.startsWith("$p\\")
    }

    fun notFound(marker: SyncthingMarker?) = SyncthingLink(
        LinkState.NOT_LINKED,
        listOf(
            LinkDetail(
                if (marker != null) LinkReason.MARKER_LEFT_BEHIND else LinkReason.NOT_IN_SYNCTHING
            )
        )
    )

    /**
     * @param lastFile our own most recent file, as it is on the disk
     * @param pending listens not written to the folder yet
     */
    fun judge(view: StFolderView, lastFile: FolderFile?, pending: Int): SyncthingLink {
        fun linked(vararg details: LinkDetail) = SyncthingLink(LinkState.LINKED, details.toList())

        if (view.folder.paused) return linked(LinkDetail(LinkReason.PAUSED))
        val status = view.status
        if (status == null || status.error.isNotEmpty() || status.state == "error")
            return linked(LinkDetail(LinkReason.FOLDER_ERROR, name = status?.error.orEmpty()))
        if (view.folder.type.startsWith("receive"))
            return linked(LinkDetail(LinkReason.RECEIVE_ONLY))
        if (view.devices.isEmpty()) return linked(LinkDetail(LinkReason.NOT_SHARED))

        val file = view.file
        val fileSeen = lastFile != null && file != null && file.usable && pending == 0 &&
                file.localSize == lastFile.size && file.globalSize == lastFile.size

        val details = mutableListOf<LinkDetail>()
        val anyConnected = view.devices.any { it.connected }
        val receiving = status.needItems > 0
        if (receiving) details += LinkDetail(LinkReason.TO_RECEIVE, count = status.needItems)
        if (lastFile == null)
            details += LinkDetail(LinkReason.NO_LISTENS_YET)
        else if (!fileSeen)
            details += LinkDetail(LinkReason.LAST_LISTENS_NOT_SEEN)

        val confirmed = mutableListOf<String>()
        var sending = false
        for (device in view.devices) {
            val completion = view.completion[device.id]
            val missing = completion?.needItems ?: 0
            details += when {
                !device.connected && missing > 0 ->
                    LinkDetail(LinkReason.DEVICE_OFFLINE_MISSING, device.name, missing)

                !device.connected -> LinkDetail(LinkReason.DEVICE_OFFLINE, device.name)

                completion == null || completion.remoteState != "valid" ->
                    LinkDetail(LinkReason.DEVICE_NOT_ACCEPTED, device.name)

                missing > 0 -> {
                    sending = true
                    LinkDetail(LinkReason.DEVICE_MISSING, device.name, missing)
                }

                fileSeen && device.id in file.availableOn -> {
                    confirmed += device.name
                    LinkDetail(LinkReason.DEVICE_UP_TO_DATE, device.name)
                }

                fileSeen -> LinkDetail(LinkReason.DEVICE_UNCONFIRMED, device.name)

                else -> LinkDetail(LinkReason.DEVICE_CONNECTED, device.name)
            }
        }

        return when {
            sending || receiving && anyConnected -> SyncthingLink(LinkState.SYNCING, details)
            confirmed.isNotEmpty() && !receiving ->
                SyncthingLink(
                    LinkState.UP_TO_DATE,
                    details + LinkDetail(LinkReason.IGNORED_FILES_CAVEAT),
                    confirmed
                )

            else -> SyncthingLink(LinkState.LINKED, details)
        }
    }
}
