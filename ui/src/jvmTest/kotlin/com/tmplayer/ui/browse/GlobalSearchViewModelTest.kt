package com.tmplayer.ui.browse

import androidx.lifecycle.viewModelScope
import com.tmplayer.data.AddedChats
import com.tmplayer.data.AddedChoice
import com.tmplayer.data.AllChatsCursor
import com.tmplayer.data.AllChatsPage
import com.tmplayer.data.ChatGate
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MessageLookup
import com.tmplayer.data.SearchChatType
import com.tmplayer.data.SearchFilters
import com.tmplayer.data.SearchQuality
import com.tmplayer.data.SearchSort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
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

@OptIn(ExperimentalCoroutinesApi::class)
class GlobalSearchViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    /** Closed at the end: an open search goes on listening for the lock into the next class. */
    private val opened = mutableListOf<GlobalSearchViewModel>()

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        // Process wide, and another test class may have left a choice of chats behind.
        AddedChats.set(AddedChoice())
        ChatGate.set(null)
    }

    @After fun tearDown() {
        opened.forEach { it.viewModelScope.cancel() }
        Dispatchers.resetMain()
    }

    private fun video(id: Long, name: String, chat: Long = id % 3 + 1) = MediaItem(
        chatId = chat,
        messageId = id,
        fileId = id.toInt(),
        title = name,
        sizeBytes = 900L * 1024 * 1024,
        durationSec = 5_000,
        mimeType = "video/mp4",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = id.toInt(),
        fileName = name,
    )

    private val done = AllChatsCursor(videoDone = true, documentDone = true)
    private val asked = mutableListOf<Pair<String, SearchFilters>>()

    /** Telegram as a fixture: three thin pages for "harbour", nothing for anything else. */
    private val source = VideoSearchSource { query, cursor, filters ->
        asked += query to filters
        when {
            query != "harbour" -> AllChatsPage(emptyList(), done)
            cursor.videoOffset.isEmpty() -> AllChatsPage(listOf(video(1, "Harbour.Lights.2019.1080p.mkv")), AllChatsCursor(videoOffset = "2", documentDone = true))
            cursor.videoOffset == "2" -> AllChatsPage(listOf(video(2, "Harbour.Rain.2020.720p.mkv")), AllChatsCursor(videoOffset = "3", documentDone = true))
            else -> AllChatsPage(listOf(video(3, "Harbour.Wind.2021.2160p.mkv")), AllChatsCursor(videoOffset = "4", documentDone = true))
        }
    }

    /** A card as the kept index makes it: no file until it is looked up. */
    private fun stub(id: Long, name: String, chat: Long = 1) = video(id, name, chat).copy(fileId = 0, canBeSaved = false)

    @Test
    fun `kept videos are listed at once, then looked up, and a deleted one leaves`() = runTest(dispatcher) {
        val source = object : VideoSearchSource {
            override suspend fun page(query: String, cursor: AllChatsCursor, filters: SearchFilters) = throw VideoSearchSource.Offline()

            override suspend fun lookup(item: MediaItem) =
                if (item.messageId == 1L) MessageLookup.Found(video(1, item.fileName, item.chatId))
                else MessageLookup.Gone(com.tmplayer.data.GoneReason.Deleted)
        }
        val forgotten = mutableListOf<Long>()
        val model = GlobalSearchViewModel(
            source,
            known = { emptyList() },
            work = dispatcher,
            settleMs = 100,
            kept = { _, _, _ -> listOf(stub(1, "Harbour.Lights.mkv"), stub(2, "Harbour.Rain.mkv")) },
            forgetKept = { forgotten += it.messageId },
        ).also { opened += it }
        model.type("harb")
        advanceUntilIdle()
        assertEquals(listOf(1L), model.state.value.groups.flatMap { it.copies }.map { it.messageId })
        assertEquals(1, model.state.value.groups.single().copies.single().fileId)
        assertEquals(listOf(2L), forgotten)
    }

    @Test
    fun `a kept video Telegram cannot say anything of stays, and a locked one is never listed`() = runTest(dispatcher) {
        ChatGate.set(setOf(1L))
        val model = GlobalSearchViewModel(
            VideoSearchSource { _, _, _ -> throw VideoSearchSource.Offline() },
            known = { emptyList() },
            work = dispatcher,
            settleMs = 100,
            gate = ChatGate.allowed,
            kept = { _, _, _ -> listOf(stub(1, "Harbour.Lights.mkv"), stub(2, "Harbour.Rain.mkv", chat = 2)) },
        ).also { opened += it }
        model.type("harb")
        advanceUntilIdle()
        assertEquals(listOf(1L), model.state.value.groups.flatMap { it.copies }.map { it.messageId })
    }

    @Test
    fun `Telegram's page takes the place of a kept card for the same video`() = runTest(dispatcher) {
        val model = GlobalSearchViewModel(
            source,
            known = { emptyList() },
            work = dispatcher,
            settleMs = 100,
            kept = { _, _, _ -> listOf(stub(1, "Harbour.Lights.2019.1080p.mkv", chat = 2)) },
        ).also { opened += it }
        model.type("harbour")
        advanceUntilIdle()
        assertEquals(1, model.state.value.groups.flatMap { it.copies }.single { it.messageId == 1L }.fileId)
    }

    private fun chat(id: Long, kind: ChatKind, archived: Boolean = false) =
        ChatSummary(id = id, title = "chat $id", miniThumbnail = null, photoFileId = 0, kind = kind, isArchived = archived)

    @Test
    fun `kept videos keep to the archive switch and the chat type`() = runTest(dispatcher) {
        val model = GlobalSearchViewModel(
            VideoSearchSource { _, _, _ -> throw VideoSearchSource.Offline() },
            known = { emptyList() },
            work = dispatcher,
            settleMs = 100,
            kept = { _, _, _ -> (1L..4L).map { stub(it, "Harbour.$it.mkv", chat = it) } },
        ).also { opened += it }
        model.chatList = listOf(chat(1, ChatKind.Channel), chat(2, ChatKind.Channel, archived = true), chat(3, ChatKind.Group))
        fun listed() = model.state.value.groups.flatMap { it.copies }.map { it.messageId }.sorted()
        model.type("harbour")
        advanceUntilIdle()
        assertEquals(listOf(1L, 2L, 3L, 4L), listed())
        // Chat 4 is not on the loaded list, so it is not known to fit.
        model.setFilters(SearchFilters(includeArchived = false))
        advanceUntilIdle()
        assertEquals(listOf(1L, 3L), listed())
        model.setFilters(SearchFilters(chatType = SearchChatType.Channels))
        advanceUntilIdle()
        assertEquals(listOf(1L, 2L), listed())
    }

    @Test
    fun `a kept card past the first ones is looked up when it is held`() = runTest(dispatcher) {
        val source = object : VideoSearchSource {
            override suspend fun page(query: String, cursor: AllChatsCursor, filters: SearchFilters) = throw VideoSearchSource.Offline()

            override suspend fun lookup(item: MediaItem) = MessageLookup.Found(video(item.messageId, item.fileName, item.chatId))
        }
        val model = GlobalSearchViewModel(
            source,
            known = { emptyList() },
            work = dispatcher,
            settleMs = 100,
            kept = { _, _, _ -> (1L..40L).map { stub(it, "Harbour.Number.$it.mkv") } },
        ).also { opened += it }
        model.type("harbour")
        advanceUntilIdle()
        val late = model.state.value.groups.first { g -> g.copies.all { it.fileId == 0 } }
        model.resolveCard(late)
        advanceUntilIdle()
        assertTrue(model.state.value.groups.single { it.key == late.key }.copies.all { it.fileId != 0 })
    }

    @Test
    fun `typing settles before Telegram is asked, and only the last query goes`() = runTest(dispatcher) {
        val model = GlobalSearchViewModel(source, known = { emptyList() }, work = dispatcher, settleMs = 100).also { opened += it }
        model.type("ha")
        model.type("harb")
        model.type("harbour")
        // Waiting for the typing to rest is not searching yet: no spinner, no "Nothing found".
        assertFalse(model.state.value.searching)
        assertTrue(model.state.value.settling)
        assertTrue(model.state.value.hiddenBy.isEmpty())
        advanceUntilIdle()
        // One query asked (its later pages included), never one per letter.
        assertEquals(listOf("harbour"), asked.map { it.first }.distinct())
        assertFalse(model.state.value.searching)
        assertFalse(model.state.value.settling)
    }

    @Test
    fun `a stale kept search gives no final word until it is asked again, however that ends`() = runTest(dispatcher) {
        var now = 1_000L
        val cache = com.tmplayer.data.QueryCache(backgroundScope, clock = { now })
        fun model(from: VideoSearchSource) =
            GlobalSearchViewModel(from, known = { emptyList() }, work = dispatcher, settleMs = 100, cache = cache).also { opened += it }
        model(source).type("harbour")
        advanceUntilIdle()
        now += com.tmplayer.data.PageQueries.SEARCH_STALE_MS + 1
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val offline = model(VideoSearchSource { _, _, _ -> gate.await(); throw VideoSearchSource.Offline() })
        offline.type("harbour")
        advanceUntilIdle()
        assertTrue(offline.state.value.stillSearching)
        assertEquals(TitleCheck.Looking, offline.state.value.titleCheck)
        gate.complete(Unit)
        advanceUntilIdle()
        assertFalse(offline.state.value.stillSearching)
        assertTrue(offline.state.value.offline)
    }

    @Test
    fun `the same words are never asked twice`() = runTest(dispatcher) {
        val model = GlobalSearchViewModel(source, known = { emptyList() }, work = dispatcher, settleMs = 100).also { opened += it }
        model.type("harbour")
        advanceUntilIdle()
        val before = asked.size
        // Typed again with a space, submitted with the search key, and a quality added to it.
        model.type("harbour ")
        model.submit("harbour")
        model.type("harbour 4k")
        advanceUntilIdle()
        assertEquals(before, asked.size)
        assertEquals(listOf(3L), model.state.value.shown.map { it.lead.messageId })
    }

    @Test
    fun `the search key skips the wait, clearing drops what was waiting`() = runTest(dispatcher) {
        val model = GlobalSearchViewModel(source, known = { emptyList() }, work = dispatcher, settleMs = 10_000).also { opened += it }
        model.type("harbour")
        model.submit("harbour")
        assertTrue(model.state.value.searching)
        dispatcher.scheduler.runCurrent()
        assertEquals("harbour", asked.first().first)
        advanceUntilIdle()
        val before = asked.size
        model.type("harbour wind")
        model.type("")
        advanceUntilIdle()
        assertEquals(before, asked.size)
        assertTrue(model.state.value.groups.isEmpty())
        assertFalse(model.state.value.busy)
    }

    @Test
    fun `one letter is not sent to Telegram`() = runTest(dispatcher) {
        val model = GlobalSearchViewModel(source, known = { emptyList() }, work = dispatcher, settleMs = 100).also { opened += it }
        model.type("h")
        advanceUntilIdle()
        assertTrue(asked.isEmpty())
    }

    @Test
    fun `what was listed and still matches stays up until the new answer`() = runTest(dispatcher) {
        val model = GlobalSearchViewModel(source, known = { emptyList() }, work = dispatcher, settleMs = 100).also { opened += it }
        model.type("harbour")
        advanceUntilIdle()
        model.type("harbour wind")
        // Still settling: the Wind card answers the new words and stays up, so the list never
        // flashes empty between one letter and the next.
        assertTrue(3L in model.state.value.groups.map { it.lead.messageId })
        advanceUntilIdle()
        assertFalse(model.state.value.busy)
    }

    @Test
    fun `a thin first answer keeps asking, three pages at most`() = runTest(dispatcher) {
        val model = GlobalSearchViewModel(source, known = { emptyList() }, work = dispatcher, settleMs = 0).also { opened += it }
        model.type("harbour")
        advanceUntilIdle()
        assertEquals(3, asked.size)
        assertEquals(listOf(1L, 2L, 3L), model.state.value.shown.map { it.lead.messageId })
        assertFalse(model.state.value.stillSearching)
    }

    @Test
    fun `what the app already knows shows before Telegram answers`() = runTest(dispatcher) {
        val local = video(40, "Harbour_Notes_2024.mkv")
        val model = GlobalSearchViewModel(source, known = { listOf(local) }, work = dispatcher, settleMs = 1_000).also { opened += it }
        model.type("harbour notes")
        // Worked out off the main thread, but before the settle is over.
        dispatcher.scheduler.runCurrent()
        assertTrue(model.state.value.settling)
        assertEquals(listOf(40L), model.state.value.groups.map { it.lead.messageId })
    }

    /**
     * HX98 (2026-12-03): "harbour notes" found the small captioned copy, and the large file named
     * as a release (one word to Telegram) answers only "harbour.notes". The release spellings were
     * asked only when the first answer was empty, so the big file never showed.
     */
    @Test
    fun `the release spellings are asked beside a first answer, so the big release-named file shows`() = runTest(dispatcher) {
        val small = video(10, "Harbour Notes 720p.mp4").copy(sizeBytes = 300L * 1024 * 1024)
        val big = video(11, "Harbour.Notes.2023.2160p.mkv").copy(sizeBytes = 9L * 1024 * 1024 * 1024)
        val spelledSource = VideoSearchSource { query, cursor, filters ->
            asked += query to filters
            when {
                cursor.videoOffset == "w2" -> AllChatsPage(emptyList(), done)
                query == "harbour notes" -> AllChatsPage(listOf(small), AllChatsCursor(videoOffset = "w2", documentDone = true))
                query == "harbour.notes" -> AllChatsPage(listOf(big), done)
                query == "harbour_notes" -> throw IllegalStateException("spelling failed")
                else -> AllChatsPage(emptyList(), done)
            }
        }
        val model = GlobalSearchViewModel(spelledSource, known = { emptyList() }, work = dispatcher, settleMs = 0).also { opened += it }
        model.type("harbour notes")
        advanceUntilIdle()
        val shown = model.state.value.shown.flatMap { g -> g.copies.map { it.messageId } }.toSet()
        assertTrue("the big file shows: $shown", 11L in shown)
        assertTrue("the small copy stays: $shown", 10L in shown)
        // A failed spelling is not the search failing, and the next pages are the words' own.
        assertEquals(null, model.state.value.error)
        assertEquals(listOf("harbour notes", "harbour_notes", "harbour.notes", "harbour notes"), asked.map { it.first })
    }

    @Test
    fun `a quality or a sort never asks again, a chat type does`() = runTest(dispatcher) {
        val model = GlobalSearchViewModel(source, known = { emptyList() }, work = dispatcher, settleMs = 0).also { opened += it }
        model.type("harbour")
        advanceUntilIdle()
        val before = asked.size
        model.setFilters(SearchFilters(quality = SearchQuality.UHD))
        model.setSort(SearchSort.Newest)
        advanceUntilIdle()
        assertEquals(before, asked.size)
        assertEquals(listOf(3L), model.state.value.shown.map { it.lead.messageId })
        model.setFilters(SearchFilters(chatType = SearchChatType.Channels))
        advanceUntilIdle()
        assertTrue(asked.size > before)
        assertEquals(SearchChatType.Channels, asked.last().second.chatType)
    }

    @Test
    fun `a search that sat with results is remembered, one typed through is not`() = runTest(dispatcher) {
        val remembered = mutableListOf<String>()
        val model = GlobalSearchViewModel(source, onSearched = { remembered += it }, known = { emptyList() }, work = dispatcher, settleMs = 0, rememberMs = 2_000).also { opened += it }
        model.type("harbour")
        advanceUntilIdle()
        assertEquals(listOf("harbour"), remembered)
        model.type("nothing here")
        advanceUntilIdle()
        assertEquals(listOf("harbour"), remembered)
    }

    @Test
    fun `offline lists the local half and asks again on reconnect`() = runTest(dispatcher) {
        var online = false
        val flaky = VideoSearchSource { query, cursor, filters ->
            if (!online) throw VideoSearchSource.Offline()
            source.page(query, cursor, filters)
        }
        val model = GlobalSearchViewModel(flaky, known = { listOf(video(50, "Harbour.Days.2018.mkv")) }, work = dispatcher, settleMs = 0).also { opened += it }
        model.type("harbour")
        advanceUntilIdle()
        assertTrue(model.state.value.offline)
        assertEquals(listOf(50L), model.state.value.groups.map { it.lead.messageId })
        online = true
        model.reconnected()
        advanceUntilIdle()
        assertFalse(model.state.value.offline)
        assertTrue(model.state.value.groups.size > 1)
    }

    @Test
    fun `a flood wait counts down, then asks again`() = runTest(dispatcher) {
        var calls = 0
        val waiting = VideoSearchSource { query, cursor, filters ->
            calls++
            if (calls == 1) throw IllegalStateException("FLOOD_WAIT_3")
            source.page(query, cursor, filters)
        }
        val model = GlobalSearchViewModel(waiting, known = { emptyList() }, work = dispatcher, settleMs = 0).also { opened += it }
        model.type("harbour")
        dispatcher.scheduler.advanceTimeBy(500)
        dispatcher.scheduler.runCurrent()
        assertEquals(3, model.state.value.floodWait)
        advanceUntilIdle()
        assertEquals(0, model.state.value.floodWait)
        assertTrue(model.state.value.groups.isNotEmpty())
    }

    @Test
    fun `a deleted video's card goes when it is opened`() = runTest(dispatcher) {
        val gone = object : VideoSearchSource {
            override suspend fun page(query: String, cursor: AllChatsCursor, filters: SearchFilters) = source.page(query, cursor, filters)
            override suspend fun stillThere(item: MediaItem): Boolean = item.messageId != 1L
        }
        val model = GlobalSearchViewModel(gone, known = { emptyList() }, work = dispatcher, settleMs = 0).also { opened += it }
        model.type("harbour")
        advanceUntilIdle()
        val first = model.state.value.groups.first().lead
        assertFalse(model.check(first))
        assertFalse(model.state.value.groups.any { g -> g.copies.any { it.messageId == 1L } })
    }
    private fun withLookup(answer: suspend (MediaItem) -> com.tmplayer.data.MessageLookup?) = object : VideoSearchSource {
        override suspend fun page(query: String, cursor: AllChatsCursor, filters: SearchFilters) = source.page(query, cursor, filters)
        override suspend fun lookup(item: MediaItem) = answer(item)
    }

    @Test
    fun `an unreachable lookup opens the page and keeps the card`() = runTest(dispatcher) {
        val model = GlobalSearchViewModel(
            withLookup { com.tmplayer.data.MessageLookup.Unreachable },
            known = { emptyList() }, work = dispatcher, settleMs = 0,
        ).also { opened += it }
        model.type("harbour")
        advanceUntilIdle()
        val before = model.state.value.groups.size
        assertTrue(before > 0)
        assertTrue(model.check(model.state.value.groups.first().lead))
        assertEquals(before, model.state.value.groups.size)
    }

    @Test
    fun `a gone lookup still removes the card and a found one keeps it`() = runTest(dispatcher) {
        val model = GlobalSearchViewModel(
            withLookup { item ->
                if (item.messageId == 1L) com.tmplayer.data.MessageLookup.Gone(com.tmplayer.data.GoneReason.Deleted)
                else com.tmplayer.data.MessageLookup.Found(item)
            },
            known = { emptyList() }, work = dispatcher, settleMs = 0,
        ).also { opened += it }
        model.type("harbour")
        advanceUntilIdle()
        val groups = model.state.value.groups
        val first = groups.first { g -> g.copies.any { it.messageId == 1L } }.lead
        val other = groups.first { g -> g.copies.none { it.messageId == 1L } }.lead
        assertTrue(model.check(other))
        assertFalse(model.check(first))
        assertFalse(model.state.value.groups.any { g -> g.copies.any { it.messageId == 1L } })
    }

    @Test
    fun `a lookup that does not answer in time opens the page after the bound`() = runTest(dispatcher) {
        val model = GlobalSearchViewModel(
            withLookup { kotlinx.coroutines.awaitCancellation() },
            known = { emptyList() }, work = dispatcher, settleMs = 0,
        ).also { opened += it }
        model.type("harbour")
        advanceUntilIdle()
        val before = model.state.value.groups.size
        assertTrue(model.check(model.state.value.groups.first().lead))
        assertEquals(before, model.state.value.groups.size)
        assertTrue(testScheduler.currentTime >= VideoSearchSource.CHECK_MS)
    }
    @Test
    fun `a page that fails to load says so, is not asked again by scrolling, and Try again asks once more`() = runTest(dispatcher) {
        var failSecond = true
        var calls = 0
        val twoPages = VideoSearchSource { query, cursor, _ ->
            calls++
            when {
                cursor.videoOffset.isEmpty() ->
                    AllChatsPage((1L..14L).map { video(it, "Harbour.Part.$it.2019.1080p.mkv") }, AllChatsCursor(videoOffset = "2", documentDone = true))
                failSecond -> throw java.io.IOException("down")
                else -> AllChatsPage(listOf(video(50, "Harbour.End.2021.1080p.mkv")), done)
            }
        }
        val model = GlobalSearchViewModel(twoPages, known = { emptyList() }, work = dispatcher, settleMs = 0).also { opened += it }
        model.type("harbour")
        advanceUntilIdle()
        assertFalse(model.state.value.moreFailed)
        model.loadMore()
        advanceUntilIdle()
        assertTrue(model.state.value.moreFailed)
        assertFalse(model.state.value.loadingMore)
        assertEquals(14, model.state.value.groups.size)
        // Scrolling to the end again does not loop on a dead line.
        val asked = calls
        model.loadMore()
        advanceUntilIdle()
        assertEquals(asked, calls)
        failSecond = false
        model.retryMore()
        advanceUntilIdle()
        assertFalse(model.state.value.moreFailed)
        assertEquals(15, model.state.value.groups.size)
        assertTrue(model.state.value.endReached)
    }

    @Test
    fun `temporary Chats scope restores prior chatType and does not persist unless a filter chip is tapped`() = runTest(dispatcher) {
        val persistedWrites = mutableListOf<SearchFilters>()
        val model = GlobalSearchViewModel(
            source = { _, cursor, _ -> AllChatsPage(emptyList(), cursor.copy(videoDone = true, documentDone = true)) },
            known = { emptyList() },
            settleMs = 0,
            work = dispatcher,
        ).also { opened += it }
        model.restoreFilters(SearchFilters(chatType = SearchChatType.People))
        model.onFiltersChanged = { persistedWrites += it }

        // Temporary scope to Channels from the Chats top bar: active state changes, nothing written to disk.
        model.setChatsFirst(true, SearchChatType.Channels)
        assertTrue(model.state.value.chatsFirst)
        assertEquals(SearchChatType.Channels, model.state.value.filters.chatType)
        assertEquals(SearchChatType.People, model.persistedFilters.chatType)
        assertTrue(persistedWrites.isEmpty())

        // Leaving Chats scope for global search restores the viewer's prior People filter without disk churn.
        model.setChatsFirst(false)
        assertFalse(model.state.value.chatsFirst)
        assertEquals(SearchChatType.People, model.state.value.filters.chatType)
        assertTrue(persistedWrites.isEmpty())

        // Explicitly changing chatType inside search persists the viewer's choice and keeps it after leaving scope.
        model.setChatsFirst(true, SearchChatType.Channels)
        model.setFilters(model.state.value.filters.copy(chatType = SearchChatType.Groups))
        assertEquals(listOf(SearchFilters(chatType = SearchChatType.Groups)), persistedWrites)
        model.setChatsFirst(false)
        assertEquals(SearchChatType.Groups, model.state.value.filters.chatType)
    }
}
