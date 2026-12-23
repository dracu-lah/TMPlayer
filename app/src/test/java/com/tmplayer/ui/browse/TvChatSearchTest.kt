package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import com.tmplayer.data.AllChatsCursor
import com.tmplayer.data.AllChatsPage
import com.tmplayer.data.MediaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FormFactor
import com.tmplayer.data.SettingsStore
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.UiState
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Typing in the television's Chats search (user, 2026-12-21): on the letter that matched no chat the
 * empty page's Search all chats took the remote, which closed the keyboard and lost the next letter.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-mdpi")
class TvChatSearchTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    private val chats = listOf(
        ChatSummary(id = -1, title = "Film Club", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel),
        ChatSummary(id = -2, title = "Weekend series", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Group),
    )

    private val nav = TouchNav(
        account = null, favoriteCount = 0, downloadCount = 0, updateVersion = null,
        onHome = {}, onChats = {}, onSearch = {}, onSettings = {},
        onFavourites = {}, onDownloads = {}, onHistory = {}, onUpdate = {},
        onSwitchOrAdd = {}, onSignOut = {},
    )

    private fun settings() = SettingsStore(rule.activity)

    @After
    fun tearDown() {
        runBlocking { settings().setChatFilter(ChatFilter.All.name) }
        FormFactor.override(false)
        Motion.reduced = false
    }

    private val video = MediaItem(
        chatId = -1, messageId = 1, fileId = 1, title = "Night.Train.2019.1080p.mkv", sizeBytes = 900_000_000,
        durationSec = 5_400, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1,
        fileName = "Night.Train.2019.1080p.mkv",
    )

    /** What was asked of Telegram. */
    private val asked = mutableListOf<String>()

    private fun open(found: List<MediaItem> = emptyList()) {
        runBlocking { settings().setChatFilter(ChatFilter.All.name) }
        FormFactor.override(true)
        Motion.reduced = true
        rule.setContent {
            TMPlayerTheme {
                // The app's own ground, so the pictures read as the television does.
                Box(Modifier.fillMaxSize().background(com.tmplayer.ui.theme.Tone.background)) {
                BrowseScreen(
                    state = UiState.Content(BrowseData(chats)),
                    favorites = emptySet(),
                    continueWatching = emptyList(),
                    onRetry = {},
                    onOpenChat = {},
                    onResumeMedia = {},
                    onOpenSettings = {},
                    tvNav = nav,
                    picked = BrowseSection.of(BrowseTab.Chats),
                    videoSearch = VideoSearchSource { query, _, _ ->
                        asked += query
                        AllChatsPage(found, AllChatsCursor(videoDone = true, documentDone = true))
                    },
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
        settle()
    }

    private fun settle() {
        repeat(4) { Thread.sleep(30); rule.waitForIdle() }
    }

    /** Past the pause after the last letter, when Telegram is asked, and its answer drawn. */
    private fun pause() {
        repeat(6) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
            settle()
        }
    }

    private fun type(text: String) {
        for (letter in text) {
            rule.onNode(hasSetTextAction()).performTextInput(letter.toString())
            settle()
        }
    }

    @Test
    fun `typing past the last match keeps the field and every letter`() {
        open()
        rule.onNodeWithText(L.searchAllChats).performClick()
        settle()
        type("filmxyz")
        pause()
        rule.onNodeWithText(L.searchAllChats).assertExists()
        rule.onNode(hasSetTextAction()).assertIsFocused()
        rule.onNode(hasSetTextAction()).assertTextContains("filmxyz")
    }

    @Test
    fun `the empty page's button is reached by pressing down from the field`() {
        open()
        rule.onNodeWithText(L.searchAllChats).performClick()
        settle()
        type("xyz")
        pause()
        repeat(2) {
            rule.onAllNodes(isRoot())[0].performKeyInput { pressKey(Key.DirectionDown) }
            settle()
        }
        rule.onNodeWithText(L.searchAllChats).assertIsFocused()
    }

    private fun videos() = rule.onAllNodes(hasTestTag(TV_CHATS_VIDEO_TAG)).fetchSemanticsNodes()

    private fun save(name: String) {
        val file = java.io.File("../build/device-test/review/$name").absoluteFile
        file.parentFile?.mkdirs()
        val bitmap = rule.onAllNodes(isRoot())[0].captureToImage().asAndroidBitmap()
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `with no chat found the videos stand there by themselves`() {
        open(listOf(video))
        rule.onNodeWithText(L.searchAllChats).performClick()
        settle()
        type("n")
        pause()
        assertTrue("one letter asks nothing", asked.isEmpty() && videos().isEmpty())
        type("ight train")
        pause()
        assertEquals("one card", 1, videos().size)
        rule.onNode(hasSetTextAction()).assertIsFocused()
        save("tv-chats-search-videos.png")
    }

    @Test
    fun `chats come first, then the videos`() {
        open(listOf(video.copy(title = "Film.Night.2019.mkv", fileName = "Film.Night.2019.mkv")))
        rule.onNodeWithText(L.searchAllChats).performClick()
        settle()
        type("film")
        pause()
        val chat = rule.onNodeWithText("Film Club").fetchSemanticsNode().boundsInRoot
        assertTrue("the video is under the chat", videos().single().boundsInRoot.top >= chat.bottom)
        save("tv-chats-search-both.png")
    }
}
