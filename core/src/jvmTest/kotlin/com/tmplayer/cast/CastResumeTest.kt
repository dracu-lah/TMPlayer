package com.tmplayer.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CastResumeTest {

    private fun reload(
        reason: IdleReason? = IdleReason.Interrupted,
        stoppedHere: Boolean = false,
        placeMs: Long = 60_000,
        durationMs: Long = 600_000,
        brokeAgoMs: Long? = 2_000,
        tries: Int = 0,
    ) = CastResume.reload(reason, stoppedHere, placeMs, durationMs, brokeAgoMs, tries)

    @Test
    fun `interrupted with a broken source reloads, and so does an error`() {
        assertTrue(reload())
        assertTrue(reload(reason = IdleReason.Error))
    }

    @Test
    fun `interrupted alone does not, nor after an old break`() {
        assertFalse(reload(brokeAgoMs = null))
        assertFalse(reload(brokeAgoMs = 31_000))
    }

    @Test
    fun `stopped here, cancelled or finished does not`() {
        assertFalse(reload(stoppedHere = true))
        assertFalse(reload(reason = IdleReason.Cancelled))
        assertFalse(reload(reason = IdleReason.Finished))
        assertFalse(reload(reason = null))
    }

    @Test
    fun `the fourth break in ten minutes does not`() {
        var now = 0L
        val tries = CastResumeTries { now }
        repeat(3) {
            assertTrue(reload(tries = tries.count))
            tries.used()
            now += 60_000
        }
        assertFalse(reload(tries = tries.count))
        now += CastResume.WINDOW_MS
        assertEquals(0, tries.count)
    }

    @Test
    fun `near the end does not`() {
        assertFalse(reload(placeMs = 590_000))
        assertTrue(reload(placeMs = 580_000))
    }

    @Test
    fun `garbage never throws`() {
        val values = listOf(Long.MIN_VALUE, -1L, 0L, 1L, Long.MAX_VALUE)
        for (place in values) for (duration in values) for (ago in values) {
            reload(placeMs = place, durationMs = duration, brokeAgoMs = ago, tries = Int.MAX_VALUE)
            reload(placeMs = place, durationMs = duration, brokeAgoMs = ago)
        }
        assertTrue("an unknown length is not the end", reload(durationMs = 0))
    }
}
