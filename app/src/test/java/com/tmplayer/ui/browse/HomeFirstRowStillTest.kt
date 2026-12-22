package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeRow
import com.tmplayer.data.MediaItem
import com.tmplayer.data.OfflineHome
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.ShelfEntry
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Mi TV, 2026-12-21: with no Continue row the first row of Home moved the page up and back down on
 * every Left or Right (two scroll rules fought: the row held under the bar, then keepTopInSight
 * scrolled to the top again). The row now stands still across Right presses.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class HomeFirstRowStillTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        HomeFocusMemory.forget()
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun shelf(n: Int) = ShelfEntry.File(
        MediaItem(
            chatId = -5L, messageId = n.toLong(), fileId = n, title = "Clip $n", sizeBytes = 1_000_000_000, durationSec = 5_000,
            mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1_000, fileName = "Clip $n.mp4",
        ),
    )

    private fun record() = ResumeRecord(
        chatId = -1L, messageId = 900, fileId = 900, title = "Harbour Notes", chatTitle = "Films",
        sizeBytes = 900_000_000, durationSec = 6_000, positionMs = 600_000, durationMs = 6_000_000, updatedAt = 3,
    )

    private fun show(withContinue: Boolean, carousel: Boolean = false) {
        FormFactor.override(true)
        Motion.reduced = true
        val rows = buildList {
            if (withContinue || carousel) add(HomeRow.Continue(listOf(record())))
            add(HomeRow.Chat(-5L, "Clips", (1..10).map(::shelf), loaded = true))
            // The old bug shows with exactly one row and no Continue: a second row gives the list somewhere to scroll.
            if (withContinue) add(HomeRow.Chat(-6L, "More", (11..20).map(::shelf), loaded = true))
        }
        val root = rule.activity.window.decorView.parent
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            root, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            root, "windowFocusChanged",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
        rule.setContent {
            // The carousel's hero is the first downloaded video (offline Home), which needs no online metadata.
            val offline = if (carousel) OfflineHome(true, downloads = listOf(record())) else OfflineHome.Online
            androidx.compose.runtime.CompositionLocalProvider(LocalOfflineHome provides offline) {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    OfflineHomeScope(rows) { shown ->
                    HomePane(
                        rows = shown,
                        watch = SeriesWatch(point = { null }, finished = { false }),
                        art = emptyMap(),
                        chatTitle = { "Films" },
                        start = 48.dp, end = 48.dp, bottom = 0.dp,
                        onRowShown = {}, onArtWanted = {}, onResume = {}, onPlay = { _, _ -> },
                        onHoldMedia = { _, _ -> }, onSeeContinue = {}, onOpenChat = {},
                        carouselOn = carousel,
                        tvHeader = if (carousel) { _ -> androidx.compose.material3.Text("Page heading") } else null,
                    )
                    }
                }
            }
            }
        }
        rule.waitForIdle()
        rule.waitUntil(5_000) { rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
    }

    private fun top(title: String): Float =
        rule.onNodeWithText(title, substring = true).fetchSemanticsNode().boundsInRoot.top

    private fun press(key: Key) {
        rule.onRoot().performKeyInput { pressKey(key) }
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
    }

    private fun assertStill(withContinue: Boolean, row: String) {
        show(withContinue)
        if (withContinue) press(Key.DirectionDown)
        // The first key puts the row under the bar; every later one leaves it where it is.
        press(Key.DirectionRight)
        val settled = top(row)
        val seen = mutableListOf(settled)
        repeat(6) {
            press(Key.DirectionRight)
            seen += top(row)
        }
        repeat(6) {
            press(Key.DirectionLeft)
            seen += top(row)
        }
        assertTrue("the row was measured on every press, got $seen", seen.size == 13)
        assertTrue("the row never moves on Left or Right, got $seen", seen.all { it == settled })
        val clip = rule.onAllNodes(isFocused() and hasClickAction())[0].fetchSemanticsNode().boundsInRoot
        val window = rule.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue("the focused tile is inside the window, got $clip in $window", clip.top >= 0f && clip.bottom <= window.bottom)
    }

    @Test
    fun `the first row stands still on Left and Right with no Continue row`() = assertStill(withContinue = false, row = "Clips")

    @Test
    fun `the first row stands still on Left and Right under a Continue row`() = assertStill(withContinue = true, row = "Clips")

    @Test
    fun `Up from the first row brings the carousel back with its whole heading`() {
        show(withContinue = false, carousel = true)
        rule.onNodeWithText("Page heading").assertIsDisplayed()
        fun headingBottom() = rule.onAllNodesWithText("Page heading").fetchSemanticsNodes().firstOrNull()?.boundsInRoot?.bottom ?: -1f
        // Down from the carousel's buttons takes the page up by the carousel: its heading leaves the screen.
        var downs = 0
        while (headingBottom() > 0f && downs < 4) { press(Key.DirectionDown); downs++ }
        assertTrue("the heading scrolled off with the carousel after $downs Down, bottom ${headingBottom()}", headingBottom() <= 0f)
        // Up from the first row: scrollToItem(0) and FEATURED_KEY in `held` bring the carousel and its heading back whole.
        press(Key.DirectionUp)
        if (headingBottom() <= 0f) press(Key.DirectionUp)
        rule.onNodeWithText("Page heading").assertIsDisplayed()
        val top = rule.onNodeWithText("Page heading").fetchSemanticsNode().boundsInRoot.top
        assertTrue("the heading stands whole at the top, got top $top", top >= 0f)
    }
}
