package com.arn.scrobble.ortix

import androidx.room3.ColumnInfo
import androidx.room3.ConstructedBy
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor
import androidx.room3.Transaction

/** Every event seen so far, ours and theirs. */
@Entity(
    tableName = "events",
    indices = [Index("itemKey", "op"), Index("own", "exported"), Index("hlc")]
)
data class EventRow(
    @PrimaryKey val id: String,
    val op: String,
    val dev: String,
    val hlc: Long,
    val ts: Long,
    /** for listens and loves, the normalized artist and track */
    val itemKey: String,
    val artist: String?,
    val track: String?,
    val album: String?,
    val albumArtist: String?,
    val durationMs: Long?,
    val app: String?,
    val name: String?,
    /** written by this installation */
    @ColumnInfo(defaultValue = "0") val own: Boolean = false,
    /** already in the folder */
    @ColumnInfo(defaultValue = "0") val exported: Boolean = false,
    /** own events only: destination file and exact line */
    val file: String? = null,
    val line: String? = null,
)

@Entity(tableName = "refs", primaryKeys = ["refId", "eventId"])
data class RefRow(val refId: String, val eventId: String)

/** The merged listens. Derived from [EventRow], can be dropped at any time. */
@Entity(
    tableName = "plays",
    indices = [Index("ts"), Index("itemKey"), Index("artistKey"), Index("trackKey"), Index("albumKey")]
)
data class PlayRow(
    @PrimaryKey val id: String,
    val itemKey: String,
    val ts: Long,
    val artist: String,
    val track: String,
    val album: String?,
    val albumArtist: String?,
    val durationMs: Long?,
    val app: String?,
    val dev: String,
    val members: String,
    val artistKey: String,
    val trackKey: String,
    val albumKey: String?,
)

/** The latest love or unlove of a track. Derived. */
@Entity(tableName = "loves")
data class LoveRow(
    @PrimaryKey val trackKey: String,
    val artist: String,
    val track: String,
    val loved: Boolean,
    val hlc: Long,
    val dev: String,
    val eventId: String,
)

@Entity(tableName = "files")
data class FileRow(
    @PrimaryKey val name: String,
    val size: Long,
    val modified: Long,
    val formatVersion: Int,
    val badLines: Int,
)

@Entity(tableName = "meta")
data class MetaRow(@PrimaryKey val name: String, val value: String)

data class ChangeRow(val refId: String, @androidx.room3.Embedded val event: EventRow)
data class TrackRow(@androidx.room3.Embedded val play: PlayRow, val loved: Boolean?)
data class ChartRow(val artist: String, val name: String, val album: String?, val plays: Int)
data class DeviceRow(val dev: String, val name: String?, val listens: Int, val lastListen: Long)
data class TotalsRow(val plays: Int, val artists: Int, val albums: Int, val tracks: Int)

@Dao
interface OrtixDao {
    // meta

    @Query("SELECT value FROM meta WHERE name = :name")
    suspend fun meta(name: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun setMeta(row: MetaRow)

    @Query("DELETE FROM meta WHERE name = :name")
    suspend fun deleteMeta(name: String)

    // events

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEvents(rows: List<EventRow>): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRefs(rows: List<RefRow>)

    @Query("SELECT COALESCE(MAX(hlc), 0) FROM events")
    suspend fun maxHlc(): Long

    @Query("SELECT COUNT(*) FROM events")
    suspend fun eventCount(): Int

    @Query("SELECT * FROM events WHERE own = 1 AND exported = 0 ORDER BY hlc, id")
    suspend fun pendingExport(): List<EventRow>

    @Query("SELECT COUNT(*) FROM events WHERE own = 1 AND exported = 0")
    suspend fun pendingExportCount(): Int

    @Query("SELECT id FROM events WHERE own = 1 AND exported = 1 AND file = :file")
    suspend fun exportedIds(file: String): List<String>

    @Query("SELECT DISTINCT file FROM events WHERE own = 1 AND exported = 1 AND file IS NOT NULL")
    suspend fun exportedFiles(): List<String>

    @Query("UPDATE events SET exported = :exported WHERE own = 1 AND id IN (:ids)")
    suspend fun setExported(ids: List<String>, exported: Boolean)

    @Query("UPDATE events SET exported = 1 WHERE own = 1 AND file = :file AND id IN (:ids)")
    suspend fun setFoundIn(file: String, ids: List<String>)

    @Query("UPDATE events SET exported = 0 WHERE own = 1")
    suspend fun exportAllAgain()

    @Query("UPDATE events SET own = 0, line = NULL, file = NULL WHERE own = 1 AND exported = 1")
    suspend fun disownExported()

    @Query("UPDATE events SET file = REPLACE(file, :oldDev, :newDev) WHERE own = 1")
    suspend fun renameOwnFiles(oldDev: String, newDev: String)

    @Query("DELETE FROM events WHERE own = 0")
    suspend fun deleteForeignEvents()

    @Query("DELETE FROM refs WHERE eventId NOT IN (SELECT id FROM events)")
    suspend fun deleteOrphanRefs()

    @Query("SELECT DISTINCT itemKey FROM events WHERE op = 'scrobble'")
    suspend fun allScrobbleKeys(): List<String>

    @Query("SELECT DISTINCT itemKey FROM events WHERE op IN ('love', 'unlove')")
    suspend fun allLoveKeys(): List<String>

    @Query("SELECT DISTINCT itemKey FROM events WHERE op = 'scrobble' AND id IN (:ids)")
    suspend fun scrobbleKeysOf(ids: List<String>): List<String>

    @Query("SELECT * FROM events WHERE op = 'scrobble' AND itemKey IN (:keys)")
    suspend fun scrobbles(keys: List<String>): List<EventRow>

    @Query(
        """SELECT refs.refId AS refId, e.* FROM events s
        JOIN refs ON refs.refId = s.id
        JOIN events e ON e.id = refs.eventId
        WHERE s.op = 'scrobble' AND s.itemKey IN (:keys)"""
    )
    suspend fun changes(keys: List<String>): List<ChangeRow>

    @Query("SELECT * FROM events WHERE op IN ('love', 'unlove') AND itemKey IN (:keys)")
    suspend fun loveEvents(keys: List<String>): List<EventRow>

    // derived tables

    @Query("DELETE FROM plays WHERE itemKey IN (:keys)")
    suspend fun deletePlays(keys: List<String>)

    @Query("DELETE FROM plays")
    suspend fun deleteAllPlays()

    @Query("DELETE FROM loves")
    suspend fun deleteAllLoves()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlays(rows: List<PlayRow>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLoves(rows: List<LoveRow>)

    // files

    @Query("SELECT * FROM files")
    suspend fun files(): List<FileRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun setFile(row: FileRow)

    @Query("DELETE FROM files WHERE name = :name")
    suspend fun deleteFile(name: String)

    @Query("DELETE FROM files")
    suspend fun deleteAllFiles()

    @Query("SELECT COALESCE(SUM(badLines), 0) FROM files")
    suspend fun badLines(): Int

    // reading. `to` is exclusive

    @Query(
        """SELECT plays.*, loves.loved AS loved FROM plays
        LEFT JOIN loves ON loves.trackKey = plays.trackKey
        WHERE ts >= :from AND ts < :to AND (:trackKey IS NULL OR plays.trackKey = :trackKey)
        ORDER BY ts DESC, plays.id LIMIT :limit OFFSET :offset"""
    )
    suspend fun recents(
        from: Long,
        to: Long,
        trackKey: String?,
        limit: Int,
        offset: Int
    ): List<TrackRow>

    @Query(
        """SELECT COUNT(*) FROM plays
        WHERE ts >= :from AND ts < :to AND (:trackKey IS NULL OR trackKey = :trackKey)"""
    )
    suspend fun countPlays(from: Long, to: Long, trackKey: String?): Int

    @Query("SELECT COUNT(*) FROM plays WHERE artistKey = :key")
    suspend fun artistPlays(key: String): Int

    @Query("SELECT COUNT(*) FROM plays WHERE albumKey = :key")
    suspend fun albumPlays(key: String): Int

    @Query("SELECT * FROM plays WHERE id = :id OR members LIKE '%' || :id || '%' LIMIT 1")
    suspend fun playById(id: String): PlayRow?

    @Query("SELECT * FROM plays WHERE ts = :ts AND trackKey = :trackKey LIMIT 1")
    suspend fun playAt(ts: Long, trackKey: String): PlayRow?

    @Query("SELECT MIN(ts) FROM plays")
    suspend fun firstPlay(): Long?

    @Query("SELECT * FROM loves WHERE trackKey = :trackKey")
    suspend fun love(trackKey: String): LoveRow?

    @Query("SELECT * FROM loves WHERE loved = 1 ORDER BY hlc DESC, trackKey LIMIT :limit OFFSET :offset")
    suspend fun loves(limit: Int, offset: Int): List<LoveRow>

    @Query("SELECT COUNT(*) FROM loves WHERE loved = 1")
    suspend fun countLoves(): Int

    // SQLite takes the other columns from the row with MAX(ts): the most recent spelling wins

    @Query(
        """SELECT artist, artist AS name, NULL AS album, plays FROM
        (SELECT artist, COUNT(*) AS plays, MAX(ts) AS lastTs FROM plays
        WHERE ts >= :from AND ts < :to GROUP BY artistKey)
        ORDER BY plays DESC, lastTs DESC LIMIT :limit OFFSET :offset"""
    )
    suspend fun topArtists(from: Long, to: Long, limit: Int, offset: Int): List<ChartRow>

    @Query(
        """SELECT artist, name, name AS album, plays FROM
        (SELECT COALESCE(albumArtist, artist) AS artist, album AS name, COUNT(*) AS plays, MAX(ts) AS lastTs
        FROM plays WHERE ts >= :from AND ts < :to AND albumKey IS NOT NULL GROUP BY albumKey)
        ORDER BY plays DESC, lastTs DESC LIMIT :limit OFFSET :offset"""
    )
    suspend fun topAlbums(from: Long, to: Long, limit: Int, offset: Int): List<ChartRow>

    @Query(
        """SELECT artist, name, album, plays FROM
        (SELECT artist, track AS name, album, COUNT(*) AS plays, MAX(ts) AS lastTs FROM plays
        WHERE ts >= :from AND ts < :to GROUP BY trackKey)
        ORDER BY plays DESC, lastTs DESC LIMIT :limit OFFSET :offset"""
    )
    suspend fun topTracks(from: Long, to: Long, limit: Int, offset: Int): List<ChartRow>

    @Query(
        """SELECT COUNT(*) AS plays, COUNT(DISTINCT artistKey) AS artists,
        COUNT(DISTINCT albumKey) AS albums, COUNT(DISTINCT trackKey) AS tracks
        FROM plays WHERE ts >= :from AND ts < :to"""
    )
    suspend fun totals(from: Long, to: Long): TotalsRow

    @Query(
        """SELECT dev, COUNT(*) AS listens, MAX(ts) AS lastListen,
        (SELECT n.name FROM events n WHERE n.op = 'device' AND n.dev = events.dev
            ORDER BY n.hlc DESC LIMIT 1) AS name
        FROM events WHERE op = 'scrobble' GROUP BY dev ORDER BY lastListen DESC"""
    )
    suspend fun devices(): List<DeviceRow>

    // composite writes

    /** @return the ids of the events that were not known yet */
    @Transaction
    suspend fun addEvents(events: List<Pair<EventRow, List<String>>>): Set<String> {
        val added = mutableListOf<Pair<EventRow, List<String>>>()
        events.chunked(CHUNK).forEach { chunk ->
            insertEvents(chunk.map { it.first })
                .forEachIndexed { i, rowId -> if (rowId != -1L) added += chunk[i] }
        }
        added.flatMap { [event, refs] -> refs.map { RefRow(it, event.id) } }
            .chunked(CHUNK)
            .forEach { insertRefs(it) }

        val playKeys = added
            .filter { it.first.op == OrtixEvent.SCROBBLE }
            .mapTo(mutableSetOf()) { it.first.itemKey }
        added.flatMap { it.second }.distinct().chunked(CHUNK)
            .forEach { playKeys += scrobbleKeysOf(it) }
        updatePlays(playKeys)

        updateLoves(
            added
                .filter { it.first.op == OrtixEvent.LOVE || it.first.op == OrtixEvent.UNLOVE }
                .mapTo(mutableSetOf()) { it.first.itemKey }
        )

        return added.mapTo(mutableSetOf()) { it.first.id }
    }

    @Transaction
    suspend fun dropForeign() {
        deleteForeignEvents()
        deleteOrphanRefs()
        deleteAllFiles()
        deleteAllPlays()
        deleteAllLoves()
        updatePlays(allScrobbleKeys().toSet())
        updateLoves(allLoveKeys().toSet())
    }

    @Transaction
    suspend fun changeFolder(folder: String?) {
        if (folder == null)
            deleteMeta(OrtixStore.META_FOLDER)
        else
            setMeta(MetaRow(OrtixStore.META_FOLDER, folder))
        deleteMeta(OrtixStore.META_ERROR)
        deleteAllFiles()
        exportAllAgain()
    }

    private suspend fun updatePlays(keys: Set<String>) {
        keys.chunked(CHUNK).forEach { chunk ->
            val changes = changes(chunk).groupBy({ it.refId }, { it.event })
            val plays = scrobbles(chunk)
                .groupBy { it.itemKey }
                .values
                .flatMap { OrtixMerge.merge(it, changes) }
            deletePlays(chunk)
            plays.chunked(CHUNK).forEach { insertPlays(it) }
        }
    }

    private suspend fun updateLoves(keys: Set<String>) {
        keys.chunked(CHUNK).forEach { chunk ->
            loveEvents(chunk)
                .groupBy { it.itemKey }
                .map { [key, events] ->
                    val last = events.maxWith(OrtixMerge.latestLast)
                    LoveRow(
                        trackKey = key,
                        artist = last.artist!!,
                        track = last.track!!,
                        loved = last.op == OrtixEvent.LOVE,
                        hlc = last.hlc,
                        dev = last.dev,
                        eventId = last.id,
                    )
                }
                .let { insertLoves(it) }
        }
    }

    companion object {
        private const val CHUNK = 400 // old Android versions allow 999 bound arguments
    }
}

@Database(
    entities = [
        EventRow::class,
        RefRow::class,
        PlayRow::class,
        LoveRow::class,
        FileRow::class,
        MetaRow::class,
    ],
    version = 1,
)
@ConstructedBy(OrtixDbConstructor::class)
abstract class OrtixDb : RoomDatabase() {
    abstract fun dao(): OrtixDao
}

// The Room compiler generates the `actual` implementations.
@Suppress("NO_ACTUAL_FOR_EXPECT")
expect object OrtixDbConstructor : RoomDatabaseConstructor<OrtixDb> {
    override fun initialize(): OrtixDb
}
