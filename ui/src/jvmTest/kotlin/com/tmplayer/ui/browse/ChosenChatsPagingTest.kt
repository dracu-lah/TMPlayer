package com.tmplayer.ui.browse

import com.tmplayer.data.AddedChat
import com.tmplayer.data.AddedChoice
import com.tmplayer.data.AddedMode
import com.tmplayer.data.AllChatsCursor
import com.tmplayer.data.AllChatsPage
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SearchFilters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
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

/** The search of chosen chats reads each chat on to its end, a page at a time, once every chat has had its first. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChosenChatsPagingTest {

    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    /** Every chat holds [pages] pages of one video each. */
    private class Chats(val pages: Int = 3, val empty: Int = 0) : VideoSearchSource {
        /** Each request: the chat and which of its pages, from 0. */
        val asked = mutableListOf<Pair<Long, Int>>()

        /** Requests refused once. */
        val failing = mutableSetOf<Pair<Long, Int>>()

        override val readsChatsOneByOne = true

        override suspend fun page(query: String, cursor: AllChatsCursor, filters: SearchFilters): AllChatsPage = error("chats are streamed")

        override suspend fun chatPage(query: String, chatId: Long, filters: SearchFilters, from: MediaCursors): AllChatsPage {
            val page = from.video.toInt()
            asked += chatId to page
            if (failing.remove(chatId to page)) throw java.io.IOException("refused")
            val id = chatId * 100 + page
            val items = if (page < empty) emptyList() else listOf(
                MediaItem(
                    chatId = chatId, messageId = id, fileId = id.toInt(), title = "Harbour $id",
                    sizeBytes = 900L * 1024 * 1024 + id * 1_000_000, durationSec = 1_000 + id.toInt(), mimeType = "video/mp4",
                    thumbnailFileId = 0, miniThumbnail = null, date = id.toInt(), fileName = "Harbour $id.mp4",
                ),
            )
            return AllChatsPage(items, AllChatsCursor(), next = if (page + 1 < pages) MediaCursors(video = page + 1L) else null)
        }
    }

    /** The test's own: [ChatGate.browsing] is worked out on a real thread virtual time cannot wait for. */
    private val gate = MutableStateFlow<Set<Long>?>(null)

    private fun model(source: Chats, chats: Int) = GlobalSearchViewModel(
        source,
        known = { emptyList() },
        work = dispatcher,
        settleMs = 0,
        choice = MutableStateFlow(AddedChoice(AddedMode.Picked, (1..chats).map { AddedChat(it.toLong(), "chat $it") })),
        gate = gate,
    )

    private fun GlobalSearchViewModel.listed() = state.value.shown.flatMap { it.copies }.map { it.messageId }

    private fun TestScope.scrollToEnd(model: GlobalSearchViewModel) {
        var scrolls = 0
        while (!model.state.value.endReached && scrolls++ < 500) {
            model.loadMore()
            advanceUntilIdle()
        }
    }

    @Test
    fun `no chat's second page is read before every chat's first, three chats a scroll`() = runTest(dispatcher) {
        val source = Chats()
        val model = model(source, 40)
        model.type("harbour")
        advanceUntilIdle()
        while (source.asked.size < 40) {
            model.loadMore()
            advanceUntilIdle()
        }
        assertTrue(source.asked.take(40).all { it.second == 0 })
        model.loadMore()
        advanceUntilIdle()
        assertEquals(source.asked.take(3).map { it.first to 1 }.toSet(), source.asked.drop(40).toSet())
        assertEquals(43, source.asked.size)
        scrollToEnd(model)
        assertEquals(120, source.asked.size)
        assertEquals(120, source.asked.toSet().size)
        assertEquals(120, model.listed().toSet().size)
        assertEquals(40, model.state.value.chatsRead)
    }

    @Test
    fun `a chat that failed on a further page is asked for that page by Try again`() = runTest(dispatcher) {
        val source = Chats()
        source.failing += 2L to 1
        val model = model(source, 3)
        model.type("harbour")
        advanceUntilIdle()
        scrollToEnd(model)
        assertTrue(model.state.value.partial)
        assertEquals("not asked again by scrolling", 1, source.asked.count { it == 2L to 1 })
        model.retry()
        advanceUntilIdle()
        assertFalse(model.state.value.partial)
        assertFalse(model.state.value.endReached)
        scrollToEnd(model)
        assertEquals("the first page is not read again", 1, source.asked.count { it == 2L to 0 })
        assertEquals(9, model.listed().toSet().size)
        assertEquals(3, model.state.value.chatsRead)
    }

    @Test
    fun `a chat locked between pages is not read on`() = runTest(dispatcher) {
        val source = Chats()
        val model = model(source, 3)
        model.type("harbour")
        advanceUntilIdle()
        gate.value = setOf(1L, 2L)
        advanceUntilIdle()
        source.asked.clear()
        scrollToEnd(model)
        assertTrue(source.asked.none { it.first == 3L && it.second > 0 })
        assertTrue(model.listed().none { it / 100 == 3L })
    }

    @Test
    fun `the typed words are read on where another spelling answered their empty first page`() = runTest(dispatcher) {
        val source = object : VideoSearchSource {
            override val readsChatsOneByOne = true

            override suspend fun page(query: String, cursor: AllChatsCursor, filters: SearchFilters): AllChatsPage = error("chats are streamed")

            override suspend fun chatPage(query: String, chatId: Long, filters: SearchFilters, from: MediaCursors): AllChatsPage {
                fun found(id: Long, name: String) = listOf(
                    MediaItem(
                        chatId = chatId, messageId = id, fileId = id.toInt(), title = name,
                        sizeBytes = 900L * 1024 * 1024 + id * 1_000_000, durationSec = 1_000 + id.toInt(), mimeType = "video/mp4",
                        thumbnailFileId = 0, miniThumbnail = null, date = id.toInt(), fileName = "$name.mp4",
                    ),
                )
                if (query != "harbour notes") return AllChatsPage(found(1, "Harbour Notes short"), AllChatsCursor())
                return if (from.video == 0L) AllChatsPage(emptyList(), AllChatsCursor(), next = MediaCursors(video = 1))
                else AllChatsPage(found(2, "Harbour Notes long"), AllChatsCursor())
            }
        }
        val model = GlobalSearchViewModel(
            source, known = { emptyList() }, work = dispatcher, settleMs = 0,
            choice = MutableStateFlow(AddedChoice(AddedMode.Picked, listOf(AddedChat(1L, "chat 1")))),
        )
        model.type("harbour notes")
        advanceUntilIdle()
        scrollToEnd(model)
        assertEquals(setOf(1L, 2L), model.listed().toSet())
    }

    @Test
    fun `pages with nothing to list are read on until something is`() = runTest(dispatcher) {
        val source = Chats(pages = 4, empty = 2)
        val model = model(source, 2)
        model.type("harbour")
        advanceUntilIdle()
        assertTrue(model.listed().isNotEmpty())
        scrollToEnd(model)
        assertEquals(4, model.listed().toSet().size)
    }
}
