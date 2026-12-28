package com.tmplayer.ui.browse

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FastChoice
import com.tmplayer.data.FastReason
import com.tmplayer.data.FastVerdict
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.L
import com.tmplayer.i18n.Languages
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.settings.StepperRow
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.fastChoiceLabel
import com.tmplayer.ui.theme.fastModeDetail
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Pictures of the Fast mode row and card on each screen, for review. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class FastModeShots {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Translator.use(Languages.ENGLISH)
    }

    private fun shot(name: String, textScale: Float = 1f, direction: LayoutDirection = LayoutDirection.Ltr) {
        rule.setContent {
            TMPlayerTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density, textScale),
                    LocalLayoutDirection provides direction,
                ) {
                    Column(Modifier.fillMaxSize().background(Tone.background).padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        val s = L.messages
                        StepperRow(
                            title = s.settingsFastMode,
                            subtitle = s.fastModeDetail(FastChoice.Automatic, FastVerdict(true, FastReason.Memory)),
                            value = s.fastChoiceLabel(FastChoice.Automatic),
                            icon = TmIcons.Flash,
                            canDecrease = false,
                            canIncrease = true,
                            onStep = {},
                            onWrap = {},
                        )
                        FastModeCard(onKeep = {}, onTurnOff = {}, start = 16.dp, end = 16.dp)
                    }
                }
            }
        }
        rule.waitForIdle()
        val out = File("../design/fast-mode-2026-12-28").apply { mkdirs() }
        File(out, name).outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-port-night-xhdpi")
    fun phone() = shot("phone.png")

    @Test
    @Config(qualifiers = "w360dp-h640dp-port-night-xhdpi")
    fun `phone at 200 percent text`() = shot("phone-200.png", textScale = 2f)

    @Test
    @Config(qualifiers = "w360dp-h640dp-port-night-xhdpi")
    fun `phone in Arabic`() {
        Translator.use("ar")
        shot("phone-arabic.png", direction = LayoutDirection.Rtl)
    }

    @Test
    @Config(qualifiers = "w800dp-h1280dp-port-night-mdpi")
    fun tablet() = shot("tablet.png")

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun television() {
        FormFactor.override(true)
        shot("tv.png")
    }

    private fun emptyHome(name: String) {
        rule.setContent {
            TMPlayerTheme {
                Column(Modifier.fillMaxSize().background(Tone.background)) {
                    FirstVideoEmpty(onOpen = {}, above = { FastModeCard(onKeep = {}, onTurnOff = {}, start = 0.dp, end = 0.dp) })
                }
            }
        }
        rule.waitForIdle()
        val out = File("../design/fast-mode-2026-12-28").apply { mkdirs() }
        File(out, name).outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-port-night-xhdpi")
    fun `phone, empty Home`() = emptyHome("phone-empty-home.png")

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `television, empty Home`() {
        FormFactor.override(true)
        emptyHome("tv-empty-home.png")
    }
}
