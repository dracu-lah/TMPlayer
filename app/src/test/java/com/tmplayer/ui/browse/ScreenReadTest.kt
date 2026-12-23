package com.tmplayer.ui.browse

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/** A service that cannot read the screen gets no content to walk on a television; a reader always does. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class ScreenReadTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val keys = ScreenService(AccessibilityServiceInfo.CAPABILITY_CAN_REQUEST_FILTER_KEY_EVENTS, AccessibilityServiceInfo.FEEDBACK_GENERIC)

    private val manager get() = rule.activity.getSystemService(AccessibilityManager::class.java)

    @Before
    fun tv() = FormFactor.override(true)

    @After
    fun tearDown() {
        FormFactor.override(false)
        ScreenSemantics.kept = false
    }

    @Test
    fun `a key filter alone does not read the screen`() {
        assertFalse(readsScreen(true, false, listOf(keys)))
        assertFalse(readsScreen(true, false, listOf(keys, keys)))
    }

    @Test
    fun `anything that can read, or any doubt, keeps the content`() {
        val talkBack = ScreenService(
            AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT or AccessibilityServiceInfo.CAPABILITY_CAN_REQUEST_TOUCH_EXPLORATION,
            AccessibilityServiceInfo.FEEDBACK_SPOKEN or AccessibilityServiceInfo.FEEDBACK_HAPTIC or AccessibilityServiceInfo.FEEDBACK_AUDIBLE,
        )
        assertTrue(readsScreen(true, false, listOf(keys, talkBack)))
        listOf(
            AccessibilityServiceInfo.FEEDBACK_SPOKEN, AccessibilityServiceInfo.FEEDBACK_BRAILLE,
            AccessibilityServiceInfo.FEEDBACK_AUDIBLE, AccessibilityServiceInfo.FEEDBACK_HAPTIC, 0,
        ).forEach { assertTrue("feedback $it", readsScreen(true, false, listOf(ScreenService(0, it)))) }
        assertTrue(readsScreen(true, false, listOf(ScreenService(AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT, AccessibilityServiceInfo.FEEDBACK_GENERIC))))
        assertTrue(readsScreen(true, true, listOf(keys)))
        assertTrue(readsScreen(true, false, emptyList()))
        assertTrue("no full answer", readsScreen(true, false, null))
        assertTrue(readsScreen(false, false, listOf(keys)))
    }

    private fun info(name: String, capabilities: Int, feedback: Int) = AccessibilityServiceInfo().also { info ->
        val resolve = ResolveInfo().apply {
            serviceInfo = ServiceInfo().apply {
                packageName = "test.services"
                this.name = "test.services.$name"
            }
        }
        ReflectionHelpers.setField(info, "mResolveInfo", resolve)
        ReflectionHelpers.setField(info, "mComponentName", ComponentName("test.services", "test.services.$name"))
        ReflectionHelpers.setField(info, "mCapabilities", capabilities)
        info.feedbackType = feedback
    }

    private val keyService by lazy { info("Keys", keys.capabilities, keys.feedback) }
    private val reader by lazy {
        info("Reader", AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT, AccessibilityServiceInfo.FEEDBACK_SPOKEN)
    }

    private fun name(vararg services: AccessibilityServiceInfo) {
        Settings.Secure.putString(
            rule.activity.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            services.joinToString(":") { it.id },
        )
    }

    private fun list(vararg services: AccessibilityServiceInfo) {
        shadowOf(manager).setEnabledAccessibilityServiceList(services.toList())
    }

    private fun settingChanged() {
        rule.runOnIdle {
            rule.activity.contentResolver.notifyChange(
                Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), null,
            )
        }
        shadowOf(android.os.Looper.getMainLooper()).idle()
        rule.waitForIdle()
    }

    private var composed = 0

    private fun show() {
        val focus = FocusRequester()
        rule.setContent {
            Box(Modifier.testTag("root")) { Box(Modifier.fillMaxSize().hideUnreadContent()) {
                SideEffect { composed++ }
                Row {
                    listOf("One", "Two").forEach { title ->
                        Box(
                            Modifier.size(100.dp)
                                .then(if (title == "Two") Modifier.focusRequester(focus) else Modifier)
                                .onFocusChanged { }
                                .clickable { },
                        ) { Text(title) }
                    }
                }
            } }
        }
        rule.runOnIdle { focus.requestFocus() }
        rule.waitForIdle()
    }

    private fun content() = rule.onNodeWithTag("root").fetchSemanticsNode().children.flatMap { it.children + it }
        .count { it.config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick) }

    private fun keyFilterOn() {
        name(keyService)
        list(keyService)
        shadowOf(manager).setEnabled(true)
    }

    @Test
    fun `a reader coming on brings the content back, with focus on the same tile`() {
        keyFilterOn()
        show()
        assertEquals("nothing for a key filter to walk", 0, content())
        val before = composed

        // TalkBack starting: the setting names it first, the manager lists it after. Both count.
        name(keyService, reader)
        settingChanged()
        assertEquals(2, content())
        rule.onNodeWithText("Two").assertIsFocused()
        list(keyService, reader)
        settingChanged()
        assertEquals(2, content())
        assertEquals("the content is not composed again", before, composed)

        // Off again: left out again.
        name(keyService)
        list(keyService)
        settingChanged()
        assertEquals(0, content())
    }

    @Test
    fun `touch exploration coming on brings the content back`() {
        keyFilterOn()
        show()
        assertEquals(0, content())
        rule.runOnIdle { shadowOf(manager).setTouchExplorationEnabled(true) }
        rule.waitForIdle()
        assertEquals(2, content())
    }

    @Test
    fun `the launch extra keeps the content`() {
        keyFilterOn()
        show()
        rule.runOnIdle { ScreenSemantics.note(android.content.Intent().putExtra("semantics", true)) }
        rule.waitForIdle()
        assertEquals(2, content())
    }

    @Test
    fun `with no service list the content stays`() {
        shadowOf(manager).setEnabled(true)
        show()
        assertEquals(2, content())
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-xhdpi")
    fun `a phone is left as it was`() {
        FormFactor.override(false)
        keyFilterOn()
        show()
        assertEquals(2, content())
    }
}
