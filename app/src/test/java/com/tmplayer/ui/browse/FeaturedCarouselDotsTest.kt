package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.down
import androidx.compose.ui.test.up
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FeaturedPick
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ShelfEntry
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The phone's carousel shows the page up's dot filling with the dwell (T3.9), and none where nothing runs. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
class FeaturedCarouselDotsTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun clip(id: Long, name: String) = MediaItem(
        chatId = 7, messageId = id, fileId = 0, title = name, sizeBytes = 100L * 1024 * 1024,
        durationSec = 5400, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
        date = 1_780_000_000 - id.toInt(), fileName = name,
    )

    private val picks = listOf("First.Clip.2019.mp4", "Second.Clip.2020.mp4", "Third.Clip.2021.mp4")
        .mapIndexed { at, n -> FeaturedPick(ShelfEntry.File(clip(10L + at, n))) }

    private fun fills() = rule.onAllNodesWithTag(DOT_FILL_TAG, useUnmergedTree = true).fetchSemanticsNodes().size

    @Test
    fun `the page up has a dot that fills while the carousel runs`() {
        var shown by mutableStateOf(true)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            TMPlayerTheme {
                if (shown) {
                    Box(Modifier.size(411.dp, 500.dp)) {
                        FeaturedCarousel(
                            picks = picks, height = 500.dp, under = 24.dp, start = 16.dp, end = 16.dp,
                            watch = SeriesWatch(point = { null }, finished = { false }),
                            chatTitle = { "Weekend Films" }, active = true, onPlay = { _, _ -> }, onDetails = {},
                        )
                    }
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        assertEquals(1, fills())
        shown = false
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    @Test
    fun `the pill holds its fill, empty, when the carousel was never active`() {
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.size(411.dp, 500.dp)) {
                    FeaturedCarousel(
                        picks = picks, height = 500.dp, under = 24.dp, start = 16.dp, end = 16.dp,
                        watch = SeriesWatch(point = { null }, finished = { false }),
                        chatTitle = { "Weekend Films" }, active = false, onPlay = { _, _ -> }, onDetails = {},
                    )
                }
            }
        }
        rule.waitForIdle()
        assertEquals(0f, rule.onNodeWithTag(DOT_FILL_TAG, useUnmergedTree = true).fetchSemanticsNode().config[DotFillFraction].invoke(), 0f)
    }

    @Test
    fun `a weak phone stands still, with plain dots that still turn the page`() {
        Motion.lowEnd = true
        var shown by mutableStateOf(true)
        rule.mainClock.autoAdvance = false
        try {
            rule.setContent {
                TMPlayerTheme {
                    if (shown) {
                        Box(Modifier.size(411.dp, 500.dp)) {
                            FeaturedCarousel(
                                picks = picks, height = 500.dp, under = 24.dp, start = 16.dp, end = 16.dp,
                                watch = SeriesWatch(point = { null }, finished = { false }),
                                chatTitle = { "Weekend Films" }, active = true, onPlay = { _, _ -> }, onDetails = {},
                            )
                        }
                    }
                }
            }
            fun up(n: Int) = rule.onAllNodes(hasContentDescription("Page $n of 3") and isSelected(), useUnmergedTree = true)
                .fetchSemanticsNodes().size == 1
            rule.mainClock.advanceTimeByFrame()
            assertEquals("no filling dot", 0, fills())
            rule.mainClock.advanceTimeBy(Motion.HeroAdvanceMs * 3)
            assertTrue(up(1))
            rule.onNodeWithContentDescription("Page 2 of 3", useUnmergedTree = true).performClick()
            rule.mainClock.advanceTimeBy(2_000)
            assertTrue(up(2))
        } finally {
            Motion.lowEnd = false
            shown = false
            rule.mainClock.advanceTimeByFrame()
            rule.mainClock.autoAdvance = true
            rule.waitForIdle()
        }
    }

    @Test
    fun `a finger held on the carousel freezes the dot fill and the clock carries on from it`() {
        var shown by mutableStateOf(true)
        rule.mainClock.autoAdvance = false
        try {
            rule.setContent {
                TMPlayerTheme {
                    if (shown) {
                        Box(Modifier.size(411.dp, 500.dp).testTag("carouselBox")) {
                            FeaturedCarousel(
                                picks = picks, height = 500.dp, under = 24.dp, start = 16.dp, end = 16.dp,
                                watch = SeriesWatch(point = { null }, finished = { false }),
                                chatTitle = { "Weekend Films" }, active = true, onPlay = { _, _ -> }, onDetails = {},
                            )
                        }
                    }
                }
            }
            fun width() = rule.onNodeWithTag(DOT_FILL_TAG, useUnmergedTree = true).fetchSemanticsNode().config[DotFillFraction].invoke()
            rule.mainClock.advanceTimeBy(Motion.HeroAdvanceMs / 4L)
            val before = width()
            assertTrue(before > 0f)
            rule.onNodeWithTag("carouselBox").performTouchInput { down(Offset(center.x, 40f)) }
            // The stop is noted on the frame after the press.
            rule.mainClock.advanceTimeBy(48)
            val held = width()
            rule.mainClock.advanceTimeBy(Motion.HeroAdvanceMs / 4L)
            // No jump to full on the press, and no drift while it is held.
            assertEquals(before, held, 0.08f)
            assertEquals(held, width(), 0.02f)
            rule.onNodeWithTag("carouselBox").performTouchInput { up() }
            rule.mainClock.advanceTimeByFrame()
            assertEquals(held, width(), 0.08f)
            rule.mainClock.advanceTimeBy(Motion.HeroAdvanceMs / 4L)
            assertTrue(width() > held + 0.04f)
        } finally {
            shown = false
            rule.mainClock.advanceTimeByFrame()
            rule.mainClock.autoAdvance = true
            rule.waitForIdle()
        }
    }

    @Test
    fun `the fill moves two pixels at a time on a phone, once a step`() {
        var shown by mutableStateOf(true)
        var pill = 0
        rule.mainClock.autoAdvance = false
        try {
            rule.setContent {
                pill = with(LocalDensity.current) { 24.dp.roundToPx() }
                TMPlayerTheme {
                    if (shown) {
                        Box(Modifier.size(411.dp, 500.dp)) {
                            FeaturedCarousel(
                                picks = picks, height = 500.dp, under = 24.dp, start = 16.dp, end = 16.dp,
                                watch = SeriesWatch(point = { null }, finished = { false }),
                                chatTitle = { "Weekend Films" }, active = true, onPlay = { _, _ -> }, onDetails = {},
                            )
                        }
                    }
                }
            }
            rule.mainClock.advanceTimeByFrame()
            // Read every frame of just under five seconds.
            val seen = (1..300).map {
                rule.mainClock.advanceTimeByFrame()
                rule.onNodeWithTag(DOT_FILL_TAG, useUnmergedTree = true).fetchSemanticsNode().config[DotFillFraction].invoke()
            }.distinct()
            val step = heroDwellStepMs(pill, stepPx = 2)
            assertTrue("${seen.size} values at a step of $step ms", seen.size in (4_700 / step).toInt()..(4_900 / step + 2).toInt())
            seen.zipWithNext { a, b -> assertTrue("jumped ${(b - a) * pill} px", (b - a) * pill <= 2.001f) }
        } finally {
            shown = false
            rule.mainClock.advanceTimeByFrame()
            rule.mainClock.autoAdvance = true
            rule.waitForIdle()
        }
    }

    @Test
    fun `a hold between two ticks resumes exactly where it stopped, however often`() {
        var shown by mutableStateOf(true)
        rule.mainClock.autoAdvance = false
        try {
            rule.setContent {
                TMPlayerTheme {
                    if (shown) {
                        Box(Modifier.size(411.dp, 500.dp).testTag("carouselBox")) {
                            FeaturedCarousel(
                                picks = picks, height = 500.dp, under = 24.dp, start = 16.dp, end = 16.dp,
                                watch = SeriesWatch(point = { null }, finished = { false }),
                                chatTitle = { "Weekend Films" }, active = true, onPlay = { _, _ -> }, onDetails = {},
                            )
                        }
                    }
                }
            }
            fun fill() = rule.onNodeWithTag(DOT_FILL_TAG, useUnmergedTree = true).fetchSemanticsNode().config[DotFillFraction].invoke()
            fun touch(ms: Long) {
                rule.onNodeWithTag("carouselBox").performTouchInput { down(Offset(center.x, 40f)) }
                rule.mainClock.advanceTimeBy(ms)
                rule.onNodeWithTag("carouselBox").performTouchInput { up() }
            }
            // Ten runs of 400 ms, each shorter than a tick, with a hold after each.
            repeat(10) {
                rule.mainClock.advanceTimeBy(400)
                touch(160)
            }
            assertEquals(4000f / Motion.HeroAdvanceMs, fill(), 0.06f)
            rule.onNodeWithTag("carouselBox").performTouchInput { down(Offset(center.x, 40f)) }
            rule.mainClock.advanceTimeBy(64)
            val held = fill()
            rule.mainClock.advanceTimeBy(2000)
            assertEquals(held, fill(), 0f)
        } finally {
            shown = false
            rule.mainClock.advanceTimeByFrame()
            rule.mainClock.autoAdvance = true
            rule.waitForIdle()
        }
    }

    @Test
    fun `in right to left the active dot fills from its right edge`() {
        var shown by mutableStateOf(true)
        rule.mainClock.autoAdvance = false
        try {
            rule.setContent {
                TMPlayerTheme {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        if (shown) {
                            Box(Modifier.size(411.dp, 500.dp)) {
                                FeaturedCarousel(
                                    picks = picks, height = 500.dp, under = 24.dp, start = 16.dp, end = 16.dp,
                                    watch = SeriesWatch(point = { null }, finished = { false }),
                                    chatTitle = { "Weekend Films" }, active = true, onPlay = { _, _ -> }, onDetails = {},
                                )
                            }
                        }
                    }
                }
            }
            rule.mainClock.advanceTimeBy(Motion.HeroAdvanceMs / 4L)
            val quarter = rule.onNodeWithTag(DOT_FILL_TAG, useUnmergedTree = true).fetchSemanticsNode().config[DotFillFraction].invoke()
            rule.mainClock.advanceTimeBy(Motion.HeroAdvanceMs / 4L)
            val half = rule.onNodeWithTag(DOT_FILL_TAG, useUnmergedTree = true).fetchSemanticsNode().config[DotFillFraction].invoke()
            assertTrue(quarter > 0f)
            assertTrue(half > quarter)
        } finally {
            shown = false
            rule.mainClock.advanceTimeByFrame()
            rule.mainClock.autoAdvance = true
            rule.waitForIdle()
        }
    }

    /** A whole dwell and the change to the next page, frame by frame, on [carousel] with a pill [pill] wide. */
    private fun throughOneTurn(pill: androidx.compose.ui.unit.Dp, remote: Boolean = false, carousel: @androidx.compose.runtime.Composable () -> Unit) {
        var shown by mutableStateOf(true)
        var pillPx = 0
        rule.mainClock.autoAdvance = false
        try {
            rule.setContent {
                pillPx = with(LocalDensity.current) { pill.roundToPx() }
                TMPlayerTheme { if (shown) carousel() }
            }
            // A remote's window, with its focus: a television turns nothing behind another one.
            if (remote) {
                val viewRoot = rule.activity.window.decorView.parent
                for ((method, value) in listOf("ensureTouchMode" to false, "windowFocusChanged" to true)) {
                    org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                        viewRoot, method,
                        org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, value),
                    )
                }
            }
            rule.mainClock.advanceTimeByFrame()
            // A television's marks are a picture with one description, the page up's.
            fun up(n: Int) = rule.onAllNodes(
                if (remote) hasContentDescription("Page $n of 3") else hasContentDescription("Page $n of 3") and isSelected(),
                useUnmergedTree = true,
            ).fetchSemanticsNodes().size == 1
            val seen = (1..((Motion.HeroAdvanceMs + 2_000) / 16).toInt()).map {
                rule.mainClock.advanceTimeByFrame()
                val nodes = rule.onAllNodesWithTag(DOT_FILL_TAG, useUnmergedTree = true).fetchSemanticsNodes()
                assertEquals("one pill fills, never two", 1, nodes.size)
                (if (up(1)) 1 else if (up(2)) 2 else 3) to nodes.single().config[DotFillFraction].invoke()
            }
            val turn = seen.indexOfFirst { it.first == 2 }
            assertTrue("it turned", turn > 0)
            val before = seen.subList(0, turn)
            val after = seen.subList(turn, seen.size)
            assertTrue("never back to the first page", after.all { it.first == 2 })
            assertTrue("the first pill filled to its end, ${before.last().second}", before.last().second > 0.98f)
            assertTrue("the next starts empty, ${after.first().second}", after.first().second < 0.02f)
            assertTrue("and fills again", after.last().second > after.first().second)
            listOf(before, after).forEach { run ->
                run.zipWithNext { a, b ->
                    assertTrue("${a.second} then ${b.second}", b.second >= a.second && (b.second - a.second) * pillPx <= (if (remote) 1.001f else 2.001f))
                }
            }
        } finally {
            shown = false
            rule.mainClock.advanceTimeByFrame()
            rule.mainClock.autoAdvance = true
            rule.waitForIdle()
        }
    }

    @Test
    fun `the pill fills to its end and the next page's starts empty`() = throughOneTurn(24.dp) {
        Box(Modifier.size(411.dp, 500.dp)) {
            FeaturedCarousel(
                picks = picks, height = 500.dp, under = 24.dp, start = 16.dp, end = 16.dp,
                watch = SeriesWatch(point = { null }, finished = { false }),
                chatTitle = { "Weekend Films" }, active = true, onPlay = { _, _ -> }, onDetails = {},
            )
        }
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `on a television the pill fills to its end and the next page's starts empty`() {
        FormFactor.override(true)
        throughOneTurn(28.dp, remote = true) {
            TvFeaturedCarousel(
                picks = picks, height = tvFeaturedHeight(540.dp), start = 48.dp, end = 48.dp,
                watch = SeriesWatch(point = { null }, finished = { false }),
                chatTitle = { "Weekend Films" }, active = true, onPlay = { _, _ -> }, onDetails = {},
            )
        }
    }

    @Test
    fun `a single slide renders no fill and no page dots`() {
        var shown by mutableStateOf(true)
        var single by mutableStateOf(false)
        rule.mainClock.autoAdvance = false
        try {
            rule.setContent {
                TMPlayerTheme {
                    if (shown) {
                        Box(Modifier.size(411.dp, 500.dp)) {
                            FeaturedCarousel(
                                picks = if (single) picks.take(1) else picks,
                                height = 500.dp, under = 24.dp, start = 16.dp, end = 16.dp,
                                watch = SeriesWatch(point = { null }, finished = { false }),
                                chatTitle = { "Weekend Films" }, active = true, onPlay = { _, _ -> }, onDetails = {},
                            )
                        }
                    }
                }
            }
            rule.mainClock.advanceTimeByFrame()
            rule.mainClock.advanceTimeByFrame()
            assertEquals(1, fills())
            val withDotsPlayBottom = rule.onNodeWithText("Play").getUnclippedBoundsInRoot().bottom

            single = true
            rule.mainClock.advanceTimeByFrame()
            rule.mainClock.advanceTimeByFrame()
            val singlePlayBottom = rule.onNodeWithText("Play").getUnclippedBoundsInRoot().bottom
            assertEquals(0, fills())
            assertEquals(496f, singlePlayBottom.value, 1f)
            assertEquals(22f, (singlePlayBottom - withDotsPlayBottom).value, 1f)
        } finally {
            shown = false
            rule.mainClock.advanceTimeByFrame()
            rule.mainClock.autoAdvance = true
            rule.waitForIdle()
        }
    }
}
