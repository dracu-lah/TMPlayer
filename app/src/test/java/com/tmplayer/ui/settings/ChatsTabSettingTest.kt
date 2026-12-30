package com.tmplayer.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The phone's Chats tab choice is the same segmented row as the other choices of Settings. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h873dp-port-night-xhdpi")
class ChatsTabSettingTest {
    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @After
    fun tearDown() = FormFactor.override(false)

    private fun check(font: Float, out: String) {
        FormFactor.override(false)
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, font)) {
                TMPlayerTheme {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        SettingsScreen(chats = emptyList(), onLoggedOut = {}, initialPage = SettingsPage.Privacy, accountFolders = emptyList())
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(androidx.compose.ui.test.hasAnyDescendant(hasTestTag("chats-tab-Shown")))
        rule.onNodeWithTag("chats-tab-Shown").assertIsSelected()
        rule.onNodeWithTag("chats-tab-Hidden").assertExists()
        val shot = rule.onRoot().captureToImage().asAndroidBitmap()
        java.io.File("build/$out").outputStream().use { shot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `three segments`() = check(1f, "chats-tab-setting.png")

    @Test
    fun `three segments at twice the font`() = check(2f, "chats-tab-setting-font2.png")
}
