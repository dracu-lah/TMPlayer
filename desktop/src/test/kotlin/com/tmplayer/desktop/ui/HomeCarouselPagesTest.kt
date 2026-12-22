package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.ScrollWheel
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FeaturedPick
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ShelfEntry
import com.tmplayer.ui.browse.DOT_FILL_TAG
import com.tmplayer.ui.browse.DotFillFraction
import com.tmplayer.ui.browse.heroDwellStepMs
import com.tmplayer.ui.browse.SeriesWatch
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * HX65: the desktop Home carousel has no arrow buttons at its sides. The pages still turn by the
 * arrow keys and by the dots, and the keyboard's Enter opens the page that is up.
 */
@OptIn(ExperimentalTestApi::class)
class HomeCarouselPagesTest {

    private var reduced = false

    @Before
    fun still() {
        reduced = Motion.reduced
        Motion.reduced = true
    }

    @After
    fun restore() {
        Motion.reduced = reduced
    }

    private fun clip(id: Long, name: String) = MediaItem(
        chatId = 2, messageId = id, fileId = 0, title = name, sizeBytes = 100L * 1024 * 1024,
        durationSec = 5400, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
        date = 1_780_000_000 - id.toInt(), fileName = name,
    )

    private val picks = listOf("First.Clip.2019.mp4", "Second.Clip.2020.mp4", "Third.Clip.2021.mp4")
        .mapIndexed { at, n -> FeaturedPick(ShelfEntry.File(clip(10L + at, n))) }

    private fun androidx.compose.ui.test.ComposeUiTest.show(opened: MutableList<FeaturedPick>) {
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                TmMaterialTheme(dark = true) {
                    Surface(Modifier.size(1280.dp, 800.dp), color = Tone.background) {
                        Box(Modifier.size(1280.dp, 800.dp)) {
                            FeaturedCarousel(
                                picks = picks, height = featuredHeight(1280.dp, 800.dp), side = 24.dp, watch = SeriesWatch.None,
                                chatTitle = { "Film Club" }, onPlay = {}, onDetails = { opened += it },
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `no scroll arrows over the hero carousel`() = runComposeUiTest {
        show(mutableListOf())
        waitForIdle()
        assertEquals(0, onAllNodesWithContentDescription("Scroll back").fetchSemanticsNodes().size)
        assertEquals(0, onAllNodesWithContentDescription("Scroll on").fetchSemanticsNodes().size)
        // The dots stay: one clickable mark per page.
        val dots = onAllNodesWithContentDescription("Page", substring = true).fetchSemanticsNodes()
        assertTrue("dots missing: ${dots.size}", dots.size >= 3)
    }

    @Test
    fun `the page up has a dot that fills while the carousel runs`() = runComposeUiTest {
        Motion.reduced = false
        var shown by mutableStateOf(true)
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                TmMaterialTheme(dark = true) {
                    if (shown) {
                        Box(Modifier.size(1280.dp, 800.dp)) {
                            FeaturedCarousel(
                                picks = picks, height = featuredHeight(1280.dp, 800.dp), side = 24.dp, watch = SeriesWatch.None,
                                chatTitle = { "Film Club" }, onPlay = {}, onDetails = {},
                            )
                        }
                    }
                }
            }
        }
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        assertEquals(1, onAllNodesWithTag(DOT_FILL_TAG, useUnmergedTree = true).fetchSemanticsNodes().size)
        // Taken off screen, so its clock ends and the test can finish.
        shown = false
        mainClock.advanceTimeByFrame()
        mainClock.autoAdvance = true
        waitForIdle()
    }

    @Test
    fun `the dwell fills a pixel at a step, a frame at a step, and turns the page at its end`() = runComposeUiTest {
        Motion.reduced = false
        var shown by mutableStateOf(true)
        var draws = 0
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                TmMaterialTheme(dark = true) {
                    if (shown) {
                        Box(Modifier.size(640.dp, 400.dp).drawWithContent { draws++; drawContent() }) {
                            FeaturedCarousel(
                                picks = picks, height = 300.dp, side = 24.dp, watch = SeriesWatch.None,
                                chatTitle = { "Film Club" }, onPlay = {}, onDetails = {},
                            )
                        }
                    }
                }
            }
        }
        fun pageUp(n: Int) = onAllNodes(hasContentDescription("Page $n of 3") and !hasClickAction())
            .fetchSemanticsNodes().size == 1
        fun fill() = onNodeWithTag(DOT_FILL_TAG, useUnmergedTree = true).fetchSemanticsNode().config[DotFillFraction].invoke()
        fun frames(ms: Long, each: () -> Unit = {}) = repeat((ms / 16).toInt()) {
            mainClock.advanceTimeByFrame()
            onRoot().captureToImage()
            each()
        }
        // Past the first frames, then pixels are asked for once a frame, as the window would.
        frames(1_000)
        // The pill is 24 px at this density, so a step is a twenty-fourth of the dwell.
        val step = heroDwellStepMs(24)
        var last = fill()
        draws = 0
        frames(3_000) {
            val now = fill()
            assertTrue("the fill jumped ${(now - last) * 24} px", (now - last) * 24f <= 1.001f)
            last = now
        }
        assertTrue("$draws draws in 3 s", draws <= 3_000 / step + 1)
        mainClock.advanceTimeBy(Motion.HeroAdvanceMs - 4_000L - 500L, ignoreFrameDuration = true)
        assertTrue(pageUp(1))
        draws = 0
        frames(1_000)
        assertTrue(pageUp(2))
        // The turn runs on frames, not on the dwell's steps.
        assertTrue("only $draws draws in the second round the turn", draws > 2 * (1_000 / step))
        shown = false
        mainClock.advanceTimeByFrame()
        mainClock.autoAdvance = true
        waitForIdle()
    }

    @Test
    fun `the arrow keys turn the pages`() = runComposeUiTest {
        val opened = mutableListOf<FeaturedPick>()
        show(opened)
        waitForIdle()
        val self = onAllNodes(hasContentDescription("Page 1 of 3") and !hasClickAction())[0]
        self.requestFocus()
        self.performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()
        onAllNodes(hasContentDescription("Page 2 of 3") and !hasClickAction())[0]
            .performKeyInput { pressKey(Key.Enter) }
        assertEquals(listOf(picks[1].key), opened.map { it.key })
        onAllNodes(hasContentDescription("Page 2 of 3") and !hasClickAction())[0]
            .performKeyInput { pressKey(Key.DirectionLeft); pressKey(Key.DirectionLeft) }
        waitForIdle()
        // Left from the first page wraps to the last.
        assertEquals(1, onAllNodes(hasContentDescription("Page 3 of 3") and !hasClickAction()).fetchSemanticsNodes().size)
    }

    @Test
    fun `a dot turns to its page`() = runComposeUiTest {
        show(mutableListOf())
        waitForIdle()
        onAllNodes(hasContentDescription("Page 3 of 3") and hasClickAction())[0].performClick()
        waitForIdle()
        assertEquals(1, onAllNodes(hasContentDescription("Page 3 of 3") and !hasClickAction()).fetchSemanticsNodes().size)
    }

    /** HX63: a touchpad's two finger sideways swipe (a sideways scroll) turns one page, however long it runs on. */
    @Test
    fun `a sideways swipe turns one page and its momentum does not turn more`() = runComposeUiTest {
        show(mutableListOf())
        waitForIdle()
        onAllNodes(hasContentDescription("Page 1 of 3") and !hasClickAction())[0].performMouseInput {
            // A swipe: a burst of small sideways steps, 20 ms apart, as momentum delivers them.
            repeat(12) {
                scroll(1f, ScrollWheel.Horizontal)
                advanceEventTime(20)
            }
        }
        waitForIdle()
        assertEquals(1, onAllNodes(hasContentDescription("Page 2 of 3") and !hasClickAction()).fetchSemanticsNodes().size)
        // The plain wheel is the page's: it turns nothing.
        onAllNodes(hasContentDescription("Page 2 of 3") and !hasClickAction())[0].performMouseInput {
            scroll(3f, ScrollWheel.Vertical)
        }
        waitForIdle()
        assertEquals(1, onAllNodes(hasContentDescription("Page 2 of 3") and !hasClickAction()).fetchSemanticsNodes().size)
    }
}
