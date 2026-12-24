package com.arn.scrobble.ortix

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.arn.scrobble.api.isRequestAllowed
import com.arn.scrobble.api.lastfm.Album
import com.arn.scrobble.api.lastfm.Artist
import com.arn.scrobble.api.lastfm.LastfmPeriod
import com.arn.scrobble.api.lastfm.ScrobbleData
import com.arn.scrobble.api.lastfm.Track
import com.arn.scrobble.charts.TimePeriod
import com.arn.scrobble.utils.Stuff
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the screens get from the local history. */
class OrtixScrobblableTest {
    private val root = Files.createTempDirectory("ortix-ui-test").toFile()
    private val db = Room.databaseBuilder<OrtixDb>(File(root, "ortix.db").absolutePath)
        .setDriver(BundledSQLiteDriver())
        .build()
    private val store = OrtixStore(db, File(root, "lock"), "Test", { FileSyncFolder(File(it)) })
    private val local = OrtixScrobblable(OrtixScrobblable.localAccount) { store }
    private val now = System.currentTimeMillis()
    private val overall = TimePeriod(LastfmPeriod.OVERALL)

    @AfterTest
    fun cleanup() {
        db.close()
        root.deleteRecursively()
    }

    private suspend fun listen(ago: Long, track: String, artist: String = "A", album: String? = "Disc") {
        val result = local.scrobble(
            ScrobbleData(
                artist = artist,
                track = track,
                album = album,
                timestamp = now - ago,
                albumArtist = null,
                duration = 200_000,
                appId = "test.player"
            )
        )
        assertFalse(result.getOrThrow().ignored)
    }

    @Test
    fun recentsArePagedNewestFirst() = runBlocking {
        repeat(120) { listen(it * 600_000L, "Track $it") }

        val first = local.getRecents(1, limit = 50).getOrThrow()
        assertEquals(50, first.entries.size)
        assertEquals("Track 0", first.entries.first().name)
        assertEquals("test.player", first.entries.first().appId)
        assertEquals(120, first.attr.total)
        assertEquals(3, first.attr.totalPages)

        val last = local.getRecents(3, limit = 50).getOrThrow()
        assertEquals("Track 119", last.entries.last().name)
        assertEquals(20, last.entries.size)

        // time jump
        val jump = local.getRecents(1, to = now - 60 * 600_000L).getOrThrow()
        assertEquals("Track 61", jump.entries.first().name)
    }

    @Test
    fun chartsCountAndRank() = runBlocking {
        listen(DAY, "One", "A", "First")
        listen(2 * DAY, "One", "a ", "First")
        listen(3 * DAY, "Two", "A", "First")
        listen(4 * DAY, "Three", "B", null)
        listen(40 * DAY, "Old", "C")

        val artists = local.getCharts(Stuff.TYPE_ARTISTS, overall, 1).getOrThrow()
        assertEquals(listOf("A" to 3, "B" to 1, "C" to 1), artists.entries.map { it.name to it.userplaycount }
            .sortedBy { it.first })
        assertEquals(listOf(1, 2, 3), artists.entries.map { it.rank })
        assertEquals(3, artists.attr.total)

        val week = local.getCharts(Stuff.TYPE_TRACKS, TimePeriod(LastfmPeriod.WEEK), 1).getOrThrow()
        assertEquals("One", week.entries.first().name)
        assertEquals(2, week.entries.first().userplaycount)
        assertEquals(3, week.entries.size)

        val albums = local.getCharts(Stuff.TYPE_ALBUMS, overall, 1).getOrThrow().entries
        assertEquals("First", (albums.first() as Album).name)
        assertEquals(2, albums.size)

        // a fixed period, end excluded
        val fixed = TimePeriod(now - 3 * DAY, now - DAY)
        assertEquals(2, local.getCharts(Stuff.TYPE_TRACKS, fixed, 1).getOrThrow().entries.size)

        // all of them, as the change indicators ask
        assertEquals(4, local.getCharts(Stuff.TYPE_TRACKS, overall, 1, limit = -1).getOrThrow().entries.size)
    }

    @Test
    fun editLoveDeleteAndHistory() = runBlocking {
        listen(DAY, "Wrogn")
        listen(2 * DAY, "Right")
        val wrong = local.getRecents(1).getOrThrow().entries.first()

        assertTrue(local.edit(wrong, ScrobbleData("A", "Right", "Disc", now, null, null, null, null)).getOrThrow())
        val track = Track("Right", null, Artist("A"))
        val history = local.getTrackHistory(track, 1, 50).getOrThrow()
        assertEquals(2, history.attr.total)
        assertEquals(wrong.date, history.entries.first().date)

        local.loveOrUnlove(ScrobbleData.fromTrack(track), true).getOrThrow()
        assertEquals("Right", local.getLoves(1).getOrThrow().entries.single().name)
        assertTrue(local.getRecents(1).getOrThrow().entries.all { it.userloved == true })
        val withCounts = local.withCounts(track) as Track
        assertEquals(2, withCounts.userplaycount)
        assertEquals(true, withCounts.userloved)

        local.delete(history.entries.first()).getOrThrow()
        assertEquals(1, local.getRecents(1).getOrThrow().attr.total)

        val drawer = local.loadDrawerData("").getOrThrow()
        assertEquals(1, drawer.scrobblesTotal)
        assertEquals(now - 2 * DAY, drawer.registeredTime)
    }

    @Test
    fun emptyHistory() = runBlocking {
        assertEquals(0, local.getRecents(1).getOrThrow().entries.size)
        assertEquals(0, local.getCharts(Stuff.TYPE_ARTISTS, overall, 1).getOrThrow().entries.size)
        assertNull(local.loadDrawerData("").getOrThrow().registeredTime)
    }

    @Test
    fun networkIsOffByDefault() {
        fun allowed(
            host: String = "api.listenbrainz.org",
            account: Boolean = false,
            lookups: Boolean = false,
            login: Boolean = false,
            key: Boolean = false,
        ) = isRequestAllowed(host, account, lookups, login, key)

        assertFalse(allowed())
        assertFalse(allowed("ws.audioscrobbler.com", key = true))
        assertTrue(allowed(account = true))
        assertTrue(allowed(lookups = true))
        assertTrue(allowed(login = true))
        assertFalse(allowed("ws.audioscrobbler.com", account = true, lookups = true, login = true))
        assertTrue(allowed("ws.audioscrobbler.com", lookups = true, key = true))
    }

    private companion object {
        const val DAY = 86_400_000L
    }
}
