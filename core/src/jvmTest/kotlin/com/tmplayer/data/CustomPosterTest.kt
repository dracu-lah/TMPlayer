package com.tmplayer.data

import com.tmplayer.data.CustomPoster.Probe
import com.tmplayer.data.CustomPoster.Refusal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Random

/** "Choose your own picture" (issue 37): what is taken as a poster is decided by the file's own bytes, never its name. */
class CustomPosterTest {

    private fun int(v: Int) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())

    private fun png(width: Int, height: Int, animated: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        fun chunk(type: String, data: ByteArray) {
            out.write(int(data.size)); out.write(type.toByteArray()); out.write(data); out.write(ByteArray(4))
        }
        chunk("IHDR", int(width) + int(height) + byteArrayOf(8, 2, 0, 0, 0))
        if (animated) chunk("acTL", ByteArray(8))
        chunk("IDAT", ByteArray(4))
        chunk("IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun jpeg(width: Int, height: Int, orientation: Int? = null): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        if (orientation != null) {
            // APP1 Exif, big endian, one IFD entry: orientation.
            val tiff = byteArrayOf(
                0x4D, 0x4D, 0, 0x2A, 0, 0, 0, 8, 0, 1, 0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, orientation.toByte(), 0, 0, 0, 0, 0, 0,
            )
            val body = "Exif\u0000\u0000".toByteArray() + tiff
            out.write(byteArrayOf(0xFF.toByte(), 0xE1.toByte(), ((body.size + 2) shr 8).toByte(), (body.size + 2).toByte()))
            out.write(body)
        }
        // SOF0: length 17, precision 8, height, width, 3 components.
        out.write(byteArrayOf(0xFF.toByte(), 0xC0.toByte(), 0, 17, 8, (height shr 8).toByte(), height.toByte(), (width shr 8).toByte(), width.toByte(), 3))
        out.write(ByteArray(9))
        return out.toByteArray()
    }

    private fun webpLossless(width: Int, height: Int): ByteArray {
        val bits = (width - 1) or ((height - 1) shl 14)
        val data = byteArrayOf(0x2F, bits.toByte(), (bits shr 8).toByte(), (bits shr 16).toByte(), (bits shr 24).toByte())
        return "RIFF".toByteArray() + int(0) + "WEBP".toByteArray() + "VP8L".toByteArray() + byteArrayOf(5, 0, 0, 0) + data
    }

    private fun webpExtended(animated: Boolean): ByteArray {
        val flags = if (animated) 0x02 else 0
        // Flags, three reserved bytes, then the canvas width and height each minus one in three bytes.
        val data = byteArrayOf(flags.toByte(), 0, 0, 0, 0x63, 0, 0, 0x95.toByte(), 0, 0)
        return "RIFF".toByteArray() + int(0) + "WEBP".toByteArray() + "VP8X".toByteArray() + byteArrayOf(10, 0, 0, 0) + data
    }

    private fun picture(probe: Probe) = probe as Probe.Picture

    @Test
    fun `a jpeg, a png and a webp are read by their bytes for their size`() {
        assertEquals(CustomPoster.Kind.Jpeg, picture(CustomPoster.probe(jpeg(1200, 1800))).kind)
        assertEquals(1200 to 1800, picture(CustomPoster.probe(jpeg(1200, 1800))).let { it.width to it.height })
        assertEquals(CustomPoster.Kind.Png, picture(CustomPoster.probe(png(800, 1200))).kind)
        assertEquals(CustomPoster.Kind.Webp, picture(CustomPoster.probe(webpLossless(640, 960))).kind)
        assertEquals(640 to 960, picture(CustomPoster.probe(webpLossless(640, 960))).let { it.width to it.height })
        val extended = picture(CustomPoster.probe(webpExtended(false)))
        assertEquals(CustomPoster.Kind.Webp, extended.kind)
        assertEquals(100 to 150, extended.width to extended.height)
    }

    @Test
    fun `an animated png and an animated webp are refused, and so is a gif however it is named`() {
        assertEquals(Probe.Refused(Refusal.Animated), CustomPoster.probe(png(500, 750, animated = true)))
        assertEquals(Probe.Refused(Refusal.Animated), CustomPoster.probe(webpExtended(true)))
        assertEquals(Probe.Refused(Refusal.NotAPicture), CustomPoster.probe("GIF89a".toByteArray() + ByteArray(40)))
    }

    @Test
    fun `the type is the bytes, so a text file, a video and an svg are not pictures`() {
        val mp4 = byteArrayOf(0, 0, 0, 0x18, 0x66, 0x74, 0x79, 0x70) + ByteArray(40)
        for (junk in listOf("hello".toByteArray(), "<svg xmlns='http://www.w3.org/2000/svg'/>".toByteArray(), ByteArray(64) { 0x41 }, mp4)) {
            assertEquals(Probe.Refused(Refusal.NotAPicture), CustomPoster.probe(junk))
        }
        assertEquals(Probe.Refused(Refusal.Empty), CustomPoster.probe(ByteArray(0)))
        assertEquals(Probe.Refused(Refusal.Empty), CustomPoster.probe(ByteArray(5), length = 0))
    }

    @Test
    fun `the size caps are the file's bytes and the picture's pixels`() {
        // The caller may hand over only the beginning of a large file with its real length.
        assertEquals(Probe.Refused(Refusal.TooBig), CustomPoster.probe(jpeg(500, 750), length = CustomPoster.MAX_FILE_BYTES + 1L))
        assertTrue(CustomPoster.probe(jpeg(500, 750), length = CustomPoster.MAX_FILE_BYTES.toLong()) is Probe.Picture)
        assertEquals(Probe.Refused(Refusal.TooManyPixels), CustomPoster.probe(png(9000, 6000)))
        assertEquals(Probe.Refused(Refusal.TooManyPixels), CustomPoster.probe(png(CustomPoster.MAX_SIDE + 1, 10)))
        assertTrue(CustomPoster.probe(png(8000, 6000)) is Probe.Picture)
        // A bomb: the header claims two billion pixels each way.
        assertEquals(Probe.Refused(Refusal.TooManyPixels), CustomPoster.probe(png(Int.MAX_VALUE, Int.MAX_VALUE)))
        assertEquals(Probe.Refused(Refusal.Damaged), CustomPoster.probe(png(0, 100)))
    }

    @Test
    fun `a strip and a speck are too small to make a poster`() {
        assertEquals(Probe.Refused(Refusal.TooSmall), CustomPoster.probe(png(16, 16)))
        assertEquals(Probe.Refused(Refusal.TooSmall), CustomPoster.probe(png(10_000, 40)))
    }

    @Test
    fun `the exif turn swaps the sides before the crop is worked out`() {
        assertEquals(1000 to 600, picture(CustomPoster.probe(jpeg(1000, 600))).let { it.width to it.height })
        val turned = picture(CustomPoster.probe(jpeg(1000, 600, orientation = 6)))
        assertEquals(600 to 1000, turned.width to turned.height)
        assertEquals(6, turned.orientation)
        // An orientation outside 1 to 8 is none.
        assertEquals(1, picture(CustomPoster.probe(jpeg(1000, 600, orientation = 9))).orientation)
    }

    @Test
    fun `a portrait picture is cut at the centre to two by three, a landscape one too, and none is scaled up`() {
        val tall = CustomPoster.cropFor(1000, 3000)!!
        assertEquals(1000, tall.width); assertEquals(1500, tall.height)
        assertEquals(0, tall.x); assertEquals(750, tall.y)
        assertEquals(500 to 750, tall.outWidth to tall.outHeight)
        val wide = CustomPoster.cropFor(3000, 1000)!!
        assertEquals(666, wide.width); assertEquals(1000, wide.height)
        assertEquals(1167, wide.x); assertEquals(0, wide.y)
        assertEquals(500, wide.outWidth)
        // Smaller than the poster size stays as it is.
        val small = CustomPoster.cropFor(200, 300)!!
        assertEquals(200 to 300, small.outWidth to small.outHeight)
        assertEquals(0, small.x); assertEquals(0, small.y)
        // Exactly 2:3 keeps all of it.
        val exact = CustomPoster.cropFor(1000, 1500)!!
        assertEquals(1000 to 1500, exact.width to exact.height)
        assertNull(CustomPoster.cropFor(0, 10)); assertNull(CustomPoster.cropFor(10, 0)); assertNull(CustomPoster.cropFor(-5, 100))
    }

    @Test
    fun `an address names one video and a version, and anything else is not one`() {
        val url = CustomPoster.urlOf("-100123:55", 42)
        assertTrue(CustomPoster.isCustom(url))
        assertEquals("-100123:55", CustomPoster.idOf(url))
        assertNull(CustomPoster.idOf("https://image.tmdb.org/t/p/w342/x.jpg"))
        assertNull(CustomPoster.idOf("tmplayer-poster:..${'/'}..${'/'}etc${'/'}passwd"))
        assertNull(CustomPoster.idOf("tmplayer-poster:a:b"))
        assertNull(CustomPoster.idOf(null))
        assertEquals("-100123_55.jpg", CustomPoster.fileNameOf("-100123:55"))
        assertEquals("-100123:55", CustomPoster.idOfFileName("-100123_55.jpg"))
        assertNull(CustomPoster.fileNameOf("x:1"))
        assertNull(CustomPoster.idOfFileName("-1_2.jpg.tmp"))
        assertNull(CustomPoster.idOfFileName("x_y.jpg"))
        assertNull(CustomPoster.idOfFileName("1_2_3.jpg"))
    }

    @Test
    fun `garbage and truncated headers never throw and are never a picture past the caps`() {
        val random = Random(37)
        val seeds = listOf(jpeg(500, 750), png(500, 750), webpLossless(500, 750), webpExtended(false))
        repeat(2000) { round ->
            val seed = seeds[round % seeds.size]
            val bytes = if (round % 2 == 0) {
                ByteArray(random.nextInt(80)).also(random::nextBytes)
            } else {
                // A real header cut short, or with a few bytes flipped.
                seed.copyOf(random.nextInt(seed.size) + 1).also { cut ->
                    repeat(random.nextInt(4)) { cut[random.nextInt(cut.size)] = random.nextInt().toByte() }
                }
            }
            val probe = CustomPoster.probe(bytes)
            if (probe is Probe.Picture) {
                assertTrue(probe.width in 1..CustomPoster.MAX_SIDE && probe.height in 1..CustomPoster.MAX_SIDE)
                assertTrue(probe.width.toLong() * probe.height <= CustomPoster.MAX_PIXELS)
                assertNotNull(CustomPoster.cropFor(probe.width, probe.height))
            }
        }
        // A jpeg that is a marker with a huge length and nothing after it.
        assertFalse(CustomPoster.probe(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte(), 0x7F, 0xFF.toByte())) is Probe.Picture)
        // A png whose first chunk claims a length past the end.
        val bad = png(500, 750)
        bad[8] = 0x7F
        assertTrue(CustomPoster.probe(bad) is Probe.Refused)
    }

    @Test fun `the upright matrix puts every corner of a turned picture inside the upright box`() {
        val w = 300
        val h = 200
        for (orientation in 1..8) {
            val m = CustomPoster.uprightMatrix(orientation, w, h)
            val turned = orientation in 5..8
            val boxW = if (turned) h else w
            val boxH = if (turned) w else h
            val xs = HashSet<Int>()
            for ((x, y) in listOf(0 to 0, w to 0, 0 to h, w to h)) {
                val tx = m[0] * x + m[1] * y + m[2]
                val ty = m[3] * x + m[4] * y + m[5]
                assertTrue("o$orientation x $tx", tx >= -0.001f && tx <= boxW + 0.001f)
                assertTrue("o$orientation y $ty", ty >= -0.001f && ty <= boxH + 0.001f)
                xs.add(Math.round(tx * 10) * 1000 + Math.round(ty * 10))
            }
            assertEquals("o$orientation keeps four distinct corners", 4, xs.size)
        }
        // Orientation 6 (turn right): the top left corner goes to the top right.
        val six = CustomPoster.uprightMatrix(6, w, h)
        assertEquals(h.toFloat(), six[0] * 0 + six[1] * 0 + six[2], 0.001f)
        // Garbage orientations are the identity.
        assertEquals(listOf(1f, 0f, 0f, 0f, 1f, 0f), CustomPoster.uprightMatrix(0, w, h).toList())
        assertEquals(listOf(1f, 0f, 0f, 0f, 1f, 0f), CustomPoster.uprightMatrix(99, w, h).toList())
    }

    @Test
    fun `a decoder samples a long strip down so it never holds the whole picture at full size`() {
        // 999 x 16000: the cut is 999 wide, so the old rule sampled by 1 and held 16 M pixels (64 MB).
        val crop = CustomPoster.cropFor(999, 16_000)!!
        val sample = CustomPoster.sampleFor(999, 16_000, crop)
        assertTrue("sample $sample", sample >= 2)
        assertTrue((999 / sample).toLong() * (16_000 / sample) <= CustomPoster.DECODE_PIXELS)
        // The cut stays within a tenth of the result's width.
        assertTrue(crop.width / sample >= crop.outWidth * 9 / 10)
        // An ordinary photo is sampled as before: as far as the cut (2000 wide) is still 500 wide.
        val photo = CustomPoster.cropFor(4_000, 3_000)!!
        assertEquals(4, CustomPoster.sampleFor(4_000, 3_000, photo))
        // A small picture and a poster-sized one are not sampled at all, and garbage sizes never loop.
        assertEquals(1, CustomPoster.sampleFor(200, 300, CustomPoster.cropFor(200, 300)!!))
        assertEquals(1, CustomPoster.sampleFor(500, 750, CustomPoster.cropFor(500, 750)!!))
        assertEquals(1, CustomPoster.sampleFor(0, 0, photo.copy(width = 1, outWidth = 1)))
    }
}
