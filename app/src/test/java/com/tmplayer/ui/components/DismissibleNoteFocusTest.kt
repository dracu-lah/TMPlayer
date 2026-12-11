package com.tmplayer.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A note's close button on the television: the D-pad reaches it, it never takes the content's first focus, and closing hands focus on. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class DismissibleNoteFocusTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun open() {
        FormFactor.override(true)
        Motion.reduced = true
        val first = FocusRequester()
        rule.setContent {
            TMPlayerTheme {
                Column {
                    DismissibleNote(com.tmplayer.data.CardIds.NOTE_SORT_LOADED, "A note")
                    androidx.compose.foundation.layout.Box(Modifier.size(40.dp).testTag("content").focusRequester(first).focusable())
                    androidx.compose.foundation.layout.Box(Modifier.size(40.dp).testTag("after").focusable())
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
        first.requestFocus()
        rule.waitForIdle()
    }

    private fun press(key: Key) {
        rule.onAllNodes(androidx.compose.ui.test.isRoot())[0].performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    @Test
    fun `the note does not take the first focus and Up reaches its close button`() {
        open()
        rule.onNodeWithTag("content").assertIsFocused()
        press(Key.DirectionUp)
        rule.onNodeWithContentDescription("Dismiss").assertIsFocused()
    }

    @Test
    fun `closing the note moves the remote to the next item`() {
        open()
        rule.onNodeWithContentDescription("Dismiss").requestFocus()
        rule.onNodeWithContentDescription("Dismiss").assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals(0, rule.onAllNodesWithText("A note").fetchSemanticsNodes().size)
        rule.onNodeWithTag("content").assertIsFocused()
    }
}
