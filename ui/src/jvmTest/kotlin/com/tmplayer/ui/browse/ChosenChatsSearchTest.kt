package com.tmplayer.ui.browse

import androidx.lifecycle.viewModelScope
import com.tmplayer.data.AddedChat
import com.tmplayer.data.AddedChoice
import com.tmplayer.data.AddedMode
import com.tmplayer.data.AllChatsCursor
import com.tmplayer.data.AllChatsPage
import com.tmplayer.data.AllChatsSearch
import com.tmplayer.data.ChatGate
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SearchFilters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The search over CHOSEN chats (2026-12-06 report: "searching does not work in selected chats").
 * The source stands in for [com.tmplayer.data.ChatRepository.searchAddedChats]: a page is a window
 * of [AllChatsSearch.CHATS_PER_PAGE] chats and the cursor counts the chats read, so a page can be
 * empty while later chats hold the video.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChosenChatsSearchTest {

    private val dispatcher = StandardTestDispatcher()

    /** Closed at the end: an open search goes on listening for the lock into the next class. */
    private val opened = mutableListOf<GlobalSearchViewModel>()

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        ChatGate.set(null)
    }

    @After fun tearDown() {
        opened.forEach { it.viewModelScope.cancel() }
        Dispatchers.resetMain()
    }

    private fun video(chat: Long, id: Long, name: String) = MediaItem(
        chatId = chat, messageId = id, fileId = id.toInt(), title = name,
        sizeBytes = 900L * 1024 * 1024, durationSec = 5_000, mimeType = "video/mp4",
        thumbnailFileId = 0, miniThumbnail = null, date = id.toInt(), fileName = name,
    )

    private fun picked(count: Int) = MutableStateFlow(
        AddedChoice(AddedMode.Picked, (1..count).map { AddedChat(it.toLong(), "chat $it") }),
    )

    /** [count] chats read [AllChatsSearch.CHATS_PER_PAGE] at a time; [answer] gives what chat [chat] holds for the asked words. */
    private class Windows(
        val count: Int,
        val log: MutableList<Pair<String, Int>> = mutableListOf(),
        val failed: (Int) -> Int = { 0 },
        val answer: (query: String, chat: Long) -> List<MediaItem>,
    ) : VideoSearchSource {
        override suspend fun page(query: String, cursor: AllChatsCursor, filters: SearchFilters): AllChatsPage {
            log += query to cursor.chatsSearched
            val window = (1L..count).drop(cursor.chatsSearched).take(AllChatsSearch.CHATS_PER_PAGE)
            val reached = cursor.chatsSearched + window.size
            val finished = reached >= count
            return AllChatsPage(
                items = window.flatMap { answer(query, it) },
                cursor = cursor.copy(chatsSearched = reached, videoDone = finished, documentDone = finished),
                failedChats = failed(cursor.chatsSearched),
            )
        }
    }

    @Test
    fun `an empty window is not the end, paging goes on to the chat that has the video`() = runTest(dispatcher) {
        // 150 chosen chats, the only hit in chat 100: window 13 of 19.
        val source = Windows(150) { _, chat -> if (chat == 100L) listOf(video(chat, 7, "Harbour.Lights.2019.1080p.mkv")) else emptyList() }
        val model = GlobalSearchViewModel(source, known = { emptyList() }, work = dispatcher, settleMs = 0, choice = picked(150)).also { opened += it }
        model.type("harbour")
        advanceUntilIdle()
        val s = model.state.value
        assertEquals(listOf(7L), s.shown.map { it.lead.messageId })
        assertFalse(s.busy)
        assertNull(s.error)
    }

    @Test
    fun `a search that finds nothing reads every chosen chat once before it says Nothing found`() = runTest(dispatcher) {
        val source = Windows(18) { _, _ -> emptyList() }
        val model = GlobalSearchViewModel(source, known = { emptyList() }, work = dispatcher, settleMs = 0, choice = picked(18)).also { opened += it }
        model.type("harbour")
        advanceUntilIdle()
        val s = model.state.value
        assertTrue(s.shown.isEmpty())
        assertTrue(s.endReached)
        assertFalse(s.busy)
        assertEquals(listOf(0, 8, 16), source.log.filter { it.first == "harbour" }.map { it.second })
    }

    @Test
    fun `one chat of 1000 is found, and the first window is not asked over and over`() = runTest(dispatcher) {
        val source = Windows(1000) { _, chat -> if (chat == 1000L) listOf(video(chat, 9, "Harbour.Lights.2019.1080p.mkv")) else emptyList() }
        val model = GlobalSearchViewModel(source, known = { emptyList() }, work = dispatcher, settleMs = 0, choice = picked(1000)).also { opened += it }
        model.type("harbour")
        advanceUntilIdle()
        assertEquals(listOf(9L), model.state.value.shown.map { it.lead.messageId })
        // Each window once.
        assertEquals(source.log.map { it.second }.distinct().size, source.log.size)
    }

    @Test
    fun `several words reach release names in chats past the first window`() = runTest(dispatcher) {
        // Telegram finds the file only by the longest word, from chat 30 on: the first window found nothing for either spelling.
        val source = Windows(60) { query, chat ->
            if (chat == 30L && query == "harbour") listOf(video(chat, 5, "Harbour.Notes.S02E01.1080p.mkv")) else emptyList()
        }
        val model = GlobalSearchViewModel(source, known = { emptyList() }, work = dispatcher, settleMs = 0, choice = picked(60)).also { opened += it }
        model.type("harbour notes")
        advanceUntilIdle()
        assertEquals(listOf(5L), model.state.value.shown.map { it.lead.messageId })
    }

    @Test
    fun `words the fallback spelling matched but the whole query does not are screened out`() = runTest(dispatcher) {
        val source = Windows(20) { query, chat ->
            if (chat == 3L && query == "harbour") listOf(video(chat, 5, "Cooking.Pasta.2020.mkv")) else emptyList()
        }
        val model = GlobalSearchViewModel(source, known = { emptyList() }, work = dispatcher, settleMs = 0, choice = picked(20)).also { opened += it }
        model.type("harbour notes")
        advanceUntilIdle()
        assertTrue(model.state.value.shown.isEmpty())
        assertTrue(model.state.value.endReached)
    }

    @Test
    fun `chats that could not be searched are said, and the page that was read stands`() = runTest(dispatcher) {
        val source = Windows(20, failed = { if (it == 0) 2 else 0 }) { _, chat ->
            if (chat == 12L) listOf(video(chat, 3, "Harbour.Rain.2020.720p.mkv")) else emptyList()
        }
        val model = GlobalSearchViewModel(source, known = { emptyList() }, work = dispatcher, settleMs = 0, choice = picked(20)).also { opened += it }
        model.type("harbour")
        advanceUntilIdle()
        assertTrue(model.state.value.partial)
        assertEquals(listOf(3L), model.state.value.shown.map { it.lead.messageId })
    }

    @Test
    fun `a partial answer is not kept, so Try again asks again`() = runTest(dispatcher) {
        var failing = true
        val source = Windows(10, failed = { if (failing) 1 else 0 }) { _, _ -> emptyList() }
        val model = GlobalSearchViewModel(source, known = { emptyList() }, work = dispatcher, settleMs = 0, choice = picked(10)).also { opened += it }
        model.type("harbour")
        advanceUntilIdle()
        assertTrue(model.state.value.partial)
        failing = false
        val before = source.log.size
        model.retry()
        advanceUntilIdle()
        assertTrue(source.log.size > before)
        assertFalse(model.state.value.partial)
    }

    @Test
    fun `adding a chat while results are listed searches again with the new set`() = runTest(dispatcher) {
        val choice = picked(3)
        val source = Windows(3) { _, chat -> listOf(video(chat, chat, "Harbour.$chat.2019.mkv")) }
        val model = GlobalSearchViewModel(source, known = { emptyList() }, work = dispatcher, settleMs = 0, choice = choice).also { opened += it }
        model.type("harbour")
        advanceUntilIdle()
        val before = source.log.size
        choice.value = AddedChoice(AddedMode.Picked, (1..4).map { AddedChat(it.toLong(), "chat $it") })
        advanceUntilIdle()
        assertTrue("the new set asks again", source.log.size > before)
    }

    @Test
    fun `typing again drops the old query's pages`() = runTest(dispatcher) {
        val source = Windows(100) { query, chat ->
            if (chat == 90L && query == "harbour") listOf(video(chat, 1, "Harbour.mkv")) else emptyList()
        }
        val model = GlobalSearchViewModel(source, known = { emptyList() }, work = dispatcher, settleMs = 10, choice = picked(100)).also { opened += it }
        model.type("harbour")
        dispatcher.scheduler.advanceTimeBy(11)
        dispatcher.scheduler.runCurrent()
        model.type("sunrise")
        advanceUntilIdle()
        assertTrue(model.state.value.shown.isEmpty())
        assertEquals("sunrise", model.state.value.query.text)
    }
}
