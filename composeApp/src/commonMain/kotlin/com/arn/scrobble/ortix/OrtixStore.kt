package com.arn.scrobble.ortix

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.UUID

data class NewListen(
    val ts: Long,
    val artist: String,
    val track: String,
    val album: String? = null,
    val albumArtist: String? = null,
    val durationMs: Long? = null,
    val app: String? = null,
)

data class OrtixStatus(
    val deviceId: String,
    val deviceName: String,
    val folder: String?,
    val folderName: String?,
    val error: String?,
    val lastSync: Long?,
    val pending: Int,
    val badLines: Int,
    val devices: List<DeviceRow>,
)

/**
 * The local listening history.
 *
 * Events are saved in [db] first and appended to this device's own file in the shared folder right
 * after. If the folder is not reachable they wait in the db. The files of the other devices are only
 * ever read. See docs/ortix/FORMATO.md.
 */
class OrtixStore(
    private val db: OrtixDb,
    private val lockFile: File,
    private val defaultDeviceName: String,
    private val openFolder: (String) -> SyncFolder,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val dao = db.dao()
    private val mutex = Mutex()
    private var lastSyncAttempt = 0L

    private val _folderError = MutableStateFlow<String?>(null)

    /** null when the folder works or none is configured */
    val folderError = _folderError.asStateFlow()

    // On Android the UI and the scrobbler service are two processes sharing the same db
    private suspend fun <T> exclusive(block: suspend () -> T): T = mutex.withLock {
        withContext(Dispatchers.IO) {
            lockFile.parentFile?.mkdirs()
            RandomAccessFile(lockFile, "rw").use { file ->
                file.channel.lock().use { block() }
            }
        }
    }

    // writing

    suspend fun addListens(listens: List<NewListen>) = exclusive {
        val dev = deviceId()
        write(
            listens.map {
                OrtixEvent(
                    id = OrtixEvent.scrobbleId(dev, it.ts, it.artist, it.track),
                    op = OrtixEvent.SCROBBLE,
                    dev = dev,
                    hlc = 0,
                    ts = it.ts,
                    artist = it.artist,
                    track = it.track,
                    album = it.album?.ifBlank { null },
                    albumArtist = it.albumArtist?.ifBlank { null },
                    durationMs = it.durationMs?.takeIf { it > 0 },
                    app = it.app,
                )
            }
        )
    }

    /** @return false if the listen is not in the history */
    suspend fun edit(
        playId: String?,
        ts: Long,
        artist: String,
        track: String,
        to: NewListen,
    ): Boolean = exclusive {
        val play = findPlay(playId, ts, artist, track) ?: return@exclusive false
        val dev = deviceId()
        write(
            listOf(
                OrtixEvent(
                    id = "",
                    op = OrtixEvent.EDIT,
                    dev = dev,
                    hlc = 0,
                    artist = to.artist,
                    track = to.track,
                    album = to.album?.ifBlank { null },
                    albumArtist = to.albumArtist?.ifBlank { null },
                    refs = play.members.split(","),
                )
            )
        )
        true
    }

    /** @return false if the listen is not in the history */
    suspend fun delete(playId: String?, ts: Long, artist: String, track: String): Boolean =
        exclusive {
            val play = findPlay(playId, ts, artist, track) ?: return@exclusive false
            write(
                listOf(
                    OrtixEvent(
                        id = "",
                        op = OrtixEvent.DELETE,
                        dev = deviceId(),
                        hlc = 0,
                        refs = play.members.split(","),
                    )
                )
            )
            true
        }

    suspend fun setLoved(artist: String, track: String, loved: Boolean) = exclusive {
        val current = dao.love(OrtixEvent.key(artist, track))?.loved ?: false
        if (current != loved) {
            write(
                listOf(
                    OrtixEvent(
                        id = "",
                        op = if (loved) OrtixEvent.LOVE else OrtixEvent.UNLOVE,
                        dev = deviceId(),
                        hlc = 0,
                        artist = artist,
                        track = track,
                    )
                )
            )
        }
    }

    suspend fun setDeviceName(name: String) = exclusive {
        if (name.isNotBlank() && name.trim() != dao.meta(META_DEVICE_NAME)) {
            dao.setMeta(MetaRow(META_DEVICE_NAME, name.trim()))
            write(listOf(deviceEvent(deviceId(), name.trim())))
        }
    }

    private fun deviceEvent(dev: String, name: String) =
        OrtixEvent(id = "", op = OrtixEvent.DEVICE, dev = dev, hlc = 0, name = name)

    private suspend fun findPlay(id: String?, ts: Long, artist: String, track: String): PlayRow? =
        id?.takeIf { it.isNotBlank() && it.all(Char::isLetterOrDigit) }?.let { dao.playById(it) }
            ?: dao.playAt(ts, OrtixEvent.key(artist, track))

    private suspend fun write(events: List<OrtixEvent>) {
        saveOwn(events)
        syncLocked()
    }

    private suspend fun saveOwn(events: List<OrtixEvent>) {
        val time = now()
        var hlc = dao.maxHlc()
        dao.addEvents(
            events.map { event ->
                hlc = maxOf(time, hlc + 1).coerceAtMost(OrtixEvent.MAX_TIME)
                val complete = event.copy(
                    hlc = hlc,
                    id = event.id.ifEmpty {
                        OrtixEvent.eventId(event.op, event.dev, hlc, event.toString())
                    }
                )
                complete.toRow().copy(
                    own = true,
                    file = OrtixEvent.fileName(complete.dev, time),
                    line = complete.toLine(),
                ) to complete.refs.orEmpty()
            }
        )
    }

    /** created on first use, together with the event that tells the others our name */
    private suspend fun deviceId(): String {
        dao.meta(META_DEVICE_ID)?.let { return it }
        return newDeviceId()
    }

    private suspend fun newDeviceId(): String {
        val id = UUID.randomUUID().toString().replace("-", "").take(10)
        val name = dao.meta(META_DEVICE_NAME) ?: defaultDeviceName.ifBlank { id }
        dao.setMeta(MetaRow(META_DEVICE_NAME, name))
        dao.setMeta(MetaRow(META_DEVICE_ID, id))
        saveOwn(listOf(deviceEvent(id, name)))
        return id
    }

    // folder

    suspend fun setFolder(uri: String?) = exclusive {
        deviceId()
        dao.changeFolder(uri)
        _folderError.value = null
        syncLocked()
    }

    /** Forgets everything that came from the other devices and reads the folder from scratch. */
    suspend fun rebuild() = exclusive {
        val folder = dao.meta(META_FOLDER) ?: return@exclusive
        openFolder(folder).list() // don't drop anything if it can't be read back
        dao.setMeta(MetaRow(META_REBUILDING, "1"))
        dao.dropForeign()
        syncLocked()
    }

    /** Cheap when nothing changed: it only lists the folder. */
    suspend fun sync(force: Boolean = false) {
        if (!force && now() - lastSyncAttempt in 0..SYNC_INTERVAL) return
        exclusive { syncLocked() }
    }

    /** Changes whenever the history does, also when another process or device wrote it. */
    suspend fun revision(): Int {
        sync()
        return dao.eventCount()
    }

    private suspend fun syncLocked() {
        lastSyncAttempt = now()
        val uri = dao.meta(META_FOLDER)
        if (uri == null) {
            _folderError.value = null
            return
        }

        val error = try {
            val folder = openFolder(uri)
            val readError = import(folder)
            export(folder)
            readError
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // IOException, or SecurityException and friends from Android's document providers
            Logger.w(e) { "Folder not synced" }
            e
        }

        if (error == null) {
            dao.setMeta(MetaRow(META_LAST_SYNC, now().toString()))
            dao.deleteMeta(META_ERROR)
            dao.deleteMeta(META_REBUILDING)
            _folderError.value = null
        } else {
            // Android's message for a revoked permission is a long line about process ids
            val message = error.message.takeIf { error !is SecurityException }
                ?: error.javaClass.simpleName
            dao.setMeta(MetaRow(META_ERROR, message))
            _folderError.value = message
        }
    }

    private suspend fun import(folder: SyncFolder): Exception? {
        val dev = deviceId()
        val listed = folder.list().filter { OrtixEvent.isEventFile(it.name) }
        val known = dao.files().associateBy { it.name }
        val ownFiles = dao.exportedFiles().toSet()
        val listedNames = listed.mapTo(mutableSetOf()) { it.name }
        var firstError: Exception? = null
        var clonedFrom = false

        // someone removed them: forget their state, and write ours again
        (known.keys - listedNames).forEach { dao.deleteFile(it) }
        (ownFiles - listedNames).forEach { exportAgain(dao.exportedIds(it)) }

        listed.forEach { file ->
            val state = known[file.name]
            if (state != null &&
                state.size == file.size &&
                state.modified == file.modified &&
                state.formatVersion == OrtixEvent.FORMAT_VERSION
            ) return@forEach

            val bytes = try {
                folder.read(file.name)
            } catch (e: IOException) {
                // probably being replaced right now, the next round will find it
                Logger.w(e) { "Could not read ${file.name}" }
                if (firstError == null) firstError = e
                return@forEach
            }

            val [events, badLines] = parseFile(bytes)
            val added = dao.addEvents(events.map { it.toRow() to it.refs.orEmpty() })

            // already written: the same folder was chosen again, or we died before taking note
            events.filter { it.dev == dev }.map { it.id }.chunked(CHUNK)
                .forEach { dao.setFoundIn(file.name, it) }

            if (events.any { it.dev == dev && it.id in added })
                clonedFrom = true

            if (file.name in ownFiles) {
                // restored from an old copy, or our last write never reached the disk
                val inFile = events.mapTo(mutableSetOf()) { it.id }
                exportAgain(dao.exportedIds(file.name).filter { it !in inFile })
            }

            dao.setFile(
                FileRow(
                    name = file.name,
                    size = file.size,
                    modified = file.modified,
                    formatVersion = OrtixEvent.FORMAT_VERSION,
                    badLines = badLines,
                )
            )
        }

        if (clonedFrom && dao.meta(META_REBUILDING) == null) {
            // This installation was copied to another device, and both would write the same file.
            // Leave the old identity to the other one.
            Logger.w { "Device id $dev is in use elsewhere, changing it" }
            dao.disownExported()
            val newDev = newDeviceId()
            dao.renameOwnFiles(dev, newDev)
        }

        return firstError
    }

    private suspend fun exportAgain(ids: List<String>) =
        ids.chunked(CHUNK).forEach { dao.setExported(it, false) }

    private fun parseFile(bytes: ByteArray): Pair<List<OrtixEvent>, Int> {
        // what follows the last newline is still being written, or was cut
        val end = bytes.lastIndexOf('\n'.code.toByte())
        if (end < 0) return emptyList<OrtixEvent>() to 0

        var bad = 0
        val events = bytes.decodeToString(0, end)
            .removePrefix("\uFEFF")
            .lineSequence()
            .filter { it.isNotBlank() }
            .mapNotNull {
                when (val parsed = OrtixEvent.parse(it)) {
                    is OrtixEvent.Parsed.Ok -> parsed.event
                    OrtixEvent.Parsed.Unknown -> null
                    OrtixEvent.Parsed.Bad -> {
                        bad++
                        null
                    }
                }
            }
            .toList()
        return events to bad
    }

    private suspend fun export(folder: SyncFolder) {
        val pending = dao.pendingExport()
        if (pending.isEmpty()) return

        val sizes = folder.list().associate { it.name to it.size }

        pending.groupBy { it.file!! }.forEach { [name, rows] ->
            val size = sizes[name] ?: 0
            // a previous write was interrupted: close that line, don't glue ours to it
            val prefix = if (size > 0 && folder.lastByte(name) != '\n'.code.toByte()) "\n" else ""
            val bytes = rows
                .joinToString(separator = "\n", prefix = prefix, postfix = "\n") { it.line!! }
                .toByteArray()

            folder.append(name, bytes)

            rows.map { it.id }.chunked(CHUNK).forEach { dao.setExported(it, true) }

            // Remember our own write, or the next sync would read the whole file back.
            // If anything is not as we expect, let it.
            val old = dao.files().firstOrNull { it.name == name }
            if (prefix.isEmpty() && (size == 0L || old?.size == size)) {
                folder.list()
                    .firstOrNull { it.name == name && it.size == size + bytes.size }
                    ?.let {
                        dao.setFile(
                            FileRow(
                                name = name,
                                size = it.size,
                                modified = it.modified,
                                formatVersion = OrtixEvent.FORMAT_VERSION,
                                badLines = old?.badLines ?: 0,
                            )
                        )
                    }
            }
        }
    }

    // reading

    suspend fun recents(from: Long, to: Long, limit: Int, offset: Int, trackKey: String? = null) =
        dao.recents(from, to, trackKey, limit, offset)

    suspend fun countPlays(from: Long, to: Long, trackKey: String? = null) =
        dao.countPlays(from, to, trackKey)

    suspend fun artistPlays(artist: String) = dao.artistPlays(OrtixEvent.normalize(artist))
    suspend fun albumPlays(artist: String, album: String) =
        dao.albumPlays(OrtixEvent.key(artist, album))

    suspend fun isLoved(artist: String, track: String) =
        dao.love(OrtixEvent.key(artist, track))?.loved == true

    suspend fun loves(limit: Int, offset: Int) = dao.loves(limit, offset)
    suspend fun countLoves() = dao.countLoves()
    suspend fun topArtists(from: Long, to: Long, limit: Int, offset: Int) =
        dao.topArtists(from, to, limit, offset)

    suspend fun topAlbums(from: Long, to: Long, limit: Int, offset: Int) =
        dao.topAlbums(from, to, limit, offset)

    suspend fun topTracks(from: Long, to: Long, limit: Int, offset: Int) =
        dao.topTracks(from, to, limit, offset)

    suspend fun totals(from: Long, to: Long) = dao.totals(from, to)
    suspend fun firstPlay() = dao.firstPlay()

    suspend fun status(): OrtixStatus {
        val dev = exclusive { deviceId() }
        val folder = dao.meta(META_FOLDER)
        return withContext(Dispatchers.IO) {
            OrtixStatus(
                deviceId = dev,
                deviceName = dao.meta(META_DEVICE_NAME).orEmpty(),
                folder = folder,
                folderName = folder?.let { runCatching { openFolder(it).displayName() }.getOrDefault(it) },
                error = dao.meta(META_ERROR),
                lastSync = dao.meta(META_LAST_SYNC)?.toLongOrNull(),
                pending = dao.pendingExportCount(),
                badLines = dao.badLines(),
                devices = dao.devices(),
            )
        }
    }

    private fun OrtixEvent.toRow() = EventRow(
        id = id,
        op = op,
        dev = dev,
        hlc = hlc,
        ts = ts ?: 0,
        itemKey = if (op == OrtixEvent.SCROBBLE || op == OrtixEvent.LOVE || op == OrtixEvent.UNLOVE)
            OrtixEvent.key(artist!!, track!!)
        else
            "",
        artist = artist?.trim(),
        track = track?.trim(),
        album = album?.trim(),
        albumArtist = albumArtist?.trim(),
        durationMs = durationMs,
        app = app,
        name = name,
    )

    companion object {
        const val META_FOLDER = "folder"
        const val META_ERROR = "error"
        private const val META_DEVICE_ID = "deviceId"
        private const val META_DEVICE_NAME = "deviceName"
        private const val META_LAST_SYNC = "lastSync"
        private const val META_REBUILDING = "rebuilding"
        private const val SYNC_INTERVAL = 5_000L
        private const val CHUNK = 400
    }
}
