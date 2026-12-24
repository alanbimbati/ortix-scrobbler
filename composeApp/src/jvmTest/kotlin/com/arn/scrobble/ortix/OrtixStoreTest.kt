package com.arn.scrobble.ortix

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Every [Device] has its own database and folder; [syncthing] copies files like Syncthing would. */
class OrtixStoreTest {
    private val root = Files.createTempDirectory("ortix-test").toFile()
    private val devices = mutableListOf<Device>()

    /** Lets a test break the folder. */
    private class TestFolder(private val real: SyncFolder, private val device: Device) : SyncFolder by real {
        override fun list(): List<FolderFile> {
            if (device.revoked) throw SecurityException("Permission Denial")
            return real.list()
        }

        override fun append(name: String, bytes: ByteArray) {
            val limit = device.dieAfterBytes
            if (limit != null) {
                real.append(name, bytes.copyOf(limit))
                throw IOException("killed while writing")
            }
            real.append(name, bytes)
            if (device.dieAfterAppend) throw IOException("killed after writing")
        }
    }

    private inner class Device(val label: String, var clock: Long = T0) {
        val folder = File(root, "$label/folder").also { it.mkdirs() }
        var revoked = false
        var dieAfterBytes: Int? = null
        var dieAfterAppend = false
        val dbFile get() = File(root, "$label/ortix.db")
        lateinit var db: OrtixDb
        lateinit var store: OrtixStore

        init {
            devices += this
            open()
        }

        fun open() {
            db = Room.databaseBuilder<OrtixDb>(dbFile.absolutePath)
                .setDriver(BundledSQLiteDriver())
                .build()
            store = OrtixStore(
                db, File(root, "$label/lock"), label,
                { TestFolder(FileSyncFolder(File(it)), this) },
                { clock }
            )
        }

        fun restart() {
            db.close()
            open()
        }

        suspend fun connect() = apply { store.setFolder(folder.absolutePath) }

        suspend fun listen(ts: Long, track: String, artist: String = "Artist", album: String? = null, duration: Long? = 200_000) =
            store.addListens(listOf(NewListen(ts, artist, track, album, null, duration, "test.player")))

        suspend fun plays() = db.dao().recents(0, Long.MAX_VALUE, null, 100_000, 0)
        suspend fun tracks() = plays().map { it.play.track }
        suspend fun sync() = store.sync(force = true)
        fun files() = folder.listFiles()!!.sortedBy { it.name }
        fun ownFile() = files().single { it.readText().contains("\"name\":\"$label\"") }
        fun lines() = files().flatMap { it.readLines() }
    }

    /** Newer version of each file goes to the other side. */
    private fun syncthing(vararg devices: Device) {
        val newest = devices.flatMap { it.files() }.groupBy { it.name }
            .mapValues { it.value.maxBy { f -> f.length() } }
        newest.forEach { (name, file) ->
            devices.forEach {
                val target = File(it.folder, name)
                if (!target.exists() || target.length() != file.length())
                    file.copyTo(target, overwrite = true)
            }
        }
    }

    private fun test(block: suspend () -> Unit) = runBlocking { block() }

    @AfterTest
    fun cleanup() {
        devices.forEach { runCatching { it.db.close() } }
        root.deleteRecursively()
    }

    @Test
    fun worksWithoutFolderThenExportsEverything() = test {
        val a = Device("a")
        a.listen(T0, "One")
        a.listen(T0 + MIN * 10, "Two")
        assertEquals(listOf("Two", "One"), a.tracks())
        assertEquals(3, a.store.status().pending)

        a.connect()
        assertEquals(0, a.store.status().pending)
        assertEquals(3, a.lines().size) // device name + 2 listens
    }

    @Test
    fun twoDevicesMerge() = test {
        val a = Device("a").connect()
        val b = Device("b").connect()
        a.listen(T0, "One")
        b.listen(T0 + MIN * 10, "Two")
        a.listen(T0 + MIN * 20, "Three")
        syncthing(a, b)
        a.sync(); b.sync()

        assertEquals(listOf("Three", "Two", "One"), a.tracks())
        assertEquals(a.plays(), b.plays())
        assertEquals(setOf("a", "b"), a.store.status().devices.map { it.name }.toSet())
    }

    @Test
    fun revisionChangesWithLocalAndForeignEvents() = test {
        val a = Device("a").connect()
        val b = Device("b").connect()
        a.listen(T0, "One")
        val first = a.store.revision()
        assertEquals(first, a.store.revision())

        b.listen(T0 + MIN * 10, "Two")
        syncthing(a, b)
        a.sync()
        val second = a.store.revision()
        assertTrue(second != first)

        a.store.setLoved("Artist", "Two", true)
        assertTrue(a.store.revision() != second)
    }

    @Test
    fun choosingTheSameFolderAgainWritesNothingTwice() = test {
        val a = Device("a").connect()
        a.listen(T0, "One")
        val before = a.lines()
        a.store.setFolder(null)
        a.listen(T0 + MIN * 10, "Two")
        a.connect()

        assertEquals(before.size + 1, a.lines().size)
        assertEquals(before, a.lines().take(before.size))
        assertEquals(0, a.store.status().pending)
    }

    @Test
    fun onlyOwnFilesAreWritten() = test {
        val a = Device("a").connect()
        val b = Device("b").connect()
        a.listen(T0, "One")
        syncthing(a, b)
        val theirs = File(b.folder, a.ownFile().name)
        val before = theirs.readText()
        b.sync()
        b.listen(T0 + MIN * 10, "Two")
        val play = b.plays().last().play
        assertTrue(b.store.delete(play.id, play.ts, play.artist, play.track))
        b.store.setLoved("Artist", "Two", true)
        assertEquals(before, theirs.readText())
        assertEquals(2, b.files().size)
    }

    @Test
    fun sameListenOnTwoDevicesCountsOnce() = test {
        val a = Device("a").connect()
        val b = Device("b").connect()
        a.listen(T0, "One")
        b.listen(T0 + 40_000, "  one ", artist = "ARTIST", album = "Album") // Spotify Connect, say
        syncthing(a, b)
        a.sync(); b.sync()
        assertEquals(1, a.plays().size)
        assertEquals("Album", a.plays().single().play.album)
        assertEquals(a.plays(), b.plays())
    }

    @Test
    fun repeatsOnOneDeviceAreKept() = test {
        val a = Device("a").connect()
        a.listen(T0, "One", duration = null)
        a.listen(T0 + 60_000, "One", duration = null)
        assertEquals(2, a.plays().size)
        // the same call twice is a retry, not a repeat
        a.listen(T0, "One", duration = null)
        assertEquals(2, a.plays().size)
    }

    @Test
    fun repeatedOnBothDevicesPairsUp() = test {
        val a = Device("a").connect()
        val b = Device("b").connect()
        repeat(3) {
            a.listen(T0 + it * 200_000L, "Loop")
            b.listen(T0 + it * 200_000L + 5_000, "Loop")
        }
        syncthing(a, b)
        a.sync(); b.sync()
        assertEquals(3, a.plays().size)
        assertEquals(a.plays(), b.plays())
    }

    @Test
    fun editAndDeletePropagate() = test {
        val a = Device("a").connect()
        val b = Device("b").connect()
        a.listen(T0, "Oen")
        a.listen(T0 + MIN * 10, "Two")
        syncthing(a, b)
        b.sync()

        assertTrue(b.store.edit(null, T0, "Artist", "Oen", NewListen(T0, "Artist", "One", "Album")))
        assertTrue(b.store.delete(null, T0 + MIN * 10, "Artist", "Two"))
        syncthing(a, b)
        a.sync()

        assertEquals(listOf("One"), a.tracks())
        assertEquals("Album", a.plays().single().play.album)
        assertEquals(a.plays(), b.plays())
    }

    @Test
    fun changesArrivingBeforeTheListen() = test {
        val a = Device("a").connect()
        val b = Device("b").connect()
        val c = Device("c").connect()
        a.listen(T0, "One")
        a.listen(T0 + MIN * 10, "Tow")
        syncthing(a, b)
        b.sync()
        b.store.delete(null, T0, "Artist", "One")
        b.store.edit(null, T0 + MIN * 10, "Artist", "Tow", NewListen(0, "Artist", "Two"))

        b.ownFile().copyTo(File(c.folder, b.ownFile().name))
        c.sync()
        assertEquals(emptyList(), c.tracks())
        a.ownFile().copyTo(File(c.folder, a.ownFile().name))
        c.sync()
        assertEquals(listOf("Two"), c.tracks())
    }

    @Test
    fun deleteBeatsConcurrentEdit() = test {
        val a = Device("a").connect()
        val b = Device("b").connect()
        a.listen(T0, "One")
        syncthing(a, b)
        b.sync()
        a.store.delete(null, T0, "Artist", "One")
        b.clock += MIN * 60
        b.store.edit(null, T0, "Artist", "One", NewListen(0, "Artist", "Uno"))
        syncthing(a, b)
        a.sync(); b.sync()
        assertEquals(emptyList(), a.tracks())
        assertEquals(emptyList(), b.tracks())
    }

    @Test
    fun wrongClocksDoNotLoseTheLastEdit() = test {
        val a = Device("a", clock = T0 + 10 * 365 * DAY).connect() // ten years ahead
        val b = Device("b", clock = T0 - 5 * 365 * DAY).connect() // five years behind
        a.listen(T0, "One")
        a.store.edit(null, T0, "Artist", "One", NewListen(0, "Artist", "From a"))
        a.store.setLoved("Artist", "From a", true)
        syncthing(a, b)
        b.sync()
        b.store.edit(null, T0, "Artist", "From a", NewListen(0, "Artist", "From b"))
        b.store.setLoved("Artist", "From a", false)
        syncthing(a, b)
        a.sync()
        assertEquals(listOf("From b"), a.tracks())
        assertFalse(a.store.isLoved("Artist", "From a"))
    }

    @Test
    fun lovesPropagate() = test {
        val a = Device("a").connect()
        val b = Device("b").connect()
        a.listen(T0, "One")
        a.store.setLoved("Artist", "One", true)
        syncthing(a, b)
        b.sync()
        assertEquals(true, b.plays().single().loved)
        assertEquals(1, b.store.countLoves())
        // no new events when nothing changes
        val lines = b.lines().size
        b.store.setLoved("artist", "one", true)
        assertEquals(lines, b.lines().size)
    }

    @Test
    fun conflictCopiesAreReadOnceAndKept() = test {
        val a = Device("a").connect()
        val b = Device("b").connect()
        a.listen(T0, "One")
        a.listen(T0 + MIN * 10, "Two")
        val source = a.ownFile()
        val lines = source.readLines()
        val base = source.name.removeSuffix(".jsonl")
        // the two sides of the conflict share some lines and miss others
        File(b.folder, source.name).writeText(lines.take(2).joinToString("\n", postfix = "\n"))
        val conflict = File(b.folder, "$base.sync-conflict-20261224-101500-ABCDEFG.jsonl")
        conflict.writeText(listOf(lines[0], lines[2]).joinToString("\n", postfix = "\n"))
        File(b.folder, "$base (1).jsonl").writeText(source.readText())
        b.sync()
        assertEquals(listOf("Two", "One"), b.tracks())
        assertTrue(conflict.exists())
    }

    @Test
    fun temporaryAndForeignFilesAreIgnored() = test {
        val a = Device("a").connect()
        val b = Device("b").connect()
        a.listen(T0, "One")
        val source = a.ownFile()
        source.copyTo(File(b.folder, ".syncthing.${source.name}.tmp"))
        source.copyTo(File(b.folder, "~syncthing~${source.name}.tmp"))
        source.copyTo(File(b.folder, "notes.jsonl"))
        File(b.folder, ".stversions").mkdir()
        source.copyTo(File(b.folder, ".stversions/${source.name}"))
        b.sync()
        assertEquals(emptyList(), b.tracks())
    }

    @Test
    fun halfReceivedFile() = test {
        val a = Device("a").connect()
        val b = Device("b").connect()
        a.listen(T0, "One")
        a.listen(T0 + MIN * 10, "Two")
        val whole = a.ownFile().readBytes()
        val target = File(b.folder, a.ownFile().name)

        target.writeBytes(whole.copyOf(whole.size - 30))
        b.sync()
        assertEquals(listOf("One"), b.tracks())
        assertEquals(0, b.store.status().badLines)

        target.writeBytes(whole)
        b.sync()
        assertEquals(listOf("Two", "One"), b.tracks())
    }

    @Test
    fun brokenLinesAreSkippedAndCounted() = test {
        val a = Device("a").connect()
        val good = { ts: Long, t: String -> """{"v":1,"id":"x$ts","op":"scrobble","dev":"x","hlc":$ts,"ts":$ts,"artist":"A","track":"$t","future":[1]}""" }
        File(a.folder, "ortix-x-2026-12.jsonl").writeText(
            listOf(
                good(T0, "One"),
                "{\"v\":1,\"id\":\"x",
                "\u0000\u0000\u0000",
                """{"v":1,"id":"y","op":"scrobble","dev":"x","hlc":1,"ts":1,"artist":"","track":"T"}""",
                """{"v":1,"id":"z","op":"scrobble","dev":"x","hlc":${Long.MAX_VALUE},"ts":1,"artist":"A","track":"T"}""",
                "",
                """{"v":2,"id":"w","op":"scrobble","dev":"x"}""", // from a newer app: not an error
                """{"v":1,"id":"k","op":"rating","dev":"x","hlc":1}""",
                good(T0 + MIN * 9, "Two") + "\r",
            ).joinToString("\n", postfix = "\n")
        )
        a.sync()
        assertEquals(listOf("Two", "One"), a.tracks())
        assertEquals(4, a.store.status().badLines)
    }

    @Test
    fun killedWhileWriting() = test {
        val a = Device("a").connect()
        a.listen(T0, "One")
        a.dieAfterBytes = 40
        a.listen(T0 + MIN * 10, "Two")
        assertEquals(1, a.store.status().pending)
        assertNotNull(a.store.status().error)
        a.dieAfterBytes = null
        a.restart()
        a.sync()

        assertEquals(0, a.store.status().pending)
        assertNull(a.store.status().error)
        assertEquals(listOf("Two", "One"), a.tracks())

        val b = Device("b").connect()
        syncthing(a, b)
        b.sync()
        assertEquals(a.plays(), b.plays())
    }

    @Test
    fun killedBetweenWritingAndRemembering() = test {
        val a = Device("a").connect()
        a.dieAfterAppend = true
        a.listen(T0, "One")
        a.dieAfterAppend = false
        a.restart()
        a.sync()
        assertEquals(1, a.plays().size)
        assertEquals(0, a.store.status().pending)
        val b = Device("b").connect()
        syncthing(a, b)
        b.sync()
        assertEquals(1, b.plays().size)
    }

    @Test
    fun revokedFolder() = test {
        val a = Device("a").connect()
        a.listen(T0, "One")
        a.revoked = true
        a.listen(T0 + MIN * 10, "Two")
        assertEquals(listOf("Two", "One"), a.tracks())
        assertNotNull(a.store.folderError.value)
        assertEquals(1, a.store.status().pending)
        // must not drop what it can't read back
        assertTrue(runCatching { a.store.rebuild() }.isFailure)
        assertEquals(2, a.plays().size)

        a.revoked = false
        a.sync()
        assertNull(a.store.folderError.value)
        assertEquals(0, a.store.status().pending)
        assertEquals(3, a.lines().size)
    }

    @Test
    fun deletedOrRolledBackOwnFileIsRestored() = test {
        val a = Device("a").connect()
        a.listen(T0, "One")
        val old = a.ownFile().readText()
        a.listen(T0 + MIN * 10, "Two")

        a.ownFile().writeText(old)
        a.sync()
        assertEquals(3, a.lines().size)

        a.ownFile().delete()
        a.sync()
        assertEquals(3, a.lines().size)
        assertEquals(2, a.plays().size)
    }

    @Test
    fun foreignFileRemovedKeepsHistoryUntilRebuild() = test {
        val a = Device("a").connect()
        val b = Device("b").connect()
        a.listen(T0, "One")
        b.listen(T0 + MIN * 10, "Two")
        val name = a.ownFile().name
        syncthing(a, b)
        b.sync()
        File(b.folder, name).delete()
        b.sync()
        assertEquals(2, b.plays().size)
        b.store.rebuild()
        assertEquals(listOf("Two"), b.tracks())
    }

    @Test
    fun indexIsRebuiltFromTheFolder() = test {
        val a = Device("a").connect()
        val b = Device("b").connect()
        a.listen(T0, "One")
        b.listen(T0 + 20_000, "One")
        a.listen(T0 + MIN * 10, "Two")
        a.store.setLoved("Artist", "Two", true)
        a.store.delete(null, T0, "Artist", "One")
        syncthing(a, b)
        a.sync()
        val before = a.plays()
        a.store.rebuild()
        assertEquals(before, a.plays())

        // the whole db is lost
        val oldId = a.store.status().deviceId
        a.db.close()
        a.dbFile.parentFile.listFiles()!!.filter { it.name.startsWith("ortix.db") }.forEach { it.delete() }
        a.open()
        a.connect()
        assertEquals(before, a.plays())
        assertNotEquals(oldId, a.store.status().deviceId)
    }

    @Test
    fun clonedInstallationGetsItsOwnIdentity() = test {
        val a = Device("a").connect()
        a.listen(T0, "One")
        a.db.close()
        val clone = Device("clone")
        clone.db.close()
        clone.dbFile.parentFile.listFiles()!!.filter { it.name.startsWith("ortix.db") }.forEach { it.delete() }
        a.dbFile.parentFile.listFiles()!!.filter { it.name.startsWith("ortix.db") }
            .forEach { it.copyTo(File(clone.dbFile.parentFile, it.name)) }
        a.open()
        clone.open()
        clone.connect()
        val id = a.store.status().deviceId
        assertEquals(id, clone.store.status().deviceId)

        a.listen(T0 + MIN * 10, "Two")
        a.files().forEach { it.copyTo(File(clone.folder, it.name), overwrite = true) }
        clone.sync()
        assertNotEquals(id, clone.store.status().deviceId)
        clone.listen(T0 + MIN * 20, "Three")
        assertEquals(listOf("Three", "Two", "One"), clone.tracks())
        assertEquals(2, clone.files().size)
    }

    @Test
    fun anyArrivalOrderGivesTheSameHistory() = test {
        val random = Random(42)
        val sources = (0 until 3).map { Device("s$it", T0 + it * DAY).connect() }
        repeat(120) {
            val device = sources[random.nextInt(3)]
            device.clock += random.nextInt(400_000)
            device.listen(T0 + random.nextInt(3_000_000), "T${random.nextInt(4)}")
            if (random.nextInt(4) == 0) {
                syncthing(*sources.toTypedArray())
                device.sync()
            }
            val play = device.plays().randomOrNull(kotlin.random.Random(it))?.play
            if (play != null) when (random.nextInt(8)) {
                0 -> device.store.delete(play.id, play.ts, play.artist, play.track)
                1 -> device.store.edit(play.id, play.ts, play.artist, play.track, NewListen(0, "Artist", "E${random.nextInt(4)}"))
                2 -> device.store.setLoved(play.artist, play.track, random.nextBoolean())
            }
        }
        syncthing(*sources.toTypedArray())
        sources.forEach { it.sync() }
        val expected = sources[0].plays()
        assertTrue(expected.size > 20)
        sources.forEach { assertEquals(expected, it.plays()) }

        // line by line, shuffled over many small files
        val lines = sources[0].lines()
        repeat(5) { round ->
            val reader = Device("r$round").connect()
            lines.shuffled(kotlin.random.Random(round)).chunked(25).forEachIndexed { i, chunk ->
                File(reader.folder, "ortix-part-$i.jsonl").writeText(chunk.joinToString("\n", postfix = "\n"))
                reader.sync()
            }
            assertEquals(expected, reader.plays())
        }
    }

    @Test
    fun charts() = test {
        val a = Device("a").connect()
        repeat(3) { a.listen(T0 + it * MIN * 10, "One", "Beta", "First") }
        repeat(2) { a.listen(T0 + DAY + it * MIN * 10, "Two", "beta", "First") }
        repeat(4) { a.listen(T0 + 2 * DAY + it * MIN * 10, "One", "Alpha") }
        val all = Long.MAX_VALUE
        assertEquals(listOf("beta" to 5, "Alpha" to 4), a.store.topArtists(0, all, 10, 0).map { it.name to it.plays })
        assertEquals(listOf("First" to 5), a.store.topAlbums(0, all, 10, 0).map { it.name to it.plays })
        assertEquals(listOf(4, 3, 2), a.store.topTracks(0, all, 10, 0).map { it.plays })
        assertEquals(listOf("Alpha"), a.store.topArtists(T0 + 2 * DAY, all, 10, 0).map { it.name })
        assertEquals(TotalsRow(9, 2, 1, 3), a.store.totals(0, all))
        assertEquals(5, a.store.artistPlays("BETA"))
        assertEquals(5, a.store.albumPlays("Beta", "first"))
        assertEquals(3, a.store.countPlays(0, all, OrtixEvent.key("Beta", "One")))
    }

    @Test
    fun aFileForEachMonth() = test {
        val a = Device("a").connect()
        a.listen(T0, "One")
        a.clock += 31 * DAY
        a.listen(a.clock, "Two")
        assertEquals(2, a.files().size)
        assertTrue(a.files().all { it.name.matches(Regex("ortix-[0-9a-f]{10}-\\d{4}-\\d{2}\\.jsonl")) })
    }

    @Test
    fun largeHistory() = test {
        val a = Device("a").connect()
        val n = 50_000
        File(a.folder, "ortix-big-2026-01.jsonl").bufferedWriter().use { out ->
            repeat(n) {
                out.write(OrtixEvent(id = "big$it", op = "scrobble", dev = "big", hlc = it + 1L, ts = T0 + it * 200_000L,
                    artist = "Artist ${it % 500}", track = "Track ${it % 5000}", durationMs = 180_000).toLine() + "\n")
            }
        }
        val start = System.nanoTime()
        a.sync()
        println("imported $n listens in ${(System.nanoTime() - start) / 1_000_000} ms")
        assertEquals(n, a.store.countPlays(0, Long.MAX_VALUE))
        val start2 = System.nanoTime()
        a.listen(T0 - DAY, "New")
        println("one more listen in ${(System.nanoTime() - start2) / 1_000_000} ms")
    }

    private companion object {
        const val T0 = 1_797_000_000_000L
        const val MIN = 60_000L
        const val DAY = 86_400_000L
    }
}
