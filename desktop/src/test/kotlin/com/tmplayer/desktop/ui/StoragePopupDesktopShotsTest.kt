package com.tmplayer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.tmplayer.ui.components.StorageModePanel
import com.tmplayer.ui.components.StorageSizePanel
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The two storage popups on the desktop, drawn to `design/save-space/` for the owner's review of
 * the copy and the look: dark and light, and mirrored. Not a pass or fail check beyond drawing:
 * each frame has to render and be written. Set TMPLAYER_SHOTS=<dir> to write somewhere else.
 */
class StoragePopupDesktopShotsTest {

    private fun render(dark: Boolean, rtl: Boolean = false, content: @Composable () -> Unit): ByteArray =
        ImageComposeScene(WIDTH, HEIGHT, Density(1f)) {
            CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                TmMaterialTheme(dark = dark) {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) { content() }
                    }
                }
            }
        }.use { scene ->
            scene.render(0)
            Thread.sleep(300)
            scene.render(500_000_000)
            scene.render(1_000_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes
        }

    private fun save(name: String, png: ByteArray) {
        assertTrue(png.size > 1000)
        val out = System.getenv("TMPLAYER_SHOTS")?.takeIf { it.isNotBlank() } ?: "../design/save-space"
        File(out).apply { mkdirs() }.resolve(name).writeBytes(png)
    }

    private val migration: @Composable () -> Unit = {
        StorageModePanel(laterOffered = true, onSaveSpace = {}, onKeepVideo = {}, onLater = {}, modifier = Modifier.width(640.dp))
    }

    private val size: @Composable () -> Unit = {
        StorageSizePanel(
            cacheBytes = 3_400L * 1024 * 1024,
            freeBytes = 4L * 1024 * 1024 * 1024,
            switchOffered = true,
            onCleanUp = {},
            onSwitch = {},
            onNotNow = {},
            onNever = {},
            modifier = Modifier.width(640.dp),
        )
    }

    @Test
    fun migrationDarkAndLight() {
        save("desktop-1-migration.png", render(dark = true, content = migration))
        save("desktop-light-1-migration.png", render(dark = false, content = migration))
    }

    @Test
    fun sizeDarkAndLight() {
        save("desktop-3-size.png", render(dark = true, content = size))
        save("desktop-light-3-size.png", render(dark = false, content = size))
    }

    @Test
    fun mirrored() {
        save("desktop-rtl-1-migration.png", render(dark = true, rtl = true, content = migration))
        save("desktop-rtl-3-size.png", render(dark = true, rtl = true, content = size))
    }

    private companion object {
        const val WIDTH = 1280
        const val HEIGHT = 800
    }
}
