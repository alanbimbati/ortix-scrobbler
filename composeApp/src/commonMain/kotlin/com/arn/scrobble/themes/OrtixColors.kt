package com.arn.scrobble.themes

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

/**
 * The colours common to the Ortix apps (stile-ortix/colori.json). They take the place of the untouched
 * default of Pano Scrobbler; a hue, a style, the system colours or random ones chosen by the user stay.
 */
object OrtixColors {
    private val seed = Color(0xFF2E7D23)

    fun isDefaultTheme(hue: Float, style: PaletteStyle) =
        hue == ThemeUtils.DEFAULT_HUE && style == ThemeUtils.defaultThemeStyle

    fun scheme(isDark: Boolean, contrastMode: ContrastMode): ColorScheme {
        val generated = ThemeUtils.materialColorScheme(
            seedColor = seed.toArgb(),
            isDark = isDark,
            style = ThemeUtils.defaultThemeStyle,
            contrastMode = contrastMode,
        )
        // the common values are for normal contrast: with more, the generated green palette
        if (contrastMode != ContrastMode.LOW) return generated
        return if (isDark) dark(generated) else light(generated)
    }

    private fun light(base: ColorScheme) = base.copy(
        primary = seed,
        onPrimary = Color.White,
        primaryContainer = Color(0xFFC9EDB2),
        onPrimaryContainer = Color(0xFF0F2E0A),
        inversePrimary = Color(0xFF8FD86E),
        secondary = Color(0xFF4B6344),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFDDEBD5),
        onSecondaryContainer = Color(0xFF132010),
        background = Color(0xFFF8FBF5),
        onBackground = Color(0xFF18181B),
        surface = Color.White,
        onSurface = Color(0xFF18181B),
        surfaceVariant = Color(0xFFE6ECE1),
        onSurfaceVariant = Color(0xFF43493F),
        surfaceTint = seed,
        outline = Color(0xFF72796E),
        outlineVariant = Color(0xFFC3C9BD),
        error = Color(0xFFBA1A1A),
        onError = Color.White,
        surfaceDim = Color(0xFFDDE1DA),
        surfaceBright = Color.White,
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFF8FBF5),
        surfaceContainer = Color(0xFFF2F5EF),
        surfaceContainerHigh = Color(0xFFECEFE9),
        surfaceContainerHighest = Color(0xFFE6ECE1),
    )

    private fun dark(base: ColorScheme) = base.copy(
        primary = Color(0xFF8FD86E),
        onPrimary = Color(0xFF0B2A06),
        primaryContainer = Color(0xFF1C5216),
        onPrimaryContainer = Color(0xFFC9EDB2),
        inversePrimary = seed,
        secondary = Color(0xFFB4CCA8),
        onSecondary = Color(0xFF20351A),
        secondaryContainer = Color(0xFF364B2F),
        onSecondaryContainer = Color(0xFFDDEBD5),
        background = Color(0xFF111113),
        onBackground = Color(0xFFECEFEA),
        surface = Color(0xFF18181B),
        onSurface = Color(0xFFECEFEA),
        surfaceVariant = Color(0xFF2A2C2B),
        onSurfaceVariant = Color(0xFFC3C9BD),
        surfaceTint = Color(0xFF8FD86E),
        outline = Color(0xFF8C9388),
        outlineVariant = Color(0xFF43493F),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        surfaceDim = Color(0xFF111113),
        surfaceBright = Color(0xFF37393A),
        surfaceContainerLowest = Color(0xFF0C0C0E),
        surfaceContainerLow = Color(0xFF18181B),
        surfaceContainer = Color(0xFF1D1E20),
        surfaceContainerHigh = Color(0xFF252627),
        surfaceContainerHighest = Color(0xFF2A2C2B),
    )
}
