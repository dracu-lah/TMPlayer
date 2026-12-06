package com.tmplayer.desktop.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.tmplayer.i18n.L
import com.tmplayer.player.VolumeWarning
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The volume above 100 per cent on the desktop: with Volume boost on, 100 on the slider is 150 per cent, so the
 * figure the viewer reads, the HUD's icon and figure and the warning line are in the yellow from 101. Drawn to
 * build/volume-shots for a look, and the pixels are counted.
 */
class VolumeAboveHundredTest {

    @Test
    fun `the slider's level is what is heard, with the boost on 100 is 150`() {
        assertEquals(100f, SeekMath.volumeLevel(100, false), 0f)
        assertEquals(150f, SeekMath.volumeLevel(100, true), 0f)
        assertEquals(90f, SeekMath.volumeLevel(60, true), 0f)
        assertEquals(0f, SeekMath.volumeLevel(-5, true), 0f)
        assertEquals(150f, SeekMath.volumeLevel(900, true), 0f)
        // Exactly 100 is not yellow; the slider's 67 with the boost is 100.5, the first yellow figure.
        assertFalse(VolumeWarning.isAbove(VolumeWarning.clamp(SeekMath.volumeLevel(66, true))))
        assertTrue(VolumeWarning.isAbove(VolumeWarning.clamp(SeekMath.volumeLevel(67, true))))
    }

    private fun yellowPixels(flash: Flash?, line: VolumeWarnLine?, name: String): Int {
        val image = ImageComposeScene(1280, 720, Density(1f)) {
            PlayerTheme {
                Box(Modifier.fillMaxSize().background(Color(0xFF3A3F47))) {
                    FeedbackLayer(flash = flash, spinner = false, chip = null, volumeWarn = line)
                }
            }
        }.use { scene ->
            scene.render(0)
            val shot = scene.render(900_000_000L)
            File("build/volume-shots").apply { mkdirs() }.resolve("$name.png").writeBytes(shot.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            shot.toComposeImageBitmap().toPixelMap()
        }
        var n = 0
        for (x in 0 until image.width) for (y in 0 until image.height) {
            val c = image[x, y]
            if (c.red > 0.78f && c.green > 0.66f && c.blue < 0.3f) n++
        }
        return n
    }

    @Test
    fun `the HUD figure is white at 100 and yellow at 150`() {
        assertEquals(0, yellowPixels(Flash(Flash.Kind.Volume, "100%", 1L, above = false), null, "hud-100"))
        assertTrue(yellowPixels(Flash(Flash.Kind.Volume, "150%", 2L, above = true), null, "hud-150") > 30)
    }

    @Test
    fun `the warning line shows with its words and a yellow icon, and nothing without it`() {
        assertEquals(0, yellowPixels(null, null, "warn-none"))
        assertTrue(yellowPixels(null, VolumeWarnLine(3L, VolumeWarning.SHOW_MS), "warn-line") > 20)
        assertEquals("Above 100%: loud sound can distort and hurt your ears", L.playerVolumeBoostWarning)
    }
}
