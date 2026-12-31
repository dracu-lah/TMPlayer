package com.tmplayer.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The figures the cinematic refresh promises about the palette and the scrims. */
class ThemeTokensTest {

    @Test
    fun `muted text stays readable on the ground and on a surface, in both themes`() {
        for (scheme in listOf(TmSchemes.Dark, TmSchemes.Light)) {
            assertTrue(contrast(scheme.onSurfaceVariant, scheme.background) >= 4.5f)
            assertTrue(contrast(scheme.onSurfaceVariant, scheme.surfaceContainerLow) >= 4.5f)
        }
        // The dark figures the palette's KDoc quotes.
        assertEquals(9.3f, contrast(TmSchemes.Dark.onSurfaceVariant, TmSchemes.Dark.background), 0.1f)
        assertEquals(8.6f, contrast(TmSchemes.Dark.onSurfaceVariant, TmSchemes.Dark.surfaceContainerLow), 0.1f)
    }

    @Test
    fun `a grouped card steps off the page, and a resting choice off the card`() {
        // The plan's table (settings-expressive 4a), Telegram.
        val figures = listOf(
            Triple(TmSchemes.Light, false, 1.17f to 1.22f),
            Triple(TmSchemes.Dark, true, 1.14f to 1.29f),
            Triple(TmSchemes.Black, true, 1.13f to 1.24f),
        )
        for ((scheme, dark, want) in figures) {
            val card = Tone.groupCardOf(scheme, dark)
            assertEquals(want.first, contrast(card, scheme.background), 0.01f)
            assertEquals(want.second, contrast(Tone.choiceRestOf(scheme, dark), card), 0.01f)
            assertTrue(contrast(scheme.onSurfaceVariant, card) >= 7.5f)
        }
    }

    @Test
    fun `a card on a sheet or a dialog steps off it`() {
        // The plan's figures (expressive-more X1), Telegram.
        val figures = listOf(
            Triple(TmSchemes.Light, false, 1.11f to 1.22f),
            Triple(TmSchemes.Dark, true, 1.18f to 1.15f),
        )
        for ((scheme, dark, want) in figures) {
            assertEquals(want.first, contrast(Tone.cardOnSheetOf(scheme, dark), scheme.surfaceContainerLow), 0.01f)
            assertEquals(want.second, contrast(Tone.cardOnDialogOf(scheme, dark), scheme.surfaceContainerHigh), 0.01f)
        }
    }

    @Test
    fun `the hero pill is 15 to 1 or better in both themes`() {
        // Tone.hero is onSurface, Tone.onHero the background.
        for (scheme in listOf(TmSchemes.Dark, TmSchemes.Light)) {
            assertTrue(contrast(scheme.onSurface, scheme.background) >= 15f)
        }
    }

    @Test
    fun `the accent still reads on the new ground`() {
        assertTrue(contrast(TmSchemes.Dark.primary, TmSchemes.Dark.background) >= 11f)
    }

    @Test
    fun `the long curve rises from clear to solid and is 0,84 by its last sixth`() {
        val curve = Scrims.LongCurve
        assertEquals(0f to 0f, curve.first())
        assertEquals(1f to 1f, curve.last())
        assertTrue(curve.zipWithNext().all { (a, b) -> b.first > a.first && b.second > a.second })
        assertEquals(0.84f, curve.first { it.first == 0.84f }.second)
    }

    @Test
    fun `the tile foot is clear above 45 per cent`() {
        val foot = Scrims.FootCurve
        assertTrue(foot.filter { it.first <= 0.45f }.all { it.second == 0f })
        assertEquals(0.95f, foot.last().second)
    }

    @Test
    fun `the Continue watching foot is one smooth ease with no corner and ends at half black`() {
        val foot = Scrims.ProgressFootCurve
        assertTrue(foot.filter { it.first <= 0.45f }.all { it.second == 0f })
        assertEquals(0.5f, foot.last().second)
        // Position and darkness only ever grow, in small steps (the shared tile foot went 0 to 0.70 in 15 per cent).
        assertTrue(foot.zipWithNext().all { (a, b) -> b.first > a.first && b.second >= a.second })
        assertTrue(foot.zipWithNext().all { (a, b) -> b.second - a.second <= 0.06f })
        // No corner: the slope between neighbouring samples changes by little each time.
        val slopes = foot.zipWithNext().map { (a, b) -> (b.second - a.second) / (b.first - a.first) }
        assertTrue(slopes.zipWithNext().all { (a, b) -> kotlin.math.abs(b - a) <= 0.45f })
    }

    @Test
    fun `smoothing keeps every anchor, never overshoots and leaves a flat stretch flat`() {
        val anchors = listOf(0f to 0f, 0.4f to 0f, 0.7f to 0.3f, 1f to 1f)
        val smooth = Scrims.smooth(anchors)
        anchors.forEach { assertTrue("anchor $it kept", it in smooth) }
        assertTrue(smooth.all { it.second in 0f..1f })
        assertTrue(smooth.filter { it.first < 0.4f }.all { it.second == 0f })
        assertTrue(smooth.zipWithNext().all { (a, b) -> b.second >= a.second })
        // Fewer than three anchors have nothing to join.
        assertEquals(listOf(0f to 0f, 1f to 1f), Scrims.smooth(listOf(0f to 0f, 1f to 1f)))
    }

    @Test
    fun `a header over a white picture keeps both its lines at 4,5 to 1`() {
        val top = Scrims.TopCurve
        assertTrue(top.zipWithNext().all { (a, b) -> b.first > a.first && b.second <= a.second })
        assertEquals(0f, top.last().second)
        val thinnest = top.filter { it.first <= Scrims.HEADER_SHARE }.minOf { it.second }
        // The header's darkest ground and its lightest: black at [thinnest] over white.
        val ground = Color.Black.copy(alpha = thinnest).compositeOver(Color.White)
        assertTrue(contrast(OnArt, ground) >= 7f)
        assertTrue(contrast(OnArtMuted.compositeOver(ground), ground) >= 4.5f)
    }

    private fun contrast(a: Color, b: Color): Float {
        val (light, dark) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (light + 0.05f) / (dark + 0.05f)
    }
}
