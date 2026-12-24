package com.tmplayer.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StillWatchingTest {

    @Test
    fun `autoplay asks once three episodes have started on their own`() {
        assertFalse(StillWatching.askBeforeAutoplay(0))
        assertFalse(StillWatching.askBeforeAutoplay(2))
        assertTrue(StillWatching.askBeforeAutoplay(3))
        assertTrue(StillWatching.askBeforeAutoplay(7))
    }

    @Test
    fun `two hours without input asks, a minute less does not`() {
        assertFalse(StillWatching.askAfterIdle(StillWatching.IDLE_LIMIT_MS - 60_000))
        assertTrue(StillWatching.askAfterIdle(2 * 60 * 60 * 1000L))
    }

    private val twoHours = StillWatching.IDLE_LIMIT_MS
    private val halfHour = 30 * 60_000L

    @Test
    fun `a video of known length is not stopped in the middle`() {
        assertFalse(StillWatching.askAfterIdle(twoHours, leftMs = halfHour))
        assertTrue(StillWatching.askAfterIdle(twoHours, leftMs = 0))
        assertTrue(StillWatching.askAfterIdle(twoHours, leftMs = halfHour, repeats = true))
        assertTrue(StillWatching.askAfterIdle(twoHours, leftMs = 4 * 60 * 60 * 1000L))
        assertFalse(StillWatching.askAfterIdle(halfHour, leftMs = 0))
    }

    @Test
    fun `a two and a half hour video plays to its end and the next one asks`() {
        val length = 150 * 60_000L
        for (position in 0L..length step 60_000L) {
            assertFalse(StillWatching.askAfterIdle(position, StillWatching.leftMs(length, position)))
        }
        assertTrue(StillWatching.askBeforeAutoplay(0, idleMs = length))
        // A press starts both counts again.
        assertFalse(StillWatching.askBeforeAutoplay(0, idleMs = 0))
        assertFalse(StillWatching.askAfterIdle(0))
    }

    @Test
    fun `the end of a known length is not an unknown length`() {
        assertEquals(0L, StillWatching.leftMs(0, 5_000))
        assertEquals(0L, StillWatching.leftMs(Long.MIN_VALUE + 1, 5_000))
        assertEquals(1L, StillWatching.leftMs(60_000, 60_000))
    }

    @Test
    fun `sleep timer lengths read as a person would say them`() {
        assertEquals(
            listOf("15 minutes", "30 minutes", "45 minutes", "1 hour", "1 h 30 min", "End of this video"),
            SleepTimer.CHOICES.map(SleepTimer::label),
        )
        assertEquals("2 hours", SleepTimer.label(120))
    }

    @Test
    fun `what is left rounds up and never reads zero`() {
        assertEquals("1 minute left", SleepTimer.remaining(0))
        assertEquals("1 minute left", SleepTimer.remaining(59_000))
        assertEquals("2 minutes left", SleepTimer.remaining(61_000))
        assertEquals("30 minutes left", SleepTimer.remaining(30 * 60_000L))
    }
}
