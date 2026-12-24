package com.tmplayer.player

import com.tmplayer.data.CacheShelf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Low storage mode's promise against what the disk really holds, however the viewer seeks. */
class LowStorageDiskTest {

    private val mb = 1024L * 1024
    private val film = 4_000 * mb
    private val w = LowStorageWindow.WINDOW_BYTES
    private val whole = listOf(LowStorageWindow.Range(0, 3_200 * mb))

    @Test
    fun `a request the ranges would let through still looks at the disk`() {
        val headroom = CacheShelf.HEADROOM_BYTES
        fun at(held: Long, free: Long?, ready: Long = 0) =
            LowStorageWindow.planKeeping(whole, 100 * mb, film, w, disk = LowStorageWindow.Disk(held, free, ready))
        val nearBudget = at(held = 400 * mb, free = null)
        assertFalse(nearBudget.deleteFirst)
        assertEquals(16 * mb, nearBudget.limit)
        assertTrue(at(held = 412 * mb, free = null).deleteFirst)
        val nearFull = at(held = 50 * mb, free = headroom + 10 * mb)
        assertFalse(nearFull.deleteFirst)
        assertEquals(10 * mb, nearFull.limit)
        assertTrue(at(held = 50 * mb, free = headroom + 2 * mb).deleteFirst)
        assertFalse(at(held = 50 * mb, free = headroom + w).deleteFirst)
        // Already on the disk from here on: reading it costs nothing, so nothing is thrown away.
        assertFalse(at(held = 400 * mb, free = headroom, ready = w).deleteFirst)
    }

    @Test
    fun `a random walk of seeks never asks past the window nor holds past the limit`() {
        repeat(20) { run ->
            val random = Random(run)
            val capacity = CacheShelf.HEADROOM_BYTES + w + random.nextInt(0, 600) * mb
            var ranges = emptyList<LowStorageWindow.Range>()
            var real = emptyList<LowStorageWindow.Range>()
            var at = 0L
            repeat(300) { step ->
                at = when (random.nextInt(4)) {
                    0 -> (at - 150 * mb).coerceAtLeast(0)
                    1 -> (at + 150 * mb).coerceAtMost(film - mb)
                    else -> random.nextInt(0, 3_999) * mb
                }
                val held = LowStorageWindow.bytes(real)
                val ready = real.firstOrNull { at >= it.start && at < it.end }?.let { it.end - at } ?: 0L
                val request = LowStorageWindow.planKeeping(
                    ranges, at, film, w, roll = random.nextInt(8) == 0,
                    disk = LowStorageWindow.Disk(held, capacity - held, ready),
                )
                assertTrue("run $run step $step asked ${request.limit}", request.limit in 1..w)
                if (request.deleteFirst) real = emptyList()
                ranges = request.ranges
                val fetched = if (random.nextBoolean()) request.limit else random.nextLong(1, request.limit + 1)
                real = LowStorageWindow.merge(real + LowStorageWindow.Range(at, at + fetched))
                val now = LowStorageWindow.bytes(real)
                assertTrue("run $run step $step holds ${now / mb}", now <= LowStorageWindow.keepBudget(w))
                assertTrue("run $run step $step free", capacity - now >= CacheShelf.HEADROOM_BYTES)
            }
        }
    }

    @Test
    fun `a full disk cuts a request inside the window instead of deleting the file`() {
        // 500 MB free gives a 98 MB window; it is all fetched and the viewer goes back to 10 MB.
        val window = LowStorageWindow.windowBytes(500 * mb, CacheShelf.HEADROOM_BYTES)
        val held = listOf(LowStorageWindow.Range(0, window))
        val disk = LowStorageWindow.Disk(held = window, free = 500 * mb - window, ready = window - 10 * mb)
        val request = LowStorageWindow.planKeeping(held, 10 * mb, film, window, disk = disk)
        assertFalse(request.deleteFirst)
        assertTrue(request.limit in disk.ready..window)
        val probe = film - mb
        assertFalse(LowStorageWindow.planKeeping(held, probe - probe % mb, film, window, disk = disk.copy(ready = 0)).limit > window)
    }

    @Test
    fun `a cut request is recorded as asked, so the window rolls at its end`() {
        val request = LowStorageWindow.planKeeping(whole, 100 * mb, film, w, disk = LowStorageWindow.Disk(held = 50 * mb))
        val end = 100 * mb + request.limit
        assertEquals(end, request.ranges.first { 100 * mb >= it.start && 100 * mb < it.end }.end)
        assertTrue(LowStorageWindow.shouldRoll(end - mb, request.ranges, film))
    }
}
