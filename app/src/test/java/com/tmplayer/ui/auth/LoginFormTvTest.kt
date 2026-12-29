package com.tmplayer.ui.auth

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.input.KeyboardType
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.FakeKeyboard
import com.tmplayer.ui.nav.BackHandler
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

/**
 * The typed sign in pane driven by a television's remote alone, for the code and for the two step
 * password: open, type, Done, be turned down, open again, and Back closes the keyboard before it
 * leaves.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class LoginFormTvTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() = FormFactor.override(false)

    private val keyboard = FakeKeyboard()
    private val typed = mutableStateOf("")
    private val error = mutableStateOf<String?>(null)
    private val sent = mutableListOf<String>()
    private var left = 0
    private val shown = mutableStateOf(false)

    private fun idle() {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25))
            Thread.sleep(2)
        }
        rule.waitForIdle()
    }

    private fun pane(keyboardType: KeyboardType, masked: Boolean) {
        FormFactor.override(true)
        rule.setContent {
            TmMaterialTheme(dark = true) {
                keyboard.Watch {
                    if (!shown.value) return@Watch
                    BackHandler { left++ }
                    LoginForm(
                        title = "Sign in", blurb = "Blurb", note = null,
                        value = typed.value, onValueChange = { typed.value = it },
                        placeholder = "Field", keyboardType = keyboardType, masked = masked,
                        error = error.value,
                        submitLabel = "Go", busyLabel = "Going", busy = false,
                        canSubmit = typed.value.isNotEmpty(),
                        onSubmit = { sent += typed.value },
                        backLabel = "Start over", onBack = {},
                    )
                }
            }
        }
        val root = rule.activity.window.decorView.parent
        val no = ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false)
        val yes = ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true)
        ReflectionHelpers.callInstanceMethod<Any>(root, "ensureTouchMode", no)
        ReflectionHelpers.callInstanceMethod<Any>(root, "windowFocusChanged", yes)
        // The pane comes once the window takes keys, as in the running app.
        rule.runOnUiThread { shown.value = true }
        idle()
    }

    private fun field() = rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText))

    private fun press(key: Key) {
        rule.onNode(isFocused()).performKeyInput { pressKey(key) }
        idle()
    }

    private fun back() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        idle()
    }

    private fun walk(keyboardType: KeyboardType, masked: Boolean) {
        pane(keyboardType, masked)
        // The pane's one purpose is its field, so it opens by itself; Back and then OK.
        field().assertIsFocused()
        assertTrue(keyboard.up)
        back()
        assertFalse(keyboard.up)
        assertEquals(0, left)
        val before = keyboard.opened
        press(Key.DirectionCenter)
        assertTrue(keyboard.up)
        assertEquals(before + 1, keyboard.opened)
        field().performTextInput("11111")
        idle()
        field().performImeAction()
        idle()
        assertEquals(listOf("11111"), sent)
        assertFalse(keyboard.up)
        rule.runOnUiThread { error.value = "Wrong, try again" }
        idle()
        field().assertIsFocused()
        press(Key.DirectionCenter)
        assertTrue("the field must open again", keyboard.up)
        back()
        assertFalse(keyboard.up)
        assertEquals("the first Back only closes the keyboard", 0, left)
        field().assertIsFocused()
        back()
        assertEquals(1, left)
    }

    @Test
    fun `the login code`() = walk(KeyboardType.Number, masked = false)

    @Test
    fun `the two step password`() = walk(KeyboardType.Password, masked = true)
}
