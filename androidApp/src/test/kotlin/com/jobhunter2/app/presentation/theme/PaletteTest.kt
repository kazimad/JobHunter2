package com.jobhunter2.app.presentation.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.test.Test
import kotlin.test.assertEquals

/** WCAG 2.1 AA: 4.5 for text, 3 for the border of a field and for icons. */
class PaletteTest {
    @Test
    fun `light theme is readable`() = assertEquals(emptyList(), tooWeak(LightPalette))

    @Test
    fun `dark theme is readable`() = assertEquals(emptyList(), tooWeak(DarkPalette))

    private fun tooWeak(palette: Palette): List<String> =
        with(palette) {
            val text =
                mapOf(
                    "ink on ground" to (ink to ground),
                    "ink on surface" to (ink to surface),
                    "muted on ground" to (muted to ground),
                    "muted on surface" to (muted to surface),
                    "accent on ground" to (accent to ground),
                    "accent on surface" to (accent to surface),
                    "onAccent on accent" to (onAccent to accent),
                    "onAccentSoft on accentSoft" to (onAccentSoft to accentSoft),
                    "stop on ground" to (stop to ground),
                    "stop on stopSoft" to (stop to stopSoft),
                    "onStop on stop" to (onStop to stop),
                    "ask on askSoft" to (ask to askSoft),
                    "fit on fitSoft" to (fit to fitSoft),
                    "onFit on fit" to (onFit to fit),
                    "onMark on mark" to (onMark to mark),
                    "onSnack on snack" to (onSnack to snack),
                    "snackAction on snack" to (snackAction to snack),
                )
            val shapes = mapOf("field on ground" to (field to ground), "field on surface" to (field to surface))
            weakerThan(4.5f, text) + weakerThan(3f, shapes)
        }

    private fun weakerThan(limit: Float, pairs: Map<String, Pair<Color, Color>>): List<String> =
        pairs
            .mapValues { (_, colors) -> contrast(colors.first, colors.second) }
            .filterValues { it < limit }
            .map { (name, value) -> "$name: $value" }

    private fun contrast(a: Color, b: Color): Float {
        val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }
}
