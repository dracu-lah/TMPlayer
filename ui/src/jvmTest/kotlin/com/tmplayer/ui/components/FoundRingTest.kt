package com.tmplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.theme.FocusStyle
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * MI6: the row a search landed on wears a 2 dp accent ring for 1.5 s on a phone, tablet and desktop
 * (the web's `.set-found`), none on a television, and with Reduce motion it stands at full strength and
 * goes at once. Read off the pixels: the ring's own row of pixels against one just inside it.
 */
class FoundRingTest {

    @get:Rule
    val compose = createComposeRule()

    private val target = JumpTarget()
    private var accent = Color.Unspecified

    @After
    fun reset() {
        Motion.reduced = false
        Motion.lowEnd = false
    }

    private fun show(tv: Boolean = false) {
        compose.setContent {
            MaterialTheme {
                accent = Tone.accent
                CompositionLocalProvider(LocalFocusStyle provides if (tv) FocusStyle.tv(highContrast = false) else FocusStyle.Standard) {
                    Box(Modifier.size(120.dp, 60.dp).testTag("row").background(Color.White).jumpTarget(target))
                }
            }
        }
        compose.waitForIdle()
    }

    /** The first pixel of the row's left edge, mid height: where a 2 dp inside ring is, in the accent. */
    private fun edge(): Color = compose.onNodeWithTag("row").captureToImage().toPixelMap().let { it[0, it.height / 2] }

    private fun landed() {
        compose.mainClock.autoAdvance = false
        // What `arrive` does once the row is placed, without its frame wait.
        compose.runOnIdle { target.flashes++ }
        compose.mainClock.advanceTimeByFrame()
    }

    @Test
    fun theLandedRowWearsTheAccentRingAndItIsGoneAfterOneAndAHalfSeconds() {
        show()
        assertEquals("nothing before it lands", Color.White, edge())
        landed()
        compose.mainClock.advanceTimeBy(100)
        assertEquals("the ring is the accent at full strength", accent, edge())
        compose.mainClock.advanceTimeBy(1_100)
        assertEquals("still there at 1.2 s", accent, edge())
        compose.mainClock.advanceTimeBy(500)
        assertEquals("gone by 1.7 s", Color.White, edge())
    }

    @Test
    fun theRingFadesInItsLastTwoHundredMilliseconds() {
        show()
        landed()
        compose.mainClock.advanceTimeBy(1_400)
        val fading = edge()
        assertNotEquals("part way out at 1.4 s", accent, fading)
        assertNotEquals(Color.White, fading)
    }

    @Test
    fun withReduceMotionTheRingStandsFullThenGoesAtOnce() {
        Motion.reduced = true
        show()
        landed()
        compose.mainClock.advanceTimeBy(1_400)
        assertEquals("full strength to the end, no fade", accent, edge())
        compose.mainClock.advanceTimeBy(300)
        assertEquals("then gone at once", Color.White, edge())
    }

    @Test
    fun aTelevisionKeepsItsFocusRingAndGetsNoSecondOne() {
        show(tv = true)
        landed()
        compose.mainClock.advanceTimeBy(300)
        assertTrue("no ring on the edge: ${edge()}", edge() != accent)
    }

    @Test
    fun theRingIs2dpWide() {
        show()
        landed()
        compose.mainClock.advanceTimeBy(100)
        val map = compose.onNodeWithTag("row").captureToImage().toPixelMap()
        val y = map.height / 2
        val wide = (0 until 8).count { x -> map[x, y] == accent }
        assertEquals("pixels of accent from the left edge at density 1", FoundRing.WIDTH_DP.toInt(), wide)
    }
}
