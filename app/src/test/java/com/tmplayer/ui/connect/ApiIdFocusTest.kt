package com.tmplayer.ui.connect

import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import com.tmplayer.data.ApiPair
import com.tmplayer.data.ApiPairOutcome
import com.tmplayer.data.ApiPairStatus
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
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
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

/**
 * "Your own API ID" (HX112) by a remote and by touch. On a television the ID box has the focus,
 * Down walks the two halves of the hash, Show and the save button in that order, the address is
 * text (no browser to open), and a wrong pair is never saved. On a phone the hash is one box and
 * the save goes through as one lowercase pair; signed in, the save hands over to the sign out.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ApiIdFocusTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    private val hash = "0123456789abcdef0123456789abcdef"
    private val chosen = ArrayList<ApiPair?>()
    private var closed = 0
    private var signedOut = 0

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun leaveTouchMode() {
        val root = rule.activity.window.decorView.parent
        ReflectionHelpers.callInstanceMethod<Any>(
            root, "ensureTouchMode",
            ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        ReflectionHelpers.callInstanceMethod<Any>(
            root, "windowFocusChanged",
            ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
    }

    private fun show(tv: Boolean, signedIn: Boolean = false, outcome: ApiPairOutcome = ApiPairOutcome.Restarting) {
        FormFactor.override(tv)
        if (tv) leaveTouchMode()
        Motion.reduced = true
        rule.setContent {
            TMPlayerTheme {
                ApiIdPane(
                    status = ApiPairStatus(),
                    onSignOut = if (signedIn) ({ signedOut++ }) else null,
                    severalAccounts = false,
                    choose = { pair -> chosen += pair; outcome },
                    onClose = { closed++ },
                )
            }
        }
        rule.waitForIdle()
    }

    /** On a television a field is closed until OK is pressed on it: open it, then replace its words. */
    private fun type(tag: String, text: String) {
        val field = rule.onNodeWithTag(tag)
        field.requestFocus()
        field.performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        field.performTextReplacement(text)
        rule.waitForIdle()
        val shown = field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text
        assertEquals("the words did not arrive in $tag", text.length, shown.length)
    }

    private fun down(tag: String) = rule.onNodeWithTag(tag).performKeyInput { pressKey(Key.DirectionDown) }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `tv, Down walks the id, both halves of the hash, Show and the save button`() {
        show(tv = true)
        rule.onNodeWithTag(API_ID_FIELD_TAG).assertIsFocused()
        // No browser on a television: the address as words, no button to open it.
        rule.onNodeWithText(L.apiidSiteTv).assertIsDisplayed()
        rule.onNodeWithText(L.apiidOpenSite).assertDoesNotExist()
        down(API_ID_FIELD_TAG)
        rule.onNodeWithTag(API_HASH_FIELD_TAG).assertIsFocused()
        down(API_HASH_FIELD_TAG)
        rule.onNodeWithTag(API_HASH_SECOND_TAG).assertIsFocused()
        down(API_HASH_SECOND_TAG)
        rule.onNodeWithTag(API_SHOW_TAG).assertIsFocused()
        down(API_SHOW_TAG)
        rule.onNodeWithTag(API_SAVE_TAG).assertIsFocused()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `tv, a wrong pair is refused and the two halves make one pair`() {
        show(tv = true)
        type(API_ID_FIELD_TAG, "12a")
        type(API_HASH_FIELD_TAG, hash.take(16))
        type(API_HASH_SECOND_TAG, hash.drop(16).dropLast(1))
        rule.onNodeWithTag(API_SAVE_TAG).requestFocus()
        rule.onNodeWithTag(API_SAVE_TAG).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        // The remote is taken to the first box to fix, and its reason is in view.
        rule.onNodeWithTag(API_ID_FIELD_TAG).assertIsFocused()
        rule.onNodeWithText(L.apiidIdWrong).assertIsDisplayed()
        rule.onNodeWithText(L.apiidHashSecondWrong).assertExists()
        rule.onNodeWithText(L.apiidHashFirstWrong).assertDoesNotExist()
        assertTrue(chosen.isEmpty())

        type(API_ID_FIELD_TAG, "42")
        type(API_HASH_FIELD_TAG, hash.take(16).uppercase())
        type(API_HASH_SECOND_TAG, hash.drop(16))
        rule.onNodeWithTag(API_SAVE_TAG).requestFocus()
        rule.onNodeWithTag(API_SAVE_TAG).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        assertEquals(listOf(ApiPair.of(42, hash)), chosen)
        // Nobody signed in: the sign in starts over, and the screen gets out of its way.
        assertEquals(1, closed)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `phone, one hash box, and signed in the save hands over to the sign out`() {
        show(tv = false, signedIn = true, outcome = ApiPairOutcome.NeedsSignOut)
        rule.onNodeWithTag(API_HASH_SECOND_TAG).assertDoesNotExist()
        rule.onNodeWithText(L.apiidOpenSite).assertIsDisplayed()
        rule.onNodeWithText(L.apiidSignOutNeeded).assertIsDisplayed()
        rule.onNodeWithTag(API_ID_FIELD_TAG).performTextInput(" 42 ")
        rule.onNodeWithTag(API_HASH_FIELD_TAG).performTextInput(hash)
        rule.onNodeWithText(L.apiidSaveSignOut).performClick()
        rule.waitForIdle()
        assertEquals(listOf(ApiPair.of(42, hash)), chosen)
        assertEquals(1, signedOut)
        assertEquals(1, closed)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `phone, garbage never reaches the store`() {
        show(tv = false)
        for ((id, typed) in listOf("" to hash, "0" to hash, "١٢" to hash, "42" to "", "42" to hash + "0", "42" to "${hash.dropLast(1)}g")) {
            rule.onNodeWithTag(API_ID_FIELD_TAG).performTextReplacement(id)
            rule.onNodeWithTag(API_HASH_FIELD_TAG).performTextReplacement(typed)
            rule.onNodeWithTag(API_SAVE_TAG).performClick()
            rule.waitForIdle()
        }
        assertTrue(chosen.toString(), chosen.isEmpty())
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `tv, each box holds 16, a whole hash flows on, and the wrong half takes the focus`() {
        show(tv = true)
        type(API_ID_FIELD_TAG, "42")
        // A whole hash put in the first box fills both halves, and the remote moves on to the second.
        rule.onNodeWithTag(API_HASH_FIELD_TAG).requestFocus()
        rule.onNodeWithTag(API_HASH_FIELD_TAG).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        rule.onNodeWithTag(API_HASH_FIELD_TAG).performTextReplacement(hash)
        rule.waitForIdle()
        rule.onNodeWithTag(API_HASH_SECOND_TAG).assertIsFocused()
        // Only the second half wrong: the remote is taken there, not to the first box.
        rule.onNodeWithTag(API_HASH_SECOND_TAG).performTextReplacement(hash.drop(16).dropLast(1) + "g")
        rule.onNodeWithTag(API_SAVE_TAG).requestFocus()
        rule.onNodeWithTag(API_SAVE_TAG).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        rule.onNodeWithTag(API_HASH_SECOND_TAG).assertIsFocused()
        rule.onNodeWithText(L.apiidHashSecondWrong).assertIsDisplayed()
        rule.onNodeWithText(L.apiidHashFirstWrong).assertDoesNotExist()
        // The first half short: its own box and reason.
        type(API_HASH_FIELD_TAG, hash.take(15))
        type(API_HASH_SECOND_TAG, hash.drop(16))
        rule.onNodeWithTag(API_SAVE_TAG).requestFocus()
        rule.onNodeWithTag(API_SAVE_TAG).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        rule.onNodeWithTag(API_HASH_FIELD_TAG).assertIsFocused()
        rule.onNodeWithText(L.apiidHashFirstWrong).assertIsDisplayed()
        assertTrue(chosen.isEmpty())
        // 24 typed into the first box no longer passes with 8 in the second: the first keeps 16.
        rule.onNodeWithTag(API_HASH_FIELD_TAG).requestFocus()
        rule.onNodeWithTag(API_HASH_FIELD_TAG).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        rule.onNodeWithTag(API_HASH_FIELD_TAG).performTextReplacement(hash.take(24))
        rule.onNodeWithTag(API_SAVE_TAG).requestFocus()
        rule.onNodeWithTag(API_SAVE_TAG).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        // The 8 that flowed on replaced the second box, so the pair is short and refused.
        assertTrue(chosen.toString(), chosen.isEmpty())
        type(API_HASH_SECOND_TAG, hash.drop(16))
        rule.onNodeWithTag(API_SAVE_TAG).requestFocus()
        rule.onNodeWithTag(API_SAVE_TAG).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        assertEquals(listOf(ApiPair.of(42, hash)), chosen)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `phone, the window is secure while the screen is up and not after`() {
        FormFactor.override(false)
        var up by mutableStateOf(true)
        rule.setContent {
            TMPlayerTheme {
                if (up) {
                    ApiIdPane(status = ApiPairStatus(), onSignOut = null, severalAccounts = false, choose = { ApiPairOutcome.InUse }, onClose = {})
                }
            }
        }
        rule.waitForIdle()
        fun secure() = rule.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE
        assertEquals(WindowManager.LayoutParams.FLAG_SECURE, secure())
        assertEquals(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS, rule.activity.window.decorView.importantForAutofill)
        up = false
        rule.waitForIdle()
        assertEquals(0, secure())
        assertTrue(rule.activity.window.decorView.importantForAutofill != View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `tv, a damaged pair file starts on Enter again and asks before starting over`() {
        FormFactor.override(true)
        leaveTouchMode()
        Motion.reduced = true
        var entered = 0
        var startedOver = 0
        rule.setContent {
            TMPlayerTheme {
                ApiPairDamagedPane(onEnterAgain = { entered++ }, onStartOver = { startedOver++ })
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText(L.apiidDamaged).assertIsDisplayed()
        rule.onNodeWithTag(API_DAMAGED_ENTER_TAG).assertIsFocused()
        rule.onNodeWithTag(API_DAMAGED_ENTER_TAG).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        assertEquals(1, entered)
        // Start over asks first, with the remote on Cancel.
        rule.onNodeWithTag(API_DAMAGED_START_OVER_TAG).requestFocus()
        rule.onNodeWithTag(API_DAMAGED_START_OVER_TAG).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        rule.onNodeWithText(L.apiidDamagedStartOverAsk).assertIsDisplayed()
        rule.onNodeWithTag(API_DAMAGED_CANCEL_TAG).assertIsFocused()
        assertEquals(0, startedOver)
        rule.onNodeWithTag(API_DAMAGED_CANCEL_TAG).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        rule.onNodeWithText(L.apiidDamagedStartOverAsk).assertDoesNotExist()
        assertEquals(0, startedOver)
        rule.onNodeWithTag(API_DAMAGED_START_OVER_TAG).requestFocus()
        rule.onNodeWithTag(API_DAMAGED_START_OVER_TAG).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        rule.onNodeWithTag(API_DAMAGED_CONFIRM_TAG).requestFocus()
        rule.onNodeWithTag(API_DAMAGED_CONFIRM_TAG).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        assertEquals(1, startedOver)
    }
}
