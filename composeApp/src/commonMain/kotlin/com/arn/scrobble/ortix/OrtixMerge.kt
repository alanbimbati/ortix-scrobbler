package com.arn.scrobble.ortix

/**
 * Turns the raw events into the listens to show. Pure and independent of the order in which
 * the events were received: it always starts from the full sorted set.
 */
object OrtixMerge {
    private const val DEFAULT_WINDOW = 120_000L
    private const val MIN_WINDOW = 30_000L
    private const val MAX_WINDOW = 300_000L

    fun window(durationMs: Long?) =
        if (durationMs == null || durationMs <= 0) DEFAULT_WINDOW
        else (durationMs / 2).coerceIn(MIN_WINDOW, MAX_WINDOW)

    /**
     * @param scrobbles all the listens with the same [EventRow.itemKey]
     * @param changes for each listen id, the edits and deletes that apply to it
     */
    fun merge(scrobbles: List<EventRow>, changes: Map<String, List<EventRow>>): List<PlayRow> {
        // the same track started at nearly the same time on *different* devices is one listen
        val clusters = mutableListOf<MutableList<EventRow>>()
        scrobbles
            .sortedWith(compareBy({ it.ts }, { it.id }))
            .forEach { scrobble ->
                val cluster = clusters
                    .asReversed()
                    .asSequence()
                    .takeWhile { scrobble.ts - it.first().ts <= MAX_WINDOW }
                    .filter { cluster ->
                        scrobble.ts - cluster.first().ts < window(cluster.first().durationMs) &&
                                cluster.none { it.dev == scrobble.dev }
                    }
                    .lastOrNull()

                if (cluster != null)
                    cluster += scrobble
                else
                    clusters += mutableListOf(scrobble)
            }

        return clusters.mapNotNull { cluster ->
            val clusterChanges = cluster.flatMap { changes[it.id].orEmpty() }

            if (clusterChanges.any { it.op == OrtixEvent.DELETE })
                return@mapNotNull null

            val first = cluster.first()
            val edit = clusterChanges
                .filter { it.op == OrtixEvent.EDIT }
                .maxWithOrNull(latestLast)

            val artist = edit?.artist ?: first.artist!!
            val track = edit?.track ?: first.track!!
            val withAlbum = edit ?: cluster.firstOrNull { !it.album.isNullOrBlank() }
            val album = withAlbum?.album?.ifBlank { null }
            val albumArtist = withAlbum?.albumArtist?.ifBlank { null }

            PlayRow(
                id = first.id,
                itemKey = first.itemKey,
                ts = first.ts,
                artist = artist,
                track = track,
                album = album,
                albumArtist = albumArtist,
                durationMs = cluster.firstNotNullOfOrNull { it.durationMs },
                app = first.app,
                dev = first.dev,
                members = cluster.joinToString(",") { it.id },
                artistKey = OrtixEvent.normalize(artist),
                trackKey = OrtixEvent.key(artist, track),
                albumKey = album?.let { OrtixEvent.key(albumArtist ?: artist, it) },
            )
        }
    }

    /** total order shared by all the devices, whatever their clocks say */
    val latestLast = compareBy<EventRow>({ it.hlc }, { it.dev }, { it.id })
}
