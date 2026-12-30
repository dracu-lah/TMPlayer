package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Accounts
import com.tmplayer.data.AddedChat
import com.tmplayer.data.AddedChats
import com.tmplayer.data.AddedChoice
import com.tmplayer.data.AddedMode
import com.tmplayer.data.BookFolder
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.ChatGate
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.FolderBook
import com.tmplayer.data.FolderBooks
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaPage
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.WatchedStore
import com.tmplayer.i18n.L
import com.tmplayer.ui.browse.AddChatsRequest
import com.tmplayer.ui.browse.ChatListViewModel
import com.tmplayer.ui.browse.FolderSource
import com.tmplayer.ui.browse.FolderViewModel
import com.tmplayer.ui.theme.TmMaterialTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files

/** Choose chats from a folder's page: the picker asks for the PIN, so the page does not ask as well. */
@OptIn(ExperimentalTestApi::class)
class FolderChooseChatsPinTest {

    private val settings = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-folder-pin").resolve(SettingsStore.FILE_NAME).toFile()),
    )

    private val source = object : FolderSource {
        override val book = MutableStateFlow(FolderBook(listOf(BookFolder(ChatFolderSummary(5, "Recipes", ""), listOf(1L)))))
        override val gate = MutableStateFlow<Set<Long>?>(setOf(1L))
        override val sizes: Flow<Pair<Long, Long>> = MutableStateFlow(0L to Long.MAX_VALUE)
        override suspend fun page(chatId: Long, cursors: MediaCursors) =
            MediaPage(emptyList(), MediaCursors(videoDone = true, documentDone = true, animationDone = true), true)

        override suspend fun names(ids: List<Long>) = ids.associateWith { "Sample kitchen" }
    }

    @Test
    fun `one pad, not two`() = runComposeUiTest {
        runBlocking {
            settings.setPin("1234")
            settings.setKidsLock(true)
        }
        ChatGate.set(setOf(1L))
        val _ = AddChatsRequest.take()
        try {
            val shell = ShellState(
                settings,
                object : DownloadRunner {
                    override fun download(request: DownloadRequest) = Unit
                    override fun cancel(fileId: Int) = Unit
                    override fun pause(fileId: Int) = Unit
                },
                WatchedStore(WatchedStore.openDataStore(Files.createTempDirectory("tm-folder-pin-watched").resolve(WatchedStore.FILE_NAME).toFile())),
            )
            shell.chooseChatsAllowed = true
            val chats = ChatListViewModel(settings)
            val model = FolderViewModel(5, source)
            setContent {
                TmMaterialTheme(dark = true) { Box(Modifier.size(1200.dp, 800.dp)) { FolderRoute(shell, chats, model) } }
            }
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithContentDescription(L.commonMore).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithContentDescription(L.commonMore).performClick()
            waitForIdle()
            onNodeWithText(L.pickerChooseChats).performClick()
            waitUntil(timeoutMillis = 10_000) { AddChatsRequest.pending.value }
            waitForIdle()
            onNodeWithText(L.lockEnterForSettings).assertDoesNotExist()
            assertEquals(true, AddChatsRequest.pending.value)
        } finally {
            val _ = AddChatsRequest.take()
            ChatGate.set(null)
        }
    }

    @Test
    fun `Add folder on the page asks for the PIN`() = runComposeUiTest {
        runBlocking { settings.setPin("1234") }
        ChatGate.set(null)
        AddedChats.set(AddedChoice(AddedMode.Picked, listOf(AddedChat(9L, "Other"))))
        FolderBooks.update(Accounts.stamp) { FolderBook(source.book.value.folders, 7) }
        try {
            val shell = ShellState(
                settings,
                object : DownloadRunner {
                    override fun download(request: DownloadRequest) = Unit
                    override fun cancel(fileId: Int) = Unit
                    override fun pause(fileId: Int) = Unit
                },
                WatchedStore(WatchedStore.openDataStore(Files.createTempDirectory("tm-folder-add-watched").resolve(WatchedStore.FILE_NAME).toFile())),
            )
            val chats = ChatListViewModel(settings)
            val model = FolderViewModel(5, source)
            setContent {
                TmMaterialTheme(dark = true) { Box(Modifier.size(1200.dp, 800.dp)) { FolderRoute(shell, chats, model) } }
            }
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(L.browseAddFolder).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithText(L.browseAddFolder).performClick()
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(L.lockEnterPin).fetchSemanticsNodes().isNotEmpty() }
            assertEquals(emptyList<Any>(), runBlocking { settings.addedChats.first().folders })
        } finally {
            FolderBooks.clear()
            AddedChats.set(AddedChoice())
        }
    }
}
