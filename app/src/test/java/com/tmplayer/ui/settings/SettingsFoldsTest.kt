package com.tmplayer.ui.settings

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.tmplayer.data.FormFactor
import com.tmplayer.data.SettingsStore
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Playback's folds (M13): what they hold, and that a changed setting is named on the closed row. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsFoldsTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val settings get() = SettingsStore(RuntimeEnvironment.getApplication())

    @After
    fun tearDown() {
        runBlocking {
            settings.updateTouchPrefs { it.copy(haptics = true) }
            settings.setKeepRepeat(false)
        }
        FormFactor.override(false)
    }

    private fun show(tv: Boolean = false) {
        FormFactor.override(tv)
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    SettingsScreen(chats = emptyList(), onLoggedOut = {}, initialPage = SettingsPage.Playback, accountFolders = emptyList())
                }
            }
        }
        rule.waitForIdle()
    }

    private fun count(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().size

    private fun shot(name: String) {
        val dir = java.io.File("build/outputs/folds").apply { mkdirs() }
        java.io.File(dir, "$name.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h4000dp-port-night-xhdpi")
    fun `gestures open from one row and a changed one is named while closed`() {
        runBlocking { settings.updateTouchPrefs { it.copy(haptics = false) } }
        show()
        val sign = L.settingsFoldChanged(L.settingsHaptics)
        rule.waitUntil(10_000) { count(sign) == 1 }
        assertTrue(count(L.settingsTapPlays) == 0)
        rule.onAllNodesWithText(L.settingsPageGestures).onFirst().performClick()
        rule.waitForIdle()
        assertTrue(count(L.settingsTapPlays) == 1)
        assertTrue(count(sign) == 0)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h4000dp-port-night-xhdpi")
    fun `keep repeat is under Advanced and named there when on`() {
        runBlocking { settings.setKeepRepeat(true) }
        show()
        rule.waitUntil(10_000) { count(L.settingsFoldChanged(L.settingsKeepRepeat)) == 1 }
        assertTrue(count(L.settingsKeepRepeat) == 0)
        // The row, not the heading of the same word over it.
        rule.onNode(hasText(L.settingsAdvanced) and hasClickAction()).performClick()
        rule.waitForIdle()
        assertTrue(count(L.settingsKeepRepeat) == 1)
    }

    private fun render(name: String, tv: Boolean) {
        runBlocking { settings.updateTouchPrefs { it.copy(haptics = false) }; settings.setKeepRepeat(true) }
        show(tv)
        // The page's own list, the last one that scrolls (a television's rail comes before it).
        rule.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction()).onLast()
            .performScrollToNode(hasText(L.settingsAdvanced) and hasClickAction())
        rule.waitForIdle()
        shot(name)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h780dp-port-night-xhdpi")
    fun `render phone`() = render("phone", tv = false)

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h780dp-port-night-xhdpi", fontScale = 1.3f)
    fun `render phone large`() = render("phone-13", tv = false)

    @Test
    @Config(sdk = [35], qualifiers = "ar-ldrtl-w360dp-h780dp-port-night-xhdpi", fontScale = 1.3f)
    fun `render phone right to left`() = render("phone-rtl", tv = false)

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi", fontScale = 1.3f)
    fun `render television`() = render("tv-13", tv = true)
}
