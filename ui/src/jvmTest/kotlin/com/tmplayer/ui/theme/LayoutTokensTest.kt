package com.tmplayer.ui.theme

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.data.CoverSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The layout tokens of the polish run (Tokens.kt) hold the figures docs/agents/motion.md gives. */
class LayoutTokensTest {

    @Test
    fun theShapeScaleIsMaterialsAndAPosterIsTwelve() {
        assertEquals(listOf(4.dp, 8.dp, 12.dp, 16.dp, 28.dp), listOf(Corner.ExtraSmall, Corner.Small, Corner.Medium, Corner.Large, Corner.ExtraLarge))
        assertEquals(12.dp, TmShape.PosterCorner)
        assertEquals(TmShape.Medium, TmShape.Poster)
    }

    @Test
    fun everySpaceIsOnTheFourDpGrid() {
        val steps = listOf(Space.X1, Space.X2, Space.X3, Space.X4, Space.X5, Space.X6, Space.X8, Space.X10, Space.X12)
        for (step in steps) assertEquals("$step", 0f, step.value % 4f, 0f)
        assertEquals(steps, steps.sortedBy { it.value })
        assertEquals(0.dp, Space.of(-3))
        assertEquals(20.dp, Space.of(5))
    }

    @Test
    fun guttersFollowTheWidthClassAndTheTelevisionSafeArea() {
        assertEquals(16.dp, Gutter.of(360.dp))
        assertEquals(16.dp, Gutter.of(599.dp))
        assertEquals(24.dp, Gutter.of(600.dp))
        assertEquals(24.dp, Gutter.of(839.dp))
        assertEquals(32.dp, Gutter.of(840.dp))
        assertEquals(32.dp, Gutter.of(2560.dp))
        assertEquals(48.dp, Gutter.of(960.dp, tv = true))
        assertEquals(48.dp, Gutter.TvHorizontal)
        assertEquals(27.dp, Gutter.TvVertical)
        // A width from outside that is not a number, or is negative, is a phone's.
        assertEquals(16.dp, Gutter.of(Dp.Unspecified))
        assertEquals(16.dp, Gutter.of((-10).dp))
        assertEquals(WidthClass.Compact, WidthClass.of(Dp(Float.NaN)))
    }

    @Test
    fun iconSizesStepUpFromSixteen() {
        assertEquals(listOf(16.dp, 20.dp, 24.dp, 32.dp, 48.dp), listOf(IconSize.Small, IconSize.Medium, IconSize.Standard, IconSize.Large, IconSize.Hero))
    }

    @Test
    fun cardSizesFollowTheTelevisionsCoverSizeOnly() {
        assertEquals(126.dp, CardSize.poster(touch = true))
        assertEquals(126.dp, CardSize.poster(touch = true, cover = CoverSize.entries.last()))
        for (cover in CoverSize.entries) {
            assertEquals(126.dp * cover.factor, CardSize.poster(touch = false, cover = cover))
            assertEquals(176.dp * cover.factor, CardSize.wide(touch = false, cover = cover))
            assertEquals(208.dp * cover.factor, CardSize.continueWidth(touch = false, cover = cover))
        }
        assertEquals(200.dp, CardSize.wide(touch = true))
        assertEquals(247.dp, CardSize.continueWidth(touch = true))
    }

    @Test
    fun theStateLayersAreMaterials() {
        assertEquals(0.10f, PRESS_OVERLAY_ALPHA)
        assertEquals(0.08f, HOVER_OVERLAY_ALPHA)
        assertTrue(Motion.PressScale < 1f && Motion.FocusScale > 1f)
    }
}
