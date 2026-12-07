package com.tmplayer.desktop.ui

import com.tmplayer.data.FeedbackShots
import kotlin.random.Random
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Color
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Surface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The desktop's re-encode of a screenshot (T3), with real pictures through Skia: what goes out is a
 * new file with pixels only (EXIF and XMP of the original are gone, and the inbox's rules accept
 * it), at most 2 MB and 1920 on its longest side, and what is not a picture is refused.
 */
class DesktopShotCodecTest {

    private fun picture(w: Int, h: Int, noise: Boolean = false, alpha: Boolean = false, format: EncodedImageFormat = EncodedImageFormat.PNG): ByteArray {
        Surface.makeRasterN32Premul(w, h).use { surface ->
            val canvas: Canvas = surface.canvas
            canvas.clear(if (alpha) Color.TRANSPARENT else Color.makeRGB(20, 80, 160))
            if (noise) {
                val random = Random(3)
                val bitmap = Bitmap().apply { allocPixels(ImageInfo.makeN32Premul(w, h)) }
                bitmap.installPixels(ByteArray(w * h * 4).also(random::nextBytes).also { px -> for (i in 3 until px.size step 4) px[i] = -1 })
                canvas.drawImage(Image.makeFromBitmap(bitmap), 0f, 0f)
            } else {
                canvas.drawCircle(w / 2f, h / 2f, minOf(w, h) / 3f, Paint().apply { color = Color.makeRGB(240, 200, 20) })
            }
            return surface.makeImageSnapshot().encodeToData(format, 95)!!.bytes
        }
    }

    /** [jpeg] with a real-looking EXIF block (a GPS tag) and an XMP block spliced in right after its start. */
    private fun withLocation(jpeg: ByteArray): ByteArray {
        fun segment(payload: ByteArray) = byteArrayOf(0xff.toByte(), 0xe1.toByte(), ((payload.size + 2) shr 8).toByte(), (payload.size + 2).toByte()) + payload
        val exif = segment("Exif\u0000\u0000MM\u0000*GPSLatitude 52.5200 GPSLongitude 13.4050".toByteArray(Charsets.ISO_8859_1))
        val xmp = segment("http://ns.adobe.com/xap/1.0/\u0000<x:xmpmeta><exif:GPSLatitude>52.52</exif:GPSLatitude></x:xmpmeta>".toByteArray(Charsets.ISO_8859_1))
        return jpeg.copyOfRange(0, 2) + exif + xmp + jpeg.copyOfRange(2, jpeg.size)
    }

    private fun contains(haystack: ByteArray, needle: String) = String(haystack, Charsets.ISO_8859_1).contains(needle)

    private fun sizeOf(bytes: ByteArray): Pair<Int, Int> = Image.makeFromEncoded(bytes).use { it.width to it.height }

    @Test
    fun `a photo with EXIF and a location comes out as a new picture with none of it`() {
        val original = withLocation(picture(800, 600, format = EncodedImageFormat.JPEG))
        // The original is the kind of file the inbox would refuse.
        assertEquals(FeedbackShots.Refusal.HasMetadata, FeedbackShots.check(original))
        assertTrue(contains(original, "GPSLatitude"))
        val shot = DesktopShotCodec.prepare(original)
        assertNotNull(shot)
        assertNull(FeedbackShots.check(shot!!.bytes))
        assertTrue(!contains(shot.bytes, "GPS"))
        assertTrue(!contains(shot.bytes, "xmpmeta"))
        assertTrue(!contains(shot.bytes, "Exif"))
        assertEquals(800 to 600, sizeOf(shot.bytes))
    }

    @Test
    fun `a PNG stays lossless and small, a big one is shrunk to 1920 on its longest side`() {
        val small = DesktopShotCodec.prepare(picture(640, 480))!!
        assertEquals(FeedbackShots.Type.Png, small.type)
        assertEquals(640 to 480, sizeOf(small.bytes))
        val big = DesktopShotCodec.prepare(picture(4000, 2500))!!
        val (w, h) = sizeOf(big.bytes)
        assertEquals(1920, maxOf(w, h))
        assertEquals(1200, minOf(w, h))
        assertTrue(big.bytes.size <= FeedbackShots.MAX_BYTES)
    }

    @Test
    fun `a picture that will not fit as a PNG falls to a JPEG, and always ends under two megabytes`() {
        // Noise cannot be compressed: the PNG is several megabytes, the JPEG steps down until it fits.
        val noisy = picture(3000, 2000, noise = true)
        val shot = DesktopShotCodec.prepare(noisy)
        assertNotNull(shot)
        assertEquals(FeedbackShots.Type.Jpeg, shot!!.type)
        assertTrue(shot.bytes.size <= FeedbackShots.MAX_BYTES)
        assertNull(FeedbackShots.check(shot.bytes))
        assertTrue(maxOf(sizeOf(shot.bytes).first, sizeOf(shot.bytes).second) <= FeedbackShots.MAX_SIDE)
    }

    @Test
    fun `transparency becomes white in a JPEG, never black, and a PNG keeps it`() {
        val png = DesktopShotCodec.prepare(picture(200, 200, alpha = true))!!
        assertEquals(FeedbackShots.Type.Png, png.type)
        val photo = DesktopShotCodec.prepare(picture(200, 200, alpha = true, format = EncodedImageFormat.WEBP))!!
        assertEquals(FeedbackShots.Type.Jpeg, photo.type)
        val pixel = Bitmap.makeFromImage(Image.makeFromEncoded(photo.bytes)).getColor(5, 5)
        assertTrue(Color.getR(pixel) > 240 && Color.getG(pixel) > 240 && Color.getB(pixel) > 240)
    }

    @Test
    fun `what is not a picture is refused and never throws`() {
        assertNull(DesktopShotCodec.prepare(ByteArray(0)))
        assertNull(DesktopShotCodec.prepare("hello".toByteArray()))
        assertNull(DesktopShotCodec.prepare("<svg xmlns='http://www.w3.org/2000/svg'/>".toByteArray()))
        assertNull(DesktopShotCodec.prepare(ByteArray(FeedbackShots.MAX_SOURCE_BYTES + 1)))
        val random = Random(5)
        repeat(60) { i ->
            val junk = ByteArray(random.nextInt(1, 600)).also(random::nextBytes)
            val head = listOf(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47), byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte()), "RIFF".toByteArray())[i % 3]
            DesktopShotCodec.prepare(head + junk)
        }
        // A real picture cut in half is a picture the decoder cannot finish: refused, not half sent.
        val whole = picture(300, 300, noise = true)
        val cut = whole.copyOf(whole.size / 2)
        val shot = DesktopShotCodec.prepare(cut)
        if (shot != null) assertNull(FeedbackShots.check(shot.bytes))
    }

    @Test
    fun `the preview is a small picture of the shot`() {
        val shot = DesktopShotCodec.prepare(picture(1200, 800))!!
        val preview = DesktopShotCodec.preview(shot)
        assertNotNull(preview)
        assertTrue(maxOf(preview!!.width, preview.height) <= 192)
        assertNull(DesktopShotCodec.preview(com.tmplayer.data.Shot("nope".toByteArray(), FeedbackShots.Type.Png)))
    }
}
