package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class StreamPulseTest {
    @Before
    fun reset() = StreamPulse.resetForTest()

    @Test
    fun `flowing inside the window and stale after`() {
        StreamPulse.note(100_000)
        assertTrue(StreamPulse.flowing(100_000))
        assertTrue(StreamPulse.flowing(100_000 + StreamPulse.STREAM_ALIVE_MS))
        assertFalse(StreamPulse.flowing(100_001 + StreamPulse.STREAM_ALIVE_MS))
    }

    @Test
    fun `garbage times give false`() {
        assertFalse(StreamPulse.flowing(1_000))
        StreamPulse.note(-5)
        StreamPulse.note(0)
        assertFalse(StreamPulse.flowing(1_000))
        StreamPulse.note(50_000)
        assertFalse(StreamPulse.flowing(-1))
        assertFalse(StreamPulse.flowing(Long.MIN_VALUE))
        assertFalse(StreamPulse.flowing(Long.MAX_VALUE))
        assertFalse(StreamPulse.flowing(40_000)) // clock went back
        assertFalse(StreamPulse.flowing(50_000, windowMs = -1))
        StreamPulse.note(Long.MAX_VALUE)
        assertFalse(StreamPulse.flowing(1_000))
    }

    @Test
    fun `a second client generation allows a second re-source and the same one does not`() {
        val a = AccountStamp(1, null)
        assertTrue(ReSource.allowed(null, 1, null, a))
        assertFalse(ReSource.allowed(1, 1, a, a))
        assertTrue(ReSource.allowed(1, 2, a, a))
        assertFalse(ReSource.allowed(1, 2, a, AccountStamp(2, "x")))
        assertFalse(ReSource.allowed(null, null))
        assertFalse(ReSource.allowed(1, -3, a, a))
        assertEquals(true, ReSource.allowed(Long.MIN_VALUE, Long.MAX_VALUE, a, a))
    }
}
