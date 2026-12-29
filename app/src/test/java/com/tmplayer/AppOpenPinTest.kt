package com.tmplayer

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.tmplayer.data.AppLockSession
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.SettingsUnlock
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The PIN asked when the app opens does not count for Settings. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-port-xhdpi")
class AppOpenPinTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val settings by lazy { SettingsStore(rule.activity.applicationContext) }

    @After
    fun tearDown() {
        AppLockSession.lock()
        SettingsUnlock.lock()
        runBlocking { settings.removePin() }
    }

    @Test
    fun `opening the app leaves Settings locked`() {
        runBlocking { settings.setPin("1234") }
        AppLockSession.lock()
        SettingsUnlock.lock()
        rule.setContent { TMPlayerTheme { ShellAppLock(settings) } }
        rule.waitForIdle()
        for (digit in "1234") rule.onNodeWithText(digit.toString()).performClick()
        rule.waitUntil(10_000) { AppLockSession.unlocked.value }
        assertFalse(SettingsUnlock.unlocked.value)
    }
}
