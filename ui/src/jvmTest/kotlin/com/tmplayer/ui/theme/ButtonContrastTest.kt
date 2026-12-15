package com.tmplayer.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import com.tmplayer.data.Accent
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every button role against the surface it sits on, light, dark and pure black, for every accent (WCAG 1.4.11 and 1.4.3):
 * the edge of a secondary, tonal, outlined or TV button ([Tone.buttonEdgeOf]) is 3:1 or better against the page, a
 * surface and a dialog, because those fills are only 1.1 to 1.3:1 off them and the edge is what makes them buttons
 * (Downloads, Download a season, in daylight, 2026-12-15); every label is 4.5:1 on its own fill.
 */
class ButtonContrastTest {

    private data class Mode(val name: String, val dark: Boolean, val black: Boolean)

    private val modes = listOf(Mode("light", false, false), Mode("dark", true, false), Mode("black", true, true))

    private fun atLeast(what: String, min: Float, a: Color, b: Color) {
        val got = contrastRatio(a, b)
        assertTrue("$what: got $got, wanted >= $min", got >= min)
    }

    private fun grounds(s: ColorScheme) = listOf(
        "background" to s.background,
        "surface" to s.surfaceContainerLow,
        "dialog" to s.surfaceContainerHigh,
        "sheet" to s.surfaceContainerLow,
    )

    @Test
    fun buttonEdgesAreThreeToOneOnEveryGround() {
        for (mode in modes) for (accent in Accent.entries) {
            val s = TmSchemes.of(dark = mode.dark, black = mode.black, accent = accent)
            val edge = Tone.buttonEdgeOf(s)
            for ((name, ground) in grounds(s)) atLeast("${mode.name} ${accent.name} button edge on $name", 3f, edge, ground)
        }
    }

    @Test
    fun buttonLabelsAreReadableOnTheirFills() {
        for (mode in modes) for (accent in Accent.entries) {
            val s = TmSchemes.of(dark = mode.dark, black = mode.black, accent = accent)
            val what = "${mode.name} ${accent.name}"
            atLeast("$what tonal label", 4.5f, s.onSecondaryContainer, s.secondaryContainer)
            atLeast("$what filled label", 4.5f, s.onPrimaryContainer, s.primaryContainer)
            atLeast("$what primary action label", 4.5f, Tone.onPrimaryActionOf(s, mode.black), Tone.primaryActionOf(s))
            atLeast("$what error label", 4.5f, s.onError, s.error)
            atLeast("$what control label", 4.5f, s.onSurface, s.surfaceContainerHigh)
            atLeast("$what control label on floating", 4.5f, s.onSurface, s.surfaceContainerHighest)
            atLeast("$what outlined label", 4.5f, s.onSurface, s.background)
        }
    }

    @Test
    fun theLightFilledButtonStandsOffThePage() {
        for (accent in Accent.entries) {
            val s = TmSchemes.of(dark = false, black = false, accent = accent)
            atLeast("light ${accent.name} filled button fill on page", 3f, s.primary, s.background)
            atLeast("light ${accent.name} primary action fill on page", 3f, Tone.primaryActionOf(s), s.background)
        }
    }
}
