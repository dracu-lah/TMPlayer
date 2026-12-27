package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Mi TV, 2026-12-25: going back up to the hero threw away the row composed ahead, so the next Down
 * composed it inside the key press (232 to 272 ms), and Up from the lower rows built the hero again.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvHomeRowsHeldTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val seen = mutableListOf<String>()
    private val left = mutableListOf<String>()
    private var paneShown by mutableStateOf(true)

    /** How often the hero was built, and how often it was let go of: its heading lives and dies with it. */
    private var heroBuilt = 0
    private var heroDropped = 0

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

    private fun record(n: Int) = ResumeRecord(
        chatId = -1L, messageId = 900L + n, fileId = 900 + n, title = "Harbour Notes $n", chatTitle = "Weekend",
        sizeBytes = 900_000_000, durationSec = 6_000, positionMs = 600_000, durationMs = 6_000_000, updatedAt = 10L - n,
    )

    private fun row(n: Int) =
        HomeRow.Chat(-10L - n, "Shelf $n", (1..10).map { shelf(n * 20 + it) }, loaded = true)

    private fun show(notice: Boolean = false) {
        FormFactor.override(true)
        Motion.reduced = true
        val rows = (1..5).map(::row)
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
            // The carousel's pages are the downloaded videos (offline Home), which need no online metadata.
            val offline = OfflineHome(true, downloads = listOf(record(1), record(2)))
            CompositionLocalProvider(LocalOfflineHome provides offline, LocalPaneShown provides paneShown) {
                TMPlayerTheme {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        OfflineHomeScope(rows) { shown ->
                            HomePane(
                                rows = shown,
                                watch = SeriesWatch(point = { null }, finished = { false }),
                                art = emptyMap(),
                                chatTitle = { "Weekend" },
                                start = 48.dp, end = 48.dp, bottom = 0.dp,
                                onRowShown = {}, onArtWanted = {}, onResume = {}, onPlay = { _, _ -> },
                                onHoldMedia = { _, _ -> }, onSeeContinue = {}, onOpenChat = {},
                                carouselOn = true,
                                onRowSeen = { seen += it.key },
                                onRowLeft = { left += it.key },
                                topNotice = if (notice) ({ androidx.compose.material3.Text("A notice") }) else null,
                                tvHeader = { _ ->
                                    DisposableEffect(Unit) {
                                        heroBuilt++
                                        onDispose { heroDropped++ }
                                    }
                                    androidx.compose.material3.Text("Page heading")
                                },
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
        toHero()
        // The heading starts on the page and moves into the hero once its pages are in.
        heroBuilt = 0
        heroDropped = 0
    }

    private fun onHero() = focused().let { it == "Play" || it == "Details" }

    private fun toHero() {
        var ups = 0
        while (!onHero() && ups++ < 8) press(Key.DirectionUp)
        assertTrue("the remote is on the hero, got ${focused()}", onHero())
    }

    private fun press(key: Key) {
        rule.onRoot().performKeyInput { pressKey(key) }
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
    }

    /** What is written on the tile or button the remote is on. */
    private fun focused(): String {
        val config = rule.onAllNodes(isFocused() and hasClickAction())[0].fetchSemanticsNode().config
        return config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString { it.text }
    }

    /** Down, Up onto the hero and Down again: no row is thrown away or composed anew. */
    private fun assertRowsHeld(notice: Boolean) {
        show(notice = notice)
        press(Key.DirectionDown)
        left.clear()
        val composed = seen.toList()
        toHero()
        press(Key.DirectionDown)
        assertEquals("rows let go of", emptyList<String>(), left)
        assertEquals("rows composed again", composed, seen)
    }

    @Test
    fun `going up to the hero and Down again keeps the rows composed`() = assertRowsHeld(notice = false)

    // Taller than 540: there the second row is off the screen under a notice and the foot strip's room.
    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h630dp-land-television-night-xhdpi")
    fun `the same with a notice above the hero`() = assertRowsHeld(notice = true)

    @Test
    fun `Up onto the hero leaves it whole at the top and Down returns to the same tile`() {
        show()
        press(Key.DirectionDown)
        press(Key.DirectionRight)
        press(Key.DirectionRight)
        val tile = focused()
        toHero()
        rule.onNodeWithText("Page heading").assertIsDisplayed()
        val top = rule.onNodeWithText("Page heading").fetchSemanticsNode().boundsInRoot.top
        assertEquals("the heading stands at the top", 0f, top, 0.5f)
        press(Key.DirectionDown)
        assertEquals(tile, focused())
    }

    @Test
    fun `the hero stays composed, out of a screen reader's sight, while the remote is in the lower rows`() {
        show()
        repeat(5) { press(Key.DirectionDown) }
        assertEquals("the hero was let go of", 0, heroDropped)
        rule.onNodeWithText("Play", useUnmergedTree = true).assertIsNotDisplayed()
        toHero()
        rule.onNodeWithText("Play", useUnmergedTree = true).assertIsDisplayed()
        assertEquals("the hero was built again", 0, heroBuilt)
    }

    @Test
    fun `Up from a lower row goes one row up, not to the held hero`() {
        show()
        val places = mutableListOf<String>()
        repeat(6) {
            press(Key.DirectionDown)
            places += focused()
        }
        repeat(5) {
            press(Key.DirectionUp)
            places.removeAt(places.lastIndex)
            assertEquals(places.last(), focused())
        }
    }

    @Test
    fun `the hero is let go of once Home is not the page shown`() {
        show()
        repeat(5) { press(Key.DirectionDown) }
        assertEquals(0, heroDropped)
        paneShown = false
        rule.waitForIdle()
        press(Key.DirectionUp)
        assertEquals("the hidden page still holds the hero", 1, heroDropped)
    }

    @Test
    fun `every row starts at its first tile as rows come and go`() {
        show()
        // Past the "On this phone" row, into the first chat's row.
        repeat(2) { press(Key.DirectionDown) }
        repeat(3) { press(Key.DirectionRight) }
        for (n in 2..5) {
            press(Key.DirectionDown)
            rule.onNodeWithText("Clip ${n * 20 + 1}", substring = true, useUnmergedTree = true).assertIsDisplayed()
        }
    }
}
