package com.tmplayer.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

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

    // ---- PlayerActivity's side, read from the source (the activity cannot start under Robolectric) ----

    private val source: String by lazy {
        val here = File("src/main/java/com/tmplayer/player/PlayerActivity.kt")
        (if (here.exists()) here else File("app/${here.path}")).readText()
    }

    private fun body(start: String): String {
        assertTrue("$start is in PlayerActivity", start in source)
        return source.substringAfter(start).substringBefore("\n    }\n")
    }

    @Test
    fun `a second finish while the screen turns back closes once`() {
        val finish = body("override fun finish() {")
        val once = finish.indexOf("if (isFinishing) return")
        assertTrue("finish() returns at once when already finishing", once >= 0)
        assertTrue("before the turn back and before super.finish()", once < finish.indexOf("turnBackFirst()") && once < finish.indexOf("super.finish()"))
        // The turn landing and the timer both go through finish(), so both meet the guard.
        assertTrue("if (newConfig.orientation == Configuration.ORIENTATION_PORTRAIT) finish()" in source)
        assertTrue("private val leaveAfterTurn = Runnable { if (!isFinishing && !isDestroyed) finish() }" in source)
    }

    @Test
    fun `a rebuilt player does not fade in again and the art leaves with the first frame`() {
        assertTrue("if (savedInstanceState == null) fadeContentThrough()" in source)
        assertFalse("\n        fadeContentThrough()\n" in source)
        assertTrue("dropOpeningBackdrop()" in body("override fun onRenderedFirstFrame() {"))
        assertTrue("ColorDrawable(Color.BLACK)" in body("private fun dropOpeningBackdrop() {"))
    }
}
