package com.tmplayer.data

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The search inside one chat (the bug of 2026-11-15: "resident evil" found by the search across
 * chats, not by the chat's own search box, in a chat of a few thousand videos).
 *
 * [TelegramChat] answers `searchChatMessages` the way Telegram treats a release name: the words of
 * a file name are what spaces part, and a word matches whole, so
 * `Resident.Evil.Welcome.To.Raccoon.City.2021.1080p.mkv` is one word that neither "resident evil",
 * "resident" nor "evil" matches. The search across chats found it through its local half (the
 * videos the app had seen); the chat's search asked Telegram alone.
 */
class ChatSearchTest {

    private val chatId = 77L

    private fun video(index: Int, name: String) = MediaItem(
        chatId = chatId, messageId = messageIdOf(index), fileId = index + 1, title = name.substringBeforeLast('.'),
        sizeBytes = 900L * 1024 * 1024, durationSec = 5_000, mimeType = "video/x-matroska", thumbnailFileId = 0,
        miniThumbnail = null, date = 1_700_000_000 - index, fileName = name,
    )

    /** Newest first: video [index] is message 16 * (count - index), with a text message (8 less) after each. */
    private fun messageIdOf(index: Int) = (COUNT - index).toLong() * 16

    /**
     * A chat of [COUNT] videos with a text message after each, the ones in [named] under those
     * names and the rest `Show.N.S01E05.mkv`.
     */
    inner class TelegramChat(private val named: Map<Int, String>) : ChatSearchSource {
        val videos = List(COUNT) { video(it, named[it] ?: "Show.$it.S01E05.mkv") }
        var searches = 0
        var histories = 0
        var online = true
        /** Failures to throw, in turn, before answering again. */
        val searchFailures = ArrayDeque<Exception>()
        val historyFailures = ArrayDeque<Exception>()

        private fun telegramMatches(item: MediaItem, query: String): Boolean {
            val words = item.fileName.lowercase().split(' ').filter { it.isNotEmpty() }
            return query.lowercase().split(' ').filter { it.isNotEmpty() }.all { it in words }
        }

        override suspend fun search(query: String, cursors: MediaCursors, limit: Int): MediaPage {
            searches++
            searchFailures.removeFirstOrNull()?.let { throw it }
            val from = cursors.video
            val found = videos.asSequence().filter { from == 0L || it.messageId < from }.filter { telegramMatches(it, query) }.take(limit).toList()
            val done = found.size < limit
            val next = cursors.copy(video = found.lastOrNull()?.messageId ?: from, videoDone = done, documentDone = true, animationDone = true)
            return MediaPage(found, next, done)
        }

        override suspend fun history(fromMessageId: Long, limit: Int, onlyLocal: Boolean): ChatHistoryPage {
            histories++
            historyFailures.removeFirstOrNull()?.let { throw it }
            // Every message id, videos and the text messages between them, newest first.
            val top = COUNT.toLong() * 16
            val start = if (fromMessageId == 0L) top else fromMessageId - 8
            val ids = generateSequence(start) { it - 8 }.takeWhile { it > 0 }.take(limit).toList()
            val byId = videos.associateBy { it.messageId }
            val items = ids.mapNotNull { byId[it] }
            return ChatHistoryPage(items, ids.size, if (ids.size < limit) 0L else ids.last())
        }

        override suspend fun online(): Boolean = online
    }

    /** The chat's search as it was until this fix (BrowseViewModel.firstPage): Telegram alone, the query whole, then its longest words. */
    private suspend fun searchedAsBefore(chat: TelegramChat, query: String): List<MediaItem> {
        val whole = chat.search(query, MediaCursors(), 40).items
        if (whole.isNotEmpty()) return Fuzzy.rank(whole, query) { it.searchText }
        for (word in Fuzzy.tokens(query).filter { it.length >= 3 }.sortedByDescending { it.length }.take(3)) {
            val page = chat.search(word, MediaCursors(), 40).items
            if (page.isNotEmpty()) return Fuzzy.rank(page, query) { it.searchText }
        }
        return emptyList()
    }

    private val dotted = "Resident.Evil.Welcome.To.Raccoon.City.2021.1080p.mkv"

    @Test
    fun `the bug a dotted name outside the loaded window was never found and now is`() = runBlocking {
        // Index 200: past the 120 videos the grid had loaded, inside the newest 500 messages.
        val chat = TelegramChat(mapOf(200 to dotted))
        val loaded = chat.videos.take(120)
        assertEquals(emptyList(), searchedAsBefore(chat, "resident evil"), "the search before the fix")

        val run = ChatSearchRun(chat, "resident evil", loaded, chatId)
        assertTrue(run.local().items.isEmpty(), "not among what was loaded")
        val answer = run.first()
        assertEquals(listOf(dotted), answer.items.map { it.fileName })
        assertEquals(ChatSearchHow.Scanned, answer.how)
        assertTrue(answer.canGoDeeper, "a chat of 5,000 videos is not read to its start in one go")
        assertEquals(ChatSearch.SCAN_PAGES * ChatSearch.SCAN_PAGE, answer.scanned)
    }

    @Test
    fun `a dotted name already loaded is the first answer before Telegram is asked`() = runBlocking {
        val chat = TelegramChat(mapOf(30 to dotted))
        val run = ChatSearchRun(chat, "  Resident   EVIL ", chat.videos.take(120), chatId)
        assertEquals(listOf(dotted), run.local().items.map { it.fileName })
        assertEquals(0, chat.searches + chat.histories)
        // And Telegram's empty answer does not take it away.
        assertEquals(listOf(dotted), run.first().items.map { it.fileName })
    }

    @Test
    fun `a match deep in the chat is reached by Search deeper, a bounded round at a time, and the start ends it`() = runBlocking {
        val chat = TelegramChat(mapOf(3_000 to dotted))
        val run = ChatSearchRun(chat, "raccoon city", emptyList(), chatId)
        var answer = run.first()
        assertTrue(answer.items.isEmpty())
        var rounds = 0
        while (answer.items.isEmpty() && answer.canGoDeeper) {
            val before = chat.histories
            answer = run.deeper()
            assertTrue(chat.histories - before <= ChatSearch.SCAN_PAGES + 2, "one round is bounded")
            rounds++
        }
        assertEquals(listOf(dotted), answer.items.map { it.fileName })
        assertTrue(rounds in 10..13, "rounds $rounds")
        while (answer.canGoDeeper) answer = run.deeper()
        val after = chat.histories
        assertFalse(run.deeper().canGoDeeper)
        assertEquals(after, chat.histories, "the chat's start is never asked again")
        assertEquals(COUNT * 2, answer.scanned)
    }

    @Test
    fun `Telegram's answer pages on with its cursors and adds under what is listed without reordering it`() = runBlocking {
        val named = (0 until 180).associate { it * 10 to "Night Train ${it * 10}.mkv" }
        val chat = TelegramChat(named)
        // One copy loaded already, an old one.
        val run = ChatSearchRun(chat, "night train", chat.videos.take(1_000).filter { it.fileName == "Night Train 990.mkv" }, chatId)
        assertEquals(listOf("Night Train 990.mkv"), run.local().items.map { it.fileName })
        var answer = run.first()
        assertEquals(ChatSearchHow.Server, answer.how)
        assertEquals("Night Train 990.mkv", answer.items.first().fileName, "what was listed stays first")
        assertEquals(ChatSearch.PAGE + 1, answer.items.size)
        assertFalse(answer.endReached)
        val shown = answer.items
        answer = run.more()
        assertEquals(shown, answer.items.take(shown.size), "a page never moves a card above it")
        while (!answer.endReached) answer = run.more()
        assertEquals(180, answer.items.size)
        assertEquals(180, answer.items.map { it.messageId }.toSet().size, "each once")
        assertTrue(chat.histories <= ChatSearch.SCAN_PAGES + 2, "one round of the history beside Telegram, no more")
    }

    @Test
    fun `a dotted copy in the newest part is found beside what Telegram's search found`() = runBlocking {
        val chat = TelegramChat(mapOf(100 to dotted, 4_500 to "Resident Evil 2002.mkv"))
        val answer = ChatSearchRun(chat, "resident evil", emptyList(), chatId).first()
        assertEquals(ChatSearchHow.Server, answer.how)
        assertEquals(listOf("Resident Evil 2002.mkv", dotted), answer.items.map { it.fileName })
    }

    @Test
    fun `the release name spellings are asked when the words find nothing`() = runBlocking {
        val chat = TelegramChat(mapOf(4_000 to "Resident_Evil 2002.mkv"))
        val answer = ChatSearchRun(chat, "resident evil", emptyList(), chatId).first()
        assertEquals(listOf("Resident_Evil 2002.mkv"), answer.items.map { it.fileName })
        assertEquals(ChatSearchHow.Server, answer.how)
        assertEquals(listOf("Resident evil", "resident_evil", "resident.evil", "resident", "evil"), ChatSearch.spellings("Resident  evil"))
    }

    @Test
    fun `a short flood wait is waited out once by this search, a long one reads the history instead`() = runBlocking {
        val chat = TelegramChat(mapOf(10 to "Night Train.mkv"))
        chat.searchFailures += Exception("FLOOD_WAIT_5")
        val waited = mutableListOf<Long>()
        val answer = ChatSearchRun(chat, "night train", emptyList(), chatId, wait = { waited += it }).first()
        assertEquals(listOf(5_000L), waited)
        assertEquals(ChatSearchHow.Server, answer.how)

        val longer = TelegramChat(mapOf(10 to "Night Train.mkv"))
        longer.searchFailures += Exception("Too Many Requests: retry after 600")
        val waitedLong = mutableListOf<Long>()
        val fallback = ChatSearchRun(longer, "night train", emptyList(), chatId, wait = { waitedLong += it }).first()
        assertTrue(waitedLong.isEmpty())
        assertEquals(ChatSearchHow.Scanned, fallback.how)
        assertEquals(listOf("Night Train.mkv"), fallback.items.map { it.fileName })

        // Two flood waits in a row: the second is not waited out, so retries stop by themselves.
        val twice = TelegramChat(mapOf(10 to "Night Train.mkv"))
        twice.searchFailures += Exception("FLOOD_WAIT_3")
        twice.searchFailures += Exception("FLOOD_WAIT_3")
        val waitedTwice = mutableListOf<Long>()
        val run = ChatSearchRun(twice, "night train", emptyList(), chatId, wait = { waitedTwice += it })
        assertEquals(ChatSearchHow.Scanned, run.first().how)
        assertEquals(listOf(3_000L), waitedTwice)
        assertEquals(2, twice.searches)
    }

    @Test
    fun `after a flood wait the further spellings and pages are not asked`() = runBlocking {
        for (failure in listOf("FLOOD_WAIT_3", "Too Many Requests: retry after 600")) {
            val chat = TelegramChat(mapOf(10 to "Night Train 1.mkv", 20 to "Night.Train.2160p.mkv"))
            var calls = 0
            // The words answer, the first release spelling meets the flood.
            val source = object : ChatSearchSource by chat {
                override suspend fun search(query: String, cursors: MediaCursors, limit: Int): MediaPage {
                    if (++calls == 2) throw Exception(failure)
                    return chat.search(query, cursors, limit)
                }
            }
            val answer = ChatSearchRun(source, "night train", emptyList(), chatId, wait = {}).first()
            assertEquals(ChatSearchHow.Server, answer.how, failure)
            assertEquals(if (failure.startsWith("FLOOD")) 3 else 2, calls, failure)
        }
    }

    @Test
    fun `a failed search reads the history, and when that fails too the failure is the answer`() = runBlocking {
        val chat = TelegramChat(mapOf(10 to "Night Train.mkv"))
        chat.searchFailures += Exception("Request aborted")
        assertEquals(listOf("Night Train.mkv"), ChatSearchRun(chat, "night", emptyList(), chatId).first().items.map { it.fileName })

        val broken = TelegramChat(emptyMap())
        broken.searchFailures += Exception("Request aborted")
        broken.historyFailures += Exception("Chat not found")
        val answer = ChatSearchRun(broken, "night", emptyList(), chatId).first()
        assertTrue(answer.items.isEmpty())
        assertNotNull(answer.failed)
        assertEquals(1, broken.histories)
    }

    @Test
    fun `offline the search reads only what is on the device and says so`() = runBlocking {
        val chat = TelegramChat(mapOf(10 to dotted))
        chat.online = false
        val answer = ChatSearchRun(chat, "raccoon", emptyList(), chatId).first()
        assertEquals(ChatSearchHow.Offline, answer.how)
        assertEquals(0, chat.searches)
        assertEquals(listOf(dotted), answer.items.map { it.fileName })
    }

    @Test
    fun `the TDLib calls of a first answer are bounded`() = runBlocking {
        val chat = TelegramChat(emptyMap())
        val run = ChatSearchRun(chat, "one two three four five six", emptyList(), chatId)
        run.first()
        assertTrue(chat.searches <= 7, "searches ${chat.searches}")
        assertTrue(chat.histories <= ChatSearch.SCAN_PAGES + 2, "histories ${chat.histories}")
        assertNull(run.first().failed)
    }

    @Test
    fun `the local match takes every word as a prefix in any order, folding case, accents and punctuation`() {
        assertTrue(ChatSearch.matches(dotted, "evil resid"))
        assertTrue(ChatSearch.matches(dotted, "RACCOON  city 2021"))
        assertTrue(ChatSearch.matches("Pokémon_The+Movie-2000.mkv", "pokemon movie"))
        assertFalse(ChatSearch.matches(dotted, "resident evil apocalypse"))
        assertFalse(ChatSearch.matches(dotted, "vil"), "a prefix, not any substring")
        assertFalse(ChatSearch.matches(dotted, " ... "))
        assertEquals(emptyList(), ChatSearch.spellings("   "))
        assertEquals(listOf("severance"), ChatSearch.spellings("severance"))
    }

    /**
     * HX98 (2026-12-03): the words as typed found the small captioned copy, so the release
     * spellings were never asked and the large release-named file deep in the chat (past the
     * history round) was missing. Telegram here matches each word as a prefix of a word of the name.
     */
    @Test
    fun `a hit for the words as typed still asks the release spellings, so the big release-named file is found`() = runBlocking {
        val big = "Harbour.Notes.2023.2160p.mkv"
        val chat = TelegramChat(mapOf(5 to "Harbour Notes 720p.mp4", 3_000 to big))
        val asked = mutableListOf<String>()
        val prefixTelegram = object : ChatSearchSource by chat {
            override suspend fun search(query: String, cursors: MediaCursors, limit: Int): MediaPage {
                asked += query
                val words = query.lowercase().split(' ').filter { it.isNotEmpty() }
                val found = chat.videos.filter { item ->
                    val have = item.fileName.lowercase().split(' ')
                    words.all { word -> have.any { it.startsWith(word) } }
                }.take(limit)
                return MediaPage(found, cursors.copy(videoDone = true, documentDone = true, animationDone = true), true)
            }
        }
        val answer = ChatSearchRun(prefixTelegram, "harbour notes", emptyList(), chatId).first()
        assertEquals(ChatSearchHow.Server, answer.how)
        assertEquals(setOf("Harbour Notes 720p.mp4", big), answer.items.map { it.fileName }.toSet())
        assertEquals(listOf("harbour notes", "harbour_notes", "harbour.notes"), asked)
        // A single word has no release spelling, so nothing more is asked.
        assertEquals(emptyList(), ChatSearch.releaseSpellings("harbour"))
        assertEquals(emptyList(), ChatSearch.releaseSpellings("  "))
    }

    /**
     * HX96 review (2026-12-03): the release spellings' finds were added after the words' ones, so the
     * large release-named file was always listed last, even when it was the newest. They are ranked
     * together now, the newest first among equal matches.
     */
    @Test
    fun `a file found by a release spelling is ranked with the words' finds, not after them`() = runBlocking {
        val big = "Harbour.Notes.2160p.mkv"
        val chat = TelegramChat(mapOf(2 to big, 5 to "Harbour Notes 720p.mkv"))
        val prefixTelegram = object : ChatSearchSource by chat {
            override suspend fun search(query: String, cursors: MediaCursors, limit: Int): MediaPage {
                val words = query.lowercase().split(' ').filter { it.isNotEmpty() }
                val found = chat.videos.filter { item ->
                    val have = item.fileName.lowercase().split(' ')
                    words.all { word -> have.any { it.startsWith(word) } }
                }.take(limit)
                return MediaPage(found, cursors.copy(videoDone = true, documentDone = true, animationDone = true), true)
            }
        }
        val answer = ChatSearchRun(prefixTelegram, "harbour notes", emptyList(), chatId).first()
        assertEquals(listOf(big, "Harbour Notes 720p.mkv"), answer.items.take(2).map { it.fileName })
        // Each message once, newest first among equal matches, whichever page brought it.
        val older = video(9, "Harbour Notes 1080p.mkv")
        val newer = video(1, "Harbour.Notes.1080p.mkv")
        assertEquals(listOf(newer.id, older.id), ChatSearch.rankTogether(listOf(older, newer, older), "harbour notes").map { it.id })
    }

    @Test
    fun `an older release-named video is not lost when the other search's page stops short`() = runBlocking {
        val recent = video(1, "Harbour Notes 720p.mp4")
        val newFile = video(2, "Harbour.Notes.S02.mkv")
        val old = video(3_000, "Harbour.Notes.2024.1080p.mkv")
        val chat = TelegramChat(emptyMap())
        // Videos and files are two searches, cut to what both have been read back past, as the app
        // pages a chat ([PageHorizon]). Telegram may hand back fewer than asked and say there is more.
        val twoSearches = object : ChatSearchSource by chat {
            override suspend fun search(query: String, cursors: MediaCursors, limit: Int): MediaPage {
                fun read(found: List<MediaItem>, from: Long): PageHorizon.Read {
                    val left = found.filter { from == 0L || it.messageId < from }.take(1)
                    val done = found.none { left.isNotEmpty() && it.messageId < left.last().messageId }
                    return PageHorizon.Read(left, left.lastOrNull()?.messageId ?: 0L, done)
                }
                val videos = when (query.lowercase()) {
                    "harbour notes" -> listOf(recent)
                    "harbour.notes" -> listOf(old)
                    else -> emptyList()
                }
                // The files' first page holds one, the newest, and there are more after it.
                val files = if (query == "harbour.notes") listOf(newFile, video(4_000, "Other.mkv")) else emptyList()
                val lanes = listOf(PageHorizon.Lane(cursors.video, cursors.videoDone), PageHorizon.Lane(cursors.document, cursors.documentDone))
                val ask = PageHorizon.toAsk(lanes)
                val reads = listOf(
                    if (ask[0]) read(videos, cursors.video) else null,
                    if (ask[1]) read(files, cursors.document) else null,
                )
                val settled = PageHorizon.settle(lanes, ask, reads)
                val next = cursors.copy(
                    video = settled.lanes[0].next, videoDone = settled.lanes[0].done,
                    document = settled.lanes[1].next, documentDone = settled.lanes[1].done, animationDone = true,
                )
                return MediaPage(settled.items, next, next.allDone)
            }
        }
        val answer = ChatSearchRun(twoSearches, "harbour notes", emptyList(), chatId).first()
        assertTrue(old.id in answer.items.map { it.id }, "listed: " + answer.items.map { it.fileName })
    }

    @Test
    fun `merge keeps what is listed and adds the rest once`() {
        val a = video(1, "a.mkv")
        val b = video(2, "b.mkv")
        val c = video(3, "c.mkv")
        assertEquals(listOf(b, a, c), ChatSearch.merge(listOf(b, a), listOf(a, c, b)))
        val listed = listOf(a)
        assertTrue(ChatSearch.merge(listed, listOf(a)) === listed)
    }

    private companion object {
        const val COUNT = 5_000
    }
}
