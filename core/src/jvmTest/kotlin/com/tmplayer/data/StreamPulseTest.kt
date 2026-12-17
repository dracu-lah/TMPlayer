package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class StreamPulseTest {
    private val a = AccountStamp(1, null)
    private val b = AccountStamp(2, "x")

    @Before
    fun reset() = StreamPulse.resetForTest()

    @Test
    fun `flowing inside the window and stale after`() {
        StreamPulse.note(100_000, a)
        assertTrue(StreamPulse.flowing(100_000, a))
        assertTrue(StreamPulse.flowing(100_000 + StreamPulse.STREAM_ALIVE_MS, a))
        assertFalse(StreamPulse.flowing(100_001 + StreamPulse.STREAM_ALIVE_MS, a))
    }

    @Test
    fun `bytes on one account do not count for another`() {
        StreamPulse.note(100_000, a)
        assertTrue(StreamPulse.flowing(100_000, a))
        assertFalse(StreamPulse.flowing(100_000, b))
        StreamPulse.note(100_500, b)
        assertTrue(StreamPulse.flowing(101_000, b))
    }

    @Test
    fun `garbage times give false`() {
        assertFalse(StreamPulse.flowing(1_000, a))
        StreamPulse.note(-5, a)
        StreamPulse.note(0, a)
        assertFalse(StreamPulse.flowing(1_000, a))
        StreamPulse.note(50_000, a)
        assertFalse(StreamPulse.flowing(-1, a))
        assertFalse(StreamPulse.flowing(Long.MIN_VALUE, a))
        assertFalse(StreamPulse.flowing(Long.MAX_VALUE, a))
        assertFalse(StreamPulse.flowing(40_000, a)) // clock went back
        assertFalse(StreamPulse.flowing(50_000, a, windowMs = -1))
        StreamPulse.note(Long.MAX_VALUE, a)
        assertFalse(StreamPulse.flowing(1_000, a))
    }

    @Test
    fun `a second client generation allows a second re-source and the same one does not`() {
        assertTrue(ReSource.allowed(null, 1, null, a))
        assertFalse(ReSource.allowed(1, 1, a, a))
        assertTrue(ReSource.allowed(1, 2, a, a))
        assertFalse(ReSource.allowed(1, 2, a, AccountStamp(2, "x")))
        assertFalse(ReSource.allowed(null, null))
        assertFalse(ReSource.allowed(1, -3, a, a))
        assertEquals(true, ReSource.allowed(Long.MIN_VALUE, Long.MAX_VALUE, a, a))
    }
}
