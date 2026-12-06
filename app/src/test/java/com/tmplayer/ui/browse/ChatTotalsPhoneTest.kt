package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.tmplayer.data.ChatGrid
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaItem
import com.tmplayer.data.PageQueries
import com.tmplayer.data.QueryKey
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.ConnectionNotice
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
 * The count and length line at the head of a phone's and a tablet's chat grid (user, 2026-12-06):
 * shown at 360 and 393 dp wide, on a tablet, and at font scale 1.3, inside the screen's width, and
 * a chat with no videos has none.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatTotalsPhoneTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val chatId = -7_003L

    @After
    fun tearDown() {
        PageQueries.cache.remove { it.chatId == chatId }
        FormFactor.override(false)
    }

    private fun video(index: Int) = MediaItem(
        chatId = chatId, messageId = index * 16L, fileId = index + 1, title = "Clip$index", sizeBytes = 900L * 1024 * 1024,
        durationSec = 5_400, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
        date = 1_700_000_000 - index, fileName = "Clip$index.mp4",
    )

    private fun show(count: Int) {
        FormFactor.override(false)
        PageQueries.cache.put(QueryKey.ChatMedia(chatId), ChatGrid(items = (1..count).map(::video), cursors = MediaCursors(), endReached = true))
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
        rule.waitForIdle()
    }

    private fun checkLine(count: Int, line: String) {
        show(count)
        rule.waitUntil(30_000) { rule.onAllNodes(hasText(line)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(line).assertIsDisplayed()
        val screenWidth = rule.activity.resources.displayMetrics.let { it.widthPixels / it.density }
        val bounds = rule.onNodeWithText(line).getBoundsInRoot()
        assertTrue("the line stays inside the screen: ${bounds.right} of $screenWidth dp", bounds.left >= 0.dp && bounds.right.value <= screenWidth + 0.5f)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h780dp-port-night-xhdpi")
    fun phone360() = checkLine(40, "40 videos, 60h 00m")

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h851dp-port-night-xhdpi")
    fun phone393() = checkLine(1, "1 video, 1h 30m")

    @Test
    @Config(sdk = [35], qualifiers = "w800dp-h1280dp-port-night-xhdpi")
    fun tablet() = checkLine(12, "12 videos, 18h 00m")

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h780dp-port-night-xhdpi", fontScale = 1.3f)
    fun phoneFontScale13() = checkLine(40, "40 videos, 60h 00m")

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h780dp-port-night-xhdpi")
    fun anEmptyChatHasNoLine() {
        show(0)
        rule.waitForIdle()
        assertTrue(rule.onAllNodesWithText("0 videos", substring = true).fetchSemanticsNodes().isEmpty())
    }
}
