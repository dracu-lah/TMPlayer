package com.tmplayer.ui.settings

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import com.tmplayer.data.DeviceFit
import com.tmplayer.data.DeviceFitOverride
import com.tmplayer.data.FormFactor
import com.tmplayer.data.SettingsStore
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

/**
 * Heavy effects on a low-end television: turning them on asks, Keep off has the remote first, Back
 * keeps them off and the remote returns to the row. Reduce motion never asks.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class SpeedAskTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val settings get() = SettingsStore(RuntimeEnvironment.getApplication())

    @Before
    fun setUp() {
        DeviceFitOverride.forced = DeviceFit(shortOfMemory = false, shortOfStorage = false)
        FormFactor.override(true)
        Motion.lowEnd = false
        runBlocking {
            settings.setReduceMotion(null)
            settings.setHeavyEffects(null)
        }
    }

    @After
    fun tearDown() {
        DeviceFitOverride.forced = null
        Motion.lowEnd = false
        FormFactor.override(false)
    }

    private fun idle() {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        repeat(40) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25))
            Thread.sleep(2)
        }
        rule.waitForIdle()
    }

    private fun leaveTouchMode(root: Any?) {
        ReflectionHelpers.callInstanceMethod<Any>(root, "ensureTouchMode", ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false))
        ReflectionHelpers.callInstanceMethod<Any>(root, "windowFocusChanged", ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true))
    }

    private val row get() = hasText(L.settingsHeavyEffects) and isFocusable()

    private fun showOnRow() {
        rule.setContent {
            TMPlayerTheme {
                SettingsScreen(chats = emptyList(), onLoggedOut = {}, initialPage = SettingsPage.Appearance, accountFolders = emptyList())
            }
        }
        idle()
        leaveTouchMode(rule.activity.window.decorView.parent)
        idle()
        for (step in 0 until 80) {
            val wanted = if (Motion.lowEnd) row else hasText(L.settingsReduceMotion) and isFocusable()
            if (rule.onAllNodes(wanted).fetchSemanticsNodes().isNotEmpty()) break
            val focused = rule.onAllNodes(isFocused())
            if (focused.fetchSemanticsNodes().isEmpty()) break
            focused.onFirst().performKeyInput { pressKey(Key.DirectionDown) }
            idle()
        }
        if (rule.onAllNodes(row).fetchSemanticsNodes().isNotEmpty()) rule.onNode(row).requestFocus()
        idle()
    }

    private fun pressOk() {
        rule.onNode(row).performKeyInput { pressKey(Key.Enter) }
        idle()
    }

    private fun asking() = rule.onAllNodes(hasText(L.settingsSpeedAskKeep)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `on a low-end device Keep off is first, Back keeps it off and the remote returns to the row`() {
        Motion.lowEnd = true
        showOnRow()
        pressOk()
        val dialog = ShadowDialog.getLatestDialog()
        leaveTouchMode(dialog.window!!.decorView.parent)
        idle()
        rule.onNode(hasText(L.settingsSpeedAskKeep)).assertIsFocused()
        @Suppress("DEPRECATION")
        rule.runOnUiThread { dialog.onBackPressed() }
        idle()
        assertEquals(false, asking())
        assertNull(runBlocking { settings.heavyEffectsChoice.first() })
        rule.onNode(row).assertIsFocused()
    }

    @Test
    fun `Reduce motion flips without asking, and a normal device has no effects row`() {
        showOnRow()
        assertEquals(0, rule.onAllNodes(row).fetchSemanticsNodes().size)
        val motion = hasText(L.settingsReduceMotion) and isFocusable()
        rule.onNode(motion).requestFocus()
        idle()
        rule.onNode(motion).performKeyInput { pressKey(Key.Enter) }
        idle()
        assertEquals(false, asking())
        rule.waitUntil(5_000) { runBlocking { settings.reduceMotion.first() } }
        idle()
    }
}
