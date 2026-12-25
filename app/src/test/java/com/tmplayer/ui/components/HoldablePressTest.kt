package com.tmplayer.ui.components

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The remote on a [holdable] tile with the shared press sink on it: OK goes down and the tile sinks, a
 * press clicks once, and a held OK still opens the menu once, never clicks, and leaves nothing sunk.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class HoldablePressTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var clicks = 0
    private var holds = 0

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun show() {
        FormFactor.override(true)
        val focus = FocusRequester()
        rule.setContent {
            TMPlayerTheme {
                val source = remember { MutableInteractionSource() }
                Box(
                    Modifier.pressScale(source).focusRequester(focus)
                        .holdable(source, onClick = { clicks++ }, onHold = { holds++ })
                        .testTag("tile").size(200.dp),
                )
            }
        }
        rule.runOnIdle { focus.requestFocus() }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
    }

    /** How large the tile is drawn, over how large it is laid out. */
    private fun drawn(): Float = rule.onNodeWithTag("tile").fetchSemanticsNode().let { it.boundsInRoot.width / it.size.width }

    private fun ok(action: Int, repeat: Int = 0) {
        rule.runOnUiThread {
            rule.activity.dispatchKeyEvent(KeyEvent(0L, 0L, action, KeyEvent.KEYCODE_DPAD_CENTER, repeat))
        }
    }

    private fun advance(ms: Long) = rule.mainClock.advanceTimeBy(ms)

    @Test
    fun aPressSinksAndClicksOnce() {
        show()
        ok(KeyEvent.ACTION_DOWN)
        advance(150)
        assertEquals("sunk under OK", Motion.PressScale, drawn(), 0.005f)
        ok(KeyEvent.ACTION_UP)
        advance(1_000)
        assertEquals(1f, drawn(), 0.001f)
        assertEquals(1, clicks)
        assertEquals(0, holds)
    }

    @Test
    fun aHeldOkOpensTheMenuOnceAndNeverClicks() {
        show()
        ok(KeyEvent.ACTION_DOWN)
        advance(150)
        ok(KeyEvent.ACTION_DOWN, repeat = 1)
        ok(KeyEvent.ACTION_DOWN, repeat = 2)
        advance(1_000)
        assertEquals("the menu, once", 1, holds)
        assertEquals("back at rest under the menu", 1f, drawn(), 0.001f)
        ok(KeyEvent.ACTION_UP)
        advance(100)
        assertEquals(0, clicks)
    }

    @Test
    fun aHeldOkWorksWithMotionOff() {
        Motion.reduced = true
        show()
        ok(KeyEvent.ACTION_DOWN)
        advance(50)
        assertEquals(1f, drawn(), 0.001f)
        ok(KeyEvent.ACTION_DOWN, repeat = 1)
        ok(KeyEvent.ACTION_UP)
        advance(100)
        assertEquals(1, holds)
        assertEquals(0, clicks)
    }

    @Test
    fun theFocusedTileAnswersARowsEndAndKeepsTheRemote() {
        show()
        rule.runOnUiThread { assertNotNull("the focused tile listens", RowEnd.target) }
        rule.runOnUiThread {
            RowEnd.onUnhandled(KeyEvent.KEYCODE_DPAD_RIGHT, 0)
            RowEnd.onUnhandled(KeyEvent.KEYCODE_DPAD_LEFT, 3)
        }
        advance(500)
        assertEquals(0, clicks)
        assertEquals(0, holds)
        ok(KeyEvent.ACTION_DOWN)
        ok(KeyEvent.ACTION_UP)
        advance(100)
        assertEquals("still the tile the remote is on", 1, clicks)
    }
}
