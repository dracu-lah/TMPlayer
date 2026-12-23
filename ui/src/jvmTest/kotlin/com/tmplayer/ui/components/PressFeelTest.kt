package com.tmplayer.ui.components

import androidx.compose.animation.core.SpringSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.down
import androidx.compose.ui.test.up
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.FocusStyle
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.Motion
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The one native press feel (MI5, owner 2026-12-08): a pill sinks to 0.98 and a round icon button to
 * 0.92 over 100 ms and comes back with no bounce; on a television everything sinks to
 * [Motion.PressScale] (1.29.12), only where motion is allowed, and the layout never changes. A press and
 * release in one frame still plays. Measured on the pixels: a red square's width on its middle row.
 */
class PressFeelTest {

    @get:Rule
    val compose = createComposeRule()

    private val source = MutableInteractionSource()

    @After
    fun reset() {
        Motion.reduced = false
        Motion.lowEnd = false
    }

    private fun show(tv: Boolean = false, depth: Float = Micro.PillPressScale) {
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalFocusStyle provides if (tv) FocusStyle.tv(highContrast = false) else FocusStyle.Standard) {
                    Box(Modifier.size(160.dp).testTag("stage").background(Color.White), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(100.dp).pressScale(source, depth).background(Color.Red))
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    /** How many pixels on the stage's middle row are more red than white (an edge pixel counts when half covered). */
    private fun redWidth(node: String = "stage"): Int {
        val map = compose.onNodeWithTag(node).captureToImage().toPixelMap()
        val y = map.height / 2
        return (0 until map.width).count { x -> map[x, y].green < 0.5f }
    }

    private var held: PressInteraction.Press? = null

    private fun press() = compose.runOnIdle {
        val p = PressInteraction.Press(Offset.Zero)
        held = p
        source.tryEmit(p)
    }

    private fun release() = compose.runOnIdle { held?.let { source.tryEmit(PressInteraction.Release(it)) } }

    @Test
    fun aPillSinksToNinetySevenPercentAndComesBack() {
        show()
        val rest = redWidth()
        press()
        compose.waitForIdle()
        assertEquals(rest * 0.98, redWidth().toDouble(), 1.5)
        release()
        compose.waitForIdle()
        assertEquals(rest, redWidth())
    }

    @Test
    fun aRoundIconButtonSinksToNinetyTwoPercent() {
        show(depth = Micro.PressScale)
        val rest = redWidth()
        press()
        compose.waitForIdle()
        assertEquals(rest * 0.92, redWidth().toDouble(), 1.5)
    }

    @Test
    fun theSinkTakesAboutOneHundredMilliseconds() {
        show()
        val rest = redWidth()
        compose.mainClock.autoAdvance = false
        press()
        compose.mainClock.advanceTimeByFrame()
        val first = redWidth()
        assertTrue("not a snap: $first of $rest after the first frame", first >= rest - 1)
        compose.mainClock.advanceTimeBy(130)
        assertEquals("done by 150 ms", rest * 0.98, redWidth().toDouble(), 1.5)
    }

    @Test
    fun theReleaseNeverOvershootsTheRestingSize() {
        show()
        val rest = redWidth()
        press()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        release()
        val widths = mutableListOf<Int>()
        repeat(30) {
            compose.mainClock.advanceTimeBy(16)
            widths += redWidth()
        }
        assertTrue("never bigger than at rest: $widths", widths.all { it <= rest })
        assertEquals("only ever growing back: $widths", widths.sorted(), widths)
        assertEquals("settled: $widths", rest, widths.last())
    }

    @Test
    fun theReleaseSpringIsCriticallyDamped() {
        val spec: SpringSpec<Float> = Micro.release()
        assertEquals(1f, spec.dampingRatio, 0f)
    }

    @Test
    fun aTelevisionSinksToTheOneTvDepth() {
        show(tv = true, depth = Micro.PressScale)
        val rest = redWidth()
        press()
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(150)
        assertEquals((rest * Motion.PressScale).toDouble(), redWidth().toDouble(), 1.5)
        release()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(rest, redWidth())
    }

    /** A held OK may open a menu in another window, which keeps the key up: the button comes back by itself. */
    @Test
    fun aHeldPressOnATelevisionComesBack() {
        show(tv = true)
        val rest = redWidth()
        press()
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
        assertEquals(rest, redWidth())
    }

    @Test
    fun aPressAndReleaseInOneFrameStillSinks() {
        for (tv in listOf(true)) {
            show(tv = tv)
            val rest = redWidth()
            compose.mainClock.autoAdvance = false
            compose.runOnIdle {
                val p = PressInteraction.Press(Offset.Zero)
                source.tryEmit(p)
                source.tryEmit(PressInteraction.Release(p))
            }
            val widths = List(30) { compose.mainClock.advanceTimeBy(16); redWidth() }
            assertTrue("it sank: $widths", widths.min() <= rest * Motion.PressScale + 1.5)
            assertEquals("and came back: $widths", rest, widths.last())
        }
    }

    @Test
    fun aRowSinksOnATelevisionAlone() {
        compose.setContent {
            MaterialTheme {
                Box(Modifier.size(160.dp).testTag("stage").background(Color.White), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(100.dp).tvPressScale(source).background(Color.Red))
                }
            }
        }
        val rest = redWidth()
        press()
        compose.waitForIdle()
        assertEquals(rest, redWidth())
    }

    @Test
    fun withReducedMotionNothingMoves() {
        Motion.reduced = true
        show()
        val rest = redWidth()
        press()
        compose.waitForIdle()
        assertEquals("Reduce motion", rest, redWidth())
    }

    /** SB-1: only Full sinks. Subtle and Off leave the answer to the ripple and the focus fill. */
    private fun nothingSinks(level: Effects, tv: Boolean) {
        Motion.level = level
        show(tv = tv)
        val rest = redWidth()
        press()
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(150)
        assertEquals("$level, tv=$tv", rest, redWidth())
    }

    @Test
    fun atSubtleNothingSinks() = nothingSinks(Effects.Subtle, tv = false)

    @Test
    fun atSubtleATelevisionDoesNotSinkEither() = nothingSinks(Effects.Subtle, tv = true)

    @Test
    fun atOffATelevisionDoesNotSink() = nothingSinks(Effects.Off, tv = true)

    // ---- the buttons themselves ------------------------------------------------------------------

    private fun showButtons(tv: Boolean = false) {
        compose.setContent {
            val red = ButtonDefaults.buttonColors(containerColor = Color.Red, contentColor = Color.Red, disabledContainerColor = Color.Red)
            MaterialTheme {
                CompositionLocalProvider(LocalFocusStyle provides if (tv) FocusStyle.tv(highContrast = false) else FocusStyle.Standard) {
                    Box(Modifier.size(200.dp).testTag("filled").background(Color.White), contentAlignment = Alignment.Center) {
                        PressButton(onClick = {}, modifier = Modifier.size(120.dp, 48.dp), colors = red, elevation = null) { Text("x") }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun theFilledButtonSinksUnderATouchAndKeepsItsLayout() {
        showButtons()
        val rest = redWidth("filled")
        compose.onNodeWithTag("filled").performTouchInput { down(center) }
        compose.waitForIdle()
        assertEquals(rest * 0.98, redWidth("filled").toDouble(), 2.0)
        compose.onNodeWithTag("filled").performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(rest, redWidth("filled"))
    }

    @Test
    fun theFilledButtonSinksOnATelevisionToo() {
        showButtons(tv = true)
        val rest = redWidth("filled")
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("filled").performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(150)
        assertEquals((rest * Motion.PressScale).toDouble(), redWidth("filled").toDouble(), 2.0)
        compose.onNodeWithTag("filled").performTouchInput { up() }
    }
}
