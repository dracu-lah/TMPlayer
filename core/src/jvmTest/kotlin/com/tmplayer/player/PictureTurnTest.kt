package com.tmplayer.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureTurnTest {

    @Test
    fun `a wide picture is not tall and a tall one is`() {
        assertFalse(PictureTurn.isTall(1920, 1080))
        assertTrue(PictureTurn.isTall(1080, 1920))
        assertFalse(PictureTurn.isTall(1080, 1080))
    }

    @Test
    fun `a quarter turn left to the view swaps the sides`() {
        // Stored upright, shown sideways: a wide episode, not a portrait one.
        assertFalse(PictureTurn.isTall(1080, 1920, rotationDegrees = 90))
        assertFalse(PictureTurn.isTall(1080, 1920, rotationDegrees = 270))
        assertFalse(PictureTurn.isTall(1080, 1920, rotationDegrees = -90))
        assertTrue(PictureTurn.isTall(1920, 1080, rotationDegrees = 90))
        assertTrue(PictureTurn.isTall(1080, 1920, rotationDegrees = 180))
    }

    @Test
    fun `a stretched pixel can make a narrow frame wide`() {
        assertFalse(PictureTurn.isTall(576, 576, pixelRatio = 1.5f))
        assertTrue(PictureTurn.isTall(576, 576, pixelRatio = 0.5f))
    }

    @Test
    fun `an unknown or garbage size is never tall`() {
        assertFalse(PictureTurn.isTall(0, 0))
        assertFalse(PictureTurn.isTall(-5, 1920))
        assertFalse(PictureTurn.isTall(1080, 0))
        assertTrue(PictureTurn.isTall(1080, 1920, pixelRatio = Float.NaN))
        assertTrue(PictureTurn.isTall(1080, 1920, pixelRatio = 0f))
    }
}
