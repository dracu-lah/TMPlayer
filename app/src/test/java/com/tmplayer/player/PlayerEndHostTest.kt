package com.tmplayer.player

import android.os.Looper
import android.widget.FrameLayout
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.fragment.app.FragmentActivity
import com.tmplayer.R
import com.tmplayer.data.EndScreenRows
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.ui.DrainMainLooperRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

/**
 * The screen after the last video through the real [PlayerEndHost] on a television (HX107): the
 * remote's focus starts on Replay, Left and Right move between Replay and Back, Down goes to the
 * first card of the first row and Right along it, OK on a card plays it and OK on Replay replays;
 * with no other video only the card stands, and hiding it takes it off the screen.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlayerEndHostTest {

    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val rule = createEmptyComposeRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
    }

    private var next = 1L

    private fun video(name: String) = MediaItem(
        chatId = 7, messageId = next++, fileId = 0, title = name, sizeBytes = 1_000_000, durationSec = 2400,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1_000_000 - next.toInt(),
        fileName = "$name.mkv",
    )

    private val ended = video("Harbour.Notes.S02E09.1080p")
    private val more = listOf(video("Quiet.Harbour.2021.1080p"), video("Red.Lantern.2018.1080p"), video("Glass.Garden.2022.1080p"))
    private val recent = listOf(video("Blue.Ferry.2023.1080p"), video("Old.Coast.2015.1080p"))

    private val played = mutableListOf<String>()
    private var replays = 0
    private var backs = 0

    private fun idle() {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        repeat(40) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25))
            Thread.sleep(2)
        }
        rule.waitForIdle()
    }

    private fun leaveTouchMode(root: Any?) {
        ReflectionHelpers.callInstanceMethod<Any>(root, "ensureTouchMode", ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false))
        ReflectionHelpers.callInstanceMethod<Any>(root, "windowFocusChanged", ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true))
    }

    private fun open(rows: EndScreenRows.Rows): PlayerEndHost {
        FormFactor.override(true)
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        activity.setTheme(R.style.Theme_TMPlayer_Player)
        val root = android.view.LayoutInflater.from(activity).inflate(R.layout.activity_player, null) as FrameLayout
        activity.setContentView(root)
        val host = PlayerEndHost(root, tv = true, scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)) { rows }
        host.present(
            item = ended, episode = true, next = null, nextLabel = null,
            onReplay = { replays++ }, onBack = { backs++ }, onPlay = { played += it.id },
        )
        idle()
        leaveTouchMode(activity.window.decorView.parent)
        idle()
        return host
    }

    private fun press(key: Key) {
        rule.onNode(isFocused()).performKeyInput { pressKey(key) }
        idle()
    }

    private fun focusedHas(text: String) {
        rule.onNode(isFocused()).assert(hasText(text, substring = true) or hasAnyDescendant(hasText(text, substring = true)))
    }

    private fun waitFocused(text: String) {
        repeat(100) {
            idle()
            if (runCatching { focusedHas(text) }.isSuccess) return
        }
        focusedHas(text)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `a television starts on Replay, Down enters the first row, Right moves along it, OK plays the card`() {
        val host = open(EndScreenRows.Rows(more, recent))
        assertTrue(host.shown)
        rule.onNodeWithText("You finished S2 E9").assertExists()
        waitFocused("Replay")
        press(Key.DirectionRight)
        focusedHas("Back to the series")
        press(Key.DirectionLeft)
        focusedHas("Replay")
        press(Key.DirectionDown)
        focusedHas("Quiet Harbour")
        press(Key.DirectionRight)
        focusedHas("Red Lantern")
        press(Key.DirectionLeft)
        focusedHas("Quiet Harbour")
        // The second row is under the first: Down lands on its first card.
        press(Key.DirectionDown)
        focusedHas("Blue Ferry")
        press(Key.DirectionUp)
        focusedHas("Quiet Harbour")
        press(Key.Enter)
        assertEquals(listOf(more[0].id), played)
        assertEquals(0, backs)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `with Back focused Replay does not look focused too, and the sheet under the screen is covered whole`() {
        // Mi TV, 2026-12-07: Replay kept a light blue like the focused button's, and a ghost of the sheet's file name and
        // Watch again showed through the 95 per cent scrim.
        assertEquals("the scrim is opaque", 1f, PlayerEndHost.END_SCRIM.alpha)
        open(EndScreenRows.Rows())
        waitFocused("Replay")
        press(Key.DirectionRight)
        focusedHas("Back to the series")
        fun fill(tag: String): Int {
            val image = rule.onNode(androidx.compose.ui.test.hasTestTag(tag)).captureToImage().asAndroidBitmap()
            // Inside the button's padding, clear of its words and its edge.
            return image.getPixel((10 * image.density / 160f).toInt().coerceAtLeast(6), image.height / 2)
        }
        val back = fill(com.tmplayer.ui.player.PLAYER_END_BACK_TAG)
        val replay = fill(com.tmplayer.ui.player.PLAYER_END_REPLAY_TAG)
        fun channels(c: Int) = listOf(android.graphics.Color.red(c), android.graphics.Color.green(c), android.graphics.Color.blue(c))
        val apart = channels(back).zip(channels(replay)).sumOf { (a, b) -> kotlin.math.abs(a - b) }
        assertTrue("Replay at rest (#${Integer.toHexString(replay)}) is far from the focused Back (#${Integer.toHexString(back)})", apart > 120)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `a next episode answered late adds its button and Replay keeps the focus`() {
        val host = open(EndScreenRows.Rows())
        waitFocused("Replay")
        val late = video("Harbour.Notes.S02E10.1080p")
        host.offerNext(late, "S02E10")
        idle()
        rule.onNodeWithText("S02E10", substring = true).assertExists()
        focusedHas("Replay")
        press(Key.DirectionDown)
        focusedHas("S02E10")
        press(Key.Enter)
        assertEquals(listOf(late.id), played)
        assertEquals(0, replays)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `OK on Replay replays and with nothing else to offer only the card is there`() {
        val host = open(EndScreenRows.Rows())
        waitFocused("Replay")
        assertEquals(0, rule.onAllNodes(hasText("More from this chat")).fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodes(hasText("Recently added")).fetchSemanticsNodes().size)
        press(Key.Enter)
        assertEquals(1, replays)
        host.hide()
        assertFalse(host.shown)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `the D-pad stays on the end screen and never reaches the sheet's button under it`() {
        FormFactor.override(true)
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        activity.setTheme(R.style.Theme_TMPlayer_Player)
        val root = android.view.LayoutInflater.from(activity).inflate(R.layout.activity_player, null) as FrameLayout
        activity.setContentView(root)
        // The sheet as showFinished leaves it: visible, with its Watch again button focusable.
        val sheetButton = root.findViewById<android.widget.Button>(R.id.status_retry)
        root.findViewById<android.view.View>(R.id.status_overlay).visibility = android.view.View.VISIBLE
        sheetButton.visibility = android.view.View.VISIBLE
        sheetButton.isFocusable = true
        val host = PlayerEndHost(root, tv = true, scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)) { EndScreenRows.Rows() }
        host.present(
            item = ended, episode = true, next = null, nextLabel = null,
            onReplay = { replays++ }, onBack = { backs++ }, onPlay = { played += it.id },
        )
        idle()
        leaveTouchMode(activity.window.decorView.parent)
        idle()
        waitFocused("Replay")
        val focused = root.findFocus()
        assertTrue("the screen holds the focus, not the sheet", focused != null && focused !== sheetButton)
        for (direction in listOf(android.view.View.FOCUS_UP, android.view.View.FOCUS_LEFT, android.view.View.FOCUS_RIGHT, android.view.View.FOCUS_DOWN)) {
            // What the window does with a key Compose could not use: ask for the next view.
            assertEquals("no search leaves the screen ($direction)", null, host.view.focusSearch(focused, direction))
            val found = android.view.FocusFinder.getInstance().findNextFocus(root, focused, direction)
            assertFalse("the sheet's button is not a target ($direction)", found === sheetButton)
        }
        press(Key.DirectionUp)
        focusedHas("Replay")
        assertFalse(sheetButton.hasFocus())
        press(Key.Enter)
        assertEquals("OK ran Replay, not the sheet's button", 1, replays)
        host.hide()
        assertEquals(android.view.ViewGroup.FOCUS_BEFORE_DESCENDANTS, (root.findViewById<android.view.ViewGroup>(R.id.status_overlay)).descendantFocusability)
    }
}
