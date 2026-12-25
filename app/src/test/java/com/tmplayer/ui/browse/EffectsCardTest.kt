package com.tmplayer.ui.browse

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import com.tmplayer.i18n.L
import com.tmplayer.data.CardIds
import com.tmplayer.data.Effects
import com.tmplayer.data.SettingsStore
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import com.tmplayer.ui.settings.ToggleRow
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.effectsDetail
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Home's weak device card: the D-pad path through it, and a picture of it and of the setting's row on each screen. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class EffectsCardTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var used = 0

    @org.junit.After
    fun tearDown() = com.tmplayer.data.FormFactor.override(false)

    /** The card's button: the settings row above it starts with the same words. */
    private fun button() = rule.onNode(hasText(L.settingsEffects) and !hasText(L.messages.effectsDetail(Effects.Full, systemStill = false)))

    private fun show(above: FocusRequester) {
        rule.setContent {
            TmMaterialTheme(dark = true) {
                Surface(Modifier.fillMaxSize()) {
                    Column {
                        ToggleRow(
                            title = L.settingsEffects,
                            subtitle = L.messages.effectsDetail(Effects.Full, systemStill = false),
                            icon = com.tmplayer.ui.icons.TmIcons.Frames,
                            checked = Effects.Full.reduced,
                            onToggle = {},
                        )
                        HeroPill(label = "Carousel", onClick = {}, focus = above)
                        EffectsCard(onReduce = { used++ }, onNotNow = {}, start = 48.dp, end = 48.dp)
                        HeroPill(label = "Row", onClick = {})
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun shot(name: String) {
        val out = File("../design/animations-setting-2026-12-23").apply { mkdirs() }
        rule.onRoot().captureToImage().asAndroidBitmap().let { bitmap ->
            File(out, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-television-mdpi")
    fun `on a television Down reaches it, OK answers and the remote goes on to the row`() {
        val above = FocusRequester()
        com.tmplayer.data.FormFactor.override(true)
        show(above)
        // A window the remote works in: out of touch mode, as on a television.
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            rule.activity.window.decorView.parent, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        rule.runOnIdle { above.requestFocus() }
        rule.onNodeWithText("Carousel").assertIsFocused()
        rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        button().assertIsFocused()
        shot("card-tv-540.png")
        button().performKeyInput { pressKey(Key.Enter) }
        rule.waitForIdle()
        assertEquals(1, used)
        rule.onNodeWithText("Row").assertIsFocused()
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-television-xhdpi")
    fun `card at 1080p`() {
        show(FocusRequester())
        shot("card-tv-1080.png")
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-port-xhdpi")
    fun `card on a phone`() {
        show(FocusRequester())
        shot("card-phone.png")
    }

    @Test
    fun `Reduce animations ends the card for good, so an Appearance reset does not bring it back`() {
        val settings = SettingsStore(rule.activity.applicationContext)
        rule.setContent { TmMaterialTheme(dark = true) { EffectsCard(settings, start = 48.dp, end = 48.dp) } }
        rule.onNodeWithText(L.settingsEffects).performClick()
        rule.waitUntil(5_000) { runBlocking { settings.cardDismissed(CardIds.EFFECTS_WEAK).first() } }
        runBlocking {
            assertEquals(Effects.Subtle, settings.effectsChoice.first())
            settings.resetAppearance()
            assertEquals(true, settings.cardDismissed(CardIds.EFFECTS_WEAK).first())
        }
    }

    @Test
    fun `Not now keeps what is set and ends the card for good`() {
        val settings = SettingsStore(rule.activity.applicationContext)
        rule.setContent { TmMaterialTheme(dark = true) { EffectsCard(settings, start = 48.dp, end = 48.dp) } }
        rule.onNodeWithText(L.settingsEffectsCardNo).performClick()
        rule.waitUntil(5_000) { runBlocking { settings.cardDismissed(CardIds.EFFECTS_WEAK).first() } }
        runBlocking { assertEquals(null, settings.effectsChoice.first()) }
    }
}
