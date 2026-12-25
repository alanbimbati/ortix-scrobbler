package com.arn.scrobble.ortix

import org.junit.Assume.assumeTrue
import java.io.File
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Two real Syncthing, on their own and on the loopback address only. Skipped where it is not installed. */
class SyncthingRealTest {
    private val dir: File = createTempDirectory("ortix-st-real").toFile().canonicalFile
    private val http = HttpClient.newHttpClient()
    private val running = mutableListOf<Instance>()

    private inner class Instance(name: String, tls: Boolean) {
        val home = File(dir, "$name/home")
        val shared = File(dir, "$name/data")
        val listens = File(shared, "Musica/Ortix").apply { mkdirs() }
        val port = freePort()
        val listen = freePort()
        val config = File(home, "config.xml")
        private var process: Process? = null

        init {
            exec("generate", "--home=$home", "--no-port-probing")
            var xml = config.readText()
                .replace("<listenAddress>default<", "<listenAddress>tcp://127.0.0.1:$listen<")
                .replace("<address>127.0.0.1:8384<", "<address>127.0.0.1:$port<")
                .replace("<crashReportingEnabled>true", "<crashReportingEnabled>false")
                .replace("<urAccepted>0", "<urAccepted>-1")
            for (option in listOf("globalAnnounceEnabled", "localAnnounceEnabled", "relaysEnabled", "natEnabled"))
                xml = xml.replace("<$option>true", "<$option>false")
            if (tls) xml = xml.replace("tls=\"false\"", "tls=\"true\"")
            config.writeText(xml)
        }

        val access get() = config.inputStream().use(SyncthingConfig::read)!!
        val id = exec("device-id", "--home=$home").trim()

        fun start() {
            process = ProcessBuilder("syncthing", "serve", "--home=$home", "--no-browser", "--no-upgrade")
                .redirectErrorStream(true).redirectOutput(File(dir, "log-$port")).start()
            running += this
            waitFor("start") { runCatching { SyncthingClient.link(access.address, access.key) }.isSuccess }
        }

        fun stop() {
            process?.destroy()
            process?.waitFor()
        }

        /** the app only reads: the setup is done from here */
        fun send(method: String, path: String, json: String) {
            val request = HttpRequest.newBuilder(URI("http://127.0.0.1:$port/rest/$path"))
                .header("X-API-Key", access.key)
                .method(method, HttpRequest.BodyPublishers.ofString(json))
                .build()
            val answer = http.send(request, HttpResponse.BodyHandlers.discarding())
            assertEquals(200, answer.statusCode(), path)
        }

        fun knows(other: Instance, name: String) = send(
            "POST", "config/devices",
            """{"deviceID":"${other.id}","name":"$name","addresses":["tcp://127.0.0.1:${other.listen}"]}"""
        )

        fun shares(vararg with: Instance) = send(
            "POST", "config/folders",
            """{"id":"musica-abcd","path":"$shared","rescanIntervalS":3600,"fsWatcherEnabled":false,
                "devices":[${with.joinToString { """{"deviceID":"${it.id}"}""" }}]}"""
        )

        fun scan() = send("POST", "db/scan?folder=musica-abcd", "")

        fun check(access: SyncthingAccess, pending: Int = 0) =
            checkSyncthing(FileSyncFolder(listens), access, "io", pending).link
    }

    private fun exec(vararg args: String): String {
        val p = ProcessBuilder("syncthing", *args).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        return p.inputStream.bufferedReader().readText().also { p.waitFor() }
    }

    private fun freePort() = ServerSocket(0).use { it.localPort }

    private fun waitFor(what: String, condition: () -> Boolean) {
        repeat(150) {
            if (condition()) return
            Thread.sleep(200)
        }
        error("Timeout: $what")
    }

    private fun needsSyncthing() =
        assumeTrue(runCatching { ProcessBuilder("syncthing", "--version").start().waitFor() == 0 }.getOrDefault(false))

    @AfterTest
    fun clean() {
        running.forEach { it.stop() }
        dir.deleteRecursively()
    }

    @Test
    fun `from the marker to the confirmation`() {
        needsSyncthing()
        val phone = Instance("phone", tls = false)
        val pc = Instance("pc", tls = false)
        phone.start()
        val access = SyncthingClient.link(phone.access.address, phone.access.key)
        val file = File(phone.listens, "ortix-io-2026-12.jsonl").apply { writeText("{}\n") }

        assertEquals(LinkReason.NOT_IN_SYNCTHING, phone.check(access).details.single().reason)

        phone.shares(phone)
        waitFor("marker") { File(phone.shared, ".stfolder").exists() }
        waitFor("id in the marker") { FileSyncFolder(phone.listens).findMarker()?.folderId == "musica-abcd" }
        assertTrue(FileSyncFolder(phone.listens).findMarker()!!.above)
        waitFor("not shared") { phone.check(access).details.single().reason == LinkReason.NOT_SHARED }

        // shared with a device that is off
        phone.send("DELETE", "config/folders/musica-abcd", "")
        waitFor("marker removed by Syncthing") { !File(phone.shared, ".stfolder").exists() }
        assertEquals(LinkReason.NOT_IN_SYNCTHING, phone.check(access).details.single().reason)
        // left by Syncthing-Fork, or copied with the files
        File(phone.shared, ".stfolder").mkdir()
        assertEquals(LinkReason.MARKER_LEFT_BEHIND, phone.check(access).details.single().reason)
        phone.knows(pc, "Fisso")
        phone.shares(phone, pc)
        waitFor("offline") { phone.check(access).details.any { it.reason in setOf(LinkReason.DEVICE_OFFLINE, LinkReason.DEVICE_OFFLINE_MISSING) } }
        assertEquals(LinkState.LINKED, phone.check(access).state)

        pc.start()
        pc.knows(phone, "Telefono")
        waitFor("not accepted") { phone.check(access).details.any { it.reason == LinkReason.DEVICE_NOT_ACCEPTED } }
        assertEquals(LinkState.LINKED, phone.check(access).state)

        pc.shares(phone, pc)
        waitFor("up to date") { phone.check(access).state == LinkState.UP_TO_DATE }
        assertEquals(listOf("Fisso"), phone.check(access).devices)
        assertEquals("{}\n", File(pc.listens, file.name).readText())

        // a new listen that Syncthing has not scanned yet
        file.appendText("{}\n")
        assertEquals(LinkState.LINKED, phone.check(access).state)
        assertTrue(phone.check(access).details.any { it.reason == LinkReason.LAST_LISTENS_NOT_SEEN })
        phone.scan()
        waitFor("up to date again") { phone.check(access).state == LinkState.UP_TO_DATE }

        // something big, slowed down: half way it is syncing
        phone.send("PATCH", "config/options", """{"maxSendKbps":300,"limitBandwidthInLan":true}""")
        File(phone.shared, "grande.bin").writeBytes(ByteArray(3_000_000).also { java.util.Random(1).nextBytes(it) })
        phone.scan()
        waitFor("syncing") { phone.check(access).state == LinkState.SYNCING }
        assertTrue(phone.check(access).details.any { it.reason == LinkReason.DEVICE_MISSING && it.count == 1 })
        phone.send("PATCH", "config/options", """{"maxSendKbps":0,"limitBandwidthInLan":false}""")
        waitFor("sent") { phone.check(access).state == LinkState.UP_TO_DATE }

        // the other device ignores our file: Syncthing 2.1.7 says that it has it anyway, so the app
        // can't find out, but it must never confirm without the warning
        File(pc.shared, ".stignore").writeText("*.jsonl\n")
        pc.scan()
        file.appendText("{}\n")
        phone.scan()
        waitFor("our file seen") {
            phone.check(access).details.none { it.reason == LinkReason.LAST_LISTENS_NOT_SEEN }
        }
        Thread.sleep(3000)
        assertTrue(File(pc.listens, file.name).length() < file.length())
        val ignored = phone.check(access)
        assertTrue(
            ignored.state == LinkState.LINKED ||
                    ignored.details.any { it.reason == LinkReason.IGNORED_FILES_CAVEAT },
            ignored.toString()
        )

        val wrong = SyncthingAccess(access.address, "wrongwrongwrongwrong", access.pin)
        assertEquals(LinkState.LINKED, phone.check(wrong).state)
        assertEquals(LinkReason.WRONG_KEY, phone.check(wrong).details.first().reason)

        phone.stop()
        assertEquals(LinkState.UNREACHABLE, phone.check(access).state)
    }

    @Test
    fun `https with the certificate seen when linking`() {
        needsSyncthing()
        val phone = Instance("phone", tls = true)
        phone.start()
        val access = SyncthingClient.link("127.0.0.1:${phone.port}", phone.access.key)
        assertTrue(access.address.startsWith("https://"))
        assertEquals(64, access.pin?.length)
        assertEquals(LinkState.NOT_LINKED, phone.check(access).state)

        val wrong = assertFailsWith<SyncthingException> { SyncthingClient.link("127.0.0.1:${phone.port}", "wrongwrong") }
        assertEquals(SyncthingProblem.WRONG_KEY, wrong.problem)
        assertFalse("wrongwrong" in wrong.stackTraceToString())

        val other = SyncthingAccess(access.address, access.key, "00".repeat(32))
        assertEquals(LinkReason.CERTIFICATE_CHANGED, phone.check(other).details.first().reason)
    }
}
