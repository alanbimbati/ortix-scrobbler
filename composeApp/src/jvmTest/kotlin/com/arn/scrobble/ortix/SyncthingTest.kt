package com.arn.scrobble.ortix

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SyncthingTest {
    private val dir: File = createTempDirectory("ortix-st").toFile().canonicalFile
    private val inner = File(dir, "Musica/Ortix").apply { mkdirs() }

    @AfterTest
    fun clean() {
        dir.deleteRecursively()
    }

    private fun marker(at: File, fileName: String? = null, text: String = "") {
        val marker = File(at, ".stfolder").apply { mkdirs() }
        if (fileName != null) File(marker, fileName).writeText(text)
    }

    // the marker

    @Test
    fun `no marker`() {
        assertNull(FileSyncFolder(inner).findMarker())
        val report = checkSyncthing(FileSyncFolder(inner), null, "dev", 0)
        assertEquals(LinkState.NOT_LINKED, report.link.state)
        assertEquals(listOf(LinkDetail(LinkReason.NO_MARKER)), report.link.details)
    }

    @Test
    fun `marker here, with the id written by Syncthing`() {
        marker(
            inner, "syncthing-folder-f463ae.txt",
            "# This directory is a Syncthing folder marker.\n# Do not delete.\n\nfolderID: musica-abcd\ncreated: 2026-12-25T09:40:21+01:00\n"
        )
        assertEquals(
            SyncthingMarker(inner.path, above = false, folderId = "musica-abcd"),
            FileSyncFolder(inner).findMarker()
        )
        assertEquals(LinkState.LINKED, checkSyncthing(FileSyncFolder(inner), null, "dev", 0).link.state)
    }

    @Test
    fun `marker without id, as Syncthing-Fork makes it`() {
        marker(inner, "DO_NOT_DELETE.txt", "folderID: not-for-us")
        assertEquals(SyncthingMarker(inner.path, false, null), FileSyncFolder(inner).findMarker())
    }

    @Test
    fun `marker in a folder above, the nearest wins`() {
        marker(dir)
        assertEquals(SyncthingMarker(dir.path, true, null), FileSyncFolder(inner).findMarker())
        marker(inner.parentFile)
        assertEquals(SyncthingMarker(inner.parent, true, null), FileSyncFolder(inner).findMarker())
    }

    @Test
    fun `conflicts and temporary files are told apart`() {
        assertEquals(
            SyncthingTraces(conflicts = 1, incoming = 2),
            SyncthingTraces.of(
                listOf(
                    "ortix-a-2026-12.jsonl",
                    "ortix-a-2026-12.sync-conflict-20261225-101010-ABCDEFG.jsonl",
                    ".syncthing.ortix-b-2026-12.jsonl.tmp",
                    ".syncthing.ortix-b-2026-12.sync-conflict-20261225-101010-ABCDEFG.jsonl.tmp",
                )
            )
        )
    }

    // finding the folder in Syncthing

    private fun folder(id: String, path: String) = StFolder(id, path, "sendreceive", false, listOf("PC"))

    @Test
    fun `the innermost folder that contains ours`() {
        val folders = listOf(folder("all", "/s"), folder("music", "/s/Music/"), folder("mus", "/s/Mus"))
        fun find(path: String?, id: String? = null) =
            SyncthingJudge.locate(folders, path, id) { it.trimEnd('/').lowercase() }?.id
        assertEquals("music", find("/s/music/Ortix"))
        assertEquals("all", find("/s/Musica"))
        assertNull(find("/other"))
        // a marker copied elsewhere does not make a folder
        assertNull(find("/other", "music"))
        assertEquals("music", find(null, "music"))
    }

    @Test
    fun `a marker left behind is not a link`() {
        val link = SyncthingJudge.notFound(SyncthingMarker("/x", false, "gone"))
        assertEquals(LinkState.NOT_LINKED, link.state)
        assertEquals(LinkReason.MARKER_LEFT_BEHIND, link.details.single().reason)
    }

    // the judgement

    private val last = FolderFile("ortix-dev-2026-12.jsonl", 100, 0)

    private fun view(
        folder: StFolder = folder("f", "/f"),
        need: Int = 0,
        error: String = "",
        devices: List<StDevice> = listOf(StDevice("PC", "Fisso", true)),
        missing: Map<String, Int> = mapOf("PC" to 0),
        remoteState: String = "valid",
        localSize: Long = 100,
        globalSize: Long = 100,
        usable: Boolean = true,
        availableOn: Set<String> = setOf("PC"),
    ) = StFolderView(
        folder, StFolderStatus("idle", need, error), devices,
        missing.mapValues { StCompletion(it.value, remoteState) },
        StFile(localSize, globalSize, usable, availableOn)
    )

    private fun judge(view: StFolderView, last: FolderFile? = this.last, pending: Int = 0) =
        SyncthingJudge.judge(view, last, pending)

    private fun reasons(link: SyncthingLink) = link.details.map { it.reason }

    @Test
    fun `up to date only on who confirmed`() {
        val link = judge(
            view(
                devices = listOf(StDevice("PC", "Fisso", true), StDevice("PI", "Casa", false)),
                missing = mapOf("PC" to 0, "PI" to 3)
            )
        )
        assertEquals(LinkState.UP_TO_DATE, link.state)
        assertEquals(listOf("Fisso"), link.devices)
        assertEquals(LinkReason.IGNORED_FILES_CAVEAT, link.details.last().reason)
        assertTrue(LinkDetail(LinkReason.DEVICE_OFFLINE_MISSING, "Casa", 3) in link.details)
    }

    @Test
    fun `never up to date without a confirmation`() {
        val cases = mapOf(
            "offline" to view(devices = listOf(StDevice("PC", "Fisso", false))),
            "does not have the file: completion says 100 percent" to view(availableOn = emptySet()),
            "not accepted" to view(remoteState = "notSharing"),
            "file grown since the last scan" to view(localSize = 60, globalSize = 60),
            "file not indexed" to view().copy(file = null),
            "file ignored here" to view(usable = false),
            "newer version elsewhere" to view(globalSize = 200),
            "nobody" to view(devices = emptyList()),
            "error" to view(error = "folder marker missing"),
            "receive only" to view(folder("f", "/f").copy(type = "receiveonly")),
            "paused" to view(folder("f", "/f").copy(paused = true)),
            "no status" to view().copy(status = null),
        )
        for ((name, view) in cases) assertEquals(LinkState.LINKED, judge(view).state, name)
        assertEquals(LinkReason.DEVICE_UNCONFIRMED, reasons(judge(view(availableOn = emptySet()))).single())
        assertEquals(
            listOf(LinkReason.LAST_LISTENS_NOT_SEEN, LinkReason.DEVICE_CONNECTED),
            reasons(judge(view(localSize = 60, globalSize = 60)))
        )
        assertEquals(LinkState.LINKED, judge(view(), pending = 1).state)
        assertEquals(LinkState.LINKED, judge(view(), last = null).state)
        assertEquals(LinkReason.NO_LISTENS_YET, reasons(judge(view(), last = null)).first())
    }

    @Test
    fun syncing() {
        val sending = judge(view(missing = mapOf("PC" to 2)))
        assertEquals(LinkState.SYNCING, sending.state)
        assertEquals(LinkDetail(LinkReason.DEVICE_MISSING, "Fisso", 2), sending.details.single())

        assertEquals(LinkState.SYNCING, judge(view(need = 5)).state)
        // nobody to receive from: nothing is moving
        assertEquals(
            LinkState.LINKED,
            judge(view(need = 5, devices = listOf(StDevice("PC", "Fisso", false)))).state
        )
    }

    // the key

    private val key = "abcdEFGH1234abcdEFGH1234abcdEFGH"
    private fun xml(key: String, tls: Boolean = false, address: String = "0.0.0.0:8385") =
        """<configuration version="51"><device id="X"><address>dynamic</address></device>
            <gui enabled="true" tls="$tls"><address>$address</address><apikey>$key</apikey></gui></configuration>"""

    private fun zip(vararg files: Pair<String, String>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            files.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
            }
        }
    }.toByteArray()

    @Test
    fun `key from the configuration`() {
        val plain = assertNotNull(SyncthingConfig.read(xml(key).byteInputStream()))
        assertEquals(key, plain.key)
        assertEquals("127.0.0.1:8385", plain.address)

        val zipped = SyncthingConfig.read(
            zip("key.pem" to "private", "config.xml" to xml(key, tls = true)).inputStream()
        )
        assertEquals(key, zipped?.key)
        assertEquals("https://127.0.0.1:8385", zipped?.address)
    }

    @Test
    fun `no key from anything else`() {
        for (bad in listOf("", "PK", "hello", "<configuration/>", xml(""), xml("a b"),
            "<!DOCTYPE x [<!ENTITY e \"$key\">]>" + xml("&e;")))
            assertNull(SyncthingConfig.read(bad.byteInputStream()), bad)
        assertNull(SyncthingConfig.read(zip("key.pem" to "x").inputStream()))
    }

    private object Reverse : SecretBox {
        override fun lock(text: String) = text.reversed()
        override fun open(locked: String) = locked.reversed()
    }

    @Test
    fun `the saved key is never in clear`() {
        val file = File(dir, "syncthing.json")
        SyncthingAccessStore(file, Reverse).save(SyncthingAccess("https://127.0.0.1:8384", key, "pin"))
        assertFalse(key in file.readText())
        val read = assertNotNull(SyncthingAccessStore(file, Reverse).load())
        assertEquals(listOf(key, "https://127.0.0.1:8384", "pin"), listOf(read.key, read.address, read.pin))
        assertFalse(key in read.toString())
        SyncthingAccessStore(file, Reverse).forget()
        assertFalse(file.exists())
    }

    @Test
    fun `without a safe place the key is not saved`() {
        val file = File(dir, "syncthing.json")
        val access = SyncthingAccess("http://127.0.0.1:8384", key, null)
        val store = SyncthingAccessStore(file, null)
        store.save(access)
        assertEquals(key, store.load()?.key)
        assertFalse(file.exists())
        assertNull(SyncthingAccessStore(file, null).load())

        val config = File(dir, "config.xml").apply { writeText(xml(key)) }
        store.save(access, config)
        assertFalse(key in file.readText())
        assertEquals(key, SyncthingAccessStore(file, null).load()?.key)
        config.delete()
        assertNull(SyncthingAccessStore(file, null).load())
    }

    @Test
    fun `only this device`() {
        for (good in listOf("http://127.0.0.1:8384", "https://localhost:1", "http://[::1]:8384"))
            assertTrue(SyncthingClient.isLocal(good), good)
        for (bad in listOf(
            "http://192.168.1.2:8384", "http://127.0.0.1.evil.org", "http://127.0.0.1@evil.org",
            "ftp://127.0.0.1", "127.0.0.1", ""
        )) assertFalse(SyncthingClient.isLocal(bad), bad)
    }
}
