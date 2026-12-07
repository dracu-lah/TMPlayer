package com.tmplayer.ui.components

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Draws the two storage popups to `design/save-space/` for the owner to review the copy and the
 * look, one class per form factor (phone, a light phone, tablet, television, the largest font, a
 * mirrored layout). Not a pass or fail check: it has to compose and write the files. The popups
 * are drawn as their panels over a dimmed page, because a window or a sheet is not part of the
 * picture the test takes; the sheet has its own foot-of-the-screen look here, the same as the host's.
 * The desktop's pictures are `StoragePopupDesktopShotsTest` in the desktop module.
 */
@OptIn(ExperimentalTestApi::class)
abstract class StoragePopupShots(
    private val prefix: String,
    private val tv: Boolean = false,
    private val sheet: Boolean = false,
    private val fontScale: Float = 1f,
    private val rtl: Boolean = false,
) {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun shot(name: String, content: @Composable () -> Unit) {
        FormFactor.override(tv)
        Motion.reduced = true
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(base.density, fontScale),
                LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                TMPlayerTheme {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) { content() }
                    }
                }
            }
        }
        rule.waitForIdle()
        save("$prefix-$name.png", rule.onAllNodes(isRoot())[0].captureToImage().asAndroidBitmap())
    }

    private fun save(name: String, bitmap: Bitmap) {
        val file = File("../design/save-space/$name").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val panel get() = if (tv) Modifier.width(640.dp) else if (sheet) Modifier else Modifier.width(520.dp)

    @Test
    fun migration() {
        shot("1-migration") {
            StorageModePanel(laterOffered = true, onSaveSpace = {}, onKeepVideo = {}, onLater = {}, modifier = panel, asSheet = sheet)
        }
    }

    @Test
    fun migrationSecondAsk() {
        shot("2-migration-second") {
            StorageModePanel(laterOffered = false, onSaveSpace = {}, onKeepVideo = {}, onLater = {}, modifier = panel, asSheet = sheet)
        }
    }

    @Test
    fun size() {
        shot("3-size") {
            StorageSizePanel(
                cacheBytes = 3_400L * 1024 * 1024,
                freeBytes = 4L * 1024 * 1024 * 1024,
                switchOffered = true,
                onCleanUp = {},
                onSwitch = {},
                onNotNow = {},
                onNever = {},
                modifier = panel,
                asSheet = sheet,
            )
        }
    }

    @Test
    fun sizeOnSaveSpace() {
        shot("4-size-on-save-space") {
            StorageSizePanel(
                cacheBytes = 12L * 1024 * 1024 * 1024,
                freeBytes = 9L * 1024 * 1024 * 1024,
                switchOffered = false,
                onCleanUp = {},
                onSwitch = {},
                onNotNow = {},
                onNever = {},
                modifier = panel,
                asSheet = sheet,
            )
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xxhdpi")
class StoragePopupPhoneShots : StoragePopupShots("phone", sheet = true)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-port-notnight-xxhdpi")
class StoragePopupPhoneLightShots : StoragePopupShots("phone-light", sheet = true)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w800dp-h1280dp-port-night-xhdpi")
class StoragePopupTabletShots : StoragePopupShots("tablet", sheet = true)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class StoragePopupTvShots : StoragePopupShots("tv", tv = true)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h740dp-port-night-xhdpi")
class StoragePopupLargeFontShots : StoragePopupShots("phone-large-font", sheet = true, fontScale = 2f)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ar-ldrtl-w411dp-h891dp-port-night-xxhdpi")
class StoragePopupRtlShots : StoragePopupShots("phone-rtl", sheet = true, rtl = true)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ar-ldrtl-w960dp-h540dp-land-television-night-xhdpi")
class StoragePopupTvRtlShots : StoragePopupShots("tv-rtl", tv = true, rtl = true)
