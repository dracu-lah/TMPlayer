package com.tmplayer.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bounds on what the screens keep once left ([MemoryBudget], [ChatGrid.trimmedTo]) and on
 * what a grid reads by itself ([VideoFaceting.mayLoadIdle]). Mi TV stick, 2026-12-06: a chat of
 * split archives read itself to its start, and the chats left behind kept every page they read.
 */
class MemoryBudgetTest {

    private fun video(messageId: Long) = MediaItem(
        chatId = 7,
        messageId = messageId,
        fileId = messageId.toInt(),
        title = "v$messageId.mp4",
        sizeBytes = 1,
        durationSec = 60,
        mimeType = "video/mp4",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = messageId.toInt(),
        fileName = "v$messageId.mp4",
    )

    private fun archive(messageId: Long) = ArchiveFile(7, messageId, messageId.toInt(), "set.zip.00$messageId", 2_000, 9, ArchiveKind.Zip)

    /** A listing read [count] videos deep, newest (highest id) first. */
    private fun grid(count: Int) = ChatGrid(
        items = (count downTo 1).map { video(it.toLong() * 10) },
        cursors = MediaCursors(video = 10, document = 10, animation = 10, videoDone = true),
        endReached = true,
        archives = listOf(archive(count * 10L - 5), archive(15)),
        scrollIndex = 400,
        scrollOffset = 12,
    )

    @Test
    fun `a small heap keeps little, a roomy one more, an unknown one counts as roomy`() {
        // The Mi TV: a 160 MB heap, 32 bit on 1 GB.
        assertEquals(MemoryBudget.GRID_ITEMS_TIGHT, MemoryBudget.keptGridItems(160, tight = true))
        assertEquals(MemoryBudget.GRID_ITEMS_TIGHT, MemoryBudget.keptGridItems(160, tight = false))
        assertEquals(MemoryBudget.GRID_ITEMS_TIGHT, MemoryBudget.keptGridItems(512, tight = true))
        assertEquals(MemoryBudget.GRID_ITEMS_MID, MemoryBudget.keptGridItems(256, tight = false))
        assertEquals(MemoryBudget.GRID_ITEMS_ROOMY, MemoryBudget.keptGridItems(512, tight = false))
        assertEquals(MemoryBudget.GRID_ITEMS_ROOMY, MemoryBudget.keptGridItems(0, tight = false))
        assertEquals(2, MemoryBudget.keptShelves(96, tight = false))
        assertEquals(6, MemoryBudget.keptShelves(512, tight = false))
        assertEquals(Int.MAX_VALUE, MemoryBudget.shelfItems(512, tight = false))
        assertTrue(MemoryBudget.shelfItems(160, tight = true) < 1_000)
    }

    @Test
    fun `garbage memory classes never give a negative or zero bound`() {
        for (mb in listOf(Int.MIN_VALUE, -1, 0, 1, 191, 192, 193, 256, 257, Int.MAX_VALUE)) {
            for (tight in listOf(true, false)) {
                assertTrue(MemoryBudget.keptGridItems(mb, tight) > 0)
                assertTrue(MemoryBudget.keptShelves(mb, tight) > 0)
                assertTrue(MemoryBudget.shelfItems(mb, tight) > 0)
            }
        }
    }

    @Test
    fun `a long listing left behind keeps its first videos and reads on from the oldest kept`() {
        val long = grid(20_000)
        val kept = long.trimmedTo(240)
        assertEquals(240, kept.items.size)
        assertEquals(long.items.take(240), kept.items)
        val oldest = kept.items.minOf { it.messageId }
        assertEquals(MediaCursors(video = oldest, document = oldest, animation = oldest), kept.cursors)
        assertFalse(kept.endReached)
        // The archive among the kept pages stays, the one far below goes.
        assertEquals(listOf(20_000L * 10 - 5), kept.archives.map { it.messageId })
        // The place scrolled to may lie past what is kept: forgotten.
        assertEquals(0, kept.scrollIndex)
        assertEquals(0, kept.scrollOffset)
    }

    @Test
    fun `a listing within the bound is kept as it is`() {
        val short = grid(100)
        assertSame(short, short.trimmedTo(240))
        assertSame(short, short.trimmedTo(100))
        // A bound of nothing still keeps one video, so the listing is never an empty answer.
        assertEquals(1, short.trimmedTo(0).items.size)
        assertEquals(1, short.trimmedTo(-5).items.size)
    }

    @Test
    fun `releasing a grid bounds what the cache holds for it`() {
        val key = QueryKey.ChatMedia(7, 0)
        PageQueries.cache.put(key, grid(5_000))
        val before = PageQueries.keptItems
        try {
            PageQueries.keptItems = 240
            PageQueries.release(key)
            assertEquals(240, PageQueries.cache.data<ChatGrid>(key)?.items?.size)
            // Nothing kept for a chat: nothing written.
            val none = QueryKey.ChatMedia(8, 0)
            PageQueries.release(none)
            assertEquals(null, PageQueries.cache.data<ChatGrid>(none))
        } finally {
            PageQueries.keptItems = before
            PageQueries.cache.clear()
        }
    }

    @Test
    fun `a grid nobody moves reads only a few loads by itself`() {
        var loads = 0
        var idle = 0
        // A chat of 20,000 posts that folds every page into the same few tiles: the end stays in view.
        while (loads < 20_000 && VideoFaceting.mayLoadIdle(idle)) {
            idle++
            loads++
        }
        assertEquals(VideoFaceting.IDLE_LOADS, loads)
        // The viewer moves the grid: it may read on.
        assertTrue(VideoFaceting.mayLoadIdle(0))
        assertFalse(VideoFaceting.mayLoadIdle(Int.MAX_VALUE))
    }

    @Test
    fun `an unrelated cache scope is not needed for the bounds`() {
        // The bounds are pure: a cache of its own trims the same.
        val cache = QueryCache(CoroutineScope(Dispatchers.Unconfined))
        val key = QueryKey.ChatMedia(9, 0)
        cache.put(key, grid(1_000))
        cache.update<ChatGrid>(key) { it?.trimmedTo(MemoryBudget.keptGridItems(160, tight = true)) }
        assertEquals(MemoryBudget.GRID_ITEMS_TIGHT, cache.data<ChatGrid>(key)?.items?.size)
    }
}
