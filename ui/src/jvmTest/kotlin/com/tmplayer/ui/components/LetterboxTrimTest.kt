package com.tmplayer.ui.components

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.junit.Test
import org.junit.Assert.assertEquals

class LetterboxTrimTest {
    private fun rows(vararg parts: Pair<Boolean, Int>): BooleanArray =
        parts.flatMap { (dark, n) -> List(n) { dark } }.toBooleanArray()

    @Test
    fun `bars at top and foot are found`() {
        assertEquals(20 to 20, LetterboxTrim.bands(rows(true to 20, false to 100, true to 20)))
    }

    @Test
    fun `one bar only`() {
        assertEquals(15 to 0, LetterboxTrim.bands(rows(true to 15, false to 100)))
    }

    @Test
    fun `a thin dark edge is left`() {
        assertEquals(0 to 0, LetterboxTrim.bands(rows(true to 1, false to 100, true to 1)))
    }

    @Test
    fun `a mostly dark picture is left whole`() {
        assertEquals(0 to 0, LetterboxTrim.bands(rows(true to 90, false to 10)))
        assertEquals(0 to 0, LetterboxTrim.bands(BooleanArray(100) { true }))
        assertEquals(0 to 0, LetterboxTrim.bands(BooleanArray(0)))
    }

    private fun picture(w: Int, h: Int, bar: Int): ImageBitmap {
        val bytes = ByteArray(w * h * 4)
        for (y in 0 until h) for (x in 0 until w) {
            val i = (y * w + x) * 4
            val dark = y < bar || y >= h - bar
            bytes[i] = if (dark) 0 else 0x80.toByte()
            bytes[i + 1] = if (dark) 0 else 0x90.toByte()
            bytes[i + 2] = if (dark) 0 else 0xA0.toByte()
            bytes[i + 3] = 0xFF.toByte()
        }
        val info = org.jetbrains.skia.ImageInfo(w, h, org.jetbrains.skia.ColorType.RGBA_8888, org.jetbrains.skia.ColorAlphaType.OPAQUE)
        return org.jetbrains.skia.Image.makeRaster(info, bytes, w * 4).toComposeImageBitmap()
    }

    @Test
    fun `bars are read from a picture and kept`() {
        val p = picture(64, 100, 12)
        assertEquals(12 to 12, LetterboxTrim.bars(p))
        assertEquals(12 to 12, LetterboxTrim.known(p))
    }

    @Test
    fun `a clean picture has no bars`() {
        assertEquals(0 to 0, LetterboxTrim.bars(picture(64, 100, 0)))
    }

    @Test
    fun `art draws and measures only what is inside the bars`() {
        val art = BackdropArt(picture = picture(64, 100, 12), cropTop = 12, cropFoot = 12)
        assertEquals(76, art.pictureHeight)
        assertEquals(76, art.painter!!.intrinsicSize.height.toInt())
    }

    private class Counting(val inner: ImageBitmap) : ImageBitmap by inner {
        var reads = 0
        override fun readPixels(buffer: IntArray, startX: Int, startY: Int, width: Int, height: Int, bufferOffset: Int, stride: Int) {
            reads++
            inner.readPixels(buffer, startX, startY, width, height, bufferOffset, stride)
        }
    }

    @Test
    fun `a picture is read once`() {
        val p = Counting(picture(64, 100, 12))
        assertEquals(12 to 12, LetterboxTrim.bars(p))
        LetterboxTrim.bars(p)
        assertEquals(1, p.reads)
    }

    @Test
    fun `garbage pictures give no bars`() {
        assertEquals(0 to 0, LetterboxTrim.bars(picture(1, 1, 0)))
        assertEquals(0 to 0, LetterboxTrim.bars(picture(64, 100, 100)))
        val empty = object : ImageBitmap by picture(1, 1, 0) {
            override val width = 0
            override val height = 0
        }
        assertEquals(0 to 0, LetterboxTrim.bars(empty))
    }
}
