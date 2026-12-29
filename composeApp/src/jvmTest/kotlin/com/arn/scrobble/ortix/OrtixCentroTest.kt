package com.arn.scrobble.ortix

import com.arn.scrobble.themes.ContrastMode
import com.arn.scrobble.themes.OrtixColors
import com.arn.scrobble.themes.PaletteStyle
import com.arn.scrobble.themes.ThemeUtils
import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OrtixCentroTest {
    private val state = CentroState(
        code = "aggiornata", explanation = "", upToDate = true,
        path = "/storage/emulated/0/Documents/Ortix/Scrobbler",
        uri = CentroState.FOLDER_PREFIX + "tree/x", devices = emptyList(), conflicts = 0, ignored = 0,
    )

    @Test
    fun ortixSpeaksOnlyOfItsFolder() {
        assertTrue(state.covers(state.uri, null, true))
        assertTrue(state.covers("content://a", "/storage/emulated/0/documents/ortix/scrobbler/", true))
        assertTrue(state.covers("content://a", state.path + "/Ascolti", true))
        assertFalse(state.covers("content://a", "/storage/emulated/0/Music/Ascolti", true))
        assertFalse(state.covers("content://a", state.path + "2", true))
        assertFalse(state.covers("content://a", null, true))
        assertFalse(state.covers(null, state.path, true))
        assertFalse(state.copy(path = null, uri = null).covers("content://a", "/x", true))
    }

    @Test
    fun onlyTheUntouchedThemeBecomesOrtix() {
        assertTrue(OrtixColors.isDefaultTheme(ThemeUtils.DEFAULT_HUE, ThemeUtils.defaultThemeStyle))
        assertFalse(OrtixColors.isDefaultTheme(9f, ThemeUtils.defaultThemeStyle))
        assertFalse(OrtixColors.isDefaultTheme(ThemeUtils.DEFAULT_HUE, PaletteStyle.Vibrant))
        assertEquals(Color(0xFF2E7D23), OrtixColors.scheme(false, ContrastMode.LOW).primary)
        assertEquals(Color(0xFF8FD86E), OrtixColors.scheme(true, ContrastMode.LOW).primary)
        assertEquals(Color(0xFF18181B), OrtixColors.scheme(true, ContrastMode.LOW).surface)
    }
}
