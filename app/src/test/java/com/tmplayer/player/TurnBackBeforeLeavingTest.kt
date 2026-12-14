package com.tmplayer.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a closing player turns the screen back before it goes, so Home is never laid out sideways (T3.36). */
class TurnBackBeforeLeavingTest {

    private fun due(
        landscapeNow: Boolean = true,
        honoured: Boolean = true,
        pictureInPicture: Boolean = false,
        autoRotate: Boolean = false,
        userRotation: Int = 0,
        smallestWidthDp: Int = 393,
    ) = ScreenOrientation.turnBackBeforeLeaving(landscapeNow, honoured, pictureInPicture, autoRotate, userRotation, smallestWidthDp)

    @Test
    fun `a sideways phone locked upright turns back first`() {
        assertTrue(due())
        assertTrue(due(userRotation = 2))
    }

    @Test
    fun `an upright window has nothing to turn`() {
        assertFalse(due(landscapeNow = false))
    }

    @Test
    fun `auto rotate on leaves the screen to the phone`() {
        assertFalse(due(autoRotate = true))
    }

    @Test
    fun `a phone locked sideways keeps Home sideways`() {
        assertFalse(due(userRotation = 1))
        assertFalse(due(userRotation = 3))
    }

    @Test
    fun `a garbage user rotation leaves the screen alone`() {
        assertFalse(due(userRotation = -1))
        assertFalse(due(userRotation = 7))
        assertFalse(due(userRotation = Int.MIN_VALUE))
    }

    @Test
    fun `not where the player cannot turn the screen, nor from the corner window, nor on a large screen`() {
        assertFalse(due(honoured = false))
        assertFalse(due(pictureInPicture = true))
        assertFalse(due(smallestWidthDp = ScreenOrientation.LARGE_SCREEN_DP))
    }
}
