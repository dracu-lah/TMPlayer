package com.tmplayer.data

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.graphics.ImageBitmapConfig
import com.tmplayer.ui.theme.Motion
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.file.Files

/**
 * Android thumbnail decoding: downsampled bounds, corrupt/garbage input safety, low-RAM
 * (`RGB_565`) fallback, API < 28 fallback, and software pixel-read safety on alpha logos.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThumbnailDecodingAndroidTest {

    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("tm-thumb-decode-android").toFile()
        Motion.lowEnd = false
        DeviceMemory.lowEnd = false
        Motion.television = false
        Thumbnails.light = false
        Thumbnails.trim(everything = true)
    }

    @After
    fun tearDown() {
        Motion.lowEnd = false
        DeviceMemory.lowEnd = false
        Motion.television = false
        Thumbnails.light = false
        Thumbnails.trim(everything = true)
        dir.deleteRecursively()
    }

    private fun writeImage(width: Int, height: Int, format: Bitmap.CompressFormat, clearTopHalf: Boolean = false): File {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val color = when {
                    clearTopHalf && y < height / 2 -> Color.TRANSPARENT
                    x < width / 2 -> Color.RED
                    else -> Color.BLUE
                }
                bmp.setPixel(x, y, color)
            }
        }
        val ext = if (format == Bitmap.CompressFormat.PNG) "png" else "jpg"
        val file = File(dir, "img-${width}x$height-$clearTopHalf.$ext")
        file.outputStream().use { out -> bmp.compress(format, 90, out) }
        bmp.recycle()
        return file
    }

    @Test
    @Config(sdk = [35])
    fun `large JPEG is downsampled to requested width on Android 9 plus`() = runBlocking {
        val file = writeImage(1600, 1200, Bitmap.CompressFormat.JPEG)
        val decoded = Thumbnails.online("test://large-35", wanted = 400) { file }
        assertNotNull(decoded)
        assertTrue("width downsampled to <= 400, got ${decoded!!.width}", decoded.width in 398..400)
        assertTrue("height preserves aspect, got ${decoded.height}", decoded.height in 298..302)
    }

    @Test
    @Config(sdk = [35])
    fun `low RAM device stays on software RGB_565`() = runBlocking {
        DeviceMemory.lowEnd = true
        val file = writeImage(1200, 800, Bitmap.CompressFormat.JPEG)
        val decoded = Thumbnails.online("test://low-ram", wanted = 300) { file }
        assertNotNull(decoded)
        assertEquals(ImageBitmapConfig.Rgb565, decoded!!.config)
        assertTrue("width downsampled to <= 300, got ${decoded.width}", decoded.width <= 300)
    }

    @Test
    @Config(sdk = [35])
    fun `Fast mode leaves the bitmap format to the device`() = runBlocking {
        Motion.lowEnd = true
        val file = writeImage(1200, 800, Bitmap.CompressFormat.JPEG)
        val decoded = Thumbnails.online("test://fast-mode", wanted = 300) { file }
        assertNotNull(decoded)
        assertNotEquals(ImageBitmapConfig.Rgb565, decoded!!.config)
    }

    @Test
    @Config(sdk = [26])
    fun `API below 28 uses software BitmapFactory RGB_565`() = runBlocking {
        val file = writeImage(1000, 500, Bitmap.CompressFormat.JPEG)
        val decoded = Thumbnails.online("test://api-26", wanted = 250) { file }
        assertNotNull(decoded)
        assertEquals(ImageBitmapConfig.Rgb565, decoded!!.config)
        assertTrue("width downsampled to <= 250, got ${decoded.width}", decoded.width <= 250)
    }

    @Test
    @Config(sdk = [35])
    fun `alpha logo decode stays readable via readPixels`() = runBlocking {
        val file = writeImage(800, 400, Bitmap.CompressFormat.PNG, clearTopHalf = true)
        val decoded = Thumbnails.online("test://alpha-logo", wanted = 400, alpha = true) { file }
        assertNotNull(decoded)
        assertEquals(ImageBitmapConfig.Argb8888, decoded!!.config)
        val pixels = IntArray(decoded.width * decoded.height)
        decoded.readPixels(pixels)
        assertEquals("top pixel is transparent", 0, pixels[decoded.width * 5 + 10] ushr 24)
        assertEquals("bottom pixel is opaque", 0xFF, pixels[decoded.width * (decoded.height - 5) + 10] ushr 24)
    }

    @Test
    @Config(sdk = [35])
    fun `corrupt, empty and missing files return null safely`() = runBlocking {
        val inputs = listOf(
            ByteArray(0),
            "not an image".encodeToByteArray(),
            byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 0x10),
            ByteArray(2048) { (it * 31 + 7).toByte() },
        )
        inputs.forEachIndexed { i, bytes ->
            val file = File(dir, "bad-$i.jpg").apply { writeBytes(bytes) }
            assertNull("garbage $i", Thumbnails.online("test://bad-$i", wanted = 400) { file })
        }
        val missing = File(dir, "does-not-exist.jpg")
        assertNull(Thumbnails.online("test://missing", wanted = 400) { missing })
    }
}
