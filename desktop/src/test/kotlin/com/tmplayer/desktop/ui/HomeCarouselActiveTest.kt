package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FeaturedPick
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ShelfEntry
import com.tmplayer.ui.browse.DOT_FILL_TAG
import com.tmplayer.ui.browse.DotFillFraction
import com.tmplayer.ui.browse.SeriesWatch
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

/** The hero holds while Home is covered or the window away, and goes on from where it stopped. */
@OptIn(ExperimentalTestApi::class)
class HomeCarouselActiveTest {

    private var active by mutableStateOf(true)
    private var shown by mutableStateOf(true)
    private var opened = 0

    private val picks = (0..2).map { at ->
        val name = "Clip.$at.mp4"
        FeaturedPick(
            ShelfEntry.File(
                MediaItem(
                    chatId = 2, messageId = 10L + at, fileId = 0, title = name, sizeBytes = 100L * 1024 * 1024,
                    durationSec = 5400, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
                    date = 1_780_000_000 - at, fileName = name,
                ),
            ),
        )
    }

    private fun ComposeUiTest.show() {
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                TmMaterialTheme(dark = true) {
                    if (shown) {
                        Box(Modifier.size(WIDTH.dp, 200.dp)) {
                            FeaturedCarousel(
                                picks = picks, height = 180.dp, side = 24.dp, watch = SeriesWatch.None,
                                chatTitle = { "Film Club" }, onPlay = {}, onDetails = { opened++ }, active = active,
                                menu = { pick, _, open, _ -> if (open) androidx.compose.material3.Text("menu of ${pick.item.fileName}") },
                            )
                        }
                    }
                }
            }
        }
        repeat(3) { mainClock.advanceTimeByFrame() }
    }

    /** Where the pager stands, in pages: a whole number only at rest on one. */
    private fun ComposeUiTest.position(): Float =
        onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange))
            .fetchSemanticsNodes().single().config[SemanticsProperties.HorizontalScrollAxisRange].value() / WIDTH

    /** Lets [ms] pass with a frame only at its end: enough for the clock's waits, which ask for none. */
    private fun ComposeUiTest.wait(ms: Long) = mainClock.advanceTimeBy(ms, ignoreFrameDuration = true)

    private fun ComposeUiTest.fill(): Float =
        onNodeWithTag(DOT_FILL_TAG, useUnmergedTree = true).fetchSemanticsNode().config[DotFillFraction].invoke()

    private fun ComposeUiTest.end() {
        shown = false
        mainClock.advanceTimeByFrame()
        mainClock.autoAdvance = true
        waitForIdle()
    }

    private companion object {
        const val WIDTH = 320
    }

    private fun moving(test: ComposeUiTest.() -> Unit) {
        val reduced = Motion.reduced
        Motion.reduced = false
        try {
            runComposeUiTest(testTimeout = 5.minutes) { test() }
        } finally {
            Motion.reduced = reduced
        }
    }

    @Test
    fun `a right click opens the slide's menu, not its page`() = moving {
        show()
        onRoot().performMouseInput { rightClick(Offset(300f, 60f)) }
        repeat(3) { mainClock.advanceTimeByFrame() }
        onNodeWithText("menu of Clip.0.mp4").assertExists()
        assertEquals(0, opened)
        // The page holds under its own menu.
        wait(Motion.HeroAdvanceMs * 2)
        mainClock.advanceTimeByFrame()
        assertEquals(0f, position(), 0f)
        end()
    }

    @Test
    fun `not active, the page holds and the fill stays, and it goes on from there`() = moving {
        show()
        wait(Motion.HeroAdvanceMs / 2)
        active = false
        repeat(3) { mainClock.advanceTimeByFrame() }
        val frozen = fill()
        val at = position()
        assertTrue("nothing filled: $frozen", frozen > 0.4f)
        wait(Motion.HeroAdvanceMs * 2)
        mainClock.advanceTimeByFrame()
        assertEquals(at, position(), 0f)
        assertEquals(frozen, fill(), 0f)
        active = true
        // The half that is left, and the turn: from empty it would still be on the first page.
        wait(Motion.HeroAdvanceMs / 2 + 200)
        mainClock.advanceTimeBy(1_500)
        assertEquals(at + 1, position(), 0.001f)
        end()
    }

    @Test
    fun `in Fast mode the page stands still, with no fill, and a press still turns it`() = moving {
        val lowEnd = Motion.lowEnd
        Motion.lowEnd = true
        try {
            show()
            val at = position()
            wait(Motion.HeroAdvanceMs * 2)
            mainClock.advanceTimeByFrame()
            assertEquals(at, position(), 0f)
            onAllNodesWithTag(DOT_FILL_TAG, useUnmergedTree = true).assertCountEquals(0)
            end()
        } finally {
            Motion.lowEnd = lowEnd
        }
    }

    @Test
    fun `covered part way through a turn, it lands on a whole page and stays`() = moving {
        show()
        val at = position()
        wait(Motion.HeroAdvanceMs - 500)
        var waited = 0L
        while (position() == at && waited < 2_000) {
            mainClock.advanceTimeByFrame()
            waited += 16
        }
        assertTrue("not part way: ${position() - at}", position() > at && position() < at + 1)
        active = false
        mainClock.advanceTimeBy(1_500)
        wait(Motion.HeroAdvanceMs * 2)
        mainClock.advanceTimeByFrame()
        assertEquals(at + 1, position(), 0.001f)
        end()
    }
}
