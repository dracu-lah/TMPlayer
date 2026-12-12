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
    fun `the session from the report reads as starved`() {
        // Ready at 0; waits of 250 to 999 ms every 0.3 to 0.7 s for ten seconds, as TdDataSource logged them.
        var waits = ReaderWaits.NONE
        var at = 0L
        val random = Random(9)
        while (at < 10_000) {
            val took = random.nextLong(250, 1_000)
            waits = waits.began(at).ended(at, at + took)
            at += took + random.nextLong(20, 60)
        }
        val waited = waits.within(StarvedStall.windowStart(0, 10_000), 10_000)
        assertTrue(waited in 8_000..10_000, "waited $waited")
        assertTrue(StarvedStall.starved(waited, 10_000))
    }

    @Test
    fun `a read still blocked counts while it waits`() {
        val waits = ReaderWaits.NONE.began(2_000)
        assertEquals(8_000, waits.within(0, 10_000))
        assertEquals(0, waits.ended(2_000, 12_000).within(12_000, 20_000))
        // Two at once count as one stretch, from the first.
        val two = ReaderWaits.NONE.began(1_000).began(4_000)
        assertEquals(9_000, two.within(0, 10_000))
        assertEquals(9_000, two.ended(4_000, 6_000).within(0, 10_000))
    }

    @Test
    fun `waits before the window and the seek's own open are left out`() {
        val waits = ReaderWaits.NONE.waited(0, 3_000).waited(9_000, 10_000)
        assertEquals(1_000, waits.within(5_000, 15_000))
        assertEquals(500, waits.within(9_500, 15_000))
    }

    @Test
    fun `overlapping readers never add up past the window`() {
        var waits = ReaderWaits.NONE
        for (reader in 0 until 4) waits = waits.waited(reader * 10L, 10_000)
        assertEquals(10_000, waits.within(0, 10_000))
    }

    @Test
    fun `old waits go and a flood of tiny ones stays bounded`() {
        var waits = ReaderWaits.NONE.waited(0, 5_000)
        waits = waits.waited(100_000, 100_010)
        assertEquals(0, waits.within(0, 50_000))
        // Ten thousand waits a few milliseconds apart: joined, and the last window still counted whole.
        var flood = ReaderWaits.NONE
        for (i in 0 until 10_000) flood = flood.waited(i * 10L, i * 10L + 5)
        assertEquals(9_995, flood.within(90_000, 100_000))
        // Apart enough not to join: only the newest MAX_SPANS are kept, which still cover the window.
        var apart = ReaderWaits.NONE
        for (i in 0 until 2_000) apart = apart.waited(i * 100L, i * 100L + 10)
        assertEquals(100 * 10L, apart.within(200_000 - 10_000, 200_000))
    }

    @Test
    fun `garbage spans never throw or count`() {
        val random = Random(42)
        var waits = ReaderWaits.NONE
        for (i in 0 until 2_000) {
            val a = random.nextLong()
            val b = random.nextLong()
            waits = when (random.nextInt(4)) {
                0 -> waits.waited(a, b)
                1 -> waits.began(a)
                2 -> waits.ended(a, b)
                else -> waits.ended(b, a)
            }
            val from = random.nextLong()
            val now = random.nextLong()
            val waited = waits.within(from, now)
            assertTrue(waited >= 0)
        }
        assertEquals(0, ReaderWaits.NONE.waited(5_000, 1_000).within(0, 10_000))
        assertEquals(0, ReaderWaits.NONE.ended(5_000, 6_000).ended(5_000, 6_000).within(7_000, 10_000))
    }
}
