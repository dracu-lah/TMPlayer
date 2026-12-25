package com.tmplayer.ui.browse

import androidx.compose.ui.test.onRoot
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.theme.Motion
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.MutableFloatState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The active dot is a pill that fills with the dwell (T0.16); whole where nothing moves. */
class CarouselDotsTest {

    @get:Rule
    val compose = createComposeRule()

    @After
    fun reset() {
        Motion.reduced = false
        Motion.lowEnd = false
    }

    @Test
    fun `a television's pill fills one pixel a step, a weak one's too`() {
        var step = 0L
        compose.setContent {
            // A density that draws the television's pill 37 pixels wide.
            CompositionLocalProvider(LocalDensity provides Density(37f / TV_HERO_DOT_PILL_WIDTH.value)) {
                step = rememberHeroDwellStepMs(large = true)
            }
        }
        compose.waitForIdle()
        assertEquals(189L, step)
        compose.runOnIdle { Motion.lowEnd = true }
        compose.waitForIdle()
        // Two pixels a step made the fade of the next turn slower on a weak television.
        assertEquals(189L, step)
    }

    @Test
    fun theFillIsTheProgressHeldToZeroAndOne() {
        assertEquals(0.25f, dotFill(0.25f, moving = true), 0f)
        assertEquals(0f, dotFill(-3f, moving = true), 0f)
        assertEquals(1f, dotFill(9f, moving = true), 0f)
        assertEquals(1f, dotFill(Float.NaN, moving = true), 0f)
    }

    @Test
    fun theFillIsWholeWhereMotionIsOff() {
        assertEquals(1f, dotFill(0.1f, moving = false), 0f)
    }

    @Test
    fun theLongPillHoldsItsFillAndTheDotsStayDim() = pills(LayoutDirection.Ltr)

    @Test
    fun inRightToLeftTheSamePillsReadFromTheRight() = pills(LayoutDirection.Rtl)

    /** Three pages, the middle one half filled, read in the row's own dp: dot, pill, dot, 6 dp apart. */
    private fun pills(direction: LayoutDirection) {
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                CarouselDots(count = 3, current = 1, modifier = Modifier.testTag("row"), progress = { 0.5f })
            }
        }
        compose.waitForIdle()
        val pixels = compose.onNodeWithTag("row", useUnmergedTree = true).captureToImage().toPixelMap()
        // 3 + 6 + 3, then 3 + 24 + 3, then 3 + 6 + 3.
        val unit = pixels.width / 54f
        fun at(dp: Float): androidx.compose.ui.graphics.Color {
            val x = dp * unit
            return pixels[(if (direction == LayoutDirection.Rtl) pixels.width - x else x).toInt(), pixels.height / 2]
        }
        val dim = at(6f)
        assertEquals(dim, at(48f))
        assertNotEquals(dim, at(21f))
        assertEquals(dim, at(33f))
    }

    @Test
    fun aTelevisionsMarksHaveNoBorder() {
        compose.setContent { CarouselDots(count = 3, current = 1, modifier = Modifier.testTag("row"), large = true, progress = { 1f }) }
        compose.waitForIdle()
        val pixels = compose.onNodeWithTag("row", useUnmergedTree = true).captureToImage().toPixelMap()
        // 4 + 8 + 4, then 4 + 28 + 4, then 4 + 8 + 4; a mark is 8 high in the middle of the row.
        val unit = pixels.width / 68f
        val top = (pixels.height - (8 * unit).toInt()) / 2
        for (dp in listOf(8f, 34f, 60f)) {
            val x = (dp * unit).toInt()
            val ink = pixels[x, pixels.height / 2]
            val edge = pixels[x, top]
            assertEquals("red at $dp", ink.red, edge.red, 0.1f)
            assertEquals("alpha at $dp", ink.alpha, edge.alpha, 0.1f)
        }
    }

    @Test
    fun aWeakDeviceStepsAtMostADozenTimesASecond() {
        assertEquals(80L, heroDwellStepMs(400, weak = true))
        assertEquals(33L, heroDwellStepMs(400))
        assertEquals(Motion.HeroAdvanceMs / 32, heroDwellStepMs(32, weak = true))
    }

    @Test
    fun `a phone steps two pixels at a time and draws half as often`() {
        assertEquals(212L, heroDwellStepMs(66, stepPx = 2))
        assertEquals(106L, heroDwellStepMs(66))
        assertEquals(Motion.HeroAdvanceMs * 2, heroDwellStepMs(0, stepPx = 2))
        assertEquals(Motion.HeroAdvanceMs * 2, heroDwellStepMs(-4, stepPx = 2))
    }

    /** One page of the dwell on a 66 px pill: each new fill is one drawn frame, each frame wait one asked for. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun page(stepPx: Int): Triple<Int, Int, Long> {
        var draws = 0
        var asked = 0
        var took = 0L
        runTest {
            val fill = mutableFloatStateOf(0f)
            val counted = object : MutableFloatState by fill {
                override var floatValue: Float
                    get() = fill.floatValue
                    set(value) {
                        if (value != fill.floatValue) draws++
                        fill.floatValue = value
                    }
            }
            val frames = object : MonotonicFrameClock {
                override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
                    asked++
                    return onFrame(testScheduler.currentTime * 1_000_000)
                }
            }
            withContext(frames) { HeroDwell().run(counted, heroDwellStepMs(66, stepPx = stepPx)) }
            took = testScheduler.currentTime
            assertEquals(1f, fill.floatValue)
        }
        return Triple(draws, asked, took)
    }

    @Test
    fun `a page of the dwell asks for one frame and draws once a step`() {
        assertEquals(Triple(67, 1, Motion.HeroAdvanceMs), page(stepPx = 1))
        assertEquals(Triple(34, 1, Motion.HeroAdvanceMs), page(stepPx = 2))
    }

    @Test
    fun theFillFollowsAFakeProgress() {
        var progress by mutableFloatStateOf(0.25f)
        compose.setContent { CarouselDots(count = 3, current = 1, progress = { progress }) }
        compose.waitForIdle()
        compose.onNodeWithTag(DOT_FILL_TAG, useUnmergedTree = true).assertFill(0.25f)
        progress = 0.5f
        compose.waitForIdle()
        compose.onNodeWithTag(DOT_FILL_TAG, useUnmergedTree = true).assertFill(0.5f)
        progress = 1f
        compose.waitForIdle()
        compose.onNodeWithTag(DOT_FILL_TAG, useUnmergedTree = true).assertFill(1f)
    }

    @Test
    fun theFillIsWholeUnderReducedMotion() {
        Motion.reduced = true
        compose.setContent { CarouselDots(count = 3, current = 0, progress = { 0.1f }) }
        compose.waitForIdle()
        compose.onNodeWithTag(DOT_FILL_TAG, useUnmergedTree = true).assertFill(1f)
    }

    @Test
    fun withoutProgressThereIsNoFillAndOneSlideHasNoDots() {
        compose.setContent {
            CarouselDots(count = 3, current = 0)
            CarouselDots(count = 1, current = 0, progress = { 0.5f })
        }
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithTag(DOT_FILL_TAG, useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    fun aTurnNeitherRecomposesNorLaysOutPerFrame() {
        var current by mutableIntStateOf(0)
        var layouts = 0
        compose.setContent {
            CarouselDots(
                count = 3,
                current = current,
                onPick = {},
                modifier = Modifier.layout { measurable, constraints ->
                    layouts++
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                },
                progress = { 0.5f },
            )
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        fun changes() = Recomposer.runningRecomposers.value.sumOf { it.changeCount }
        current = 1
        // The turn's own recomposition and layout.
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        val composed = changes()
        assertTrue("the recomposer is seen", composed > 0)
        val laidOut = layouts
        repeat(10) { compose.mainClock.advanceTimeByFrame() }
        assertEquals(composed, changes())
        assertEquals(laidOut, layouts)
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun aStepOfTheFillRecordsNeitherTheMarksNorThePageAgain() {
        var progress by mutableFloatStateOf(0.25f)
        var page = 0
        var marks = 0
        compose.setContent {
            Box(Modifier.size(200.dp).drawBehind { page++ }) {
                CarouselDots(count = 3, current = 1, modifier = Modifier.drawBehind { marks++ }, progress = { progress })
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureToImage()
        val before = page to marks
        assertTrue("drawn $before", page > 0 && marks > 0)
        for (step in listOf(0.4f, 0.6f, 0.9f)) {
            progress = step
            compose.waitForIdle()
        }
        compose.onRoot().captureToImage()
        assertEquals(before, page to marks)
    }

    @Test
    fun inATallerRowTheMarksAreDrawnOnTheirTargets() {
        compose.setContent { CarouselDots(count = 3, current = 0, modifier = Modifier.testTag("row").height(44.dp), progress = { 1f }) }
        compose.waitForIdle()
        val row = compose.onNodeWithTag("row", useUnmergedTree = true)
        val box = row.fetchSemanticsNode().boundsInRoot
        val mark = compose.onNodeWithTag(DOT_FILL_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val pixels = row.captureToImage().toPixelMap()
        val ground = pixels[0, 0]
        assertNotEquals(ground, pixels[(mark.center.x - box.left).toInt(), (mark.center.y - box.top).toInt()])
    }

    @Test
    fun inRightToLeftTheFillGrowsFromTheRightEdge() {
        var progress by mutableFloatStateOf(0.25f)
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                CarouselDots(count = 3, current = 0, progress = { progress })
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag(DOT_FILL_TAG, useUnmergedTree = true).assertFill(0.25f)
        progress = 1f
        compose.waitForIdle()
        compose.onNodeWithTag(DOT_FILL_TAG, useUnmergedTree = true).assertFill(1f)
    }
}

private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertFill(expected: Float) {
    assertEquals(expected, fetchSemanticsNode().config[DotFillFraction].invoke(), 0.001f)
}
