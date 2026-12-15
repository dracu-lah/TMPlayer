package com.tmplayer.ui.auth

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.tmplayer.data.AuthState
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Review pictures of the phone QR pane (UR-11), written to design/ui-refresh-2026-12-15/qr/. Runs with -Pshots=true. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-port-xxhdpi")
class QrPaneShotsTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() = FormFactor.override(false)

    // The app's own default accent is Monochrome (Accent.Default): grey discs and button are what a new viewer sees.
    private fun pane(dark: Boolean, font: Float = 1f, rtl: Boolean = false, accent: com.tmplayer.data.Accent = com.tmplayer.data.Accent.Default) {
        FormFactor.override(false)
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(base.density, font),
                LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                TmMaterialTheme(dark = dark, accent = accent) {
                    androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = Tone.background, contentColor = Tone.text) {
                        // As the real host lays it out: the pane above, the unofficial line under it.
                        androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
                            androidx.compose.foundation.layout.Box(Modifier.weight(1f).fillMaxWidth()) {
                                LoginScreen(state = AuthState.Qr("tg://login?token=AAAA"), onSubmitPassword = {}, submitError = null)
                            }
                            SignInFooter()
                        }
                    }
                }
            }
        }
        // The theme's accent roles animate in from neutral: let them land, as a viewer sees them.
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
    }

    private fun shot(name: String) {
        val bitmap = rule.onAllNodes(isRoot())[0].captureToImage().asAndroidBitmap()
        val dir = File("../design/ui-refresh-2026-12-15/qr").apply { mkdirs() }
        val file = dir.resolve("qr-$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
    }

    @Test fun `phone light`() { pane(dark = false); shot("phone-light") }

    @Test fun `phone light telegram accent`() { pane(dark = false, accent = com.tmplayer.data.Accent.Telegram); shot("phone-light-telegram") }

    @Test fun `phone dark`() { pane(dark = true); shot("phone-dark") }

    @Test fun `phone font 1,3`() { pane(dark = false, font = 1.3f); shot("phone-font13") }

    @Test fun `phone font 2`() { pane(dark = false, font = 2f); shot("phone-font2") }

    @Test fun `phone rtl`() { pane(dark = false, rtl = true); shot("phone-rtl") }

    @Test
    @Config(qualifiers = "w851dp-h393dp-land-xxhdpi")
    fun `phone landscape`() { pane(dark = false); shot("phone-landscape") }

    @Test
    @Config(qualifiers = "w800dp-h1280dp-port-xhdpi")
    fun `tablet`() { pane(dark = false); shot("tablet") }
}
