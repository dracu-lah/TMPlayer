package com.tmplayer.desktop.player

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Test

/** The hold's speed rail stays at the right edge in a right-to-left language too (HX105), as on the phone and the web. */
class HoldRailSideTest {
    @Test
    fun theRailSitsAtTheRightEdgeWhicheverWayTheTextRuns() {
        val rail = IntSize(64, 200)
        val space = IntSize(1280, 720)
        val expected = IntOffset(1280 - 64, (720 - 200) / 2)
        assertEquals(expected, RightCentre.align(rail, space, LayoutDirection.Ltr))
        assertEquals(expected, RightCentre.align(rail, space, LayoutDirection.Rtl))
    }
}
