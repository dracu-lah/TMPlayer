package com.tmplayer.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The hand feels what a press led to (a copy, a save, a failure, a download that began) and nothing
 * that arrived by itself (user, 2026-12-08). [HapticSeam] stands in for the motor behind every gate.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-port-night-xhdpi")
class ToastHapticsTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private lateinit var undo: ActionToaster

    private val played = java.util.Collections.synchronizedList(mutableListOf<Haptic>())

    @Before
    fun setUp() {
        HapticSeam.motor = { played += it; true }
        Micro.haptics = true
        Motion.reduced = true
        FormFactor.override(false)
        rule.setContent {
            undo = rememberActionToast()
            TMPlayerTheme { Box(Modifier.fillMaxSize()) { TopMessageHost() } }
        }
        rule.waitForIdle()
    }

    @After
    fun tearDown() {
        HapticSeam.motor = null
        Micro.haptics = true
        Motion.reduced = false
        FormFactor.override(false)
    }

    private fun say(message: String, kind: ToastKind = ToastKind.Info, byPress: Boolean = false) {
        rule.runOnIdle { showMessage(rule.activity, message, kind, byPress) }
        rule.waitForIdle()
    }

    @Test
    fun `a message a press caused confirms`() {
        say("Link copied", ToastKind.Success, byPress = true)
        rule.waitUntil(3_000) { played.isNotEmpty() }
        assertEquals(listOf(Haptic.Confirm), played)
    }

    @Test
    fun `a failure a press caused rejects`() {
        say("Could not save", ToastKind.Error, byPress = true)
        rule.waitUntil(3_000) { played.isNotEmpty() }
        assertEquals(listOf(Haptic.Reject), played)
    }

    @Test
    fun `a background message is silent`() {
        say("Downloaded", ToastKind.Success)
        say("Update ready", ToastKind.Info)
        say("Offline", ToastKind.Warning)
        rule.waitForIdle()
        assertEquals(emptyList<Haptic>(), played)
    }

    @Test
    fun `with Vibrate on tap off a pressed message is silent`() {
        Micro.haptics = false
        say("Link copied", ToastKind.Success, byPress = true)
        assertEquals(emptyList<Haptic>(), played)
    }

    @Test
    fun `on a television a pressed message is silent`() {
        FormFactor.override(true)
        say("Link copied", ToastKind.Success, byPress = true)
        assertEquals(emptyList<Haptic>(), played)
    }

    @Test
    fun `a started download is felt through the same gates`() {
        pressHaptic(Haptic.Confirm)
        rule.waitUntil(3_000) { played.isNotEmpty() }
        assertEquals(listOf(Haptic.Confirm), played)
        played.clear()
        Micro.haptics = false
        pressHaptic(Haptic.Confirm)
        rule.waitForIdle()
        assertEquals(emptyList<Haptic>(), played)
    }

    @Test
    fun `an Undo message a press caused buzzes and a system one does not`() {
        rule.runOnIdle { undo("Chat hidden", "Undo", ToastKind.Info, byPress = true) {} }
        rule.waitUntil(3_000) { played.isNotEmpty() }
        assertEquals(listOf(Haptic.Confirm), played)
        played.clear()
        rule.runOnIdle { undo("Download finished", "Sponsor") {} }
        rule.runOnIdle { undo("Paused", "Resume", ToastKind.Warning) {} }
        rule.waitForIdle()
        assertEquals(emptyList<Haptic>(), played)
    }
}
