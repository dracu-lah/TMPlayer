package com.tmplayer.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Messages on a television: a card at the top under the header, held for their length (and while
 * the remote is inside), an action the remote can walk to, and Back that closes a message first.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvToastTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private var undone = 0
    private lateinit var say: (String, String, () -> Unit) -> Unit

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    @Test
    fun `a television holds a message and an action longer than a phone, never forever`() {
        assertEquals(6_000L, ToastTiming.durationMs("Saved", hasAction = false, remote = true))
        assertEquals(12_000L, ToastTiming.durationMs("x".repeat(400), hasAction = false, remote = true))
        assertEquals(12_000L, ToastTiming.durationMs("Hidden", hasAction = true, remote = true))
        assertEquals(4_000L, ToastTiming.durationMs("Saved", hasAction = false))
        assertEquals(8_000L, ToastTiming.durationMs("Hidden", hasAction = true))
    }

    private val top = FocusRequester()

    /** A header (reports its edge), under it a full-height list whose first row holds the remote, the host over all. */
    private fun open() {
        FormFactor.override(true)
        Motion.reduced = true
        rule.setContent {
            TMPlayerTheme {
                say = rememberActionToast()
                Box(Modifier.fillMaxSize().background(Tone.background).tvReachRoot()) {
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxWidth().height(64.dp).tvHeaderEdge().testTag("header"))
                        Column(Modifier.fillMaxSize()) {
                            Box(
                                Modifier.size(160.dp, 48.dp).testTag("below")
                                    .focusRequester(top).tvReturnPoint(top).focusable(),
                            )
                            Box(Modifier.size(160.dp, 48.dp).focusable())
                        }
                    }
                    TopMessageHost()
                }
            }
        }
        val viewRoot = rule.activity.window.decorView.parent
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "windowFocusChanged",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
        rule.waitForIdle()
    }

    private fun press(key: Key) {
        rule.onAllNodes(isRoot())[0].performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    private fun dp(px: Float) = px / rule.activity.resources.displayMetrics.density

    @Test
    fun `on a television the card stands at the top under the header, inside the margin, and takes no focus`() {
        open()
        rule.runOnUiThread { top.requestFocus() }
        rule.waitForIdle()
        rule.runOnUiThread { say("Chat hidden", "Undo") { undone++ } }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(600)
        val card = rule.onNodeWithText("Chat hidden").fetchSemanticsNode().boundsInRoot
        val header = rule.onNodeWithTag("header").fetchSemanticsNode().boundsInRoot
        assertTrue("under the header", card.top >= header.bottom)
        assertTrue("at the top, not the foot", dp(card.bottom) < 270f)
        assertTrue("inside the 5 per cent margin", dp(rule.activity.resources.displayMetrics.widthPixels - card.right) >= 960f * 0.05f - 1f)
        rule.onNodeWithTag("below").assertIsFocused()
    }

    @Test
    fun `Up from the top row reaches Undo and OK runs it`() {
        open()
        rule.runOnUiThread { top.requestFocus() }
        rule.waitForIdle()
        rule.runOnUiThread { say("Chat hidden", "Undo") { undone++ } }
        rule.waitForIdle()
        rule.onNodeWithText("Chat hidden").assertExists()
        rule.onNodeWithTag("below").assertIsFocused()
        press(Key.DirectionUp)
        rule.onNodeWithText("Undo").assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals(1, undone)
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithText("Chat hidden").assertDoesNotExist()
    }

    @Test
    fun `held by the remote for 30 s it stays, left it times out`() {
        open()
        rule.runOnUiThread { top.requestFocus() }
        rule.waitForIdle()
        rule.runOnUiThread { say("Chat hidden", "Undo") { undone++ } }
        rule.waitForIdle()
        press(Key.DirectionUp)
        rule.onNodeWithText("Undo").assertIsFocused()
        rule.mainClock.advanceTimeBy(30_000)
        rule.onNodeWithText("Chat hidden").assertExists()
        press(Key.DirectionDown)
        rule.onNodeWithTag("below").assertIsFocused()
        rule.mainClock.advanceTimeBy(13_000)
        rule.waitForIdle()
        rule.onNodeWithText("Chat hidden").assertDoesNotExist()
        assertEquals(0, undone)
    }

    @Test
    fun `a new message waits while the remote is on an action`() {
        open()
        rule.onNodeWithTag("below").requestFocus()
        rule.runOnUiThread { say("Chat hidden", "Undo") { undone++ } }
        rule.waitForIdle()
        press(Key.DirectionUp)
        rule.runOnUiThread { showMessage(rule.activity, "Saved") }
        rule.waitForIdle()
        rule.onNodeWithText("Undo").assertIsFocused()
        rule.onNodeWithText("Saved").assertDoesNotExist()
        press(Key.DirectionCenter)
        assertEquals(1, undone)
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithText("Saved").assertExists()
        rule.onNodeWithTag("below").assertIsFocused()
    }

    @Test
    fun `Back closes a message first`() {
        open()
        rule.runOnUiThread { say("Chat hidden", "Undo") { undone++ } }
        rule.waitForIdle()
        rule.onNodeWithText("Chat hidden").assertExists()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithText("Chat hidden").assertDoesNotExist()
        assertEquals(0, undone)
    }
}
