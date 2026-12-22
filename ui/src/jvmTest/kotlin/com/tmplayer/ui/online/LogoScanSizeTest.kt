package com.tmplayer.ui.online

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One logo's address is decoded at more than one size (a wide card asks for 400 pixels, a title for
 * 500, and lighter pictures for less), and a scan's box is in the pixels of the decode it read. A box
 * from one size used on another cut the logo's right and bottom side.
 */
class LogoScanSizeTest {

    private val marks = listOf(Color.Red, Color.Green, Color.Blue, Color.Yellow)

    /** A transparent logo with a mark of its own colour in each corner of its ink. */
    private fun logo(width: Int): ImageBitmap {
        val height = width / 2
        val picture = ImageBitmap(width, height, hasAlpha = true)
        val canvas = Canvas(picture)
        val side = width / 10f
        val inset = width / 20f
        val corners = listOf(
            inset to inset,
            width - inset - side to inset,
            inset to height - inset - side,
            width - inset - side to height - inset - side,
        )
        corners.forEachIndexed { index, (x, y) ->
            canvas.drawRect(x, y, x + side, y + side, Paint().apply { color = marks[index] })
        }
        return picture
    }

    /** What a title draws: the scan's box cut out of [picture]. */
    private fun drawn(url: String, picture: ImageBitmap): Set<Int> {
        val scan = LogoTone.of(url, picture)
        val out = ImageBitmap(scan.width, scan.height, hasAlpha = true)
        Canvas(out).drawImageRect(
            picture,
            srcOffset = IntOffset(scan.left, scan.top),
            srcSize = IntSize(scan.width, scan.height),
            dstSize = IntSize(scan.width, scan.height),
            paint = Paint(),
        )
        val map = out.toPixelMap()
        // The colour found on each edge of what is drawn: left, top, right and bottom.
        val edges = listOf(
            (0 until map.height).map { map[0, it] },
            (0 until map.width).map { map[it, 0] },
            (0 until map.height).map { map[map.width - 1, it] },
            (0 until map.width).map { map[it, map.height - 1] },
        )
        assertTrue("$url ${picture.width}: ink on every edge of $scan", edges.all { line -> line.any { it.alpha > 0.5f } })
        return marks.indices.filter { index ->
            edges.any { line -> line.any { it == marks[index] } }
        }.toSet()
    }

    @Test
    fun aScanAtFourHundredIsNotUsedAtFiveHundred() {
        val url = "https://example.org/small-first.png"
        assertEquals(setOf(0, 1, 2, 3), drawn(url, logo(400)))
        assertEquals(setOf(0, 1, 2, 3), drawn(url, logo(500)))
    }

    @Test
    fun aScanAtFiveHundredIsNotUsedAtFourHundred() {
        val url = "https://example.org/large-first.png"
        assertEquals(setOf(0, 1, 2, 3), drawn(url, logo(500)))
        assertEquals(setOf(0, 1, 2, 3), drawn(url, logo(400)))
    }

    @Test
    fun aPictureOfOnePixelOrWithNoInkGetsABoxInsideIt() {
        for (picture in listOf(ImageBitmap(1, 1, hasAlpha = true), ImageBitmap(64, 32, hasAlpha = true))) {
            val scan = LogoTone.of("https://example.org/garbage.png", picture)
            assertTrue("$scan", scan.left >= 0 && scan.top >= 0 && scan.width >= 1 && scan.height >= 1)
            assertTrue("$scan", scan.left + scan.width <= picture.width && scan.top + scan.height <= picture.height)
        }
    }
}
