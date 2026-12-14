package com.tmplayer.data

import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Desktop thumbnail decoding via Skia [org.jetbrains.skia.Codec]: downsamples large JPEGs and
 * PNGs to [maxWidth], keeps smaller images at native size, preserves transparency when [alpha] is
 * requested, and returns null safely on corrupt or missing files.
 */
class ThumbnailDecodingTest {

    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("tm-thumb-decode-jvm").toFile()
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun writePicture(width: Int, height: Int, format: EncodedImageFormat, clearTopHalf: Boolean = false): File {
        val bytes = ByteArray(width * height * 4)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val i = (y * width + x) * 4
                val left = x < width / 2
                if (clearTopHalf && y < height / 2) {
                    bytes[i] = 0
                    bytes[i + 1] = 0
                    bytes[i + 2] = 0
                    bytes[i + 3] = 0
                } else {
                    bytes[i] = if (left) 0xFF.toByte() else 0
                    bytes[i + 1] = 0
                    bytes[i + 2] = if (left) 0 else 0xFF.toByte()
                    bytes[i + 3] = 0xFF.toByte()
                }
            }
        }
        val alphaType = if (clearTopHalf) ColorAlphaType.PREMUL else ColorAlphaType.OPAQUE
        val image = Image.makeRaster(ImageInfo(width, height, ColorType.RGBA_8888, alphaType), bytes, width * 4)
        val encoded = image.encodeToData(format, 90)!!.bytes
        val ext = format.name.lowercase()
        return File(dir, "pic-${width}x$height-$clearTopHalf.$ext").apply { writeBytes(encoded) }
    }

    @Test
    fun `large JPEG is downsampled to maxWidth with colours preserved`() {
        val file = writePicture(1600, 1200, EncodedImageFormat.JPEG)
        val bitmap = decodeImageFile(file.path, maxWidth = 400)
        assertNotNull(bitmap)
        assertEquals(400, bitmap!!.width)
        assertEquals(300, bitmap.height)
        val pixel = IntArray(1)
        bitmap.readPixels(pixel, 50, 150, 1, 1)
        assertTrue("left is red", (pixel[0] shr 16 and 0xFF) > 200 && (pixel[0] and 0xFF) < 60)
        bitmap.readPixels(pixel, 350, 150, 1, 1)
        assertTrue("right is blue", (pixel[0] and 0xFF) > 200 && (pixel[0] shr 16 and 0xFF) < 60)
    }

    @Test
    fun `large PNG falls back cleanly and downscales to maxWidth while keeping alpha`() {
        val file = writePicture(1000, 500, EncodedImageFormat.PNG, clearTopHalf = true)
        val bitmap = decodeImageFile(file.path, maxWidth = 250, alpha = true)
        assertNotNull(bitmap)
        assertEquals(250, bitmap!!.width)
        assertEquals(125, bitmap.height)
        val pixel = IntArray(1)
        bitmap.readPixels(pixel, 50, 10, 1, 1)
        assertEquals("top half stays transparent", 0, pixel[0] ushr 24)
        bitmap.readPixels(pixel, 50, 110, 1, 1)
        assertEquals("bottom half stays opaque", 0xFF, pixel[0] ushr 24)
    }

    @Test
    fun `picture narrower than maxWidth keeps its own size`() {
        val file = writePicture(320, 180, EncodedImageFormat.JPEG)
        val bitmap = decodeImageFile(file.path, maxWidth = 480)
        assertNotNull(bitmap)
        assertEquals(320, bitmap!!.width)
        assertEquals(180, bitmap.height)
    }

    @Test
    fun `corrupt, empty and missing files return null without throwing`() {
        val inputs = listOf(
            ByteArray(0),
            "not an image".encodeToByteArray(),
            byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 0x10),
            ByteArray(2048) { (it * 31 + 7).toByte() },
        )
        inputs.forEachIndexed { index, bytes ->
            val file = File(dir, "bad-$index.jpg").apply { writeBytes(bytes) }
            assertNull("garbage $index", decodeImageFile(file.path, maxWidth = 400))
        }
        assertNull(decodeImageFile(File(dir, "missing.jpg").path, maxWidth = 400))
    }
}
