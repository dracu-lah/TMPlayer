package com.tmplayer.data

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderFeedTest {

    private fun video(chatId: Long, messageId: Long, date: Int) = MediaItem(
        chatId = chatId, messageId = messageId, fileId = messageId.toInt(), title = "Holiday.mp4", sizeBytes = 1,
        durationSec = 60, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = date, fileName = "Holiday.mp4",
    )

    /** Each chat's videos, newest first, and a search over all of them that answers with [top]. */
    private class Account(val chats: Map<Long, List<MediaItem>>) {
        fun window(top: Int): FolderFeed.Window {
            val all = chats.values.flatten().sortedWith(FeedMerge.newestFirst)
            val found = all.take(top)
            return FolderFeed.window(found, listOf(RecentHorizon.Answer(found.map { it.date }, more = all.size > top)))
        }

        fun page(chat: Long, cursors: MediaCursors, size: Int): MediaPage {
            val videos = chats[chat].orEmpty()
            val from = cursors.video.toInt()
            val items = videos.drop(from).take(size)
            val next = from + items.size
            return MediaPage(items, MediaCursors(video = next.toLong()), endReached = next >= videos.size)
        }
    }

    private fun account(random: Random): Account {
        val chats = (1L..(1 + random.nextInt(12))).associateWith { chat ->
            val dates = List(random.nextInt(30)) { 1 + random.nextInt(if (random.nextBoolean()) 50 else 100_000) }
            dates.sortedDescending().mapIndexed { at, date -> video(chat, (1_000 - at).toLong(), date) }
        }
        return Account(chats)
    }

    private fun read(account: Account, state: FolderFeed.State, cap: Int, size: Int): FolderFeed.State {
        var now = state
        while (true) {
            val lane = FolderFeed.next(now, FolderFeed.ROW_VIDEOS, cap) ?: return now
            now = FolderFeed.read(now, lane.chatId, account.page(lane.chatId, lane.cursors, size))
        }
    }

    @Test
    fun `it shows what a full read would, on 200 random accounts`() {
        val random = Random(2026)
        repeat(200) { run ->
            val account = account(random)
            val members = account.chats.keys.filter { random.nextInt(3) > 0 }
            // A last message may be newer than the last video, and is not always known.
            val lastDates = account.chats.mapNotNull { (chat, videos) ->
                val newest = videos.firstOrNull()?.date ?: 0
                if (random.nextInt(4) == 0) null else chat to newest + random.nextInt(10)
            }.toMap()
            val start = FolderFeed.start(members, lastDates, account.window(random.nextInt(1, 40)))
            val state = read(account, start, cap = 10_000, size = 1 + random.nextInt(7))
            val whole = members.flatMap { account.chats.getValue(it) }.sortedWith(FeedMerge.newestFirst)
            assertEquals(
                "run $run",
                whole.take(FolderFeed.ROW_VIDEOS).map { it.id },
                FolderFeed.shown(state, FolderFeed.ROW_VIDEOS, 10_000).map { it.id },
            )
        }
    }

    @Test
    fun `a search that found nothing yet has more leaves every member to be read`() {
        val answers = listOf(RecentHorizon.Answer(listOf(90, 80), more = false), RecentHorizon.Answer(emptyList(), more = true))
        val window = FolderFeed.window(listOf(video(1, 1, 90)), answers)
        assertTrue(window.videos.isEmpty())
        val start = FolderFeed.start(listOf(1L), emptyMap(), window)
        assertEquals(1L, FolderFeed.next(start, FolderFeed.ROW_VIDEOS, 6)?.chatId)
    }

    @Test
    fun `a window that already holds ten asks for nothing`() {
        val account = Account(mapOf(1L to List(40) { video(1, 100L - it, 100 - it) }))
        val start = FolderFeed.start(listOf(1L), emptyMap(), account.window(30))
        assertNull(FolderFeed.next(start, FolderFeed.ROW_VIDEOS, 6))
        assertEquals(10, FolderFeed.shown(start, FolderFeed.ROW_VIDEOS, 6).size)
    }

    @Test
    fun `the cap stops the reading and what was found is shown`() {
        val account = Account((1L..300L).associateWith { chat -> listOf(video(chat, 1, 1_000 - chat.toInt())) })
        val start = FolderFeed.start((1L..300L).toList(), emptyMap(), FolderFeed.Window(emptyList(), 2_000))
        val state = read(account, start, cap = 6, size = 100)
        assertEquals(6, state.reads)
        assertEquals(6, FolderFeed.shown(state, FolderFeed.ROW_VIDEOS, 6).size)
    }

    @Test
    fun `a page another row paid for stays outside the cap`() {
        val start = FolderFeed.start(listOf(1L, 2L), emptyMap(), FolderFeed.Window(emptyList(), 50))
        val page = MediaPage(listOf(video(1, 1, 40)), MediaCursors(video = 1), endReached = true)
        val state = FolderFeed.read(start, 1, page, counted = false)
        assertEquals(0, state.reads)
        assertEquals(2L, FolderFeed.next(state, FolderFeed.ROW_VIDEOS, 1)?.chatId)
    }

    @Test
    fun `no members and a window that saw everything need no read`() {
        val empty = FolderFeed.start(emptyList(), emptyMap(), FolderFeed.Window(emptyList(), 50))
        assertNull(FolderFeed.next(empty, 10, 6))
        val whole = Account(mapOf(1L to listOf(video(1, 1, 5))))
        val all = FolderFeed.start(listOf(1L, 2L), emptyMap(), whole.window(100))
        assertNull(FolderFeed.next(all, 10, 6))
        assertTrue(FolderFeed.shown(all, 10, 6).single().date == 5)
    }
}
