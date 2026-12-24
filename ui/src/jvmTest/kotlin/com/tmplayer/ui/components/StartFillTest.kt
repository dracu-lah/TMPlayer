package com.tmplayer.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StartFillTest {

    private fun steps(mask: Int) = StartSteps(mask and 1 != 0, mask and 2 != 0, mask and 4 != 0, mask and 8 != 0)

    @Test
    fun `a step done never takes the floor down, and the floor stays short of full`() {
        for (mask in 0..15) {
            for (bit in listOf(1, 2, 4, 8)) assertTrue(StartFill.floor(steps(mask or bit)) >= StartFill.floor(steps(mask)))
        }
        assertEquals(0.15f, StartFill.floor(StartSteps()), 1e-4f)
        assertEquals(0.80f, StartFill.floor(steps(15)), 1e-4f)
    }

    @Test
    fun `the wait only goes forward, past the floor by a little, and then rests`() {
        var shown = 0f
        repeat(2_000) {
            val next = StartFill.chase(shown, 0.3f, 16f)
            assertTrue(next >= shown)
            shown = next
        }
        assertTrue(shown <= StartFill.goal(0.3f))
        assertTrue(StartFill.goal(0.3f) - shown < StartFill.REST)
    }

    @Test
    fun `a stalled frame moves no more than 64 ms, and a nonsense time moves nothing`() {
        assertEquals(StartFill.chase(0f, 0.5f, 64f), StartFill.chase(0f, 0.5f, 3_000f), 0f)
        for (bad in listOf(-5f, Float.NaN)) {
            assertEquals(0.2f, StartFill.chase(0.2f, 0.5f, bad), 0f)
            assertEquals(StartFill.Frame(0.2f, 1f), StartFill.at(bad, 0.2f))
        }
    }

    @Test
    fun `the fill is full at 160 and gone at 280`() {
        assertEquals(StartFill.Frame(0.15f, 1f), StartFill.at(0f, 0.15f))
        assertEquals(StartFill.Frame(1f, 1f), StartFill.at(120f, 1f))
        assertEquals(1f, StartFill.at(160f, 0.15f).slider, 0f)
        assertEquals(StartFill.Frame(1f, 0f), StartFill.at(StartFill.TOTAL_MS.toFloat(), 0.15f))
        assertEquals(280, StartFill.TOTAL_MS)
    }

    @Test
    fun `the splash's slider is 0 before it begins and rests at its stop`() {
        assertEquals(0f, StartFill.splashValue(-1), 0f)
        assertEquals(StartFill.SPLASH_TO, StartFill.splashValue(700), 1e-4f)
        assertEquals(StartFill.SPLASH_TO, StartFill.splashValue(60_000), 1e-4f)
    }
}
