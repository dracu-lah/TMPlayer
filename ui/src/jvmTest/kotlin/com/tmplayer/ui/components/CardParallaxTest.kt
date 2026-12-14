package com.tmplayer.ui.components

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class CardParallaxTest {

    @Test fun `a card at the middle of the screen has no travel and no shift`() {
        assertEquals(0f, parallaxTravel(500f, 1000f), 0f)
        assertEquals(0f, parallaxShift(0f, 300f), 0f)
    }

    @Test fun `travel is held inside the screen and garbage reads as still`() {
        assertEquals(1f, parallaxTravel(5000f, 1000f), 0f)
        assertEquals(-1f, parallaxTravel(-5000f, 1000f), 0f)
        assertEquals(0f, parallaxTravel(Float.NaN, 1000f), 0f)
        assertEquals(0f, parallaxTravel(10f, 0f), 0f)
        assertEquals(0f, parallaxShift(Float.NaN, 300f), 0f)
        assertEquals(0f, parallaxShift(0.5f, Float.POSITIVE_INFINITY), 0f)
    }

    @Test fun `the picture slides against the card and never past the room the enlargement leaves`() {
        val extent = 300f
        val room = (CARD_PARALLAX_SCALE - 1f) / 2f * extent
        assertTrue(parallaxShift(0.5f, extent) < 0f)
        assertTrue(parallaxShift(-0.5f, extent) > 0f)
        assertEquals(-room, parallaxShift(1f, extent), 0f)
        assertEquals(-room, parallaxShift(7f, extent), 0f)
    }
}
