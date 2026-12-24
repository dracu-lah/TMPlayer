package com.tmplayer.ui.browse

import com.tmplayer.data.FeedLane
import com.tmplayer.data.FolderFeed
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaPage
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Request counts of Home's folder rows (folders plan, section 3). */
class HomeFolderFeedTest {

    private fun video(chatId: Long, messageId: Long, date: Int) = MediaItem(
        chatId = chatId, messageId = messageId, fileId = 1, title = "Holiday.mp4", sizeBytes = 1,
        durationSec = 60, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = date, fileName = "Holiday.mp4",
    )

    private class Source {
        var windows = 0
        val pages = ArrayList<Long>()
        var fail = false
        var now = 0L
    }

    /** A window that reaches back to date 1000 and holds nothing: every member has one older video. */
    private fun TestScope.feed(source: Source, held: (Long) -> Pair<List<MediaItem>, FeedLane>? = { null }) = HomeFolderFeed(
        scope = backgroundScope,
        clock = { source.now },
        window = {
            source.windows++
            FolderFeed.Window(emptyList(), horizon = 1_000)
        },
        page = { chat ->
            if (source.fail) throw java.io.IOException("FLOOD_WAIT_60")
            source.pages += chat
            MediaPage(listOf(video(chat, chat, chat.toInt())), MediaCursors(), endReached = true)
        },
        held = held,
        keep = { it },
    )

    @Test
    fun `a chat in three folders is read once, and the window is shared`() = runTest {
        val source = Source()
        val feed = feed(source)
        feed.read(2, listOf(1L, 2L))
        feed.read(3, listOf(1L))
        feed.read(4, listOf(2L, 1L))
        assertEquals(1, source.windows)
        assertEquals(listOf(1L, 2L), source.pages.sorted())
        assertEquals(2, feed.reads.value.getValue(4).videos.size)
    }

    @Test
    fun `a row and a visit stop at their caps`() = runTest {
        val source = Source()
        val feed = feed(source)
        feed.rowCap = HomeFolderFeed.TV_ROW_CHATS
        feed.visitCap = HomeFolderFeed.TV_VISIT_CHATS
        for (folder in 0 until 5) feed.read(folder + 2, (1L..8L).map { it + folder * 100 })
        assertEquals(18, source.pages.size)
        assertEquals(6, feed.reads.value.getValue(2).videos.size)
        assertTrue(feed.reads.value.getValue(6).videos.isEmpty())
    }

    @Test
    fun `an idle refresh asks for the window alone`() = runTest {
        val source = Source()
        val feed = feed(source)
        feed.read(2, listOf(1L, 2L))
        feed.refresh()
        feed.read(2, listOf(1L, 2L))
        assertEquals(2, source.windows)
        assertEquals(2, source.pages.size)
    }

    @Test
    fun `a chat Home already read costs nothing`() = runTest {
        val source = Source()
        val feed = feed(source) { chat -> listOf(video(chat, 9, 9)) to FeedLane(chat, done = true) }
        feed.read(2, listOf(1L, 2L))
        assertTrue(source.pages.isEmpty())
        assertEquals(2, feed.reads.value.getValue(2).videos.size)
    }

    @Test
    fun `a failed read keeps the tiles, and giving up lets an empty row go`() = runTest {
        val source = Source()
        val feed = feed(source)
        feed.seed(2, listOf(video(1, 1, 1)))
        source.fail = true
        assertTrue(runCatching { feed.read(2, listOf(1L)) }.isFailure)
        assertEquals(1, feed.reads.value.getValue(2).videos.size)
        feed.giveUp(3)
        assertTrue(feed.reads.value.getValue(3).loaded)
        source.fail = false
        feed.read(2, listOf(1L))
        assertEquals(listOf(1L), source.pages)
    }

    @Test
    fun `a folder row passes the same gate as every other row`() {
        val chat = com.tmplayer.data.ChatSummary(1L, "Chat", null, 0, com.tmplayer.data.ChatKind.Channel)
        fun allows(c: com.tmplayer.data.ChatSummary, added: Set<Long>?, kids: Set<Long>?, marked: Boolean = false) =
            homeFolderAllows(c, added, favourites = emptySet(), kidsAllowed = kids, showSensitive = marked)
        assertTrue(allows(chat, null, null))
        assertTrue(!allows(chat, setOf(2L), null))
        assertTrue(!allows(chat, null, setOf(2L)))
        assertTrue(!allows(chat.copy(isSensitive = true), null, null))
        assertTrue(allows(chat.copy(isSensitive = true), null, null, marked = true))
        assertTrue(!allows(chat.copy(isSensitive = true), null, setOf(1L), marked = true))
        assertTrue(!allows(chat.copy(sensitiveKnown = false), null, null))
    }

}
