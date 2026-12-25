package com.arn.scrobble.api

import com.arn.scrobble.utils.PlatformStuff
import com.arn.scrobble.utils.Stuff
import com.arn.scrobble.utils.Stuff.stateInWithCache
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource

class NetworkDisabledException(message: String) : IOException(message)

/**
 * Ortix Scrobbler non usa la rete finché chi la usa non lo chiede. Una richiesta passa solo se
 * è collegato un servizio online, se le ricerche online sono state accese nelle impostazioni, o
 * durante un accesso avviato dall'utente. Tutte le richieste dell'app passano da qui, tranne il
 * trasferimento delle impostazioni verso un altro dispositivo della rete locale (ExportVM),
 * che parte solo da un comando esplicito, e le domande al Syncthing di questo stesso dispositivo
 * (SyncthingClient), possibili solo dopo che l'utente ne ha dato la chiave.
 */
object NetworkGate : Interceptor {
    private val LOGIN_WINDOW = 15.minutes

    private data class Settings(val onlineAccount: Boolean, val onlineLookups: Boolean)

    private val settings = PlatformStuff.mainPrefs.data.stateInWithCache(Stuff.appScope) { p ->
        Settings(
            onlineAccount = p.scrobbleAccounts.any { it.type.isOnline },
            onlineLookups = p.onlineLookups
        )
    }

    @Volatile
    private var loginStarted: TimeSource.Monotonic.ValueTimeMark? = null

    fun onLoginStarted() {
        loginStarted = TimeSource.Monotonic.markNow()
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val s = settings.value
        val allowed = isRequestAllowed(
            host = chain.request().url.host,
            onlineAccount = s.onlineAccount,
            onlineLookups = s.onlineLookups,
            loggingIn = loginStarted?.let { it.elapsedNow() < LOGIN_WINDOW } == true,
            hasLastfmKey = Requesters.lastfmUnauthedRequester.hasOwnKey,
        )
        if (!allowed)
            throw NetworkDisabledException("Online services are off")
        return chain.proceed(chain.request())
    }
}

internal fun isRequestAllowed(
    host: String,
    onlineAccount: Boolean,
    onlineLookups: Boolean,
    loggingIn: Boolean,
    hasLastfmKey: Boolean,
): Boolean {
    if (host.endsWith("audioscrobbler.com") && !hasLastfmKey) return false
    return onlineAccount || onlineLookups || loggingIn
}
