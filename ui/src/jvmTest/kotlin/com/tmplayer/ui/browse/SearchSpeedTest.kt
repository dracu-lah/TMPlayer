package com.tmplayer.ui.browse

import androidx.lifecycle.viewModelScope
import com.tmplayer.data.AddedChat
import com.tmplayer.data.AddedChatsSearch
import com.tmplayer.data.AddedChoice
import com.tmplayer.data.AddedMode
import com.tmplayer.data.AllChatsCursor
import com.tmplayer.data.AllChatsPage
import com.tmplayer.data.AllChatsSearch
import com.tmplayer.data.ChatGate
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaItem
import com.tmplayer.data.QueryCache
import com.tmplayer.data.SearchFilters
import com.tmplayer.online.MetaQuery
import com.tmplayer.online.PosterChoice
import com.tmplayer.online.PosterChoices
import com.tmplayer.online.WhereToWatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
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

/**
 * Where a search of chosen chats spends its time, and how it feels while it does (2026-12-06
 * report: "the video does not appear, and after a few seconds it shows"). The source has the
 * latencies of a real account: every chat answers in [LATENCY_MS]. Its window API reads them as
 * ChatRepository.searchAddedChats did (eight chats, three at a time); its per-chat API is what the
 * search now streams. Virtual time, so the numbers are the design's, not the machine's.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchSpeedTest {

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

    /** A file name answering "harbour" that is a video of its own for every chat, never a copy of another's. */
    private fun distinct(chat: Long): String = "Harbour.${NAMES[(chat % NAMES.size).toInt()]}.${1990 + chat}.mkv"

    private fun video(chat: Long, id: Long, name: String, size: Long = 900L * 1024 * 1024) = MediaItem(
        chatId = chat, messageId = id, fileId = id.toInt(), title = name,
        sizeBytes = size, durationSec = 5_000, mimeType = "video/mp4",
        thumbnailFileId = 0, miniThumbnail = null, date = id.toInt(), fileName = name,
    )

    /** Chats named so their names sort as their numbers: the order they are read in with no chat list. */
    private fun picked(count: Int) = MutableStateFlow(
        AddedChoice(AddedMode.Picked, (1..count).map { AddedChat(it.toLong(), "chat ${it.toString().padStart(4, '0')}") }),
    )

    /** [count] chats, each answering in [latency]; [streams] false leaves only the window API. */
    private class Timed(
        val count: Int,
        val streams: Boolean = true,
        val latency: (chat: Long, query: String) -> Long = { _, _ -> LATENCY_MS },
        val fail: (chat: Long, attempt: Int) -> Exception? = { _, _ -> null },
        val answer: (query: String, chat: Long) -> List<MediaItem>,
    ) : VideoSearchSource {
        /** Each chat asked: the words, the chat and the virtual time it was asked at. */
        val log = mutableListOf<Triple<String, Long, Long>>()
        var clock: () -> Long = { 0L }
        var offline = false
        private val attempts = HashMap<Long, Int>()

        override suspend fun page(query: String, cursor: AllChatsCursor, filters: SearchFilters): AllChatsPage {
            val window = (1L..count).drop(cursor.chatsSearched).take(AllChatsSearch.CHATS_PER_PAGE)
            val reached = cursor.chatsSearched + window.size
            val reading = AddedChatsSearch.read(window, 3) { chat -> log += Triple(query, chat, clock()); delay(latency(chat, query)); answer(query, chat) }
            return AllChatsPage(
                items = reading.answers.flatten(),
                cursor = cursor.copy(chatsSearched = reached, videoDone = reached >= count, documentDone = reached >= count),
            )
        }

        override val readsChatsOneByOne: Boolean get() = streams

        override suspend fun ready() {
            if (offline) throw VideoSearchSource.Offline()
        }

        override suspend fun chatPage(query: String, chatId: Long, filters: SearchFilters, from: MediaCursors): AllChatsPage? {
            log += Triple(query, chatId, clock())
            val attempt = attempts.merge(chatId, 1, Int::plus) ?: 1
            delay(latency(chatId, query))
            fail(chatId, attempt)?.let { throw it }
            return AllChatsPage(answer(query, chatId), AllChatsCursor())
        }
    }

    private fun TestScope.timed(source: Timed): Timed = source.also { it.clock = { testScheduler.currentTime } }

    private fun step() {
        dispatcher.scheduler.advanceTimeBy(10)
        dispatcher.scheduler.runCurrent()
    }

    /** Virtual ms from typing to the first card, or to the end of the search when none comes. */
    private fun TestScope.firstCard(model: GlobalSearchViewModel, text: String): Long {
        val start = testScheduler.currentTime
        model.type(text)
        while (true) {
            step()
            val s = model.state.value
            if (s.shown.isNotEmpty() || (!s.busy && testScheduler.currentTime - start > 400)) return testScheduler.currentTime - start
            if (testScheduler.currentTime - start > 600_000) return -1
        }
    }

    /** Virtual ms until the search on screen is no longer busy, checking [during] at each step. */
    private fun TestScope.done(model: GlobalSearchViewModel, during: (GlobalSearchState) -> Unit = {}): Long {
        val start = testScheduler.currentTime
        while (model.state.value.let { it.busy || it.loadingMore } || testScheduler.currentTime - start < 400) {
            during(model.state.value)
            step()
            if (testScheduler.currentTime - start > 3_600_000) return -1
        }
        return testScheduler.currentTime - start
    }

    private fun model(
        source: VideoSearchSource,
        chats: Int,
        cache: QueryCache? = null,
        titles: TitleSource? = null,
        gate: MutableStateFlow<Set<Long>?> = MutableStateFlow(null),
        settle: Long = SETTLE,
    ) = GlobalSearchViewModel(
        source, known = { emptyList() }, work = dispatcher, settleMs = settle, choice = picked(chats),
        cache = cache, titleSource = titles, gate = gate,
    )

    private val hitIn = { at: Long, name: String -> { _: String, chat: Long -> if (chat == at) listOf(video(chat, 7, name)) else emptyList() } }

    @Test
    fun `measure where the time goes, window search against streamed`() = runTest(dispatcher) {
        val lines = mutableListOf<String>()
        for (streams in listOf(false, true)) {
            val label = if (streams) "streamed, ${AddedChatsSearch.AT_ONCE} at once" else "window of 8, 3 at once"
            val a = timed(Timed(40, streams, answer = hitIn(2, "Harbour.Lights.2019.1080p.mkv")))
            lines += "$label | 40 chats, hit in chat 2: first card ${firstCard(model(a, 40), "harbour")} ms"
            val b = timed(Timed(40, streams, answer = hitIn(30, "Harbour.Lights.2019.1080p.mkv")))
            lines += "$label | 40 chats, hit in chat 30: first card ${firstCard(model(b, 40), "harbour")} ms"
            val c = timed(Timed(40, streams) { q, chat -> if (chat == 30L && q == "harbour") listOf(video(chat, 7, "Harbour.Notes.S01E01.mkv")) else emptyList() })
            lines += "$label | 40 chats, hit in chat 30 found by its longest word: first card ${firstCard(model(c, 40), "harbour notes")} ms, ${c.log.size} chat searches"
            val d = timed(Timed(40, streams, latency = { chat, _ -> if (chat == 3L) 9_000 else LATENCY_MS }, answer = hitIn(2, "Harbour.Lights.2019.1080p.mkv")))
            lines += "$label | 40 chats, hit in chat 2, chat 3 takes 9 s: first card ${firstCard(model(d, 40), "harbour")} ms"
            val e = timed(Timed(1000, streams) { _, _ -> emptyList() })
            val me = model(e, 1000)
            me.type("harbour")
            lines += "$label | 1000 chats, nothing anywhere: Nothing found after ${done(me)} ms, ${e.log.size} chat searches"
            advanceUntilIdle()
        }
        // Kept beside the build for whoever tunes the numbers: ui/build/search-speed.txt.
        java.io.File("build").mkdirs()
        java.io.File("build/search-speed.txt").writeText(lines.joinToString("\n") + "\n")
    }

    @Test
    fun `the first chat's video shows within one answer of the settle`() = runTest(dispatcher) {
        val source = timed(Timed(40, answer = hitIn(2, "Harbour.Lights.2019.1080p.mkv")))
        val took = firstCard(model(source, 40), "harbour")
        assertTrue("took $took ms", took <= SETTLE + LATENCY_MS + 20)
    }

    @Test
    fun `a video in chat 30 of 40 shows by the eighth answer of four chats at once`() = runTest(dispatcher) {
        val source = timed(Timed(40, answer = hitIn(30, "Harbour.Lights.2019.1080p.mkv")))
        val took = firstCard(model(source, 40), "harbour")
        assertTrue("took $took ms", took <= SETTLE + 8 * LATENCY_MS + 20)
    }

    @Test
    fun `a release name found by its longest word costs no extra round trip`() = runTest(dispatcher) {
        val source = timed(Timed(40) { q, chat -> if (chat == 30L && q == "harbour") listOf(video(chat, 7, "Harbour.Notes.S01E01.mkv")) else emptyList() })
        val took = firstCard(model(source, 40), "harbour notes")
        assertTrue("took $took ms", took <= SETTLE + 8 * LATENCY_MS + 20)
    }

    @Test
    fun `a slow chat is let go after six seconds, counted, and never holds the others back`() = runTest(dispatcher) {
        val source = timed(Timed(12, latency = { chat, _ -> if (chat == 3L) 60_000 else LATENCY_MS }, answer = hitIn(2, "Harbour.Lights.2019.1080p.mkv")))
        val model = model(source, 12)
        val took = firstCard(model, "harbour")
        assertTrue("took $took ms", took <= SETTLE + LATENCY_MS + 20)
        val total = done(model)
        assertTrue("the slow chat cost at most its timeout: $total ms", total <= AddedChatsSearch.CHAT_TIMEOUT_MS + 2 * LATENCY_MS + 500)
        assertEquals(1, model.state.value.slowChats)
        assertEquals(listOf(7L), model.state.value.shown.map { it.lead.messageId })
    }

    @Test
    fun `every chat slow says so with Try again, never Nothing found, and Try again asks those chats alone`() = runTest(dispatcher) {
        var slow = true
        val source = timed(Timed(5, latency = { _, _ -> if (slow) 60_000 else LATENCY_MS }, answer = hitIn(4, "Harbour.Lights.2019.1080p.mkv")))
        val model = model(source, 5)
        model.type("harbour")
        done(model) { assertFalse("no Nothing found while chats are read", it.nothingFound) }
        val s = model.state.value
        assertEquals(5, s.slowChats)
        assertFalse(s.nothingFound)
        assertTrue(s.shown.isEmpty())
        slow = false
        val before = source.log.size
        model.retry()
        done(model)
        assertEquals(listOf(7L), model.state.value.shown.map { it.lead.messageId })
        assertEquals(0, model.state.value.slowChats)
        assertEquals("the five chats once more, nothing else", 5, source.log.size - before)
    }

    @Test
    fun `a thousand chats with nothing in them are all read, four at a time, before Nothing found`() = runTest(dispatcher) {
        val source = timed(Timed(1000) { _, _ -> emptyList() })
        val model = model(source, 1000)
        model.type("harbour")
        var sawProgress = false
        val took = done(model) { s ->
            assertFalse("no Nothing found before every chat was read", s.nothingFound)
            if (s.progress?.let { it.first in 1 until 1000 } == true) sawProgress = true
        }
        val rounds = 1000 / AddedChatsSearch.AT_ONCE
        assertTrue("took $took ms", took <= SETTLE + rounds * LATENCY_MS + 500)
        assertEquals("each chat once", 1000, source.log.size)
        assertTrue(sawProgress)
        val s = model.state.value
        assertTrue(s.nothingFound)
        assertEquals(1000, s.chatsRead)
        assertTrue(s.endReached)
    }

    @Test
    fun `cards are appended as chats answer, and nothing on screen moves`() = runTest(dispatcher) {
        // Eight chats with a video each; the first chats answer last.
        val source = timed(Timed(8, latency = { chat, _ -> 2_000L - chat * 200 }) { _, chat -> listOf(video(chat, chat, distinct(chat))) })
        val model = model(source, 8)
        model.type("harbour")
        val seen = mutableListOf<List<String>>()
        done(model) { s -> s.shown.map { it.key }.let { if (seen.lastOrNull() != it) seen += it } }
        for (i in 1 until seen.size) {
            assertEquals("what was listed stays where it was", seen[i - 1], seen[i].take(seen[i - 1].size))
        }
        assertEquals(8, model.state.value.shown.size)
    }

    @Test
    fun `chosen chats are read most recently active first`() = runTest(dispatcher) {
        val source = timed(Timed(6) { _, _ -> emptyList() })
        val model = model(source, 6)
        model.chatList = listOf(5L, 3L).map { id -> com.tmplayer.data.ChatSummary(id = id, title = "chat $id", miniThumbnail = null, photoFileId = 0, kind = com.tmplayer.data.ChatKind.Channel) }
        model.type("harbour")
        done(model)
        assertEquals(listOf(5L, 3L, 1L, 2L, 4L, 6L), source.log.map { it.second })
    }

    @Test
    fun `typing other words cancels the old search, no card or ask of the old words after it`() = runTest(dispatcher) {
        val source = timed(Timed(40) { q, chat -> if (q == "harbour" && chat == 30L) listOf(video(chat, 1, "Harbour.mkv")) else emptyList() })
        val model = model(source, 40)
        model.type("harbour")
        repeat(100) { step() }
        val switched = testScheduler.currentTime
        model.type("sunrise")
        done(model)
        advanceUntilIdle()
        assertTrue(model.state.value.shown.isEmpty())
        assertTrue("no chat asked for the old words after the switch", source.log.none { it.first == "harbour" && it.third > switched })
    }

    @Test
    fun `rapid typing and deleting asks only the words it settles on`() = runTest(dispatcher) {
        val source = timed(Timed(4, answer = hitIn(1, "Harbour.mkv")))
        val model = model(source, 4)
        for (text in listOf("h", "ha", "har", "harb", "har", "ha", "har", "harbour")) {
            model.type(text)
            repeat(5) { step() }
        }
        done(model)
        assertEquals(setOf("harbour"), source.log.map { it.first }.toSet())
    }

    @Test
    fun `a search kept in memory shows at once, and narrower words show its cards before Telegram answers`() = runTest(dispatcher) {
        val cache = QueryCache(backgroundScope)
        val source = timed(Timed(4) { q, chat ->
            if (chat == 2L) listOf(video(chat, 7, "Lantern.2019.mkv"), video(chat, 8, "Lanes.2020.mkv")).filter { com.tmplayer.data.Fuzzy.score(it.fileName, q) > 0 } else emptyList()
        })
        val model = model(source, 4, cache = cache)
        model.type("lan")
        done(model)
        assertEquals(2, model.state.value.shown.size)
        model.type("")
        step()
        // Narrower words: the kept cards, narrowed on this device, before the settle is over.
        model.type("lanter")
        repeat(3) { step() }
        assertEquals(listOf(7L), model.state.value.shown.map { it.lead.messageId })
        done(model)
        // The same words again: listed at once, nothing asked.
        model.type("")
        step()
        val asked = source.log.size
        model.type("lan")
        repeat(3) { step() }
        assertEquals(2, model.state.value.shown.size)
        done(model)
        assertEquals(asked, source.log.size)
    }

    @Test
    fun `only the last twenty searches are kept`() = runTest(dispatcher) {
        val cache = QueryCache(backgroundScope)
        val source = timed(Timed(1) { _, _ -> emptyList() })
        val model = model(source, 1, cache = cache)
        for (i in 1..25) {
            model.type("word$i")
            done(model)
        }
        assertEquals(GlobalSearchViewModel.KEPT_QUERIES, cache.keys().count { it is com.tmplayer.data.QueryKey.Search })
    }

    @Test
    fun `a flood wait pauses every chat at once, then the search goes on`() = runTest(dispatcher) {
        val source = timed(Timed(12, fail = { chat, attempt -> if (chat == 2L && attempt == 1) IllegalStateException("FLOOD_WAIT_3") else null }) { _, chat ->
            listOf(video(chat, chat, distinct(chat)))
        })
        val model = model(source, 12)
        model.type("harbour")
        var waited = 0
        done(model) { if (it.floodWait > 0) waited = maxOf(waited, it.floodWait) }
        assertEquals(3, waited)
        assertEquals(12, model.state.value.shown.size)
        assertFalse(model.state.value.partial)
        // Nothing was asked while the pause lasted.
        val floodAt = SETTLE + LATENCY_MS
        assertTrue(source.log.none { it.third in (floodAt + 50) until (floodAt + 2_900) })
    }

    @Test
    fun `one chat that refuses never fails the others, and Try again asks that chat alone`() = runTest(dispatcher) {
        var refusing = true
        val source = timed(Timed(6, fail = { chat, _ -> if (chat == 4L && refusing) IllegalStateException("CHANNEL_PRIVATE") else null }) { _, chat ->
            listOf(video(chat, chat, distinct(chat)))
        })
        val model = model(source, 6)
        model.type("harbour")
        done(model)
        assertTrue(model.state.value.partial)
        assertEquals(5, model.state.value.shown.size)
        assertFalse(model.state.value.nothingFound)
        refusing = false
        val before = source.log.size
        model.retry()
        done(model)
        assertEquals(listOf(4L), source.log.drop(before).map { it.second })
        assertEquals(6, model.state.value.shown.size)
        assertFalse(model.state.value.partial)
    }

    @Test
    fun `every chat refusing is a failed search with Retry, not Nothing found`() = runTest(dispatcher) {
        val source = timed(Timed(3, fail = { _, _ -> IllegalStateException("CHANNEL_PRIVATE") }) { _, _ -> emptyList() })
        val model = model(source, 3)
        model.type("harbour")
        done(model)
        assertTrue(model.state.value.error != null)
        assertFalse(model.state.value.nothingFound)
    }

    @Test
    fun `offline says so at once`() = runTest(dispatcher) {
        val source = timed(Timed(3) { _, _ -> emptyList() })
        source.offline = true
        val model = model(source, 3)
        model.type("harbour")
        done(model)
        assertTrue(model.state.value.offline)
        assertTrue(source.log.isEmpty())
    }

    @Test
    fun `online titles that take ten seconds never hold the chat cards back`() = runTest(dispatcher) {
        val titles = object : TitleSource {
            override suspend fun titles(query: MetaQuery): PosterChoices {
                delay(10_000)
                return PosterChoices.Unavailable
            }
            override suspend fun whereToWatch(title: PosterChoice): WhereToWatch = WhereToWatch.Unavailable
        }
        val source = timed(Timed(8, answer = hitIn(1, "Harbour.Lights.2019.1080p.mkv")))
        val took = firstCard(model(source, 8, titles = titles), "harbour lights")
        assertTrue("took $took ms", took <= SETTLE + LATENCY_MS + 20)
    }

    @Test
    fun `the kids lock keeps chats out before any card shows, and they are never asked`() = runTest(dispatcher) {
        val source = timed(Timed(5) { _, chat -> listOf(video(chat, chat, distinct(chat))) })
        val model = model(source, 5, gate = MutableStateFlow(setOf(1L, 2L)))
        model.type("harbour")
        done(model) { s -> assertTrue(s.shown.all { g -> g.copies.all { it.chatId in setOf(1L, 2L) } }) }
        assertEquals(setOf(1L, 2L), source.log.map { it.second }.toSet())
        assertEquals(2, model.state.value.shown.size)
    }

    @Test
    fun `Hide small clips screens streamed cards as they come`() = runTest(dispatcher) {
        val source = timed(Timed(2) { _, chat ->
            if (chat == 1L) listOf(video(chat, 1, "Harbour.Clip.mkv", size = 10L * 1024 * 1024)) else listOf(video(chat, 2, "Harbour.Film.mkv"))
        })
        val model = model(source, 2)
        model.setFilters(SearchFilters(hideSmall = true))
        model.type("harbour")
        done(model) { s -> assertTrue(s.shown.none { it.lead.messageId == 1L }) }
        assertEquals(listOf(2L), model.state.value.shown.map { it.lead.messageId })
    }

    @Test
    fun `a full first round waits for the scroll, and the next chats are streamed then and the search ends`() = runTest(dispatcher) {
        // Every chat has a video: the first round stops taking chats at twelve cards.
        val source = timed(Timed(60) { _, chat -> listOf(video(chat, chat, distinct(chat) + chat)) })
        val model = model(source, 60)
        model.type("harbour")
        done(model)
        val first = model.state.value
        assertFalse(first.busy)
        assertFalse(first.endReached)
        assertTrue("read ${source.log.size}", source.log.size in 12..16)
        model.loadMore()
        done(model)
        val more = model.state.value
        assertFalse("not left busy after a later round", more.busy || more.loadingMore)
        assertTrue(more.shown.size > first.shown.size)
        assertEquals("what was listed stays first", first.shown.map { it.key }, more.shown.map { it.key }.take(first.shown.size))
    }

    @Test
    fun `one chosen chat streams like many`() = runTest(dispatcher) {
        val source = timed(Timed(1, answer = hitIn(1, "Harbour.mkv")))
        val model = model(source, 1)
        model.type("harbour")
        done(model)
        assertEquals(1, model.state.value.chatsTotal)
        assertEquals(1, model.state.value.chatsRead)
        assertEquals(1, model.state.value.shown.size)
    }

    @Test
    fun `garbage words never crash the search and end it`() = runTest(dispatcher) {
        val source = timed(Timed(3) { _, _ -> emptyList() })
        val model = model(source, 3)
        val inputs = listOf(
            "h", "\u0000\u0001", "שלום עולם", "مرحبا", "🎬🍿 harbour", "a".repeat(5_000), "   ", "\uD83D", "%s%n{0}", "harbour\nnotes\t",
        )
        for (text in inputs) {
            model.type(text)
            done(model)
            assertFalse("ended for <$text>", model.state.value.busy)
        }
        assertTrue("a single letter asks nothing", source.log.none { it.first == "h" })
    }

    // ---- Try again after streaming (phone test, 2026-12-06: "Some of your chats could not be searched" stayed) ----

    @Test
    fun `a chat that still refuses after Try again is counted, and the line clears once it answers`() = runTest(dispatcher) {
        var refusing = setOf(4L, 5L)
        val source = timed(Timed(6, fail = { chat, _ -> if (chat in refusing) IllegalStateException("CHANNEL_PRIVATE") else null }) { _, chat ->
            listOf(video(chat, chat, distinct(chat)))
        })
        val model = model(source, 6)
        model.type("harbour")
        done(model)
        assertEquals(2, model.state.value.failedChats)
        assertEquals("2 chats could not be searched.", searchStatus(model.state.value))
        assertTrue(searchRetryable(model.state.value))
        // One answers on Try again, the other still refuses: the line says one is left.
        refusing = setOf(5L)
        val before = source.log.size
        model.retry()
        done(model)
        assertEquals(setOf(4L, 5L), source.log.drop(before).map { it.second }.toSet())
        val after = model.state.value
        assertTrue(after.partial)
        assertEquals(1, after.failedChats)
        assertEquals("1 chat could not be searched.", searchStatus(after))
        // The last one answers: no line, no Retry, every card listed.
        refusing = emptySet()
        model.retry()
        done(model)
        val clear = model.state.value
        assertFalse(clear.partial)
        assertEquals(0, clear.failedChats)
        assertEquals(null, searchStatus(clear))
        assertFalse(searchRetryable(clear))
        assertEquals(6, clear.shown.size)
    }

    @Test
    fun `Try again pressed while the next chats are read never leaves the list loading for good`() = runTest(dispatcher) {
        var refusing = true
        val source = timed(Timed(60, fail = { chat, _ -> if (chat == 2L && refusing) IllegalStateException("CHANNEL_PRIVATE") else null }) { _, chat ->
            listOf(video(chat, chat, distinct(chat) + chat))
        })
        val model = model(source, 60)
        model.type("harbour")
        done(model)
        assertTrue(model.state.value.partial)
        model.loadMore()
        repeat(5) { step() }
        assertTrue(model.state.value.loadingMore)
        assertFalse("no Try again while the next chats are read", searchRetryable(model.state.value))
        refusing = false
        model.retry()
        done(model)
        val s = model.state.value
        assertFalse(s.loadingMore)
        assertFalse(s.partial)
        assertEquals(null, s.progress)
        assertTrue(s.shown.any { g -> g.copies.any { it.chatId == 2L } })
        // Scrolling on still reads the rest.
        model.loadMore()
        done(model)
        assertFalse(model.state.value.loadingMore)
    }

    @Test
    fun `the other chats note goes once the other chats were searched`() = runTest(dispatcher) {
        val source = timed(Timed(3) { _, _ -> emptyList() })
        val model = model(source, 3)
        model.type("harbour")
        done(model)
        assertTrue(model.state.value.nothingFound)
        assertTrue(model.state.value.noneAddedNote)
        model.searchOtherChats()
        done(model)
        assertFalse("'or search your other chats this once' is not said after it ran", model.state.value.noneAddedNote)
        assertFalse(model.state.value.canSearchOthers)
    }

    // ---- suggestions and filters (SRCH, 2026-12-06) ----

    @Test
    fun `suggestions come from loaded titles and recent searches as you type, five at most, nothing asked`() = runTest(dispatcher) {
        val known = (1L..12L).map { video(1, it, "Harbour.${NAMES[(it % NAMES.size).toInt()]}.${2000 + it}.mkv") }
        val source = timed(Timed(1) { _, _ -> emptyList() })
        val model = GlobalSearchViewModel(source, known = { known }, work = dispatcher, settleMs = SETTLE, choice = picked(1)).also { opened += it }
        model.recentSearches = listOf("harbour rain extended")
        model.type("harbo")
        step()
        val got = model.state.value.suggestions
        assertEquals(5, got.size)
        assertEquals("harbour rain extended", got.first())
        assertTrue("instant: nothing asked yet", source.log.isEmpty())
        model.type("")
        step()
        assertTrue(model.state.value.suggestions.isEmpty())
        advanceUntilIdle()
    }

    @Test
    fun `the kids lock keeps a locked chat's titles out of the suggestions, and a lock after an unlock never serves the old ones`() = runTest(dispatcher) {
        val known = listOf(video(1, 1, "Harbour.Lights.2019.mkv"), video(2, 2, "Harbour.Secret.2020.mkv"))
        val gate = MutableStateFlow<Set<Long>?>(setOf(1L))
        val source = timed(Timed(2) { _, _ -> emptyList() })
        val model = GlobalSearchViewModel(source, known = { known }, work = dispatcher, settleMs = SETTLE, choice = picked(2), gate = gate)
        fun suggested(text: String): List<String> {
            model.type(text)
            step()
            return model.state.value.suggestions
        }
        fun locked(names: List<String>) = names.isNotEmpty() && names.none { "Secret" in it }
        assertTrue(locked(suggested("harbo")))
        gate.value = null
        step()
        assertTrue(suggested("harbou").any { "Secret" in it })
        gate.value = setOf(1L)
        step()
        assertTrue("dropped the moment the lock comes on", model.state.value.suggestions.isEmpty())
        assertTrue("not the titles worked out while unlocked", locked(suggested("harbo")))
        advanceUntilIdle()
    }

    @Test
    fun `a filter changed is told for the device's settings, a kept one put back is not, and the kind chip asks nothing again`() = runTest(dispatcher) {
        val source = timed(Timed(2) { _, chat ->
            if (chat == 1L) listOf(video(chat, 1, "Harbour.Lights.S01E01.mkv"), video(chat, 2, "Harbour.Lights.S01E02.mkv")) else listOf(video(chat, 3, "Night.Harbour.2021.mkv"))
        })
        val model = model(source, 2)
        val told = mutableListOf<SearchFilters>()
        model.onFiltersChanged = { told += it }
        model.restoreFilters(SearchFilters(hideSmall = true))
        assertTrue(told.isEmpty())
        assertTrue(model.state.value.filters.hideSmall)
        model.type("harbour")
        done(model)
        val asked = source.log.size
        model.setFilters(model.state.value.filters.copy(kind = com.tmplayer.data.SearchKind.Shows))
        assertEquals(listOf(SearchFilters(hideSmall = true, kind = com.tmplayer.data.SearchKind.Shows)), told)
        assertTrue(model.state.value.shown.all { it.show != null })
        model.setFilters(model.state.value.filters.copy(kind = com.tmplayer.data.SearchKind.Videos))
        assertEquals(listOf(3L), model.state.value.shown.map { it.lead.messageId })
        done(model)
        assertEquals("the kind chip screens what was found", asked, source.log.size)
        model.clearFilters()
        assertEquals(SearchFilters(), told.last())
    }

    /**
     * Mi TV, 2026-12-07: "leo" typed letter by letter on the TV keypad over 18 chosen chats, four
     * of them slow, with a video of this device's recent chats answering at once. Once a card is
     * listed for the words, no card leaves the list until the words change: not when Telegram's
     * first chat answers, not while the others stream in, not when the slow ones are let go.
     */
    @Test
    fun `cards listed for the words stay listed while the chats stream in, slow ones included`() = runTest(dispatcher) {
        val slow = setOf(3L, 7L, 11L, 15L)
        val source = timed(
            Timed(18, latency = { chat, _ -> if (chat in slow) 60_000 else 300L * (chat % 5 + 1) }) { q, chat ->
                if ("leo" in q && chat % 3 == 0L) listOf(video(chat, chat * 10, "Leo.2023.Part.$chat.1080p.mkv")) else emptyList()
            },
        )
        val recent = listOf(video(1, 1, "Leo.2023.720p.mkv"))
        val model = GlobalSearchViewModel(source, known = { recent }, work = dispatcher, settleMs = SETTLE, choice = picked(18)).also { opened += it }
        for (text in listOf("l", "le", "leo")) {
            model.type(text)
            repeat(30) { step() }
        }
        val listed = HashSet<String>()
        done(model) { s ->
            if (s.query.text != "leo") return@done
            val now = s.shown.mapTo(HashSet()) { it.key }
            assertTrue("a card left the list: had $listed, now $now", now.containsAll(listed))
            listed += now
        }
        assertTrue("the recent chats' card was listed at once", listed.isNotEmpty())
        val end = model.state.value
        assertTrue("the slow chats are counted: ${end.slowChats}", end.slowChats in 1..4)
        assertTrue("every card listed is still there at the end: ${end.shown.size}", end.shown.mapTo(HashSet()) { it.key }.containsAll(listed))
    }

    companion object {
        const val LATENCY_MS = 400L
        const val SETTLE = 250L
        val NAMES = listOf("Lights", "Rain", "Morning", "Winter", "Garden", "Echo", "Tides", "Lantern", "Compass", "Ember", "Quarry", "Violet", "Saffron")
    }
}
