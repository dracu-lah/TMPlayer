package com.tmplayer.ui.settings

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.tmplayer.data.FeedbackShots
import com.tmplayer.data.Shot
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The phone's re-encode of a screenshot (T3) with the platform's own decoder (BitmapFactory, native
 * graphics): a photo with EXIF and a location comes out as a new picture with none of it, a big
 * one is shrunk to 1920 and under 2 MB, transparency becomes white in a JPEG, and what is not a
 * picture is refused without throwing.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class AndroidShotCodecTest {

    private fun bitmap(w: Int, h: Int, alpha: Boolean = false, noise: Boolean = false): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(if (alpha) Color.TRANSPARENT else Color.rgb(20, 80, 160))
        if (noise) {
            val random = Random(3)
            val pixels = IntArray(w * h) { Color.rgb(random.nextInt(256), random.nextInt(256), random.nextInt(256)) }
            bmp.setPixels(pixels, 0, w, 0, 0, w, h)
        } else {
            canvas.drawCircle(w / 2f, h / 2f, minOf(w, h) / 3f, Paint().apply { color = Color.rgb(240, 200, 20) })
        }
        return bmp
    }

    private fun encode(bmp: Bitmap, format: Bitmap.CompressFormat, quality: Int = 95): ByteArray =
        ByteArrayOutputStream().also { bmp.compress(format, quality, it) }.toByteArray()

    private fun withLocation(jpeg: ByteArray): ByteArray {
        fun segment(payload: ByteArray) = byteArrayOf(0xff.toByte(), 0xe1.toByte(), ((payload.size + 2) shr 8).toByte(), (payload.size + 2).toByte()) + payload
        val exif = segment("Exif\u0000\u0000MM\u0000*GPSLatitude 52.5200 GPSLongitude 13.4050".toByteArray(Charsets.ISO_8859_1))
        val xmp = segment("http://ns.adobe.com/xap/1.0/\u0000<x:xmpmeta><exif:GPSLatitude>52.52</exif:GPSLatitude></x:xmpmeta>".toByteArray(Charsets.ISO_8859_1))
        return jpeg.copyOfRange(0, 2) + exif + xmp + jpeg.copyOfRange(2, jpeg.size)
    }

    private fun contains(haystack: ByteArray, needle: String) = String(haystack, Charsets.ISO_8859_1).contains(needle)

    private fun sizeOf(bytes: ByteArray): Pair<Int, Int> {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeStream(ByteArrayInputStream(bytes), null, o)
        return o.outWidth to o.outHeight
    }

    @Test
    fun `a photo with EXIF and a location comes out as a new picture with none of it`() {
        val original = withLocation(encode(bitmap(800, 600), Bitmap.CompressFormat.JPEG))
        assertEquals(FeedbackShots.Refusal.HasMetadata, FeedbackShots.check(original))
        val shot = AndroidShotCodec.prepare(original)
        assertNotNull(shot)
        assertNull(FeedbackShots.check(shot!!.bytes))
        assertTrue(!contains(shot.bytes, "GPS"))
        assertTrue(!contains(shot.bytes, "xmpmeta"))
        assertTrue(!contains(shot.bytes, "Exif"))
        assertEquals(800 to 600, sizeOf(shot.bytes))
    }

    @Test
    fun `a PNG stays lossless, a big one is shrunk to 1920 on its longest side and fits under two megabytes`() {
        val small = AndroidShotCodec.prepare(encode(bitmap(640, 480), Bitmap.CompressFormat.PNG, 100))!!
        assertEquals(FeedbackShots.Type.Png, small.type)
        assertEquals(640 to 480, sizeOf(small.bytes))
        val big = AndroidShotCodec.prepare(encode(bitmap(4000, 2500), Bitmap.CompressFormat.PNG, 100))!!
        val (w, h) = sizeOf(big.bytes)
        assertEquals(1920, maxOf(w, h))
        assertTrue(big.bytes.size <= FeedbackShots.MAX_BYTES)
        assertNull(FeedbackShots.check(big.bytes))
    }

    @Test
    fun `noise that cannot be a small PNG falls to a JPEG that fits`() {
        val noisy = encode(bitmap(2400, 1600, noise = true), Bitmap.CompressFormat.PNG, 100)
        val shot = AndroidShotCodec.prepare(noisy)
        assertNotNull(shot)
        assertEquals(FeedbackShots.Type.Jpeg, shot!!.type)
        assertTrue(shot.bytes.size <= FeedbackShots.MAX_BYTES)
        assertNull(FeedbackShots.check(shot.bytes))
    }

    @Test
    fun `transparency in a photo becomes white, never black`() {
        val webp = encode(bitmap(200, 200, alpha = true), Bitmap.CompressFormat.WEBP_LOSSY, 90)
        val shot = AndroidShotCodec.prepare(webp)!!
        assertEquals(FeedbackShots.Type.Jpeg, shot.type)
        val pixel = BitmapFactory.decodeByteArray(shot.bytes, 0, shot.bytes.size).getPixel(5, 5)
        assertTrue(Color.red(pixel) > 240 && Color.green(pixel) > 240 && Color.blue(pixel) > 240)
    }

    @Test
    fun `what is not a picture is refused and never throws`() {
        assertNull(AndroidShotCodec.prepare(ByteArray(0)))
        assertNull(AndroidShotCodec.prepare("hello".toByteArray()))
        assertNull(AndroidShotCodec.prepare("<svg xmlns='http://www.w3.org/2000/svg'/>".toByteArray()))
        assertNull(AndroidShotCodec.prepare(ByteArray(FeedbackShots.MAX_SOURCE_BYTES + 1)))
        val random = Random(5)
        repeat(40) { i ->
            val junk = ByteArray(random.nextInt(1, 600)).also(random::nextBytes)
            val head = listOf(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47), byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte()), "RIFF".toByteArray())[i % 3]
            AndroidShotCodec.prepare(head + junk)
        }
    }

    @Test
    fun `a stream over the source cap is not read to the end`() {
        val endless = object : java.io.InputStream() {
            var served = 0L
            override fun read(): Int = 0.also { served++ }
            override fun read(b: ByteArray, off: Int, len: Int): Int = len.also { served += it }
        }
        assertNull(AndroidShotCodec.readCapped(endless))
        assertTrue(endless.served < FeedbackShots.MAX_SOURCE_BYTES + 200_000L)
    }

    @Test
    fun `the preview is a small picture of the shot, and none for bytes that are not one`() {
        val shot = AndroidShotCodec.prepare(encode(bitmap(1200, 800), Bitmap.CompressFormat.PNG, 100))!!
        val preview = AndroidShotCodec.preview(shot)
        assertNotNull(preview)
        assertTrue(maxOf(preview!!.width, preview.height) <= 400)
        assertNull(runCatching { AndroidShotCodec.preview(Shot("nope".toByteArray(), FeedbackShots.Type.Png)) }.getOrNull())
    }
}
