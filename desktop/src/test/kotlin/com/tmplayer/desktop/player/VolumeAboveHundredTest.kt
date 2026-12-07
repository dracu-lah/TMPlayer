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
    fun `heardVolumePercent is the one figure for the HUD, the slider description and the rule`() {
        // Boost off: the volume as it is, never above 100.
        assertEquals(0, SeekMath.heardVolumePercent(0, boost = false, muted = false))
        assertEquals(60, SeekMath.heardVolumePercent(60, boost = false, muted = false))
        assertEquals(100, SeekMath.heardVolumePercent(100, boost = false, muted = false))
        // Boost on: scaled by 150 / 100, rounded half up.
        assertEquals(150, SeekMath.heardVolumePercent(100, boost = true, muted = false))
        assertEquals(125, SeekMath.heardVolumePercent(83, boost = true, muted = false))
        assertEquals(101, SeekMath.heardVolumePercent(67, boost = true, muted = false))
        assertEquals(99, SeekMath.heardVolumePercent(66, boost = true, muted = false))
        // Muted is silence, with or without the boost.
        assertEquals(0, SeekMath.heardVolumePercent(100, boost = true, muted = true))
        assertEquals(0, SeekMath.heardVolumePercent(40, boost = false, muted = true))
        // Garbage clamps: below 0 is 0, 500 is the top, NaN is 0.
        assertEquals(0, SeekMath.heardVolumePercent(-5, boost = true, muted = false))
        assertEquals(150, SeekMath.heardVolumePercent(500, boost = true, muted = false))
        assertEquals(100, SeekMath.heardVolumePercent(500, boost = false, muted = false))
        assertEquals(0, SeekMath.heardVolumePercent(Float.NaN, boost = true, muted = false))
        assertEquals(150, SeekMath.heardVolumePercent(Float.POSITIVE_INFINITY, boost = true, muted = false))
        assertEquals(0, SeekMath.heardVolumePercent(Float.NEGATIVE_INFINITY, boost = true, muted = false))
        // The yellow starts at 101, never at 100: the slider's top with the boost is yellow, the top without it is not.
        assertTrue(VolumeWarning.isAbove(SeekMath.heardVolumePercent(100, boost = true, muted = false)))
        assertFalse(VolumeWarning.isAbove(SeekMath.heardVolumePercent(100, boost = false, muted = false)))
    }

    @Test
    fun `the warning rule fires when the heard figure crosses 100 and not before`() {
        val rule = com.tmplayer.player.VolumeWarningRule()
        fun heard(v: Int, boost: Boolean = true, muted: Boolean = false) = SeekMath.heardVolumePercent(v, boost, muted).toFloat()
        rule.sync(heard(60))
        assertFalse(rule.observe(heard(66), 0L).show)
        assertTrue(rule.observe(heard(67), 1L).show)
        // With the boost off the top of the slider is 100 and never crosses.
        val plain = com.tmplayer.player.VolumeWarningRule()
        plain.sync(heard(90, boost = false))
        assertFalse(plain.observe(heard(100, boost = false), 0L).show)
        // Unmuting at a heard 150 is a crossing from silence.
        val unmute = com.tmplayer.player.VolumeWarningRule()
        unmute.sync(heard(100, muted = true))
        assertTrue(unmute.observe(heard(100), 0L).show)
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
