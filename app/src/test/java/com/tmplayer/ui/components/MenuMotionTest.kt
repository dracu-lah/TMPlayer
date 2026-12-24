package com.tmplayer.ui.components

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import com.tmplayer.R
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * A menu's way out (docs/agents/motion.md, `Part`): the window fades by itself while the remote is
 * already back on what it was held on, so no key is lost. The fade on the device is the system's.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class MenuMotionTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var open by mutableStateOf(false)
    private var clicks = 0
    private var pageBacks = 0

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun show() {
        FormFactor.override(true)
        val focus = FocusRequester()
        rule.setContent {
            LocalInputModeManager.current.requestInputMode(InputMode.Keyboard)
            TMPlayerTheme {
                BackHandler { pageBacks++ }
                val source = remember { MutableInteractionSource() }
                Box(
                    Modifier.size(200.dp).pressScale(source).focusRequester(focus)
                        .holdable(source, onClick = { clicks++ }, onHold = { open = true })
                        .testTag("tile"),
                )
                if (open) TvMenu("A video", listOf(MenuAction("Play", TmIcons.Play) {}), onDismiss = { open = false })
            }
        }
        rule.runOnIdle { focus.requestFocus() }
        rule.waitForIdle()
    }

    private fun ok(action: Int) {
        rule.runOnUiThread { rule.activity.dispatchKeyEvent(KeyEvent(0L, 0L, action, KeyEvent.KEYCODE_DPAD_CENTER, 0)) }
    }

    private fun openMenu() {
        rule.runOnIdle { open = true }
        rule.waitForIdle()
    }

    @Test
    fun aMenuLeavesByTheWindowsFadeAndTheRemoteIsBackAtOnce() {
        show()
        openMenu()
        val window = ShadowDialog.getLatestDialog().window!!
        assertEquals(R.style.TmWindowOut, window.attributes.windowAnimations)
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread {
            open = false
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        }
        // Two frames: the state is applied on one, the window is gone by the next; a fade would take ten.
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        rule.onNodeWithText("Play").assertDoesNotExist()
        rule.onNodeWithTag("tile").assertIsFocused()
        // OK while the window is still fading is the tile's.
        ok(KeyEvent.ACTION_DOWN)
        rule.mainClock.advanceTimeByFrame()
        ok(KeyEvent.ACTION_UP)
        rule.mainClock.advanceTimeByFrame()
        assertEquals(1, clicks)
    }

    @Test
    fun backTwiceFastClosesTheMenuThenLeavesThePage() {
        show()
        openMenu()
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { ShadowDialog.getLatestDialog().onBackPressed() }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals("the second Back is the page's", 1, pageBacks)
        assertTrue(!open)
    }

    @Test
    fun withMotionOffTheWindowCuts() {
        Motion.reduced = true
        show()
        openMenu()
        assertEquals(0, ShadowDialog.getLatestDialog().window!!.attributes.windowAnimations)
    }

    @Test
    fun theWindowsFadeIsThePartsWayOut() {
        fun attribute(res: Int, name: String): String {
            val xml = rule.activity.resources.getXml(res)
            while (xml.next() != org.xmlpull.v1.XmlPullParser.START_TAG) Unit
            val at = (0 until xml.attributeCount).first { xml.getAttributeName(it) == name }
            return xml.getAttributeValue(at)
        }
        assertEquals(Motion.Role.Part.outMs, attribute(R.anim.tm_window_out, "duration").toInt())
        assertEquals(Motion.Role.Part.tvOutMs, attribute(R.anim.tm_window_out, "duration").toInt())
        val curve = listOf("controlX1", "controlY1", "controlX2", "controlY2").map { attribute(R.anim.tm_settle, it).toFloat() }
        val settle = androidx.compose.animation.core.CubicBezierEasing(curve[0], curve[1], curve[2], curve[3])
        for (step in 1..9) assertEquals(Motion.Settle.transform(step / 10f), settle.transform(step / 10f), 0.001f)
    }
}
