package com.tmplayer.demo

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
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
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.settings.DemoSettings
import com.tmplayer.ui.settings.SettingsPage
import com.tmplayer.ui.settings.SettingsRail
import com.tmplayer.ui.settings.SettingsScreen
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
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

/**
 * The reviewer demo's Home with its "Demo mode" banner and Settings' Account page in the demo
 * (CP35 DM5), drawn to `design/demo-shell/` for review, one class per form factor: phone, a small
 * phone, a phone held sideways, tablet, television, the largest font and a mirrored layout. Not a
 * pass or fail check beyond composing and writing the files; runs with `-Pshots=true`.
 */
@OptIn(ExperimentalTestApi::class)
abstract class DemoShellShots(
    private val prefix: String,
    private val tv: Boolean = false,
    private val fontScale: Float = 1f,
    private val rtl: Boolean = false,
) {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        com.tmplayer.data.Thumbnails.softenMini = true
        FormFactor.override(false)
        SettingsRail.last = null
        Motion.reduced = false
    }

    private fun shot(name: String, content: @Composable () -> Unit) {
        FormFactor.override(tv)
        Motion.reduced = true
        // As DemoActivity draws them: the pictures are full size, not Telegram's 40 px previews.
        com.tmplayer.data.Thumbnails.softenMini = false
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(base.density, fontScale),
                LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                TMPlayerTheme {
                    Box(Modifier.fillMaxSize().background(Tone.background)) { content() }
                }
            }
        }
        // Disk reads (settings) answer on their own threads.
        repeat(6) { Thread.sleep(100); rule.waitForIdle(); rule.mainClock.advanceTimeBy(300) }
        rule.waitForIdle()
        val file = File("../design/demo-shell/$prefix-$name.png").absoluteFile
        file.parentFile?.mkdirs()
        val bitmap = rule.onAllNodes(isRoot())[0].captureToImage().asAndroidBitmap()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
    }

    @Test
    fun home() {
        val pictures = DemoPictures.reader(rule.activity)
        val library = DemoLibrary(pictures)
        shot("1-home") { DemoShell(library, pictures, DemoActions(play = {}, download = {}, leave = {})) }
    }

    @Test
    fun settingsAccount() {
        shot("2-settings-account") {
            SettingsScreen(
                chats = emptyList(),
                onLoggedOut = {},
                initialPage = SettingsPage.Accounts,
                accountFolders = emptyList(),
                demo = DemoSettings(onSignIn = {}, credits = DemoClips.all.joinToString("\n") { DemoLibrary.creditOf(it) }),
            )
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h873dp-port-night-xxhdpi")
class DemoShellPhoneShots : DemoShellShots("phone")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h640dp-port-night-xhdpi")
class DemoShellSmallShots : DemoShellShots("small")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w873dp-h393dp-land-night-xxhdpi")
class DemoShellLandscapeShots : DemoShellShots("landscape")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w800dp-h1280dp-port-night-xhdpi")
class DemoShellTabletShots : DemoShellShots("tablet")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class DemoShellTvShots : DemoShellShots("tv", tv = true)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h873dp-port-night-xxhdpi")
class DemoShellLargeFontShots : DemoShellShots("phone-font2", fontScale = 2f)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ar-ldrtl-w393dp-h873dp-port-night-xxhdpi")
class DemoShellRtlShots : DemoShellShots("phone-rtl", rtl = true)
