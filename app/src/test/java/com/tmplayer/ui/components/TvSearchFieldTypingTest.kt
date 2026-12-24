package com.tmplayer.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasClickAction
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TmMaterialTheme
import kotlinx.coroutines.delay
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Android TV, Chats search (issue 4, 2026-12-21): typing "cinma" at speaking pace closed the
 * keyboard after "cinm", lost the "a" and left a field that OK could not reopen. The view model
 * answers the typed text a moment later, and that late echo was read as a text from elsewhere.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvSearchFieldTypingTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() = FormFactor.override(false)

    /** What the owner holds: the typed text, answered [lagMs] late the way a view model flow does. */
    private var owner = ""

    /** Sets the owner's text from outside the field (Clear, a recent search), as the screen does. */
    private var setOwner: (String) -> Unit = {}

    /** Raised by the screen when its Keyboard key asks for the keyboard. */
    private var requests by mutableStateOf(0)

    private fun show(lagMs: Long) {
        FormFactor.override(true)
        owner = ""
        rule.setContent {
            TmMaterialTheme(dark = true) {
                Column(Modifier.fillMaxSize()) {
                    var shown by remember { mutableStateOf("") }
                    var pending by remember { mutableStateOf<String?>(null) }
                    setOwner = { shown = it }
                    LaunchedEffect(pending) {
                        val p = pending ?: return@LaunchedEffect
                        delay(lagMs)
                        shown = p
                    }
                    TvSearchField(
                        value = shown,
                        onValueChange = { owner = it; pending = it },
                        placeholder = "Search chats",
                        editRequests = requests,
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    private fun typeCinma() {
        rule.onNode(hasClickAction()).performClick()
        rule.waitForIdle()
        for (c in "cinma") {
            rule.onNode(hasSetTextAction()).performTextInput(c.toString())
            rule.mainClock.advanceTimeBy(40)
            rule.waitForIdle()
        }
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
    }

    @Test
    fun `a late echo of the typed text keeps every letter and the focus`() {
        show(lagMs = 60)
        typeCinma()
        assertEquals("cinma", owner)
        rule.onNode(hasSetTextAction()).assertIsFocused()
        rule.onNodeWithText("cinma").assertExists()
    }

    @Test
    fun `a one frame echo keeps every letter and the focus`() {
        show(lagMs = 16)
        typeCinma()
        assertEquals("cinma", owner)
        rule.onNode(hasSetTextAction()).assertIsFocused()
    }

    /** Back with the keyboard down ends editing and the field leaves. */
    private fun endEditing() {
        rule.onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Back) }
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).assertDoesNotExist()
    }

    @Test
    fun `OK on the box opens the field again after it lost focus`() {
        show(lagMs = 0)
        typeCinma()
        endEditing()
        rule.onNode(hasClickAction()).performClick()
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).assertIsFocused()
    }

    @Test
    fun `a second request for the keyboard opens the field again`() {
        show(lagMs = 0)
        rule.runOnIdle { requests = 1 }
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).assertIsFocused()
        endEditing()
        rule.runOnIdle { requests = 2 }
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).assertIsFocused()
    }

    @Test
    fun `a recent search equal to a skipped prefix replaces the typed text`() {
        show(lagMs = 100)
        rule.onNode(hasClickAction()).performClick()
        rule.waitForIdle()
        for (c in "ab") {
            rule.onNode(hasSetTextAction()).performTextInput(c.toString())
            rule.mainClock.advanceTimeBy(20)
            rule.waitForIdle()
        }
        // The owner only ever answers "ab": "a" was skipped and must not be remembered as a late echo.
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        rule.runOnIdle { setOwner("a") }
        rule.mainClock.advanceTimeBy(100)
        rule.waitForIdle()
        rule.onNodeWithText("a").assertExists()
        rule.onNodeWithText("ab").assertDoesNotExist()
    }
}
