package com.tmplayer.player

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** TMP-9USY: a stuck-playing stop while the reader waited for bytes is a slow line, not the engine. */
class StarvedStallTest {

    @Test
    fun `half the window waited is starved, a millisecond less is not`() {
        assertTrue(StarvedStall.starved(5_000, 10_000))
        assertFalse(StarvedStall.starved(4_999, 10_000))
        assertTrue(StarvedStall.starved(10_000, 10_000))
        // No waits at all (TMP-8H4B, a download, a file on disk): the decoder's.
        assertFalse(StarvedStall.starved(0, 10_000))
    }

    @Test
    fun `readers that add up past the window are held to it, and nonsense is never starved`() {
        assertTrue(StarvedStall.starved(25_000, 10_000))
        assertFalse(StarvedStall.starved(-5_000, 10_000))
        assertFalse(StarvedStall.starved(5_000, 0))
        assertFalse(StarvedStall.starved(5_000, -1))
        assertFalse(StarvedStall.starved(Long.MIN_VALUE, Long.MAX_VALUE))
        assertTrue(StarvedStall.starved(Long.MAX_VALUE, Long.MAX_VALUE))
    }

    @Test
    fun `waits count from the last ready or seek, never more than the stuck window back`() {
        assertEquals(50_000, StarvedStall.windowStart(markMs = 50_000, nowMs = 58_000))
        assertEquals(48_000, StarvedStall.windowStart(markMs = 1_000, nowMs = 58_000))
        assertEquals(48_000, StarvedStall.windowStart(markMs = 0, nowMs = 58_000))
    }

    @Test
    fun `the first starved stop rebuffers and a repeat brings the slow-line sheet`() {
        assertEquals(StarvedStall.Answer.Rebuffer, StarvedStall.answer(1))
        assertEquals(StarvedStall.Answer.SlowSheet, StarvedStall.answer(2))
        assertEquals(StarvedStall.Answer.SlowSheet, StarvedStall.answer(7))
    }

    @Test
    fun `a joined video's log line names the piece being read`() {
        assertEquals("file 2486, joined, reading 2485", StarvedStall.fileNote(2486, joined = true, readingId = 2485))
        assertEquals("file 2486, joined", StarvedStall.fileNote(2486, joined = true, readingId = 0))
        assertEquals("file 2486, joined", StarvedStall.fileNote(2486, joined = true, readingId = 2486))
        assertEquals("file 2486", StarvedStall.fileNote(2486, joined = false, readingId = 2485))
    }

    @Test
    fun `a minute played past a starved stop forgives it`() {
        assertEquals(1, StarvedStall.nextStop(0, 0))
        assertEquals(2, StarvedStall.nextStop(1, 59_999))
        assertEquals(1, StarvedStall.nextStop(1, 60_000))
        assertEquals(1, StarvedStall.nextStop(3, 600_000))
        // A seek back forgives nothing.
        assertEquals(3, StarvedStall.nextStop(2, -120_000))
        assertEquals(1, StarvedStall.nextStop(-4, Long.MIN_VALUE))
    }

    @Test
    fun `the session from the report reads as starved`() {
        // Ready at 0; waits of 250 to 999 ms every 0.3 to 0.7 s for ten seconds, as TdDataSource logged them.
        val waits = ReaderWaits()
        var at = 0L
        val random = Random(9)
        while (at < 10_000) {
            val took = random.nextLong(250, 1_000)
            waits.began(at)
            waits.ended(at, at + took)
            at += took + random.nextLong(20, 60)
        }
        val waited = waits.within(StarvedStall.windowStart(0, 10_000), 10_000)
        assertTrue(waited in 8_000..10_000, "waited $waited")
        assertTrue(StarvedStall.starved(waited, 10_000))
    }

    @Test
    fun `a read still blocked counts while it waits`() {
        val waits = ReaderWaits()
        waits.began(2_000)
        assertEquals(8_000, waits.within(0, 10_000))
        waits.ended(2_000, 12_000)
        assertEquals(0, waits.within(12_000, 20_000))
        assertEquals(10_000, waits.within(2_000, 12_000))
    }

    @Test
    fun `overlapping reads count each moment once, and the first to end hands over to the next`() {
        val waits = ReaderWaits()
        waits.began(1_000)
        waits.began(4_000)
        assertEquals(9_000, waits.within(0, 10_000))
        // The early read ends at 5 s; the later one still waits, from 4 s on.
        waits.ended(1_000, 5_000)
        assertEquals(9_000, waits.within(0, 10_000))
        // Nothing between 5 and 6 s is double counted, and a gap shows.
        waits.ended(4_000, 6_000)
        assertEquals(5_000, waits.within(0, 10_000))
        assertEquals(0, waits.within(6_000, 10_000))
    }

    @Test
    fun `waits before the window and the seek's own open are left out`() {
        val waits = ReaderWaits()
        waits.waited(0, 3_000)
        waits.waited(9_000, 10_000)
        assertEquals(1_000, waits.within(5_000, 15_000))
        assertEquals(500, waits.within(9_500, 15_000))
    }

    @Test
    fun `readers out of order never add up past the time that passed`() {
        val waits = ReaderWaits()
        waits.waited(5_000, 9_000)
        waits.waited(0, 10_000)
        waits.waited(2_000, 3_000)
        assertEquals(10_000, waits.within(0, 10_000))
        assertEquals(4_000, waits.within(5_000, 9_000))
    }

    @Test
    fun `a flood of tiny waits stays bounded and the window is still counted whole`() {
        // Ten thousand waits a few milliseconds apart join into one.
        val flood = ReaderWaits()
        for (i in 0 until 10_000) flood.waited(i * 10L, i * 10L + 5)
        assertEquals(9_995, flood.within(90_000, 100_000))
        // Apart enough not to join: only the newest MAX_SPANS are kept, which still cover the window.
        val apart = ReaderWaits()
        for (i in 0 until 2_000) apart.waited(i * 100L, i * 100L + 10)
        assertEquals(100 * 10L, apart.within(200_000 - 10_000, 200_000))
        assertEquals(0, apart.within(0, 100_000))
    }

    @Test
    fun `garbage spans never throw or count`() {
        val random = Random(42)
        val waits = ReaderWaits()
        for (i in 0 until 2_000) {
            val a = random.nextLong()
            val b = random.nextLong()
            when (random.nextInt(4)) {
                0 -> waits.waited(a, b)
                1 -> waits.began(a)
                2 -> waits.ended(a, b)
                else -> waits.ended(b, a)
            }
            assertTrue(waits.within(random.nextLong(), random.nextLong()) >= 0)
        }
        val fresh = ReaderWaits()
        fresh.waited(5_000, 1_000)
        assertEquals(0, fresh.within(0, 10_000))
        fresh.ended(5_000, 6_000)
        fresh.ended(5_000, 6_000)
        assertEquals(0, fresh.within(7_000, 10_000))
    }
}
