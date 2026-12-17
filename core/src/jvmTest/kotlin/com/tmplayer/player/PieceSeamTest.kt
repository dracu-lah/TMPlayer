package com.tmplayer.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PieceSeamTest {

    private val mib = 1024L * 1024
    private val big = PieceMap(listOf(500 * mib, 500 * mib, 200 * mib))

    @Test
    fun `due at the lead and not before`() {
        val avail = 500 * mib
        assertTrue(PieceSeam.due(PieceSeam.MIN_LEAD, 0, avail))
        assertFalse(PieceSeam.due(PieceSeam.MIN_LEAD + 1, 0, avail))
        assertTrue(PieceSeam.due(0, 0, avail))
    }

    @Test
    fun `a high bitrate widens the lead`() {
        val perSecond = 2 * mib
        val lead = 90 * perSecond
        assertTrue(PieceSeam.due(lead, perSecond, 500 * mib))
        assertFalse(PieceSeam.due(lead + 1, perSecond, 500 * mib))
    }

    @Test
    fun `zero or negative bitrate falls back to 32 MiB`() {
        assertEquals(PieceSeam.MIN_LEAD, PieceSeam.lead(0, 500 * mib))
        assertEquals(PieceSeam.MIN_LEAD, PieceSeam.lead(-5, 500 * mib))
    }

    @Test
    fun `the lead is capped at the next piece and a tiny piece is still due`() {
        assertEquals(1000L, PieceSeam.lead(0, 1000))
        assertTrue(PieceSeam.due(10, 0, 1000))
        assertFalse(PieceSeam.due(10, 0, 0))
        assertEquals(0L, PieceSeam.lead(0, -4))
    }

    @Test
    fun `next piece starts at its first byte`() {
        val ahead = PieceSeam.next(big, 100 * mib)!!
        assertEquals(1, ahead.piece)
        assertEquals(0L, ahead.offset)
        assertEquals(400 * mib, ahead.distance)
    }

    @Test
    fun `the last piece has no next`() {
        assertNull(PieceSeam.next(big, 1100 * mib))
        assertNull(PieceSeam.next(PieceMap(listOf(10)), 3))
        assertNull(PieceSeam.next(big, -1))
        assertNull(PieceSeam.next(big, 5000 * mib))
        assertNull(PieceSeam.next(PieceMap(emptyList()), 0))
    }

    @Test
    fun `empty pieces are skipped`() {
        val map = PieceMap(listOf(10, 0, 0, 10))
        val ahead = PieceSeam.next(map, 4)!!
        assertEquals(3, ahead.piece)
        assertEquals(0L, ahead.offset)
        assertEquals(6L, ahead.distance)
        assertNull(PieceSeam.next(PieceMap(listOf(10, 0)), 4))
    }

    @Test
    fun `RAR windows give the next window's start offset, not 0`() {
        // Two volumes of 100 bytes, each with 7 bytes of header: windows at 7 and 107, 90 long.
        val map = PieceMap(listOf(100, 100))
        val starts = listOf(7L, 107L)
        val windows = PieceMap(listOf(90, 90))
        val ahead = PieceSeam.next(map, 7 + 40, starts, windows, shown = 40)!!
        assertEquals(1, ahead.piece)
        assertEquals(7L, ahead.offset)
        assertEquals(50L, ahead.distance)
        // In the last window there is nothing after.
        assertNull(PieceSeam.next(map, 107 + 10, starts, windows, shown = 100))
    }

    @Test
    fun `a window that stays in the same piece asks for nothing`() {
        val map = PieceMap(listOf(1000))
        assertNull(PieceSeam.next(map, 10, listOf(0L, 500L), PieceMap(listOf(100, 100)), shown = 10))
    }
}
