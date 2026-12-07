package com.tmplayer.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The one rule for how long a toast stays (HX117): never forever, 4 s, 8 s with an action, 10 s at most. */
class ToastTimingTest {

    @Test
    fun `a short line stays 4 s`() {
        assertEquals(4_000L, ToastTiming.durationMs("Saved", hasAction = false))
        assertEquals(4_000L, ToastTiming.durationMs("x".repeat(40), hasAction = false))
        assertEquals(4_000L, ToastTiming.durationMs("", hasAction = false))
    }

    @Test
    fun `a long line stays longer by its length and never past 10 s`() {
        assertEquals(4_000L + 40 * 70L, ToastTiming.durationMs("x".repeat(80), hasAction = false))
        assertEquals(10_000L, ToastTiming.durationMs("x".repeat(100_000), hasAction = false))
    }

    @Test
    fun `an action holds it 8 s at least, an error with a retry 10 s`() {
        assertEquals(8_000L, ToastTiming.durationMs("Chat hidden", hasAction = true))
        assertEquals(8_000L, ToastTiming.durationMs("Chat hidden", hasAction = true, kind = ToastKind.Success))
        assertEquals(10_000L, ToastTiming.durationMs("Could not load", hasAction = true, kind = ToastKind.Error))
        assertEquals(4_000L, ToastTiming.durationMs("Could not load", hasAction = false, kind = ToastKind.Error))
        assertEquals(10_000L, ToastTiming.durationMs("x".repeat(5_000), hasAction = true))
    }

    @Test
    fun `a remote reads from the sofa, 1,5 times as long and 12 s at most`() {
        assertEquals(6_000L, ToastTiming.durationMs("Saved", hasAction = false, remote = true))
        assertEquals(12_000L, ToastTiming.durationMs("Hidden", hasAction = true, remote = true))
        assertEquals(12_000L, ToastTiming.durationMs("x".repeat(5_000), hasAction = true, kind = ToastKind.Error, remote = true))
    }

    @Test
    fun `every combination is finite`() {
        for (kind in ToastKind.values()) for (action in listOf(false, true)) for (remote in listOf(false, true)) {
            val ms = ToastTiming.durationMs("", action, kind, remote)
            assertTrue("$kind $action $remote", ms in 1L..ToastTiming.REMOTE_CAP_MS)
        }
    }
}
