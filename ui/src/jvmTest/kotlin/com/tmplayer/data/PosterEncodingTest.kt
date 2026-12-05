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
}
