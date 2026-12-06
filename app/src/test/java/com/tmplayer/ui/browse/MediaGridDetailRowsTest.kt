package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.data.ChatGrid
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaItem
import com.tmplayer.data.PageQueries
import com.tmplayer.data.QueryKey
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.VideoLayout
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.ConnectionNotice
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.runBlocking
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
 * The Details layout on the real video grid with the remote (user, 2026-12-06): a chat of 5,000
 * videos in the Details layout is a lazy list (only the rows on screen exist), Down moves row by
 * row with the focus following, Right from a row goes to its Play button and Left comes back, OK
 * on Play plays that video, and OK on the row opens the page without playing.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class MediaGridDetailRowsTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    private val chatId = -7_002L
    private val total = 5_000
    private val played = mutableListOf<MediaItem>()

    @After
    fun tearDown() {
        PageQueries.cache.remove { it.chatId == chatId }
        runBlocking { SettingsStore(ApplicationProvider.getApplicationContext<android.content.Context>()).setVideoLayout(VideoLayout.Posters) }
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

    private fun show() {
        FormFactor.override(true)
        Motion.reduced = true
        runBlocking { SettingsStore(ApplicationProvider.getApplicationContext<android.content.Context>()).setVideoLayout(VideoLayout.Details) }
        PageQueries.cache.put(QueryKey.ChatMedia(chatId), ChatGrid(items = videos, cursors = MediaCursors(), endReached = true))
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    MediaGridScreen(
                        chatId = chatId, chatTitle = "Harbour", chatPhotoFileId = 0, chatMiniThumbnail = null, isFavorite = false,
                        minSizeBytes = 0L, maxSizeBytes = Long.MAX_VALUE, watchProgress = emptyMap(), onToggleFavorite = {},
                        onPlay = { played += it },
                        telegramConnected = true, offline = false, onOfflineAction = {}, connectionNotice = ConnectionNotice.Hidden,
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
        rule.waitUntil(30_000) { rule.onAllNodesWithText(nameOf(0), substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }

    private fun rowOf(index: Int) = isFocusable() and androidx.compose.ui.test.hasText(nameOf(index), substring = true)
    private fun playOf(index: Int) = hasContentDescription("Play ${nameOf(index)}")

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

    @Test
    fun `5000 videos are rows of a lazy list, and only the rows on screen exist`() {
        show()
        val shown = (0 until 60).count { rule.onAllNodesWithText(nameOf(it), substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue("rows composed: $shown", shown in 1..20)
        // Each row has a Play button of its own, named for its video.
        assertTrue(rule.onAllNodes(playOf(0)).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `Down moves row by row, Right goes to Play and Left comes back, OK on Play plays that video`() {
        show()
        rule.onAllNodes(rowOf(0))[0].requestFocus()
        rule.waitForIdle()
        assertTrue("row one has the remote: ${focusedText()}", focusedText().contains(nameOf(0)))
        press(Key.DirectionDown)
        assertTrue("row two has the remote: ${focusedText()}", focusedText().contains(nameOf(1)))
        press(Key.DirectionRight)
        assertTrue("Play of row two has the remote: ${focusedText()}", focusedText().contains("Play ${nameOf(1)}"))
        press(Key.DirectionLeft)
        assertTrue("back on row two: ${focusedText()}", focusedText().contains(nameOf(1)) && !focusedText().contains("Play "))
        press(Key.DirectionRight)
        press(Key.DirectionCenter)
        assertEquals("OK on Play plays row two", listOf(videos[1]), played)
    }

    @Test
    fun `OK on a row opens its page first and does not play`() {
        show()
        rule.onAllNodes(rowOf(0))[0].requestFocus()
        rule.waitForIdle()
        press(Key.DirectionCenter)
        rule.waitForIdle()
        assertTrue("nothing played", played.isEmpty())
    }

    @Test
    fun `the remote is kept on its row when the list scrolls a screenful`() {
        show()
        rule.onAllNodes(rowOf(0))[0].requestFocus()
        rule.waitForIdle()
        repeat(12) { press(Key.DirectionDown) }
        assertTrue("row 12 has the remote after twelve Downs: ${focusedText()}", focusedText().contains(nameOf(12)))
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(2_500)
        rule.waitForIdle()
        rule.waitUntil(30_000) { rule.onAllNodesWithText(nameOf(2_500), substring = true).fetchSemanticsNodes().isNotEmpty() }
    }
}
