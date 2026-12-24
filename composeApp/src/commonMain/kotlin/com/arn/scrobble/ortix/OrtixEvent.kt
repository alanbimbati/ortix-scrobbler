package com.arn.scrobble.ortix

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.text.Normalizer
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * One line of an `ortix-<device>-<yyyy-MM>.jsonl` file. The format is documented in
 * docs/ortix/FORMATO.md: any change here must keep old files readable.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class OrtixEvent(
    @EncodeDefault
    @SerialName("v") val version: Int = FORMAT_VERSION,
    val id: String,
    val op: String,
    val dev: String,
    /** hybrid logical clock: wall time in ms, but always greater than any event already seen */
    val hlc: Long,
    /** when the listen started, ms */
    val ts: Long? = null,
    val artist: String? = null,
    val track: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val durationMs: Long? = null,
    val app: String? = null,
    /** ids of the listens an edit or a delete applies to */
    val refs: List<String>? = null,
    /** device name */
    val name: String? = null,
) {
    fun toLine(): String = json.encodeToString(this)

    private fun isValid(): Boolean {
        if (id.isBlank() || id.length > 64 || dev.isBlank() || dev.length > 64 || hlc !in 0..MAX_TIME)
            return false

        val named = !artist.isNullOrBlank() && !track.isNullOrBlank()
        return when (op) {
            SCROBBLE -> named && ts != null && ts in 0..MAX_TIME
            EDIT -> named && !refs.isNullOrEmpty()
            DELETE -> !refs.isNullOrEmpty()
            LOVE, UNLOVE -> named
            DEVICE -> !name.isNullOrBlank()
            else -> false
        }
    }

    sealed interface Parsed {
        data class Ok(val event: OrtixEvent) : Parsed

        /** written by a newer app: not an error, it is read again after an update */
        data object Unknown : Parsed
        data object Bad : Parsed
    }

    companion object {
        const val FORMAT_VERSION = 1
        const val MAX_TIME = 253_402_300_799_999L // end of year 9999
        private const val MAX_LINE_LENGTH = 64 * 1024

        const val SCROBBLE = "scrobble"
        const val EDIT = "edit"
        const val DELETE = "delete"
        const val LOVE = "love"
        const val UNLOVE = "unlove"
        const val DEVICE = "device"
        private val knownOps = setOf(SCROBBLE, EDIT, DELETE, LOVE, UNLOVE, DEVICE)

        private val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }

        @Serializable
        private data class Header(@SerialName("v") val version: Int, val op: String)

        fun parse(line: String): Parsed {
            if (line.length > MAX_LINE_LENGTH) return Parsed.Bad

            return try {
                val header = json.decodeFromString<Header>(line)
                if (header.version > FORMAT_VERSION || header.op !in knownOps)
                    Parsed.Unknown
                else
                    json.decodeFromString<OrtixEvent>(line)
                        .let { if (it.isValid()) Parsed.Ok(it) else Parsed.Bad }
            } catch (_: IllegalArgumentException) {
                Parsed.Bad
            }
        }

        /** the same listen always gets the same id, so writing it twice is harmless */
        fun scrobbleId(dev: String, ts: Long, artist: String, track: String) =
            hash("$SCROBBLE|$dev|$ts|$artist|$track")

        fun eventId(op: String, dev: String, hlc: Long, what: String) =
            hash("$op|$dev|$hlc|$what")

        private fun hash(text: String) = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray())
            .take(12)
            .joinToString("") { "%02x".format(Locale.ROOT, it) }

        private val spaces = Regex("\\s+")

        fun normalize(text: String) = Normalizer.normalize(text, Normalizer.Form.NFC)
            .trim()
            .replace(spaces, " ")
            .lowercase(Locale.ROOT)

        fun key(artist: String, name: String) = normalize(artist) + "\u001f" + normalize(name)

        private val monthFormat = DateTimeFormatter.ofPattern("yyyy-MM", Locale.ROOT)

        fun fileName(dev: String, timeMs: Long): String {
            val month = Instant.ofEpochMilli(timeMs).atOffset(ZoneOffset.UTC).format(monthFormat)
            return "ortix-$dev-$month.jsonl"
        }

        /** includes `.sync-conflict-*` and "(1)" copies, excludes Syncthing's temporary files */
        fun isEventFile(name: String) = name.startsWith("ortix-") && name.endsWith(".jsonl")
    }
}
