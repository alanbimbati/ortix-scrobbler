package com.arn.scrobble.ortix

import java.util.Locale

data class SyncthingReport(
    val link: SyncthingLink,
    val traces: SyncthingTraces,
    /** to be copied into Syncthing, null if unknown */
    val path: String?,
    val hasAccess: Boolean,
)

/** Looks at the folder and, if there is an [SyncthingAccess], asks Syncthing. Blocks. */
fun checkSyncthing(
    folder: SyncFolder,
    access: SyncthingAccess?,
    deviceId: String,
    pending: Int,
): SyncthingReport {
    val files = runCatching { folder.list() }.getOrDefault(emptyList())
    val marker = folder.findMarker()
    val path = folder.path()
    val guess by lazy { SyncthingJudge.withoutSyncthing(marker, folder.canLookAbove) }

    val link = if (access == null) guess else try {
        val client = SyncthingClient(access.address, access.key, access.pin)
        val found = SyncthingJudge.locate(client.folders(), path, marker?.folderId, ::comparablePath)
        if (found == null)
            SyncthingJudge.notFound(marker)
        else {
            val last = files
                .filter { isOwnFile(it.name, deviceId) }
                .maxByOrNull { it.modified }
            val view = client.view(found, last?.let { relativePath(path, found.path, it.name) })
            SyncthingJudge.judge(view, last, pending)
        }
    } catch (e: SyncthingException) {
        when (e.problem) {
            SyncthingProblem.UNREACHABLE, SyncthingProblem.NOT_LOCAL ->
                SyncthingLink(LinkState.UNREACHABLE, guess.details)

            // the folder is all we have left to go by
            SyncthingProblem.WRONG_KEY -> guess.because(LinkReason.WRONG_KEY)
            SyncthingProblem.CERTIFICATE_CHANGED -> guess.because(LinkReason.CERTIFICATE_CHANGED)
            SyncthingProblem.STRANGE_ANSWER -> guess.because(LinkReason.STRANGE_ANSWER)
        }
    }

    return SyncthingReport(link, SyncthingTraces.of(files.map { it.name }), path, access != null)
}

private fun SyncthingLink.because(reason: LinkReason) =
    copy(details = listOf(LinkDetail(reason)) + details)

private fun isOwnFile(name: String, deviceId: String) =
    Regex("ortix-${Regex.escape(deviceId)}-\\d{4}-\\d{2}\\.jsonl").matches(name)

private fun comparablePath(path: String) =
    canonicalPath(path).let { if (pathsIgnoreCase) it.lowercase(Locale.ROOT) else it }

private fun relativePath(ours: String?, root: String, name: String): String? {
    if (ours == null) return null
    val inside = canonicalPath(ours)
        .drop(canonicalPath(root).trimEnd('/', '\\').length)
        .replace('\\', '/')
        .trim('/')
    return if (inside.isEmpty()) name else "$inside/$name"
}
