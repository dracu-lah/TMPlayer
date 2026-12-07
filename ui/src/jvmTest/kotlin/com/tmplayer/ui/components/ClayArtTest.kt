package com.tmplayer.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Image
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The clay picture's idle motion on a real frame clock: the float moves the picture without
 * composing the page around it again, and stands still when motion is not allowed.
 */
class ClayArtTest {

    @After
    fun reset() {
        Motion.reduced = false
    }

    private class Run(val first: Image, val later: Image, val compositions: Int)

    private fun run(motion: ClayMotion, painter: Boolean = true): Run {
        var compositions = 0
        val scene = ImageComposeScene(200, 200, Density(1f)) {
            TmMaterialTheme(dark = true) {
                SideEffect { compositions++ }
                Box {
                    ClayArt(if (painter) ColorPainter(Color.Red) else null, size = 80.dp, motion = motion)
                }
            }
        }
        try {
            val first = scene.render(0)
            scene.render(16_000_000L)
            val settled = compositions
            var t = 16_000_000L
            // A second and a half of frames, so the float is near its top.
            while (t < 1_500_000_000L) {
                t += 16_000_000L
                scene.render(t)
            }
            val later = scene.render(t)
            return Run(first, later, compositions - settled)
        } finally {
            scene.close()
        }
    }

    private fun differing(a: Image, b: Image): Int {
        val x = Bitmap.makeFromImage(a)
        val y = Bitmap.makeFromImage(b)
        var n = 0
        for (i in 0 until x.width) for (j in 0 until x.height) if (x.getColor(i, j) != y.getColor(i, j)) n++
        return n
    }

    @Test
    fun `the float moves the picture and composes nothing`() {
        val run = run(ClayMotion.Float)
        assertEquals("the float recomposed the page", 0, run.compositions)
        assertTrue("the picture did not move", differing(run.first, run.later) > 80)
    }

    @Test
    fun `with less motion the picture stands still`() {
        Motion.reduced = true
        val run = run(ClayMotion.SettleThenFloat)
        assertEquals(0, differing(run.first, run.later))
    }

    @Test
    fun `a still picture and a stand-in never move`() {
        val still = run(ClayMotion.Still)
        assertEquals(0, differing(still.first, still.later))
        val standIn = run(ClayMotion.Float, painter = false)
        assertEquals(0, differing(standIn.first, standIn.later))
    }
}
