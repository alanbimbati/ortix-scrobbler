package com.arn.scrobble.ortix

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

enum class SyncthingProblem { UNREACHABLE, WRONG_KEY, CERTIFICATE_CHANGED, STRANGE_ANSWER, NOT_LOCAL }

/** The message never has the key or the address in it: it may end up in a log. */
class SyncthingException(val problem: SyncthingProblem) : IOException(problem.name)

/**
 * Reads from the Syncthing of this device. Only GET, only the loopback address, no proxy, no redirects.
 * It does not go through NetworkGate because nothing leaves the device, and it is only used after the
 * user gave the key.
 *
 * @param pin SHA-256 of the certificate seen when linking. With HTTPS the key is never sent without it.
 */
class SyncthingClient(private val address: String, private val key: String?, private val pin: String?) {
    private val trust = PinnedTrust(pin)
    private val sockets by lazy {
        SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }.socketFactory
    }

    init {
        if (!isLocal(address)) throw SyncthingException(SyncthingProblem.NOT_LOCAL)
    }

    /** Is it Syncthing? Asked without the key. Returns the fingerprint of its certificate, if any. */
    fun hello(): String? {
        val answer = parse(get("noauth/health", withKey = false))
        if (answer.obj()?.text("status") != "OK")
            throw SyncthingException(SyncthingProblem.STRANGE_ANSWER)
        return trust.seen
    }

    fun myId(): String = reading { call("system/status").jsonObject.text("myID")!! }

    fun folders(): List<StFolder> = reading {
        // this section, unlike the whole configuration, does not contain keys
        call("config/folders").jsonArray.map { it.jsonObject }.map { f ->
            StFolder(
                id = f.text("id")!!,
                path = f.text("path")!!,
                type = f.text("type") ?: "sendreceive",
                paused = f.flag("paused"),
                devices = f.list("devices").mapNotNull { it.obj()?.text("deviceID") },
            )
        }
    }

    /** @param fileName relative to the root of [folder], null if there is nothing to look for */
    fun view(folder: StFolder, fileName: String?): StFolderView = reading {
        val me = myId()
        val connections = call("system/connections").jsonObject["connections"].obj().orEmpty()
        val devices = call("config/devices").jsonArray.map { it.jsonObject }
            .filter { it.text("deviceID") in folder.devices && it.text("deviceID") != me }
            .map {
                val id = it.text("deviceID")!!
                StDevice(
                    id = id,
                    name = it.text("name")?.ifBlank { null } ?: id.take(7),
                    connected = connections[id].obj()?.flag("connected") == true
                )
            }
        if (folder.paused)
            return@reading StFolderView(folder, null, devices, emptyMap(), null)

        StFolderView(
            folder = folder,
            status = callOrNull("db/status", "folder" to folder.id)?.jsonObject?.let {
                StFolderStatus(
                    state = it.text("state").orEmpty(),
                    needItems = it.int("needTotalItems"),
                    error = it.text("error").orEmpty(),
                )
            },
            devices = devices,
            completion = devices.mapNotNull { d ->
                callOrNull("db/completion", "folder" to folder.id, "device" to d.id)?.jsonObject?.let {
                    d.id to StCompletion(
                        needItems = it.int("needItems") + it.int("needDeletes"),
                        remoteState = it.text("remoteState").orEmpty(),
                    )
                }
            }.toMap(),
            file = fileName
                ?.let { callOrNull("db/file", "folder" to folder.id, "file" to it)?.jsonObject }
                ?.let(::parseFile),
        )
    }

    private fun parseFile(json: JsonObject): StFile {
        val local = json["local"].obj()
        val global = json["global"].obj()
        return StFile(
            localSize = local.long("size"),
            globalSize = global.long("size"),
            usable = listOf(local, global).all {
                it != null && !it.flag("deleted") && !it.flag("ignored") && !it.flag("invalid")
            },
            availableOn = json.list("availability").mapNotNull { it.obj() }
                .filterNot { it.flag("fromTemporary") }
                .mapNotNull { it.text("id") }
                .toSet()
        )
    }

    private fun call(path: String, vararg query: Pair<String, String>) = parse(get(path, *query))

    private fun callOrNull(path: String, vararg query: Pair<String, String>) =
        try {
            call(path, *query)
        } catch (_: NotFoundException) {
            null
        }

    private fun parse(text: String): JsonElement = reading { Json.parseToJsonElement(text) }

    private inline fun <T> reading(block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw e
    } catch (_: Exception) {
        // not the JSON we know. The cause could quote the answer, so it is dropped
        throw SyncthingException(SyncthingProblem.STRANGE_ANSWER)
    }

    private class NotFoundException : IOException("Not found")

    private fun get(
        path: String,
        vararg query: Pair<String, String>,
        withKey: Boolean = true,
    ): String {
        val https = address.startsWith("https:")
        check(!withKey || key != null && (!https || pin != null))
        val suffix = query.joinToString("&", if (query.isEmpty()) "" else "?") { (k, v) ->
            k + "=" + URLEncoder.encode(v, "UTF-8")
        }
        try {
            val connection = URI("$address/rest/$path$suffix").toURL()
                .openConnection(Proxy.NO_PROXY) as HttpURLConnection
            if (connection is HttpsURLConnection) {
                connection.sslSocketFactory = sockets
                // the certificate is not made for 127.0.0.1: what counts is the fingerprint
                connection.hostnameVerifier = anyHost
            }
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 3_000
            connection.readTimeout = 10_000
            connection.useCaches = false
            if (withKey) connection.setRequestProperty("X-API-Key", key)

            val code = connection.responseCode
            if (code != 200) {
                // read to the end, so that the connection can be reused
                runCatching { connection.errorStream?.use { it.readBytes() } }
                when (code) {
                    401, 403 -> throw SyncthingException(SyncthingProblem.WRONG_KEY)
                    404 -> throw NotFoundException()
                    else -> throw SyncthingException(SyncthingProblem.STRANGE_ANSWER)
                }
            }
            return connection.inputStream.use { it.readBytes().decodeToString() }
        } catch (e: SyncthingException) {
            throw e
        } catch (e: NotFoundException) {
            throw e
        } catch (_: IOException) {
            throw SyncthingException(
                if (trust.mismatch) SyncthingProblem.CERTIFICATE_CHANGED else SyncthingProblem.UNREACHABLE
            )
        }
    }

    private class PinnedTrust(private val pin: String?) : X509TrustManager {
        @Volatile
        var seen: String? = null

        @Volatile
        var mismatch = false

        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            val found = MessageDigest.getInstance("SHA-256").digest(chain[0].encoded)
                .joinToString("") { "%02x".format(it) }
            seen = found
            if (pin != null && pin != found) {
                mismatch = true
                throw CertificateException("Not the certificate seen when linking")
            }
        }

        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) =
            throw CertificateException()

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    companion object {
        const val DEFAULT_ADDRESS = "127.0.0.1:8384"

        private val anyHost = HostnameVerifier { _, _ -> true }

        fun isLocal(address: String): Boolean {
            val uri = runCatching { URI(address) }.getOrNull() ?: return false
            return uri.scheme in setOf("http", "https") && uri.userInfo == null &&
                    uri.host in setOf("127.0.0.1", "localhost", "[::1]")
        }

        /** "127.0.0.1:8384" -> what to try, HTTPS first */
        fun candidates(typed: String): List<String> {
            val text = typed.trim().trimEnd('/')
            return if ("://" in text) listOf(text) else listOf("https://$text", "http://$text")
        }

        /**
         * Finds Syncthing and checks the key. The key is sent only to who answered as Syncthing.
         * @return the access to remember
         */
        fun link(typedAddress: String, key: String): SyncthingAccess {
            var problem = SyncthingProblem.UNREACHABLE
            for (address in candidates(typedAddress)) {
                val pin = try {
                    SyncthingClient(address, null, null).hello()
                } catch (e: IOException) {
                    if (e is SyncthingException && e.problem != SyncthingProblem.UNREACHABLE)
                        problem = e.problem
                    continue
                }
                SyncthingClient(address, key, pin).myId()
                return SyncthingAccess(address, key, pin)
            }
            throw SyncthingException(problem)
        }
    }
}

private fun JsonElement?.obj() = this as? JsonObject
private fun JsonObject.text(name: String) = this[name]?.jsonPrimitive?.contentOrNull
private fun JsonObject.flag(name: String) = this[name]?.jsonPrimitive?.booleanOrNull == true
private fun JsonObject.int(name: String) = this[name]?.jsonPrimitive?.intOrNull ?: 0
private fun JsonObject?.long(name: String) = this?.get(name)?.jsonPrimitive?.longOrNull ?: -1
private fun JsonObject.list(name: String): List<JsonElement> = (this[name] as? JsonArray).orEmpty()
