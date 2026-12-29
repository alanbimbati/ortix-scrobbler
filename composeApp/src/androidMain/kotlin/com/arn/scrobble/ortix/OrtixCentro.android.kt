package com.arn.scrobble.ortix

import android.app.Activity
import com.arn.scrobble.utils.AndroidStuff
import it.ortix.centro.CentroOrtix

private val centro by lazy { CentroOrtix(AndroidStuff.applicationContext) }

actual fun ortixCentroState(): CentroState? {
    val state = centro.stato()
    if (!state.disponibile) return null
    val assigned = state.assegnata
    return CentroState(
        code = state.codice,
        explanation = state.spiegazione,
        upToDate = state.aggiornata,
        path = state.percorso?.let(::canonicalPath),
        uri = state.uri?.toString(),
        devices = if (!assigned) emptyList()
        else centro.dispositivi().map { CentroDevice(it.nome, it.collegato, it.aggiornato) },
        conflicts = state.conflitti,
        ignored = if (assigned) centro.ignorati().size else 0,
    )
}

actual fun ortixCentroFolder(): String? = centro.accesso(centro.stato())?.uri?.toString()

actual fun ortixCentroRequest(activity: Any?, share: Boolean): Boolean {
    val a = activity as? Activity ?: return false
    return if (share) centro.richiediCondivisione(a) else centro.richiediCartella(a)
}
