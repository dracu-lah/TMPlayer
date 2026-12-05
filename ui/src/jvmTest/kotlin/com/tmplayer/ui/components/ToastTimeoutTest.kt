package com.tmplayer.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** How long a desktop toast stays, and the clock that holds and ends it. */
class ToastTimeoutTest {

    @Test
    fun `a short line stays 4 s, a long one longer up to 8 s, an action 10 s`() {
        assertEquals(4_000L, ToastTimeout.forNotice("", hasAction = false))
        assertEquals(4_000L, ToastTimeout.forNotice("Copied", hasAction = false))
        assertTrue(ToastTimeout.forNotice("x".repeat(90), hasAction = false) > 4_000L)
        assertEquals(8_000L, ToastTimeout.forNotice("x".repeat(10_000), hasAction = false))
        assertEquals(10_000L, ToastTimeout.forNotice("Chat hidden", hasAction = true))
    }

    @Test
    fun `an accessibility service may ask for longer, never for ever`() {
        assertEquals(4_000L, ToastTimeout.recommended(4_000, null))
        assertEquals(4_000L, ToastTimeout.recommended(4_000, 1_000))
        assertEquals(12_000L, ToastTimeout.recommended(4_000, 12_000))
        assertEquals(ToastTimeout.HardCapMs, ToastTimeout.recommended(4_000, Long.MAX_VALUE))
    }

    @Test
    fun `the clock ends the toast after its length`() {
        val clock = ToastCountdown(1_000)
        assertFalse(clock.tick(400, held = false))
        assertFalse(clock.tick(500, held = false))
        assertTrue(clock.tick(100, held = false))
    }

    @Test
    fun `held time does not count, but the hard cap ends a held toast`() {
        val clock = ToastCountdown(1_000, cap = 5_000)
        assertFalse(clock.tick(900, held = false))
        assertFalse(clock.tick(3_000, held = true))
        assertFalse("held time was not spent", clock.tick(50, held = false))
        assertTrue("the cap ends it", clock.tick(2_000, held = true))
    }

    @Test
    fun `a negative step (clock jump) neither ends nor extends the toast`() {
        val clock = ToastCountdown(1_000)
        assertFalse(clock.tick(-5_000, held = false))
        assertFalse(clock.tick(900, held = false))
        assertTrue(clock.tick(100, held = false))
    }
}
