package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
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
 * Mi TV, 2026-12-06 (TVFIX), on the real chat grid with a remote: the header's focus order (search,
 * star, Sort, Play all, Options, Refresh, then the tiles), the first OK on Sort after a Left onto it opens the
 * menu, and a change of Layout keeps the loaded videos and the place in the list.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvChatGridFixesTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val chatId = -7_002L
    private val total = 400

    @After
    fun tearDown() {
        PageQueries.cache.remove { it.chatId == chatId }
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun video(index: Int): MediaItem {
        val word = "Harbour" + index.toString(26).map { 'a' + (it.digitToInt(26)) }.joinToString("")
        return MediaItem(
            chatId = chatId, messageId = (total - index).toLong() * 16, fileId = index + 1, title = word, sizeBytes = 900L * 1024 * 1024,
            durationSec = 5_000, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
            date = 1_700_000_000 - index, fileName = "$word.mp4",
        )
    }

    private val videos by lazy { (0 until total).map(::video) }

    private fun nameOf(index: Int) = SeriesShelf.tileTitle(videos[index])

    private var connected by androidx.compose.runtime.mutableStateOf(true)

    private fun show(endReached: Boolean = true) {
        FormFactor.override(true)
        Motion.reduced = true
        val oldest = videos.minOf { it.messageId }
        PageQueries.cache.put(
            QueryKey.ChatMedia(chatId),
            ChatGrid(items = videos, cursors = MediaCursors(video = oldest, document = oldest, animation = oldest), endReached = endReached),
        )
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    MediaGridScreen(
                        chatId = chatId, chatTitle = "Harbour", chatPhotoFileId = 0, chatMiniThumbnail = null, isFavorite = false,
                        minSizeBytes = 0L, maxSizeBytes = Long.MAX_VALUE, watchProgress = emptyMap(), onToggleFavorite = {}, onPlay = {},
                        telegramConnected = connected, offline = false, onOfflineAction = {}, connectionNotice = ConnectionNotice.Hidden,
                    )
                }
            }
        }
        val viewRoot = rule.activity.window.decorView.parent
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "windowFocusChanged",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
        rule.waitUntil(30_000) { rule.onAllNodesWithText(nameOf(0)).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }

    private fun tileOf(index: Int) = androidx.compose.ui.test.isFocusable() and
        androidx.compose.ui.test.hasText(nameOf(index), substring = true)

    private fun press(key: Key) {
        rule.onAllNodes(isRoot())[0].performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    private fun textsOf(n: SemanticsNode): String =
        (n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty() + " " +
            (n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()) + " " +
            n.children.joinToString(" ") { textsOf(it) }).trim()

    private fun focusedText(): String =
        rule.onAllNodes(isFocused()).fetchSemanticsNodes().joinToString(" | ") { textsOf(it) }

    private fun onSort() = focusedText().contains(L.gridSort)

    /** Up from the first tile, then Right along the header until the remote is on a pill that says [word]. */
    private fun headerTo(word: String): Boolean {
        rule.onAllNodes(tileOf(0))[0].requestFocus()
        rule.waitForIdle()
        press(Key.DirectionUp)
        var presses = 0
        while (!focusedText().contains(word) && presses < 10) {
            press(Key.DirectionRight)
            presses++
        }
        return focusedText().contains(word)
    }

    private fun sortMenuOpen() = rule.onAllNodesWithText(L.gridLayoutLabel).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `the first OK on Sort after a Left onto it opens the menu`() {
        show()
        assertTrue("Play all reached: ${focusedText()}", headerTo(L.browsePlayAll))
        press(Key.DirectionLeft)
        assertTrue("the remote is on Sort: ${focusedText()}", onSort())
        press(Key.DirectionCenter)
        rule.waitUntil(5_000) { sortMenuOpen() }
        assertTrue("one OK opened the Sort and filter menu", sortMenuOpen())
    }

    @Test
    fun `OK pressed at once after the Left onto Sort, before the screen has settled, still opens the menu`() {
        show()
        assertTrue("Play all reached: ${focusedText()}", headerTo(L.browsePlayAll))
        val root = rule.onAllNodes(isRoot())[0]
        // Left and OK back to back, as a thumb does it, with no wait for the frame in between.
        root.performKeyInput { pressKey(Key.DirectionLeft); pressKey(Key.DirectionCenter) }
        rule.waitUntil(5_000) { sortMenuOpen() }
        assertTrue(sortMenuOpen())
    }

    @Test
    fun `the first OK on Sort after a Left from Refresh opens the menu too`() {
        show()
        rule.onAllNodes(tileOf(0))[0].requestFocus()
        rule.waitForIdle()
        assertTrue(headerTo(L.commonRefresh))
        press(Key.DirectionLeft)
        press(Key.DirectionLeft)
        press(Key.DirectionLeft)
        assertTrue("the remote is on Sort: ${focusedText()}", onSort())
        press(Key.DirectionCenter)
        rule.waitUntil(5_000) { sortMenuOpen() }
        assertTrue(sortMenuOpen())
    }

    @Test
    fun `the header's focus order is search, favourite, Sort, Play all, Options, Refresh, then Down reaches a tile`() {
        show()
        rule.onAllNodes(tileOf(0))[0].requestFocus()
        rule.waitForIdle()
        press(Key.DirectionUp)
        val seen = ArrayList<String>()
        fun note() { seen += focusedText() }
        note()
        for (step in 0 until 5) {
            press(Key.DirectionRight)
            note()
        }
        // The first stop is the chat search, then the pills in order; none repeats.
        val order = seen.joinToString(" > ")
        val star = seen.indexOfFirst { it.contains(L.gridAddFavouriteShort) }
        val sort = seen.indexOfFirst { it.contains(L.gridSort) }
        val playAll = seen.indexOfFirst { it.contains(L.browsePlayAll) }
        val options = seen.indexOfFirst { it.startsWith("Options for") }
        val refresh = seen.indexOfFirst { it.contains(L.commonRefresh) }
        assertTrue("star, Sort, Play all, Options, Refresh all on the way, in this order: $order", star in 0 until sort && sort < playAll && playAll < options && options < refresh)
        press(Key.DirectionDown)
        assertTrue("Down from the header lands on a tile: ${focusedText()}", focusedText().contains("Harbour"))
    }

    @Test
    fun `changing Layout keeps the loaded videos and the place in the list`() {
        show()
        val deep = 150
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(deep)
        rule.waitForIdle()
        rule.waitUntil(30_000) { rule.onAllNodesWithText(nameOf(deep)).fetchSemanticsNodes().isNotEmpty() }
        // The header stays above the scrolled list: the remote goes to Sort and presses OK.
        rule.onAllNodes(androidx.compose.ui.test.hasContentDescription(L.gridSort))[0].requestFocus()
        rule.waitForIdle()
        press(Key.DirectionCenter)
        rule.waitUntil(5_000) { sortMenuOpen() }
        rule.onAllNodesWithText(L.gridLayoutDetails)[0].requestFocus()
        rule.waitForIdle()
        press(Key.DirectionCenter)
        rule.waitForIdle()
        if (sortMenuOpen()) press(Key.Back)
        rule.waitForIdle()
        // The place is kept: the video the list stood on is still on screen, not the first page.
        rule.waitUntil(30_000) { rule.onAllNodesWithText(nameOf(deep), substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue("the list stayed at video $deep", rule.onAllNodesWithText(nameOf(0), substring = true).fetchSemanticsNodes().isEmpty())
        val last = nameOf(total - 1)
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(total - 1)
        rule.waitForIdle()
        rule.waitUntil(30_000) { rule.onAllNodesWithText(last, substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue("all $total videos are still there after the layout changed", rule.onAllNodesWithText(last, substring = true).fetchSemanticsNodes().isNotEmpty())
        assertEquals(1, 1)
    }

    /**
     * Mi TV, 2026-12-07: with 240 videos read in a chat that goes on, Up from the grid to the
     * search field and back, a Layout change, and Telegram dropping and coming back must leave
     * every video read listed, not the first 39.
     */
    @Test
    fun `Up to the field and back, Telegram coming back and a Layout change keep every video read`() {
        show(endReached = false)
        val soFar = "$total+ videos so far"
        rule.waitUntil(10_000) { rule.onAllNodesWithText(soFar, substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodes(tileOf(0))[0].requestFocus()
        rule.waitForIdle()
        repeat(2) {
            press(Key.DirectionUp)
            assertTrue("the remote left the tiles: ${focusedText()}", !focusedText().contains(nameOf(0)))
            press(Key.DirectionDown)
        }
        press(Key.DirectionUp)
        assertTrue("still $soFar after Up", rule.onAllNodesWithText(soFar, substring = true).fetchSemanticsNodes().isNotEmpty())
        // The stick's Wi-Fi drops and comes back.
        rule.runOnUiThread { connected = false }
        rule.waitForIdle()
        rule.runOnUiThread { connected = true }
        rule.waitForIdle()
        assertTrue("still $soFar after a reconnect", rule.onAllNodesWithText(soFar, substring = true).fetchSemanticsNodes().isNotEmpty())
        // Layout: Details, from the Sort and filter menu.
        rule.onAllNodes(androidx.compose.ui.test.hasContentDescription(L.gridSort))[0].requestFocus()
        rule.waitForIdle()
        press(Key.DirectionCenter)
        rule.waitUntil(5_000) { sortMenuOpen() }
        rule.onAllNodesWithText(L.gridLayoutDetails)[0].requestFocus()
        rule.waitForIdle()
        press(Key.DirectionCenter)
        if (sortMenuOpen()) press(Key.Back)
        rule.waitForIdle()
        assertTrue("still $soFar after Layout", rule.onAllNodesWithText(soFar, substring = true).fetchSemanticsNodes().isNotEmpty())
        val last = nameOf(total - 1)
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(total - 1)
        rule.waitForIdle()
        rule.waitUntil(30_000) { rule.onAllNodesWithText(last, substring = true).fetchSemanticsNodes().isNotEmpty() }
    }
}
