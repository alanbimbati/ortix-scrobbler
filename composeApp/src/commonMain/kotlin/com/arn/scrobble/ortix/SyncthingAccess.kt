package com.arn.scrobble.ortix

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/** How to talk to the Syncthing of this device. */
class SyncthingAccess(val address: String, val key: String, val pin: String?) {
    // not a data class: the key must not come out of a toString()
    override fun toString() = "SyncthingAccess"
}

/** Encrypts with a key that can't leave the device. */
interface SecretBox {
    fun lock(text: String): String

    /** null when it can't be opened anymore */
    fun open(locked: String): String?
}

/**
 * Remembers the access. With a [SecretBox] the key is saved encrypted. Without one (desktop) it is not saved:
 * it lasts until the app is closed or, if the user agreed, it is read again from Syncthing's own file.
 *
 * The file is not among the settings, which can be exported, nor in the backups.
 */
class SyncthingAccessStore(private val file: File, private val box: SecretBox?) {
    @Serializable
    private data class Saved(
        val address: String,
        val pin: String? = null,
        val lockedKey: String? = null,
        val configFile: String? = null,
    )

    private var current: SyncthingAccess? = null

    @Synchronized
    fun load(): SyncthingAccess? {
        current?.let { return it }
        val saved = runCatching { Json.decodeFromString<Saved>(file.readText()) }.getOrNull() ?: return null
        val key = saved.lockedKey?.let { box?.open(it) }
            ?: saved.configFile?.let { path ->
                runCatching { File(path).inputStream().use(SyncthingConfig::read) }.getOrNull()?.key
            }
        return key?.let { SyncthingAccess(saved.address, it, saved.pin) }.also { current = it }
    }

    /** @param configFile where the key can be read again, only if the user agreed */
    @Synchronized
    fun save(access: SyncthingAccess, configFile: File? = null) {
        current = access
        if (box == null && configFile == null) {
            file.delete()
            return
        }
        val saved = Saved(
            address = access.address,
            pin = access.pin,
            lockedKey = box?.lock(access.key),
            configFile = configFile?.absolutePath.takeIf { box == null },
        )
        file.parentFile?.mkdirs()
        file.writeText(Json.encodeToString(saved))
    }

    @Synchronized
    fun forget() {
        current = null
        file.delete()
    }
}

/** The key and the address, and nothing else, from Syncthing's configuration. */
class SyncthingConfig private constructor(val key: String, val address: String) {
    override fun toString() = "SyncthingConfig"

    companion object {
        private const val MAX_XML = 5_000_000

        private val keyFormat = Regex("[A-Za-z0-9_-]{8,128}")

        fun isKey(text: String) = keyFormat.matches(text)

        /**
         * @param input a `config.xml`, or the zip exported by Syncthing-Fork. Of the zip, which also has the
         * private keys of the device, only `config.xml` is opened.
         * @return null if there is no key, or the zip has a password
         */
        fun read(input: InputStream): SyncthingConfig? {
            val stream = input.buffered()
            stream.mark(4)
            val isZip = stream.read() == 'P'.code && stream.read() == 'K'.code
            stream.reset()
            return runCatching {
                if (!isZip) return parse(limited(stream))
                val zip = ZipInputStream(stream)
                while (true) {
                    val entry = zip.nextEntry ?: return null
                    if (entry.name.substringAfterLast('/') == "config.xml") return parse(limited(zip))
                }
                @Suppress("UNREACHABLE_CODE")
                null
            }.getOrNull()
        }

        private fun limited(input: InputStream): ByteArray {
            val bytes = input.readNBytesCompat(MAX_XML + 1)
            require(bytes.size <= MAX_XML)
            return bytes
        }

        // InputStream.readNBytes needs Android 13
        private fun InputStream.readNBytesCompat(max: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (out.size() < max) {
                val n = read(buffer, 0, minOf(buffer.size, max - out.size()))
                if (n < 0) break
                out.write(buffer, 0, n)
            }
            return out.toByteArray()
        }

        private fun parse(xml: ByteArray): SyncthingConfig? {
            // Syncthing never writes a doctype: without one there are no entities to expand
            if ("<!DOCTYPE" in xml.decodeToString()) return null
            val factory = DocumentBuilderFactory.newInstance()
            runCatching { factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            val root = factory.newDocumentBuilder().parse(xml.inputStream()).documentElement
            val gui = root.children("gui").firstOrNull() ?: return null
            val key = gui.children("apikey").firstOrNull()?.textContent?.trim().orEmpty()
            if (!isKey(key)) return null
            val address = gui.children("address").firstOrNull()?.textContent?.trim().orEmpty()
            val scheme = if (gui.getAttribute("tls") == "true") "https" else null
            return SyncthingConfig(key, localAddress(address, scheme))
        }

        /** Syncthing may listen on every address: from here it is always reached on the loopback one. */
        private fun localAddress(address: String, scheme: String?): String {
            val port = address.substringAfterLast(':', "").toIntOrNull() ?: 8384
            return (scheme?.let { "$it://" } ?: "") + "127.0.0.1:$port"
        }

        private fun org.w3c.dom.Element.children(name: String) = buildList {
            val nodes = childNodes
            for (i in 0 until nodes.length) {
                val node = nodes.item(i)
                if (node is org.w3c.dom.Element && node.tagName == name) add(node)
            }
        }
    }
}
