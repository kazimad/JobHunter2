package com.jobhunter2.app.presentation.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Colours of the mockups. A verdict has its own pair, a text on a background: [stop], [ask] ("check it") and [fit].
 * [mark] is behind a quote from the vacancy. PaletteTest checks the contrast.
 */
data class Palette(
    val ground: Color,
    val surface: Color,
    val ink: Color,
    val muted: Color,
    val line: Color,
    val field: Color,
    val accent: Color,
    val onAccent: Color,
    val accentSoft: Color,
    val onAccentSoft: Color,
    val stop: Color,
    val onStop: Color,
    val stopSoft: Color,
    val ask: Color,
    val askSoft: Color,
    val fit: Color,
    val onFit: Color,
    val fitSoft: Color,
    val mark: Color,
    val onMark: Color,
    val snack: Color,
    val onSnack: Color,
    val snackAction: Color,
)

val LightPalette =
    Palette(
        ground = Color(0xFFF2F4F7),
        surface = Color(0xFFFFFFFF),
        ink = Color(0xFF14181F),
        muted = Color(0xFF525D6B),
        line = Color(0xFFD5DBE3),
        field = Color(0xFF7C8795),
        accent = Color(0xFF1F3FD0),
        onAccent = Color(0xFFFFFFFF),
        accentSoft = Color(0xFFDFE5FF),
        onAccentSoft = Color(0xFF142A8F),
        stop = Color(0xFFA3211A),
        onStop = Color(0xFFFFFFFF),
        stopSoft = Color(0xFFFBDFDB),
        ask = Color(0xFF6E4300),
        askSoft = Color(0xFFFFE6B8),
        fit = Color(0xFF0A5563),
        onFit = Color(0xFFFFFFFF),
        fitSoft = Color(0xFFCDEBF0),
        mark = Color(0xFFFFF0A3),
        onMark = Color(0xFF2A2400),
        snack = Color(0xFF262C35),
        onSnack = Color(0xFFF2F4F7),
        snackAction = Color(0xFFB9C7FF),
    )

val DarkPalette =
    Palette(
        ground = Color(0xFF101419),
        surface = Color(0xFF1B2129),
        ink = Color(0xFFEDF1F5),
        muted = Color(0xFFA9B4C1),
        line = Color(0xFF303A45),
        field = Color(0xFF8793A1),
        accent = Color(0xFFB4C3FF),
        onAccent = Color(0xFF0C1B5E),
        accentSoft = Color(0xFF2A3873),
        onAccentSoft = Color(0xFFDCE3FF),
        stop = Color(0xFFFFB9AE),
        onStop = Color(0xFF3B0D08),
        stopSoft = Color(0xFF571F19),
        ask = Color(0xFFFFD28A),
        askSoft = Color(0xFF4B3400),
        fit = Color(0xFF98E0EB),
        onFit = Color(0xFF06272E),
        fitSoft = Color(0xFF0C414C),
        mark = Color(0xFF574800),
        onMark = Color(0xFFFFF3BF),
        snack = Color(0xFFE4E9EF),
        onSnack = Color(0xFF171B21),
        snackAction = Color(0xFF1F3FD0),
    )

/** Material components take their colours from here. A role that is not set would stay purple. */
internal fun Palette.toColorScheme(dark: Boolean): ColorScheme =
    (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = accentSoft,
        onPrimaryContainer = onAccentSoft,
        inversePrimary = snackAction,
        secondary = accent,
        onSecondary = onAccent,
        secondaryContainer = accentSoft,
        onSecondaryContainer = onAccentSoft,
        tertiary = fit,
        onTertiary = onFit,
        tertiaryContainer = fitSoft,
        onTertiaryContainer = fit,
        error = stop,
        onError = onStop,
        errorContainer = stopSoft,
        onErrorContainer = stop,
        background = ground,
        onBackground = ink,
        surface = ground,
        onSurface = ink,
        surfaceVariant = surface,
        onSurfaceVariant = muted,
        surfaceTint = accent,
        surfaceBright = surface,
        surfaceDim = ground,
        surfaceContainerLowest = surface,
        surfaceContainerLow = surface,
        surfaceContainer = surface,
        surfaceContainerHigh = surface,
        surfaceContainerHighest = surface,
        inverseSurface = snack,
        inverseOnSurface = onSnack,
        outline = field,
        outlineVariant = line,
    )
