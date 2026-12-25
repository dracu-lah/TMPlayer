package com.tmplayer.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** How far a notice check reads a chat back: to the mark, bounded, and nothing on a failed page. */
class NewestSinceTest {

    private fun video(id: Long) = MediaItem(
        chatId = 1, messageId = id, fileId = id.toInt(), title = "Episode $id", sizeBytes = 500_000_000L,
        durationSec = 0, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0,
    )

    private var pages = 0

    /** A chat of videos 1..[count], served newest first, ten a page; page [failsAt] throws. */
    private fun chat(count: Long, failsAt: Int = 0): suspend (MediaCursors) -> MediaPage = { cursors ->
        if (++pages == failsAt) throw IOException("line lost")
        val from = if (cursors.video == 0L) count else cursors.video - 1
        val items = (from downTo maxOf(1L, from - 9)).map(::video)
        val end = items.isEmpty() || items.last().messageId == 1L
        MediaPage(items, cursors.copy(video = items.lastOrNull()?.messageId ?: 0L), end)
    }

    private fun news(mark: Long, latest: List<MediaItem>?) = NewVideoAlerts.diff(
        listOf(1L),
        mapOf(1L to mark),
        if (latest == null) emptyMap() else mapOf(1L to latest),
        emptyMap(),
    )

    private val searched = mutableListOf<Long>()

    private suspend fun round(chats: List<Long>, marks: Map<Long, Long>, waiting: List<Long>, news: Set<Long>) =
        NewestSince.round(chats, marks, waiting, NewVideoAlerts.MAX_CHATS, lastId = { if (it in news) 20L else 10L }) { chatId, _ ->
            searched += chatId
            listOf(video(20).copy(chatId = chatId))
        }

    @Test
    fun `of forty starred chats only the one with news is searched`() = runBlocking {
        val chats = (1L..40L).toList()
        val marks = chats.associateWith { 10L }
        val round = round(chats, marks, emptyList(), news = setOf(39L))
        assertEquals(listOf(39L), searched)
        val diff = NewVideoAlerts.diff(chats, marks, round.latest, emptyMap())
        assertEquals(listOf(39L), diff.news.map { it.chatId })
        assertEquals(marks + (39L to 20L), diff.seen)
    }

    @Test
    fun `thirty chats with news are 24 now and the other six at the next check`() = runBlocking {
        val chats = (1L..30L).toList()
        var marks = chats.associateWith { 10L }
        val now = round(chats, marks, emptyList(), news = chats.toSet())
        assertEquals(chats.take(24).toSet(), now.latest.keys)
        assertEquals(chats.drop(24), now.waiting)
        marks = NewVideoAlerts.diff(chats, marks, now.latest, emptyMap()).seen
        // The first 24 post again meanwhile: the six left over still go first.
        val next = NewestSince.round(chats, marks, now.waiting, 24, lastId = { 30L }) { _, _ -> emptyList() }
        assertTrue(next.latest.keys.containsAll(chats.drop(24)))
    }

    @Test
    fun `starred chats go before the others, and a chat that says nothing is read`() = runBlocking {
        val read = mutableListOf<Long>()
        NewestSince.round(listOf(1L, 2L, 3L), mapOf(1L to 10L, 2L to 10L), emptyList(), 2, lastId = { null }, first = { it == 3L }) { chatId, _ ->
            read += chatId
            emptyList()
        }
        assertEquals(listOf(3L, 1L), read)
    }

    @Test
    fun `thirty new videos give thirty`() = runBlocking {
        val diff = news(100, NewestSince.read(100L, chat(130)))
        assertEquals(30, diff.news.single().count)
        assertEquals(mapOf(1L to 130L), diff.seen)
    }

    @Test
    fun `no mark reads one page, and so does a chat with nothing new`() = runBlocking {
        assertEquals(10, NewestSince.read(null, chat(130)).size)
        assertEquals(1, pages)
        NewestSince.read(130L, chat(130))
        assertEquals(2, pages)
    }

    @Test
    fun `reading stops after five pages and at the start of the chat`() = runBlocking {
        assertEquals(50, NewestSince.read(1L, chat(500)).size)
        assertEquals(NewestSince.MAX_PAGES, pages)
        assertEquals(15, NewestSince.read(0L, chat(15)).size)
    }

    @Test
    fun `a page with one search failed keeps the mark, first or later`() = runBlocking {
        for (failed in 1..2) {
            pages = 0
            val whole = chat(130)
            val latest = runCatchingCancellable {
                NewestSince.read(100L) { cursors -> whole(cursors).let { it.copy(partial = pages == failed) } }
            }.getOrNull()
            assertEquals(mapOf(1L to 100L), news(100, latest).seen)
        }
        // No mark yet: there is nothing to keep, what answered sets the first one.
        assertEquals(10, NewestSince.read(null) { chat(130)(it).copy(partial = true) }.size)
    }

    @Test
    fun `a failed second page leaves the mark where it was and announces nothing`() = runBlocking {
        val latest = runCatchingCancellable { NewestSince.read(100L, chat(130, failsAt = 2)) }.getOrNull()
        val diff = news(100, latest)
        assertTrue(diff.news.isEmpty())
        assertEquals(mapOf(1L to 100L), diff.seen)
    }
}
