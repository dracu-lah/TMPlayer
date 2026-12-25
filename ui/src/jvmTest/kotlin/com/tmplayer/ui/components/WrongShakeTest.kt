package com.tmplayer.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class WrongShakeTest {
    @get:Rule
    val compose = createComposeRule()

    private var error by mutableStateOf<String?>(null)
    private var typed by mutableStateOf("")

    private fun show(standing: String? = null) {
        error = standing
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MaterialTheme {
                // Typing recomposes the field and leaves the error as it was.
                Box(Modifier.size((100 + typed.length).dp, 40.dp).wrongShake(error).testTag("field"))
            }
        }
    }

    private fun left() = compose.onNodeWithTag("field").fetchSemanticsNode().boundsInRoot.left

    /** Whether the field leaves its place in the next half second. */
    private fun shakes(): Boolean {
        val rest = left()
        var far = 0f
        repeat(30) {
            compose.mainClock.advanceTimeByFrame()
            far = maxOf(far, abs(left() - rest))
        }
        assertEquals("at rest again", rest, left(), 0.01f)
        return far > 1f
    }

    private fun say(value: String?) = compose.runOnIdle { error = value }

    @Test
    fun aValueAlreadyThereGivesNone() {
        show(standing = "wrong")
        assertFalse(shakes())
    }

    @Test
    fun theSameErrorTwiceShakesTwice() {
        show()
        say("wrong")
        assertTrue("first", shakes())
        say(null)
        assertFalse(shakes())
        say("wrong")
        assertTrue("second", shakes())
    }

    @Test
    fun typingAfterAnErrorGivesNone() {
        show()
        say("wrong")
        assertTrue(shakes())
        compose.runOnIdle { typed = "1" }
        assertFalse(shakes())
    }

    @Test
    fun theShakeStartsAndEndsAtRestAndSwingsBothWays() {
        assertEquals(0f, shakeAt(0f), 0f)
        assertEquals(0f, shakeAt(1f), 0f)
        val swings = (1..99).map { shakeAt(it / 100f) }
        assertTrue(swings.any { it > 0.3f } && swings.any { it < -0.3f })
        assertTrue(swings.all { it in -1f..1f })
    }
}
