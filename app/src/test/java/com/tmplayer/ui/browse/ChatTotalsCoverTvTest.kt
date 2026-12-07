package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import com.tmplayer.data.ChatGrid
import com.tmplayer.data.CoverSize
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaItem
import com.tmplayer.data.PageQueries
import com.tmplayer.data.QueryKey
import com.tmplayer.data.SeriesShelf
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.ConnectionNotice
import com.tmplayer.ui.theme.LocalCoverSize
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
 * The television's chat page (user, 2026-12-06), 6,000 videos from the kept listing, with the remote.
 *
 * - The header says how many videos the chat holds and how long they run ("6,000 videos, 8,333h 20m"),
 *   as text only: no new focus stop, the remote's way up from the first row is unchanged.
 * - The cover size sets the poster columns, and the remote walks the grid by them: Down from the
 *   first tile lands on the tile one row below, 7 across at Normal, 8 at Compact, 5 at Large; Right
 *   at the row's end goes on to the next row's start, and the focus ring and scale are the same as
 *   at every size.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class ChatTotalsCoverTvTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val chatId = -7_002L
    private val total = 6_000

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

    private fun show(cover: CoverSize) {
        FormFactor.override(true)
        Motion.reduced = true
        PageQueries.cache.put(QueryKey.ChatMedia(chatId), ChatGrid(items = videos, cursors = MediaCursors(), endReached = true))
        rule.setContent {
            TMPlayerTheme {
                CompositionLocalProvider(LocalCoverSize provides cover) {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        MediaGridScreen(
                            chatId = chatId, chatTitle = "Harbour", chatPhotoFileId = 0, chatMiniThumbnail = null, isFavorite = false,
                            minSizeBytes = 0L, maxSizeBytes = Long.MAX_VALUE, watchProgress = emptyMap(), onToggleFavorite = {}, onPlay = {},
                            telegramConnected = true, offline = false, onOfflineAction = {}, connectionNotice = ConnectionNotice.Hidden,
                        )
                    }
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

    private fun tileOf(index: Int) = isFocusable() and hasText(nameOf(index), substring = true)

    private fun press(key: Key) {
        rule.onAllNodes(isRoot())[0].performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    private fun textsOf(n: SemanticsNode): String =
        (n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty() + " " + n.children.joinToString(" ") { textsOf(it) }).trim()

    private fun focusedText(): String = rule.onAllNodes(isFocused()).fetchSemanticsNodes().joinToString(" | ") { textsOf(it) }

    @Test
    fun `the header says the count and length as text, with no focus stop of its own`() {
        show(CoverSize.Normal)
        val line = "6,000 videos, 8,333h 20m"
        rule.waitUntil(30_000) { rule.onAllNodes(hasText(line)).fetchSemanticsNodes().isNotEmpty() }
        assertEquals("the line is text only", 0, rule.onAllNodes(hasText(line) and isFocusable()).fetchSemanticsNodes().size)
        // The remote's way is as before: the first tile, then Up reaches a header button, never the line.
        rule.onAllNodes(tileOf(0))[0].requestFocus()
        rule.waitForIdle()
        press(Key.DirectionUp)
        assertTrue("Up lands on a header control, not the text: ${focusedText()}", !focusedText().contains("videos,"))
    }

    private fun columnsAt(cover: CoverSize): Int {
        show(cover)
        rule.onAllNodes(tileOf(0))[0].requestFocus()
        rule.waitForIdle()
        assertTrue("the first tile has the remote: ${focusedText()}", focusedText().contains(nameOf(0)))
        // Down from the first tile lands one row below it: its index is the column count.
        press(Key.DirectionDown)
        val below = (1..12).firstOrNull { focusedText().contains(nameOf(it)) }
        assertTrue("Down landed on a tile of the next row: ${focusedText()}", below != null)
        return below!!
    }

    @Test
    fun `Down walks the grid by the columns of the cover size, Normal`() = assertEquals(7, columnsAt(CoverSize.Normal))

    @Test
    fun `Down walks the grid by the columns of the cover size, Compact`() = assertEquals(8, columnsAt(CoverSize.Compact))

    @Test
    fun `Down walks the grid by the columns of the cover size, Large`() = assertEquals(5, columnsAt(CoverSize.Large))
}
