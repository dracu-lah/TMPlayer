package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import com.tmplayer.data.ChatGrid
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaItem
import com.tmplayer.data.PageQueries
import com.tmplayer.data.QueryKey
import com.tmplayer.data.SeriesShelf
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.ConnectionNotice
import com.tmplayer.ui.components.holdKeys
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** UX-A on the real video grid: a hold on a phone ticks, a remote's menu has Select, and Menu never presses. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xhdpi")
class SelectManyTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val chatId = -7_101L

    @After
    fun tearDown() {
        PageQueries.cache.remove { it.chatId == chatId }
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun video(index: Int, saved: Boolean): MediaItem {
        val word = "Harbour" + index.toString(26).map { 'a' + (it.digitToInt(26)) }.joinToString("")
        return MediaItem(
            chatId = chatId, messageId = (10_000 - index).toLong() * 16, fileId = index + 1, title = word, sizeBytes = 900L * 1024 * 1024,
            durationSec = 5_000, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
            date = 1_700_000_000 - index, fileName = "$word.mp4", canBeSaved = saved,
        )
    }

    private fun show(total: Int = 8, saved: Boolean = true, tv: Boolean = false): String {
        val videos = (0 until total).map { video(it, saved) }
        FormFactor.override(tv)
        Motion.reduced = true
        PageQueries.cache.put(QueryKey.ChatMedia(chatId), ChatGrid(items = videos, cursors = MediaCursors(), endReached = true))
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    MediaGridScreen(
                        chatId = chatId, chatTitle = "Harbour", chatPhotoFileId = 0, chatMiniThumbnail = null, isFavorite = false,
                        minSizeBytes = 0L, maxSizeBytes = Long.MAX_VALUE, watchProgress = emptyMap(), onToggleFavorite = {}, onPlay = {},
                        telegramConnected = true, offline = false, onOfflineAction = {}, connectionNotice = ConnectionNotice.Hidden,
                    )
                }
            }
        }
        val first = SeriesShelf.tileTitle(videos[0])
        rule.waitUntil(30_000) { rule.onAllNodes(hasText(first, substring = true)).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
        return first
    }

    /** A remote's window: out of touch mode, so tiles take the focus. */
    private fun remote(window: android.view.Window = rule.activity.window) {
        val viewRoot = window.decorView.parent
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "windowFocusChanged",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
        rule.waitForIdle()
    }

    private fun count(matcher: androidx.compose.ui.test.SemanticsMatcher) = rule.onAllNodes(matcher).fetchSemanticsNodes().size

    private fun hold(name: String) {
        rule.onAllNodes(hasText(name, substring = true))[0].performTouchInput { longClick() }
        rule.waitForIdle()
    }

    private val download get() = hasText(L.gridDownloadSelected) or hasContentDescription(L.gridDownloadSelected)

    @Test
    fun `a hold on a phone ticks the card and opens the bar, with no menu`() {
        val name = show()
        hold(name)
        assertEquals(1, count(hasText(L.gridSelectedCount(1))))
        assertEquals(1, count(download))
        assertEquals("the dots for the one ticked", 1, count(hasContentDescription(L.commonMoreOptions)))
        assertEquals(0, count(hasText(L.detailOpenDetails)))
    }

    private fun tap(name: String) {
        rule.onAllNodes(hasText(name, substring = true))[0].performClick()
        rule.waitForIdle()
    }

    private fun name(index: Int) = SeriesShelf.tileTitle(video(index, saved = true))

    @Test
    fun `a tap toggles and unticking the last one leaves`() {
        val first = show()
        hold(first)
        tap(name(1))
        assertEquals(1, count(hasText(L.gridSelectedCount(2))))
        tap(name(1))
        tap(first)
        assertEquals(0, count(download))
        assertEquals(0, count(hasText(L.gridSelectedCount(0))))
    }

    @Test
    fun `several ticked keep Mark as unwatched and Add to Watch later under the dots`() {
        hold(show())
        tap(name(1))
        assertEquals("no X for unwatched on the bar", 0, count(hasContentDescription(L.gridMarkUnwatched)))
        rule.onNode(hasContentDescription(L.commonMoreOptions)).performClick()
        rule.waitForIdle()
        assertEquals(1, count(hasText(L.gridMarkUnwatched)))
        assertEquals(1, count(hasText(L.detailWatchLaterAdd)))
    }

    @Test
    fun `TalkBack has More options on a card, and the hold is named Select`() {
        val first = show()
        val card = rule.onAllNodes(hasText(first, substring = true))[0].fetchSemanticsNode()
        assertEquals(L.browseSelect, card.config[SemanticsActions.OnLongClick].label)
        val more = card.config[SemanticsActions.CustomActions].single { it.label == L.commonMoreOptions }
        rule.runOnUiThread { more.action() }
        rule.waitForIdle()
        assertEquals("the menu, with nothing ticked", 1, count(hasText(L.detailOpenDetails)))
        assertEquals(0, count(download))
    }

    @Test
    fun `Mark as watched asks nothing on a phone, even for several`() {
        hold(show())
        tap(name(1))
        rule.onNode(hasContentDescription(L.gridMarkWatched)).performClick()
        rule.waitForIdle()
        assertEquals(0, count(hasText(L.gridMarkManyWatchedTitle(2))))
        assertEquals(0, count(download))
    }

    @Test
    fun `a chat that restricts saving ticks but offers no Download`() {
        hold(show(saved = false))
        assertEquals(1, count(hasText(L.gridSelectedCount(1))))
        assertEquals(0, count(download))
    }

    @Test
    fun `Select all takes three thousand videos`() {
        hold(show(total = 3_000))
        rule.onAllNodes(hasText(L.gridSelectAllShown(3_000)) or hasContentDescription(L.gridSelectAllShown(3_000)))[0].performClick()
        rule.waitForIdle()
        assertEquals(1, count(hasText(L.gridSelectedCount(3_000))))
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `held OK, then Select in the menu, opens the bar on a television and Back leaves it`() {
        val name = show(tv = true)
        remote()
        rule.onAllNodes(androidx.compose.ui.test.isFocusable() and hasText(name, substring = true))[0].requestFocus()
        rule.waitForIdle()
        fun press(key: Key) {
            rule.onAllNodes(isRoot()).let { roots -> roots[roots.fetchSemanticsNodes().lastIndex] }.performKeyInput { pressKey(key) }
            rule.waitForIdle()
        }
        // To the card: the one-time tip over it is a window of its own that takes no keys on a device.
        rule.onAllNodes(androidx.compose.ui.test.isFocused() and hasText(name, substring = true))[0].performKeyInput { pressKey(Key.Menu) }
        rule.waitForIdle()
        runCatching { rule.waitUntil(30_000) { count(hasText(L.browseSelect)) > 0 } }.onFailure {
            val roots = rule.onAllNodes(isRoot())
            throw AssertionError((0 until roots.fetchSemanticsNodes().size).joinToString("\n") { n -> "ROOT $n " + roots[n].printToString(12).lines().filter { "Text =" in it || "Focused = 'true'" in it }.joinToString(";") { l -> l.trim() } }, it)
        }
        // A device's touch mode is one for every window; here the menu's window has its own, and in
        // touch mode no row takes the focus, so the remote's first Down landed on Close.
        remote(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!)
        assertEquals("the remote starts on Play", 1, count(androidx.compose.ui.test.isFocused() and hasText(L.commonPlay)))
        // Play, Details, Select.
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        assertEquals(1, count(hasText(L.gridSelectedCount(1))))
        // A key sent to a Compose root never reaches the activity, which is where a device's Back goes.
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        assertEquals(0, count(hasText(L.gridSelectedCount(1))))
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `leaving Select by Cancel puts the remote back on its card and keeps the grid's place`() =
        leavesSelectOnItsCard { press ->
            rule.onAllNodes(hasText(L.commonCancel) or hasContentDescription(L.commonCancel))[0].requestFocus()
            press(Key.DirectionCenter)
        }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `leaving Select by Back leaves the remote on its card and keeps the grid's place`() =
        leavesSelectOnItsCard { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() } }

    private fun leavesSelectOnItsCard(leave: ((Key) -> Unit) -> Unit) {
        show(total = 40, tv = true)
        remote()
        // A card of the second row.
        val name = SeriesShelf.tileTitle(video(8, true))
        fun card() = rule.onAllNodes(androidx.compose.ui.test.isFocusable() and hasText(name, substring = true))[0]
        fun top() = card().fetchSemanticsNode().boundsInRoot.top
        card().requestFocus()
        rule.waitForIdle()
        val before = top()
        fun press(key: Key) {
            rule.onAllNodes(isRoot()).let { roots -> roots[roots.fetchSemanticsNodes().lastIndex] }.performKeyInput { pressKey(key) }
            rule.waitForIdle()
        }
        rule.onAllNodes(androidx.compose.ui.test.isFocused() and hasText(name, substring = true))[0].performKeyInput { pressKey(Key.Menu) }
        rule.waitForIdle()
        rule.waitUntil(30_000) { count(hasText(L.browseSelect)) > 0 }
        remote(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!)
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        assertEquals(1, count(hasText(L.gridSelectedCount(1))))
        // Ticking changes what a card does, not the card the remote is on.
        card().assertIsFocused()
        leave(::press)
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertEquals(0, count(hasText(L.gridSelectedCount(1))))
        card().assertIsFocused()
        assertEquals("the grid keeps its place", before, top(), 1f)
    }

    @Test
    fun `Menu and a held OK open the menu and never press the card`() {
        var pressed = 0
        var held = 0
        FormFactor.override(true)
        rule.setContent { Box(Modifier.size(100.dp).testTag("card").holdKeys { held++ }.clickable { pressed++ }) }
        remote()
        rule.onNodeWithTag("card").requestFocus()
        rule.onNodeWithTag("card").performKeyInput { pressKey(Key.Menu) }
        rule.waitForIdle()
        assertEquals(1, held)
        rule.onNodeWithTag("card").performKeyInput {
            keyDown(Key.DirectionCenter)
            advanceEventTime(1_000)
            keyUp(Key.DirectionCenter)
        }
        rule.waitForIdle()
        assertEquals(2, held)
        assertEquals(0, pressed)
    }

    @Test
    fun `every place that starts choosing is one a person can reach`() {
        val dir = File("src/main/java/com/tmplayer/ui/browse")
        val starting = dir.listFiles().orEmpty().filter { "selecting = true" in it.readText() }
        assertTrue(starting.isNotEmpty())
        for (file in starting) {
            // The function that sets it is called from a hold and from a menu's Select.
            assertTrue("${file.name}: a hold starts it", Regex("""(onHold|LongClick)[\s\S]{0,400}?startSelecting\(""").containsMatchIn(file.readText()))
            assertTrue("${file.name}: a menu starts it", Regex("""(onSelectVideos|MenuAction)[\s\S]{0,400}?startSelecting\(""").containsMatchIn(file.readText()))
        }
    }
}
