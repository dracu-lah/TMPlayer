package com.tmplayer.player

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A video the viewer opens starts sideways, whatever the rotate button said in an earlier one
 * (user, 2026-12-13); only the next episode keeps the choice.
 */
class CarriedOrientationTest {

    @Test
    fun `a video opened by the viewer starts sideways`() {
        assertEquals(ScreenOrientation.Landscape, CarriedOrientation.take())
    }

    @Test
    fun `the next episode keeps the choice, and the video after it does not`() {
        CarriedOrientation.hand(ScreenOrientation.Follow)
        assertEquals(ScreenOrientation.Follow, CarriedOrientation.take())
        assertEquals(ScreenOrientation.Landscape, CarriedOrientation.take())
    }
}
