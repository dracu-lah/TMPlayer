package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeRow
import com.tmplayer.data.MediaItem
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

/** A rebuild (Hide watched, after the player) takes the focused tile away: the remote goes to its neighbour. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class HomeTileLeavesFocusTest {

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

    private fun name(n: Int) = mapOf(1 to "Alpha", 2 to "Bravo", 3 to "Charlie", 11 to "Delta", 12 to "Echo").getValue(n)

    private fun tile(n: Int) = ShelfEntry.File(
        MediaItem(
            chatId = -5L, messageId = n.toLong(), fileId = n, title = name(n), sizeBytes = 1_000_000_000, durationSec = 5_000,
            mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1_000, fileName = "${name(n)}.mp4",
        ),
    )

    private fun row(chat: Long, vararg tiles: Int) = HomeRow.Chat(chat, "Chat $chat", tiles.map(::tile), loaded = true)

    private val rows = mutableStateOf(listOf(row(-5L, 1, 2, 3), row(-6L, 11, 12)))

    private fun show() {
        FormFactor.override(true)
        Motion.reduced = true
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
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    HomePane(
                        rows = rows.value,
                        watch = SeriesWatch(point = { null }, finished = { false }),
                        art = emptyMap(),
                        chatTitle = { "Films" },
                        start = 48.dp, end = 48.dp, bottom = 0.dp,
                        onRowShown = {}, onArtWanted = {}, onResume = {}, onPlay = { _, _ -> },
                        onHoldMedia = { _, _ -> }, onSeeContinue = {}, onOpenChat = {},
                        carouselOn = false,
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.waitUntil(5_000) { rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
    }

    private fun press(key: Key) {
        rule.onRoot().performKeyInput { pressKey(key) }
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
    }

    private fun rebuild(vararg next: HomeRow.Chat) {
        rule.runOnIdle { rows.value = next.toList() }
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
    }

    private fun assertFocused(clip: Int) {
        val focused = rule.onAllNodes(isFocused()).fetchSemanticsNodes().map { it.config.toString() }
        assertTrue("expected ${name(clip)} focused, got $focused", rule.onAllNodes(isFocused() and hasText(name(clip), substring = true)).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `the focused tile leaves, then the last of a row, then the row`() {
        show()
        // The first press wakes the remote onto the first tile, the second moves along.
        press(Key.DirectionRight)
        assertFocused(1)
        press(Key.DirectionRight)
        assertFocused(2)
        rebuild(row(-5L, 1, 3), row(-6L, 11, 12))
        assertFocused(3)
        rebuild(row(-5L, 1), row(-6L, 11, 12))
        assertFocused(1)
        rebuild(row(-6L, 11, 12))
        assertFocused(11)
    }
}
