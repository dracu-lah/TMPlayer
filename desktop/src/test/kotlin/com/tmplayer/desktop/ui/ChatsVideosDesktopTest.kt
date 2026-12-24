package com.tmplayer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.input.key.Key
import com.tmplayer.data.AllChatsCursor
import com.tmplayer.data.AllChatsPage
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.WatchedStore
import com.tmplayer.ui.browse.ChatFilter
import com.tmplayer.ui.browse.GlobalSearchViewModel
import com.tmplayer.ui.browse.VideoSearchSource
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** CH-1 on the desktop: the Chats page's words list the chats, then the videos from Search's engine. */
@OptIn(ExperimentalTestApi::class)
class ChatsVideosDesktopTest {

    private val shell = ShellState(
        SettingsStore(SettingsStore.openDataStore(Files.createTempDirectory("tm-chats-videos").resolve(SettingsStore.FILE_NAME).toFile())),
        object : DownloadRunner {
            override fun download(request: DownloadRequest) = Unit
            override fun cancel(fileId: Int) = Unit
            override fun pause(fileId: Int) = Unit
        },
        WatchedStore(WatchedStore.openDataStore(Files.createTempDirectory("tm-chats-videos-watched").resolve(WatchedStore.FILE_NAME).toFile())),
        services = { error("not used by these pages") },
    )

    private val video = MediaItem(
        chatId = 1, messageId = 1, fileId = 1, title = "Night.Train.2019.1080p.mkv", sizeBytes = 900L * 1024 * 1024,
        durationSec = 5_400, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1, fileName = "Night.Train.2019.1080p.mkv",
    )

    private val asked = mutableListOf<String>()

    private val model = GlobalSearchViewModel(
        VideoSearchSource { query, _, _ ->
            asked += query
            AllChatsPage(listOf(video), AllChatsCursor(videoDone = true, documentDone = true))
        },
        known = { emptyList() },
        settleMs = 0,
        topicSource = null,
        titleSource = null,
    )

    private val chats = listOf(ChatSummary(id = 1, title = "Night owls", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel))

    private fun page(query: String, listed: List<ChatSummary>, picture: String, filter: ChatFilter = ChatFilter.All, check: androidx.compose.ui.test.ComposeUiTest.() -> Unit) = runComposeUiTest {
        setContent {
            TmMaterialTheme(dark = true) {
                Box(Modifier.size(900.dp, 500.dp).background(com.tmplayer.ui.theme.Tone.background)) {
                    val list = remember { LazyListState() }
                    val nav = rememberKeyboardNav(remember(list) { ListSurface(list) })
                    val foot = desktopChatsVideoRows(shell, model, query, filter, listed, onOpenSeries = {})
                    ChatList(listed, emptySet(), list, nav, onOpen = {}, onStar = {}, foot = foot)
                }
            }
        }
        waitForIdle()
        check()
        val out = java.io.File("build/desktop-shots").apply { mkdirs() }
        javax.imageio.ImageIO.write(onAllNodes(androidx.compose.ui.test.isRoot())[0].captureToImage().toAwtImage(), "png", out.resolve(picture))
    }

    @Test
    fun `chats come first, then the videos`() = page("night", chats, "desktop-chats-search-both.png") {
        waitUntil(timeoutMillis = 5_000) { model.state.value.groups.size == 1 && !model.state.value.busy }
        onNodeWithText("Night owls").assertExists()
        onNodeWithTag(CHATS_VIDEO_TAG).assertExists()
    }

    @Test
    fun `the Unread chip keeps the videos to the unread chats`() {
        page("night", chats, "desktop-chats-search-unread-none.png", ChatFilter.Unread) {
            waitUntil(timeoutMillis = 5_000) { model.state.value.groups.size == 1 && !model.state.value.busy }
            onAllNodesWithTag(CHATS_VIDEO_TAG).assertCountEquals(0)
        }
        page("night", chats.map { it.copy(unreadCount = 2) }, "desktop-chats-search-unread.png", ChatFilter.Unread) {
            waitUntil(timeoutMillis = 5_000) { model.state.value.groups.size == 1 && !model.state.value.busy }
            onNodeWithTag(CHATS_VIDEO_TAG).assertExists()
        }
    }

    @Test
    fun `down goes on from the last chat into the videos and up comes back`() = page("night", chats, "desktop-chats-search-arrows.png") {
        waitUntil(timeoutMillis = 5_000) { model.state.value.groups.size == 1 && !model.state.value.busy }
        onNodeWithText("Night owls").requestFocus()
        onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
        onNodeWithTag(CHATS_VIDEO_TAG).assertIsFocused()
        onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) } // the last one: it stays
        onNodeWithTag(CHATS_VIDEO_TAG).assertIsFocused()
        onNode(isFocused()).performKeyInput { pressKey(Key.DirectionUp) }
        onNodeWithText("Night owls").assertIsFocused()
    }

    @Test
    fun `with no chat found the videos stand there, and one letter asks nothing`() {
        page("n", emptyList(), "desktop-chats-search-one-letter.png") { assertTrue(asked.isEmpty()) }
        page("night train", emptyList(), "desktop-chats-search.png") {
            waitUntil(timeoutMillis = 5_000) { model.state.value.groups.size == 1 && !model.state.value.busy }
            onNodeWithTag(CHATS_VIDEO_TAG).assertExists()
        }
        // The words as typed, then the engine's own other spellings of them; never the one letter.
        assertEquals("night train", asked.first())
        assertTrue(asked.toString(), "n" !in asked)
    }
    @Test
    fun `a right click on a video opens its menu, not its page`() = page("night", chats, "desktop-chats-search-menu.png") {
        waitUntil(timeoutMillis = 5_000) { model.state.value.groups.size == 1 && !model.state.value.busy }
        onNodeWithTag(CHATS_VIDEO_TAG).performMouseInput { rightClick() }
        waitForIdle()
        assertEquals(null, shell.detail)
        onNodeWithText(com.tmplayer.i18n.L.detailOpenDetails).assertExists()
    }

}
