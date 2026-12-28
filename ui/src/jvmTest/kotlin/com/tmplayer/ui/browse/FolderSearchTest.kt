package com.tmplayer.ui.browse

import androidx.compose.runtime.snapshots.Snapshot
import com.tmplayer.data.AddedChoice
import com.tmplayer.data.AllChatsCursor
import com.tmplayer.data.AllChatsPage
import com.tmplayer.data.BookFolder
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.FolderBook
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SearchFilters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Search inside a folder: one search over the account kept to its chats, then the chats one by one. */
@OptIn(ExperimentalCoroutinesApi::class)
class FolderSearchTest {

    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private fun video(chat: Long) = MediaItem(
        chatId = chat, messageId = chat, fileId = chat.toInt(), title = "Harbour.$chat.mp4",
        sizeBytes = 900L * 1024 * 1024, durationSec = 5_000, mimeType = "video/mp4",
        thumbnailFileId = 0, miniThumbnail = null, date = chat.toInt(), fileName = "Harbour.$chat.mp4",
    )

    /** The account search knows chats 1 and 9; each chat alone holds its own video. */
    private class Source(val video: (Long) -> MediaItem) : VideoSearchSource {
        val asked = ArrayList<Long>()
        var archived = false

        override suspend fun page(query: String, cursor: AllChatsCursor, filters: SearchFilters) = error("the folder is searched")

        override suspend fun everyChatPage(query: String, cursor: AllChatsCursor, filters: SearchFilters): AllChatsPage {
            archived = filters.includeArchived
            return AllChatsPage(listOf(video(1), video(9)), AllChatsCursor(videoDone = true, documentDone = true))
        }

        override val readsChatsOneByOne: Boolean get() = true

        override suspend fun chatPage(query: String, chatId: Long, filters: SearchFilters, from: MediaCursors): AllChatsPage {
            asked += chatId
            return AllChatsPage(listOf(video(chatId)), AllChatsCursor())
        }
    }

    private val book = MutableStateFlow(FolderBook(listOf(BookFolder(ChatFolderSummary(2, "Recipes"), listOf(1L, 2L, 3L)))))

    private fun model(source: Source, gate: MutableStateFlow<Set<Long>?>) = GlobalSearchViewModel(
        source, known = { listOf(video(3), video(9)) }, work = dispatcher, settleMs = 0, gate = gate,
        wholeGate = MutableStateFlow(null), choice = MutableStateFlow(AddedChoice()), folderBook = book,
    )

    private fun GlobalSearchViewModel.chats() = state.value.shown.flatMap { it.copies }.map { it.chatId }.toSortedSet().toList()

    @Test
    fun `no hidden chat and no chat outside the folder is listed, counted or asked`() = runTest(dispatcher) {
        val source = Source(::video)
        // Chat 3 is in the folder and hidden by the kids lock.
        val model = model(source, MutableStateFlow(setOf(1L, 2L, 9L)))
        advanceUntilIdle()
        model.setFolder(2)
        model.type("harbour")
        advanceUntilIdle()
        assertEquals(listOf(1L), model.chats())
        assertTrue(source.archived)
        assertTrue(source.asked.isEmpty())
        assertTrue(model.state.value.folderRest)
        assertFalse(model.state.value.canSearchOthers)

        model.searchFolderRest()
        advanceUntilIdle()
        assertEquals(listOf(1L, 2L), source.asked.sorted())
        assertEquals(listOf(1L, 2L), model.chats())
        assertEquals(2, model.state.value.chatsTotal)
        assertFalse(model.state.value.folderRest)
    }

    @Test
    fun `a hidden folder is neither offered nor searched in`() = runTest(dispatcher) {
        val model = GlobalSearchViewModel(
            Source(::video), known = { emptyList() }, work = dispatcher, settleMs = 0, gate = MutableStateFlow(null),
            wholeGate = MutableStateFlow(null), choice = MutableStateFlow(AddedChoice()), folderBook = book,
            hiddenFolders = { setOf(2) },
        )
        advanceUntilIdle()
        model.setFolder(2)
        assertTrue(model.state.value.folders.isEmpty())
        assertEquals(null, model.state.value.folder)
    }

    @Test
    fun `a folder hidden in this app loses its chip, without being told anything else`() = runTest(dispatcher) {
        val model = model(Source(::video), MutableStateFlow(null))
        advanceUntilIdle()
        model.setFolder(2)
        assertEquals(listOf(2), model.state.value.folders.map { it.id })
        try {
            HiddenFolders.ids = setOf(2)
            Snapshot.sendApplyNotifications()
            advanceUntilIdle()
            assertTrue(model.state.value.folders.isEmpty())
            assertEquals(null, model.state.value.folder)
        } finally {
            HiddenFolders.ids = emptySet()
        }
    }

    @Test
    fun `a folder with no chat to show is not offered, and a deleted one lets the search go`() = runTest(dispatcher) {
        val model = model(Source(::video), MutableStateFlow(setOf(9L)))
        advanceUntilIdle()
        assertTrue(model.state.value.folders.isEmpty())

        val open = model(Source(::video), MutableStateFlow(null))
        advanceUntilIdle()
        open.setFolder(2)
        assertEquals("Recipes", open.state.value.folder?.title)
        book.value = FolderBook()
        advanceUntilIdle()
        assertEquals(null, open.state.value.folder)
    }
}
