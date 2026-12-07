package com.tmplayer.ui.browse

import com.tmplayer.data.FeedLane
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaPage
import com.tmplayer.data.PageHorizon
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Home's first read of a chat (SP1, 2026-12-08): 50 a search and at most 2 pages, where it was 20
 * and 4. A small chat must read exactly as before, in the same order; a chat with more must still
 * read on from where Home stopped (See all), with nothing skipped and nothing twice.
 */
class HomeReadsTest {

    /**
     * A chat as [com.tmplayer.data.ChatRepository.mediaPage] reads it: three searches (videos,
     * documents, silent clips), each from its own cursor, settled with [PageHorizon]. [short] is
     * the most Telegram gives per search whatever was asked (Saved Messages gave 8 of 20).
     */
    private class FakeChat(val lanes: List<List<Long>>, val short: Int = Int.MAX_VALUE) {
        var searches = 0
        var rounds = 0

        private fun search(lane: Int, from: Long, limit: Int): PageHorizon.Read {
            searches++
            val older = lanes[lane].sortedDescending().filter { from == 0L || it < from }
            val answer = older.take(minOf(limit, short))
            return PageHorizon.Read(answer.map(::video), answer.lastOrNull() ?: from, answer.size == older.size)
        }

        fun page(cursors: MediaCursors, pageSize: Int): MediaPage {
            rounds++
            val before = listOf(
                PageHorizon.Lane(cursors.video, cursors.videoDone),
                PageHorizon.Lane(cursors.document, cursors.documentDone),
                PageHorizon.Lane(cursors.animation, cursors.animationDone),
            )
            val ask = PageHorizon.toAsk(before)
            val reads = before.indices.map { i -> if (ask[i]) search(i, before[i].next, pageSize) else null }
            val settled = PageHorizon.settle(before, ask, reads)
            val next = cursors.copy(
                video = settled.lanes[0].next, document = settled.lanes[1].next, animation = settled.lanes[2].next,
                videoDone = settled.lanes[0].done, documentDone = settled.lanes[1].done, animationDone = settled.lanes[2].done,
            )
            return MediaPage(settled.items, next, next.allDone)
        }

        val all: List<Long> get() = lanes.flatten().distinct().sortedDescending()
    }

    private companion object {
        fun video(id: Long) = MediaItem(
            chatId = 7, messageId = id, fileId = id.toInt(), title = "Video $id", sizeBytes = 1L shl 20,
            durationSec = 60, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = id.toInt(),
        )

        /** [videos] videos, [documents] documents and [clips] silent clips, interleaved the way a chat posts them. */
        fun chat(videos: Int, documents: Int, clips: Int, short: Int = Int.MAX_VALUE) = FakeChat(
            listOf(
                (1..videos).map { it * 3L },
                // Documents reach far further back than videos, as in a real chat (issue 44).
                (1..documents).map { it * 30L + 1 },
                (1..clips).map { it * 3L + 2 },
            ),
            short,
        )
    }

    private fun readOld(chat: FakeChat) = runBlocking { HomeReads.read(7, pages = 4, enough = 20) { chat.page(it, 20) } }

    private fun readNew(chat: FakeChat) = runBlocking { HomeReads.read(7) { chat.page(it, HomeReads.CHAT_PAGE) } }

    /** What a See all page reads on from [lane]: grid pages of 40 until the chat runs out. */
    private fun readOn(chat: FakeChat, lane: FeedLane): List<MediaItem> {
        val out = ArrayList<MediaItem>()
        var cursors = lane.cursors
        var done = lane.done
        var guard = 0
        while (!done && guard++ < 100) {
            val page = chat.page(cursors, 40)
            out += page.items
            cursors = page.cursors
            done = page.endReached || page.cursors.allDone
        }
        return out
    }

    @Test
    fun `the start-up read is 50 a search and at most 2 pages`() {
        assertEquals(50, HomeReads.CHAT_PAGE)
        assertEquals(2, HomeReads.HOME_PAGES)
    }

    @Test
    fun `a small chat reads the same videos in the same order as with 20 a search and 4 pages`() {
        val shapes = listOf(
            Triple(0, 0, 0), Triple(1, 0, 0), Triple(5, 3, 2), Triple(0, 12, 0), Triple(19, 19, 19),
            Triple(20, 20, 20), Triple(12, 3, 0), Triple(8, 1, 8),
        )
        for ((v, d, c) in shapes) {
            val (old, oldLane) = readOld(chat(v, d, c))
            val (new, newLane) = readNew(chat(v, d, c))
            val label = "$v videos, $d documents, $c clips"
            assertEquals(label, old.map { it.messageId }, new.map { it.messageId })
            assertEquals(label, chat(v, d, c).all, new.map { it.messageId })
            assertEquals(label, oldLane.done, newLane.done)
        }
    }

    @Test
    fun `a chat Telegram answers short reads the same as before up to two pages, and the rest stays readable`() {
        val shapes = listOf(Triple(12, 3, 0), Triple(8, 1, 8), Triple(5, 3, 2), Triple(19, 19, 19), Triple(40, 10, 30))
        for ((v, d, c) in shapes) {
            val before = chat(v, d, c, short = 8)
            val (old, _) = readOld(before)
            val chat = chat(v, d, c, short = 8)
            val (new, lane) = readNew(chat)
            val label = "$v videos, $d documents, $c clips, answers of at most 8"
            // The same videos in the same order, newest first: what two pages read, all of it when
            // 20 a search was done within two pages too.
            if (before.rounds <= HomeReads.HOME_PAGES) assertEquals(label, old.map { it.messageId }, new.map { it.messageId })
            else assertEquals(label, old.map { it.messageId }.take(new.size), new.map { it.messageId })
            assertEquals(label, chat.all, (new + readOn(chat, lane)).map { it.messageId })
        }
    }

    @Test
    fun `a big chat is one round of three searches, where 20 a search took more`() {
        val chat = chat(300, 300, 300)
        val (items, lane) = readNew(chat)
        assertEquals(1, chat.rounds)
        assertEquals(3, chat.searches)
        assertTrue(items.size >= HomeReads.ROW_ENOUGH)
        assertTrue(!lane.done)
    }

    @Test
    fun `a chat Telegram answers short takes at most two rounds`() {
        val chat = chat(300, 300, 300, short = 4)
        val (items, _) = readNew(chat)
        assertTrue("rounds ${chat.rounds}", chat.rounds <= HomeReads.HOME_PAGES)
        assertTrue("searches ${chat.searches}", chat.searches <= 3 * HomeReads.HOME_PAGES)
        assertTrue(items.isNotEmpty())
    }

    @Test
    fun `See all reads on from where Home stopped, nothing skipped and nothing twice`() {
        for (short in listOf(Int.MAX_VALUE, 8)) {
            val chat = chat(120, 40, 90, short)
            val (items, lane) = readNew(chat)
            val rest = readOn(chat, lane)
            assertEquals("answers of at most $short", chat.all, (items + rest).map { it.messageId })
        }
    }

    @Test
    fun `a read cut to the row's keep is wound back, so See all still skips nothing`() {
        for (keep in listOf(1, 10, 60, 149)) {
            val chat = chat(120, 40, 90)
            val (items, lane) = readNew(chat)
            val window = items.take(keep)
            val back = HomeReads.windBack(lane, window)
            assertTrue(!back.done)
            assertEquals(window.minOf { it.date }, back.oldest)
            val rest = readOn(chat, back)
            assertEquals("keeping $keep", chat.all, (window + rest).map { it.messageId })
        }
    }

    @Test
    fun `winding back to nothing keeps the lane, and a chat read whole stays readable to its end`() {
        val lane = FeedLane(7, MediaCursors(video = 30, videoDone = true, documentDone = true, animationDone = true), oldest = 3, done = true)
        assertEquals(lane, HomeReads.windBack(lane, emptyList()))
        val chat = chat(10, 2, 0)
        val (items, whole) = readNew(chat)
        assertTrue(whole.done)
        val window = items.take(4)
        assertEquals(chat.all, (window + readOn(chat, HomeReads.windBack(whole, window))).map { it.messageId })
    }
}
