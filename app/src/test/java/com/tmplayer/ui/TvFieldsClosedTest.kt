package com.tmplayer.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.auth.COUNTRY_SEARCH_TAG
import com.tmplayer.data.Country
import com.tmplayer.ui.auth.CountryPicker
import com.tmplayer.ui.auth.PaneField
import com.tmplayer.ui.browse.LIST_NAME_TAG
import com.tmplayer.ui.browse.ListNameField
import com.tmplayer.ui.connect.ManualProxy
import com.tmplayer.ui.connect.PROXY_FIELD_TAG
import com.tmplayer.ui.connect.PROXY_LINK_TAG
import com.tmplayer.ui.connect.ProxyLinkField
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.lock.RenameProfile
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
import org.robolectric.shadows.ShadowDialog
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

/**
 * Every other television field follows the same rule (2026-12-29): focus alone raises no keyboard,
 * one OK does, so nobody is locked out of typing; a field that is its screen's only purpose opens
 * once on entry. The title sheet and the subtitle search are [TvFieldKeyboardTest]'s.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvFieldsClosedTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() = FormFactor.override(false)

    private val keyboard = FakeKeyboard()

    /** A closed field offers no "set text", so it is found by the text it shows. */
    private val anyField = SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText)

    private fun idle() {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25))
            Thread.sleep(2)
        }
        rule.waitForIdle()
    }

    private fun takeKeys(root: Any?) {
        ReflectionHelpers.callInstanceMethod<Any>(root, "ensureTouchMode", ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false))
        ReflectionHelpers.callInstanceMethod<Any>(root, "windowFocusChanged", ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true))
    }

    private fun tv(content: @Composable () -> Unit) {
        FormFactor.override(true)
        rule.setContent { TmMaterialTheme(dark = true) { keyboard.Watch { Column(Modifier.fillMaxSize()) { content() } } } }
        idle()
        takeKeys(rule.activity.window.decorView.parent)
        ShadowDialog.getLatestDialog()?.window?.decorView?.parent?.let { takeKeys(it) }
        idle()
    }

    private fun focus(node: SemanticsNodeInteraction) {
        node.performSemanticsAction(SemanticsActions.RequestFocus)
        idle()
    }

    private fun press(key: Key) {
        rule.onNode(isFocused()).performKeyInput { pressKey(key) }
        idle()
    }

    private fun closedUntilOk(field: () -> SemanticsNodeInteraction) {
        focus(field())
        assertEquals("focus alone raised the keyboard", 0, keyboard.opened)
        assertFalse(keyboard.up)
        press(Key.DirectionCenter)
        assertEquals("one OK must open it", 1, keyboard.opened)
        assertTrue(keyboard.up)
    }

    @Test
    fun `the proxy link`() {
        tv { ProxyLinkField(link = "", onChange = {}, error = null, onSubmit = {}, s = LocalStrings.current) }
        closedUntilOk { rule.onNodeWithTag(PROXY_LINK_TAG) }
    }

    @Test
    fun `a proxy by hand, and Next carries the keyboard to the next field`() {
        tv { ManualProxy(busy = false, onAdd = {}, s = LocalStrings.current) }
        val server = PROXY_FIELD_TAG + Translator.messages.proxyServer
        val port = PROXY_FIELD_TAG + Translator.messages.proxyPort
        closedUntilOk { rule.onNodeWithTag(server) }
        rule.onNodeWithTag(server).performImeAction()
        idle()
        rule.onNodeWithTag(port).assertIsFocused()
        assertTrue("the keyboard stays for the next field", keyboard.up)
    }

    @Test
    fun `the country search`() {
        val countries = listOf(Country("GB", "United Kingdom", listOf("44")), Country("IN", "India", listOf("91")))
        tv { CountryPicker(countries = countries, onPick = {}, onDismiss = {}) }
        closedUntilOk { rule.onNodeWithTag(COUNTRY_SEARCH_TAG) }
    }

    @Test
    fun `a profile's name`() {
        tv { RenameProfile("Sam", onSave = {}, onDismiss = {}) }
        closedUntilOk { rule.onNode(anyField) }
    }

    @Test
    fun `a plain pane field`() {
        tv { PaneField(value = "", onValueChange = {}, placeholder = "Name") }
        closedUntilOk { rule.onNode(anyField) }
    }

    @Test
    fun `a sign in field opens on its first focus, and one OK brings it back`() {
        tv { PaneField(value = "", onValueChange = {}, placeholder = "Code", openOnce = true) }
        focus(rule.onNode(anyField))
        assertEquals(1, keyboard.opened)
        assertTrue(keyboard.up)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        idle()
        assertFalse(keyboard.up)
        press(Key.DirectionCenter)
        assertEquals(2, keyboard.opened)
    }

    @Test
    fun `a new list's name opens on its first focus`() {
        tv {
            val name = remember { mutableStateOf("") }
            ListNameField(text = name.value, onChange = { name.value = it }, onDone = {})
        }
        focus(rule.onNodeWithTag(LIST_NAME_TAG))
        assertTrue(keyboard.up)
    }

    @Test
    fun `a field still waiting to open does not take the Back`() {
        var left = 0
        val ready = mutableStateOf(false)
        tv {
            com.tmplayer.ui.nav.BackHandler { left++ }
            PaneField(value = "", onValueChange = {}, placeholder = "Number", openOnce = true, enabled = ready.value)
        }
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        idle()
        assertEquals("Back was swallowed", 1, left)
        rule.runOnUiThread { ready.value = true }
        idle()
        focus(rule.onNode(anyField))
        assertEquals("it still opens once", 1, keyboard.opened)
        assertTrue(keyboard.up)
    }

    /** The on screen keyboard's height as the window is told it. */
    private fun imeHeight(px: Int) {
        rule.runOnUiThread {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, px))
                .setVisible(WindowInsetsCompat.Type.ime(), px > 0)
                .build()
            ViewCompat.dispatchApplyWindowInsets(rule.activity.window.decorView, insets)
        }
        idle()
    }

    private fun openThenHideItself() {
        tv { PaneField(value = "", onValueChange = {}, placeholder = "Name") }
        closedUntilOk { rule.onNode(anyField) }
        imeHeight(400)
        imeHeight(0)
    }

    @Test
    fun `a keyboard that closes itself closes the field`() {
        openThenHideItself()
        assertFalse(keyboard.up)
    }

    @Test
    @Config(qualifiers = "+keysexposed-qwerty")
    fun `with a real keyboard attached the field stays open when the on screen one hides`() {
        openThenHideItself()
        assertTrue("typing was cut off", keyboard.up)
        press(Key.DirectionDown)
        assertFalse("the arrows still leave", keyboard.up)
    }

    @Test
    fun `the first letter typed on a closed field is in it, once`() {
        val text = mutableStateOf("")
        tv { PaneField(value = text.value, onValueChange = { text.value = it }, placeholder = "Password") }
        focus(rule.onNode(anyField))
        press(Key.A)
        assertEquals("a", text.value)
        assertTrue(keyboard.up)
        press(Key.B)
        assertEquals(2, text.value.length)
        assertTrue(text.value.contains('b'))
    }
}
