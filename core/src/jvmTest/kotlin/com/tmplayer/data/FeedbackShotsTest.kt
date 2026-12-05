package com.tmplayer.data

import java.io.File
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** Tiny, correctly built pictures for the tests: signatures and structure are real, the pixels are not. */
object ShotFixtures {
    private fun be32(n: Int) = byteArrayOf((n ushr 24).toByte(), (n ushr 16).toByte(), (n ushr 8).toByte(), n.toByte())
    private fun le32(n: Int) = byteArrayOf(n.toByte(), (n ushr 8).toByte(), (n ushr 16).toByte(), (n ushr 24).toByte())
    private fun ascii(s: String) = s.toByteArray(Charsets.ISO_8859_1)

    fun pngChunk(type: String, data: ByteArray) = be32(data.size) + ascii(type) + data + ByteArray(4)

    private val PNG_SIG = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)

    /** A PNG with [extra] chunks (EXIF, say) and [padding] bytes of pixel data, so a size can be chosen. */
    fun png(vararg extra: ByteArray, padding: Int = 3): ByteArray =
        PNG_SIG + pngChunk("IHDR", byteArrayOf(0, 0, 0, 1, 0, 0, 0, 1, 8, 2, 0, 0, 0)) +
            extra.fold(ByteArray(0)) { a, b -> a + b } + pngChunk("IDAT", ByteArray(padding) { 1 }) + pngChunk("IEND", ByteArray(0))

    fun jpegSegment(marker: Int, data: ByteArray): ByteArray =
        byteArrayOf(0xff.toByte(), marker.toByte(), ((data.size + 2) shr 8).toByte(), (data.size + 2).toByte()) + data

    fun jpeg(vararg extra: ByteArray): ByteArray =
        byteArrayOf(0xff.toByte(), 0xd8.toByte()) + jpegSegment(0xe0, ascii("JFIF\u0000\u0001\u0001\u0000\u0000\u0001\u0000\u0001\u0000\u0000")) +
            extra.fold(ByteArray(0)) { a, b -> a + b } + jpegSegment(0xda, byteArrayOf(1, 1, 0, 0, 63, 0)) + byteArrayOf(1, 2, 3, 0xff.toByte(), 0xd9.toByte())

    fun webpChunk(type: String, data: ByteArray) = ascii(type) + le32(data.size) + data + if (data.size % 2 == 1) byteArrayOf(0) else ByteArray(0)

    fun webp(vararg extra: ByteArray): ByteArray {
        val body = ascii("WEBP") + webpChunk("VP8L", byteArrayOf(1, 2, 3, 4)) + extra.fold(ByteArray(0)) { a, b -> a + b }
        return ascii("RIFF") + le32(body.size) + body
    }

    val exifJpeg get() = jpeg(jpegSegment(0xe1, ascii("Exif\u0000\u0000MM\u0000*GPS")))
    val xmpJpeg get() = jpeg(jpegSegment(0xe1, ascii("http://ns.adobe.com/xap/1.0/\u0000<x:xmpmeta/>")))
    val exifPng get() = png(pngChunk("eXIf", byteArrayOf(0x4d, 0x4d, 0, 0x2a)))
    val exifWebp get() = webp(webpChunk("EXIF", byteArrayOf(0x4d, 0x4d, 0, 0x2a)))

    fun shot(n: Int = 0): Shot = Shot(png(padding = 3 + n), FeedbackShots.Type.Png)
}

class FeedbackShotsTest {

    @Test
    fun `the type is told from the bytes, never from a name`() {
        assertEquals(FeedbackShots.Type.Png, FeedbackShots.sniff(ShotFixtures.png()))
        assertEquals(FeedbackShots.Type.Jpeg, FeedbackShots.sniff(ShotFixtures.jpeg()))
        assertEquals(FeedbackShots.Type.Webp, FeedbackShots.sniff(ShotFixtures.webp()))
        for (other in listOf("GIF89a....", "<svg xmlns='x'/>", "MZ\u0090\u0000", "RIFF\u0004\u0000\u0000\u0000WAVE", "")) {
            assertNull(FeedbackShots.sniff(other.toByteArray(Charsets.ISO_8859_1)), other)
        }
    }

    @Test
    fun `a clean picture of each type passes and one with EXIF or XMP does not`() {
        for (clean in listOf(ShotFixtures.png(), ShotFixtures.jpeg(), ShotFixtures.webp())) assertNotNull(FeedbackShots.accept(clean))
        for (dirty in listOf(ShotFixtures.exifJpeg, ShotFixtures.xmpJpeg, ShotFixtures.exifPng, ShotFixtures.exifWebp)) {
            assertEquals(FeedbackShots.Refusal.HasMetadata, FeedbackShots.check(dirty))
            assertNull(FeedbackShots.accept(dirty))
        }
        // A comment or a text chunk is not location data.
        assertNull(FeedbackShots.check(ShotFixtures.jpeg(ShotFixtures.jpegSegment(0xfe, "a comment".toByteArray()))))
        assertNull(FeedbackShots.check(ShotFixtures.png(ShotFixtures.pngChunk("tEXt", "Title\u0000hi".toByteArray()))))
    }

    @Test
    fun `over two megabytes, not a picture, cut short and mis-built are each refused`() {
        val big = ShotFixtures.png(padding = FeedbackShots.MAX_BYTES)
        assertEquals(FeedbackShots.Refusal.TooLarge, FeedbackShots.check(big))
        val exact = ShotFixtures.png(padding = FeedbackShots.MAX_BYTES - ShotFixtures.png(padding = 0).size)
        assertEquals(FeedbackShots.MAX_BYTES, exact.size)
        assertNull(FeedbackShots.check(exact))
        assertEquals(FeedbackShots.Refusal.NotAnImage, FeedbackShots.check("hello".toByteArray()))
        assertEquals(FeedbackShots.Refusal.NotAnImage, FeedbackShots.check(ByteArray(0)))
        for (whole in listOf(ShotFixtures.png(), ShotFixtures.jpeg(), ShotFixtures.webp())) {
            // Every cut of a real file is either not a picture or still one that carries nothing; none throws.
            for (cut in whole.indices) FeedbackShots.check(whole.copyOf(cut))
        }
        // A PNG or WebP cut near its end is refused; a JPEG is judged by its headers (it is cut inside them here).
        assertEquals(FeedbackShots.Refusal.NotAnImage, FeedbackShots.check(ShotFixtures.png().let { it.copyOf(it.size - 3) }))
        assertEquals(FeedbackShots.Refusal.NotAnImage, FeedbackShots.check(ShotFixtures.webp().let { it.copyOf(it.size - 3) }))
        assertEquals(FeedbackShots.Refusal.NotAnImage, FeedbackShots.check(ShotFixtures.jpeg().copyOf(12)))
        // A chunk that claims four gigabytes.
        assertEquals(
            FeedbackShots.Refusal.NotAnImage,
            FeedbackShots.check(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, -1, -1, -1, -1, 73, 72, 68, 82, 1, 2, 3, 4)),
        )
    }

    @Test
    fun `garbage and random bytes never throw and are never accepted unless they are a picture`() {
        val random = Random(11)
        val heads = listOf(
            byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a),
            byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0xe1.toByte()),
            byteArrayOf(82, 73, 70, 70, 0, 0, 0, 0, 87, 69, 66, 80),
        )
        repeat(600) { i ->
            val junk = ByteArray(random.nextInt(0, 500)).also(random::nextBytes)
            val data = if (i % 2 == 0) heads[i % 3] + junk else junk
            FeedbackShots.check(data)
            FeedbackShots.sniff(data)?.let { FeedbackShots.inspect(data, it) }
        }
    }

    @Test
    fun `the ladder starts lossless for a screenshot and skips straight to jpeg for a photo, smaller each time`() {
        val screenshot = FeedbackShots.ladder(photo = false)
        assertEquals(FeedbackShots.Attempt(1920, FeedbackShots.Type.Png), screenshot.first())
        val photo = FeedbackShots.ladder(photo = true)
        assertEquals(FeedbackShots.Type.Jpeg, photo.first().format)
        assertTrue(photo.zipWithNext().all { (a, b) -> b.maxSide <= a.maxSide && (b.maxSide < a.maxSide || b.quality <= a.quality) })
        assertTrue(photo.all { it.maxSide <= FeedbackShots.MAX_SIDE })
    }

    @Test
    fun `fit takes the first attempt that is small enough and safe, and null when none is`() {
        val tried = mutableListOf<FeedbackShots.Attempt>()
        val got = FeedbackShots.fit(photo = false) { attempt ->
            tried += attempt
            // The PNG is too big, the first JPEG carries EXIF (a decoder that kept it), the second is clean.
            when (tried.size) {
                1 -> ShotFixtures.png(padding = FeedbackShots.MAX_BYTES)
                2 -> ShotFixtures.exifJpeg
                else -> ShotFixtures.jpeg()
            }
        }
        assertEquals(FeedbackShots.Type.Jpeg, got?.type)
        assertEquals(3, tried.size)
        assertNull(FeedbackShots.fit(photo = true) { ShotFixtures.png(padding = FeedbackShots.MAX_BYTES) })
        // An encoder that fails or throws out of memory is skipped, not fatal.
        val failing = FeedbackShots.fit(photo = true) { attempt -> if (attempt.quality == 90) throw OutOfMemoryError() else null }
        assertNull(failing)
    }

    @Test
    fun `sizes only shrink, keep their shape and are never zero`() {
        assertEquals(1920 to 1080, FeedbackShots.scaled(3840, 2160, 1920))
        assertEquals(1080 to 1920, FeedbackShots.scaled(2160, 3840, 1920))
        assertEquals(800 to 600, FeedbackShots.scaled(800, 600, 1920))
        assertEquals(1920 to 1, FeedbackShots.scaled(1_000_000, 500, 1920))
        assertEquals(1 to 1, FeedbackShots.scaled(0, -4, 1920))
        assertTrue(FeedbackShots.decodable(8000, 6000))
        assertTrue(!FeedbackShots.decodable(40_000, 40_000))
        assertTrue(!FeedbackShots.decodable(0, 100))
    }

    @Test
    fun `the file store keeps one draft's pictures, checks them again on read and ignores strangers`() = runTest {
        val dir = File.createTempFile("shots", "").also { it.delete() }
        try {
            val store = FileFeedbackShots(dir)
            val id = "0123456789abcdef0123456789abcdef"
            val other = "fedcba9876543210fedcba9876543210"
            val a = ShotFixtures.shot(0)
            val b = ShotFixtures.shot(1)
            store.write(id, listOf(a, b))
            assertEquals(listOf(a, b), store.read(id))
            assertEquals(emptyList(), store.read(other))
            // Another draft replaces the first: nothing of the old one stays on the disk.
            store.write(other, listOf(a))
            assertEquals(emptyList(), store.read(id))
            assertEquals(listOf("$other-1.shot"), dir.list()!!.toList())
            // A file that is not a picture (damaged, planted) is skipped, the good one beside it is kept.
            File(dir, "$other-2.shot").writeBytes("not a picture".toByteArray())
            File(dir, "$other-3.shot").writeBytes(ShotFixtures.exifJpeg)
            assertEquals(listOf(a), store.read(other))
            // A bad id never reaches a path.
            store.write("../../etc/passwd", listOf(a))
            assertEquals(emptyList(), store.read("../x"))
            store.clear()
            assertEquals(0, dir.list()!!.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `the memory store answers only for its own draft`() = runTest {
        val store = MemoryFeedbackShots()
        store.write("a".repeat(32), listOf(ShotFixtures.shot()))
        assertEquals(1, store.read("a".repeat(32)).size)
        assertEquals(0, store.read("b".repeat(32)).size)
        store.clear()
        assertEquals(0, store.read("a".repeat(32)).size)
    }

    @Test
    fun `the inbox address for a picture is built from the build's one address and refuses anything odd`() {
        val id = "0123456789abcdef0123456789abcdef"
        assertEquals("https://h.example/v1/feedback/image?id=$id&n=2", LogUpload.feedbackShotUrl("https://h.example/v1/report", id, 2))
        assertNull(LogUpload.feedbackShotUrl("", id, 1))
        assertNull(LogUpload.feedbackShotUrl("http://h.example/v1/report", id, 1))
        assertNull(LogUpload.feedbackShotUrl("https://h.example/v1/report", id, 0))
        assertNull(LogUpload.feedbackShotUrl("https://h.example/v1/report", id, 4))
        assertNull(LogUpload.feedbackShotUrl("https://h.example/v1/report", "../x", 1))
    }
}
