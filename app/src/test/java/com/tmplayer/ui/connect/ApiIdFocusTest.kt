package com.tmplayer.ui.connect

import androidx.activity.ComponentActivity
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
        rule.onNodeWithTag(API_ID_FIELD_TAG).performTextInput("12a")
        rule.onNodeWithTag(API_HASH_FIELD_TAG).performTextInput(hash.take(16))
        rule.onNodeWithTag(API_HASH_SECOND_TAG).performTextInput(hash.drop(16).dropLast(1))
        rule.onNodeWithTag(API_SAVE_TAG).requestFocus()
        rule.onNodeWithTag(API_SAVE_TAG).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        // The remote is taken to the first box to fix, and its reason is in view.
        rule.onNodeWithTag(API_ID_FIELD_TAG).assertIsFocused()
        rule.onNodeWithText(L.apiidIdWrong).assertIsDisplayed()
        rule.onNodeWithText(L.apiidHashWrong).assertExists()
        assertTrue(chosen.isEmpty())

        rule.onNodeWithTag(API_ID_FIELD_TAG).performTextReplacement("42")
        rule.onNodeWithTag(API_HASH_FIELD_TAG).performTextReplacement(hash.take(16).uppercase())
        rule.onNodeWithTag(API_HASH_SECOND_TAG).performTextReplacement(hash.drop(16))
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
}
