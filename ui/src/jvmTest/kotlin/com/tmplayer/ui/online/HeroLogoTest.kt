package com.tmplayer.ui.online

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HeroLogoTest {

    /** Solid ink 40,20 to 140,60 in a faint glow 20 px wider all round. */
    private fun glowing(): ImageBitmap {
        val picture = ImageBitmap(200, 80, hasAlpha = true)
        val canvas = Canvas(picture)
        canvas.drawRect(20f, 0f, 160f, 80f, Paint().apply { color = Color.White.copy(alpha = 0.25f) })
        canvas.drawRect(40f, 20f, 140f, 60f, Paint().apply { color = Color.White })
        return picture
    }

    @Test
    fun theSolidInkSizesTheLogoNotItsGlow() {
        val scan = scanLogo(glowing())
        assertEquals(listOf(40, 20, 100, 40), listOf(scan.left, scan.top, scan.width, scan.height))
    }

    @Test
    fun theGlowIsStillDrawnPastTheBox() {
        val out = ImageBitmap(200, 80, hasAlpha = true)
        val painter = InkPainter(glowing(), 40, 20, 100, 40, FilterQuality.None)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(out), Size(200f, 80f)) {
            translate(40f, 20f) { with(painter) { draw(Size(100f, 40f)) } }
        }
        val pixels = out.toPixelMap()
        assertTrue("ink in the box", pixels[90, 40].alpha > 0.9f)
        assertTrue("glow outside it", pixels[30, 40].alpha > 0.1f)
    }

    @Test
    fun aTelevisionAsksForTheOriginalAndFallsBackToTheNamedCopy() = runTest {
        val url = "https://image.tmdb.org/t/p/w500/logo.png"
        val original = "https://image.tmdb.org/t/p/original/logo.png"
        val asked = mutableListOf<String>()
        assertEquals("sharp", heroLogoFile(url, 900) { asked.add(it); "sharp" })
        assertEquals(listOf(original), asked)
        asked.clear()
        assertEquals("small", heroLogoFile(url, 900) { asked.add(it); if (it == url) "small" else null })
        assertEquals(listOf(original, url), asked)
    }

    @Test
    fun theDebugLineNamesTheSourceAndStopsAtFive() {
        val lines = mutableListOf<String>()
        HeroLogoLog.sink = { lines.add(it) }
        try {
            val hold = HeroLogoHold()
            repeat(8) { hold.count("late", "https://assets.fanart.tv/fanart/movies/1/hdmovielogo/a.png", 12) }
        } finally {
            HeroLogoLog.sink = null
        }
        assertEquals(List(5) { "heroLogo result=late source=fanart ms=12" }, lines)
    }
}
