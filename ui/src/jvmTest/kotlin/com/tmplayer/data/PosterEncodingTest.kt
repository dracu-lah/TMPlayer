package com.tmplayer.data

import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Color
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The desktop's "Choose your own picture" encoder (issue 37): upright, centre cut to 2:3, never scaled up, transparency over the ground, no metadata. */
class PosterEncodingTest {

    /** A [width] by [height] picture, the left half red and the right half blue, as PNG, with [alpha] on the whole. */
    private fun sample(width: Int, height: Int, alpha: Int = 255, format: EncodedImageFormat = EncodedImageFormat.PNG): ByteArray {
        val surface = Surface.makeRasterN32Premul(width, height)
        val canvas: Canvas = surface.canvas
        canvas.clear(Color.makeARGB(0, 0, 0, 0))
        canvas.drawRect(Rect.makeWH(width / 2f, height.toFloat()), Paint().apply { color = Color.makeARGB(alpha, 255, 0, 0) })
        canvas.drawRect(Rect.makeXYWH(width / 2f, 0f, width / 2f, height.toFloat()), Paint().apply { color = Color.makeARGB(alpha, 0, 0, 255) })
        return surface.makeImageSnapshot().encodeToData(format)!!.bytes
    }

    private fun picture(bytes: ByteArray): CustomPoster.Probe.Picture = CustomPoster.probe(bytes) as CustomPoster.Probe.Picture

    private fun decode(bytes: ByteArray): Bitmap = Bitmap.makeFromImage(Image.makeFromEncoded(bytes))

    @Test fun `a wide picture is cut to two by three at the centre and scaled down to 500 wide`() {
        val bytes = sample(3000, 1000)
        val out = encodeOwnPoster(bytes, picture(bytes))
        assertNotNull(out)
        val bitmap = decode(out!!)
        assertEquals(500, bitmap.width)
        assertEquals(750, bitmap.height)
        // The centre cut of a half red half blue picture: red on the left edge, blue on the right.
        assertTrue(Color.getR(bitmap.getColor(10, 375)) > 200)
        assertTrue(Color.getB(bitmap.getColor(490, 375)) > 200)
    }

    @Test fun `a small picture is never scaled up`() {
        val bytes = sample(200, 300)
        val out = encodeOwnPoster(bytes, picture(bytes))!!
        val bitmap = decode(out)
        assertEquals(200, bitmap.width)
        assertEquals(300, bitmap.height)
    }

    @Test fun `a transparent picture is laid over the dark ground, not black or white`() {
        val bytes = sample(400, 600, alpha = 0)
        val out = encodeOwnPoster(bytes, picture(bytes))!!
        val c = decode(out).getColor(200, 300)
        // 0x15151A within JPEG error.
        assertTrue(Color.getR(c) in 10..40 && Color.getG(c) in 10..40 && Color.getB(c) in 10..45)
    }

    @Test fun `the output is a plain jpeg with no exif`() {
        val bytes = sample(400, 600)
        val out = encodeOwnPoster(bytes, picture(bytes))!!
        val probe = CustomPoster.probe(out) as CustomPoster.Probe.Picture
        assertEquals(CustomPoster.Kind.Jpeg, probe.kind)
        assertEquals(1, probe.orientation)
        assertTrue(out.size < CustomPoster.MAX_STORED_BYTES)
    }

    @Test fun `a header that lies about the size is refused and a damaged body gives nothing`() {
        val bytes = sample(400, 600)
        val lie = CustomPoster.Probe.Picture(CustomPoster.Kind.Png, 800, 1200)
        assertNull(encodeOwnPoster(bytes, lie))
        // A real header with nothing decodable after it (what a damaged download looks like).
        val damaged = bytes.copyOf(40).also { for (i in 33 until 40) it[i] = 0 }
        val p = CustomPoster.probe(damaged)
        if (p is CustomPoster.Probe.Picture) assertNull(encodeOwnPoster(damaged, p))
        // A cut off file may decode as far as it goes, but it never throws and is a valid jpeg or nothing.
        val cut = bytes.copyOf(bytes.size / 2)
        val half = (CustomPoster.probe(cut) as? CustomPoster.Probe.Picture)?.let { encodeOwnPoster(cut, it) }
        if (half != null) assertTrue(CustomPoster.probe(half) is CustomPoster.Probe.Picture)
        assertNull(encodeOwnPoster(ByteArray(0), CustomPoster.Probe.Picture(CustomPoster.Kind.Png, 400, 600)))
    }

    // ---- EXIF: every orientation 1 to 8 comes out upright exactly once -------------------------

    /** Where the upright picture's pixel is for the raw pixel ([rx], [ry]) of a [rw] by [rh] picture stored with EXIF [orientation]. */
    private fun upright(orientation: Int, rx: Int, ry: Int, rw: Int, rh: Int): Pair<Int, Int> = when (orientation) {
        2 -> (rw - 1 - rx) to ry
        3 -> (rw - 1 - rx) to (rh - 1 - ry)
        4 -> rx to (rh - 1 - ry)
        5 -> ry to rx
        6 -> (rh - 1 - ry) to rx
        7 -> (rh - 1 - ry) to (rw - 1 - rx)
        8 -> ry to (rw - 1 - rx)
        else -> rx to ry
    }

    private val quadrants = intArrayOf(
        Color.makeRGB(255, 0, 0), Color.makeRGB(0, 255, 0), // top left, top right
        Color.makeRGB(0, 0, 255), Color.makeRGB(255, 255, 0), // bottom left, bottom right
    )

    private fun quadrantOf(x: Int, y: Int, w: Int, h: Int): Int = quadrants[(if (y < h / 2) 0 else 2) + (if (x < w / 2) 0 else 1)]

    /**
     * A JPEG whose upright picture is [w] by [h] with four coloured quadrants, stored as a camera
     * would for EXIF [orientation] (the pixels turned the other way, the tag saying how to undo it).
     */
    private fun exifJpeg(orientation: Int, w: Int, h: Int): ByteArray {
        val turned = orientation in 5..8
        val rw = if (turned) h else w
        val rh = if (turned) w else h
        val bitmap = Bitmap().apply { allocN32Pixels(rw, rh) }
        for (ry in 0 until rh) for (rx in 0 until rw) {
            val (ux, uy) = upright(orientation, rx, ry, rw, rh)
            bitmap.erase(quadrantOf(ux, uy, w, h), org.jetbrains.skia.IRect.makeXYWH(rx, ry, 1, 1))
        }
        val jpeg = Image.makeFromBitmap(bitmap).encodeToData(EncodedImageFormat.JPEG, 95)!!.bytes
        val exif = byteArrayOf(
            0xFF.toByte(), 0xE1.toByte(), 0, 34, 'E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), 0, 0,
            'M'.code.toByte(), 'M'.code.toByte(), 0, 42, 0, 0, 0, 8, 0, 1,
            0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, orientation.toByte(), 0, 0, 0, 0, 0, 0,
        )
        return jpeg.copyOfRange(0, 2) + exif + jpeg.copyOfRange(2, jpeg.size)
    }

    @Test fun `every EXIF orientation 1 to 8 is stood upright exactly once`() {
        for (orientation in 1..8) {
            val bytes = exifJpeg(orientation, 400, 600)
            val picture = picture(bytes)
            assertEquals("orientation $orientation read", orientation, picture.orientation)
            assertEquals("upright width $orientation", 400, picture.width)
            assertEquals("upright height $orientation", 600, picture.height)
            val out = encodeOwnPoster(bytes, picture)
            assertNotNull("orientation $orientation must not be refused as damaged", out)
            val bitmap = decode(out!!)
            assertEquals(400, bitmap.width)
            assertEquals(600, bitmap.height)
            for ((x, y) in listOf(100 to 150, 300 to 150, 100 to 450, 300 to 450)) {
                val want = quadrantOf(x, y, 400, 600)
                val got = bitmap.getColor(x, y)
                for (channel in listOf(Color::getR, Color::getG, Color::getB)) {
                    assertTrue("orientation $orientation at $x,$y: want ${want.toString(16)} got ${got.toString(16)}", kotlin.math.abs(channel(want) - channel(got)) < 60)
                }
            }
        }
    }

    @Test fun `a portrait photo shot sideways is not damaged and a landscape one with a flip is not mirrored twice`() {
        val sideways = exifJpeg(6, 800, 1200)
        assertNotNull(encodeOwnPoster(sideways, picture(sideways)))
        val flipped = exifJpeg(2, 1200, 800)
        val out = decode(encodeOwnPoster(flipped, picture(flipped))!!)
        // The upright 1200 x 800 picture is cut to 2:3 at the centre, so its red top left quadrant is on the left edge, top.
        assertTrue(Color.getR(out.getColor(20, 50)) > 180 && Color.getG(out.getColor(20, 50)) < 80)
    }
}
