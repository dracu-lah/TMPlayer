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
    fun `the player buffer is smallest on a tight device with a small heap, and as before everywhere else`() {
        val mb = 1024 * 1024
        fun bytes(lowRam: Boolean = false, heap: Int, tight: Boolean = false, tv: Boolean = false) =
            MemoryBudget.playerBufferBytes(lowRam, heap, tight, tv) / mb
        // TMP-8H4B's TCL G07 (32-bit on 2 GB, a 192 MB heap) and the Mi TV stick (1 GB, 160 MB).
        assertEquals(16, bytes(heap = 192, tight = true, tv = true))
        assertEquals(16, bytes(lowRam = true, heap = 160, tight = true, tv = true))
        // Unchanged: a 4 GB 64-bit phone and box, a roomy phone, a low RAM flag or small heap that is not tight,
        // a tight device with a bigger heap, an unknown heap.
        assertEquals(64, bytes(heap = 256))
        assertEquals(20, bytes(heap = 256, tv = true))
        assertEquals(128, bytes(heap = 512))
        assertEquals(128, bytes(heap = 512, tv = true))
        assertEquals(20, bytes(lowRam = true, heap = 256))
        assertEquals(20, bytes(heap = 128))
        assertEquals(20, bytes(heap = 512, tight = true))
        assertEquals(20, bytes(heap = 0, tight = true))
        assertEquals(20, bytes(heap = 0))
    }

    @Test
    fun `the ceiling is half again on the smallest buffer, twice on the low one, else three fifths of the heap`() {
        val mb = 1024L * 1024
        assertEquals(24 * mb, MemoryBudget.playerBufferCeiling(MemoryBudget.PLAYER_BUFFER_SMALLEST, maxHeapBytes = 192 * mb))
        assertEquals(40 * mb, MemoryBudget.playerBufferCeiling(MemoryBudget.PLAYER_BUFFER_LOW, maxHeapBytes = 192 * mb))
        assertEquals(256 * mb / 5 * 3, MemoryBudget.playerBufferCeiling(MemoryBudget.PLAYER_BUFFER_MID, maxHeapBytes = 256 * mb))
        // A heap too small for three fifths to reach the target keeps the target.
        assertEquals(64 * mb, MemoryBudget.playerBufferCeiling(MemoryBudget.PLAYER_BUFFER_MID, maxHeapBytes = 96 * mb))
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

    private val mb = 1024L * 1024

    @Test
    fun `a TV buffer grows with free RAM, never under its floor, never past a fifth of the heap`() {
        // 160 MB heap, tight, 1 GB stick: floor 16 MB, cap a fifth of the heap (32 MB).
        assertEquals(16 * mb.toInt(), MemoryBudget.playerBufferBytes(false, 160, true, true, 100 * mb))
        assertEquals(24 * mb.toInt(), MemoryBudget.playerBufferBytes(false, 160, true, true, 192 * mb))
        assertEquals(32 * mb.toInt(), MemoryBudget.playerBufferBytes(false, 160, true, true, 2048 * mb))
        // 256 MB heap TV: 20 MB floor, grows to the 48 MB top or a fifth of the heap (51 MB).
        assertEquals(20 * mb.toInt(), MemoryBudget.playerBufferBytes(false, 256, false, true, 50 * mb))
        assertEquals(48 * mb.toInt(), MemoryBudget.playerBufferBytes(false, 256, false, true, 4096 * mb))
    }

    @Test
    fun `a TV buffer keeps the old values on garbage RAM or heap`() {
        for (avail in listOf(0L, -1L, Long.MIN_VALUE)) {
            assertEquals(MemoryBudget.PLAYER_BUFFER_SMALLEST, MemoryBudget.playerBufferBytes(false, 160, true, true, avail))
            assertEquals(MemoryBudget.PLAYER_BUFFER_LOW, MemoryBudget.playerBufferBytes(false, 256, false, true, avail))
        }
        assertEquals(MemoryBudget.PLAYER_BUFFER_LOW, MemoryBudget.playerBufferBytes(false, 0, false, true, 4096 * mb))
        assertEquals(MemoryBudget.PLAYER_BUFFER_LOW, MemoryBudget.playerBufferBytes(false, -5, false, true, Long.MAX_VALUE))
        val huge = MemoryBudget.playerBufferBytes(false, 256, false, true, Long.MAX_VALUE)
        assertTrue(huge <= MemoryBudget.PLAYER_BUFFER_TV_MAX)
    }

    @Test
    fun `a stuck video gets one bigger ceiling, within the heap and a quarter of the free memory`() {
        assertEquals(64L * mb, MemoryBudget.playerBufferRetryCeiling(32 * mb, 256 * mb, 2048 * mb))
        // Three fifths of the heap, then a quarter of what is free.
        assertEquals(60L * mb, MemoryBudget.playerBufferRetryCeiling(40 * mb, 100 * mb, 2048 * mb))
        assertEquals(50L * mb, MemoryBudget.playerBufferRetryCeiling(32 * mb, 256 * mb, 200 * mb))
    }

    @Test
    fun `no memory to spare, or a figure unknown, goes to the sheet`() {
        assertEquals(null, MemoryBudget.playerBufferRetryCeiling(32 * mb, 256 * mb, 120 * mb))
        assertEquals(null, MemoryBudget.playerBufferRetryCeiling(150 * mb, 256 * mb, 4096 * mb))
        for (bad in listOf(0L, -1L, Long.MIN_VALUE)) {
            assertEquals(null, MemoryBudget.playerBufferRetryCeiling(32 * mb, bad, 2048 * mb))
            assertEquals(null, MemoryBudget.playerBufferRetryCeiling(32 * mb, 256 * mb, bad))
            assertEquals(null, MemoryBudget.playerBufferRetryCeiling(bad, 256 * mb, 2048 * mb))
        }
    }

    @Test
    fun `the try with more room is taken once a video, and not where it cannot help`() {
        val retry = RoomRetry()
        assertEquals(null, retry.take(false, 32 * mb, 256 * mb, 2048 * mb))
        assertEquals(null, retry.take(true, 32 * mb, 256 * mb, 120 * mb))
        assertEquals(64L * mb, retry.take(true, 32 * mb, 256 * mb, 2048 * mb))
        assertEquals(null, retry.take(true, 32 * mb, 256 * mb, 2048 * mb))
        retry.reset()
        assertEquals(64L * mb, retry.take(true, 32 * mb, 256 * mb, 2048 * mb))
    }

    @Test
    fun `phones and big heaps ignore free RAM`() {
        assertEquals(MemoryBudget.PLAYER_BUFFER_MID, MemoryBudget.playerBufferBytes(false, 256, false, false, 8192 * mb))
        assertEquals(MemoryBudget.PLAYER_BUFFER_LARGE, MemoryBudget.playerBufferBytes(false, 512, false, true, 8192 * mb))
        assertEquals(MemoryBudget.PLAYER_BUFFER_LOW, MemoryBudget.playerBufferBytes(false, 160, false, false, 8192 * mb))
    }

    @Test
    fun `a grown TV buffer gets a ceiling of half again, within the heap`() {
        assertEquals(48L * mb, MemoryBudget.playerBufferCeiling(32 * mb.toInt(), 160 * mb))
        assertEquals(32L * mb, MemoryBudget.playerBufferCeiling(32 * mb.toInt(), 40 * mb))
    }
}
