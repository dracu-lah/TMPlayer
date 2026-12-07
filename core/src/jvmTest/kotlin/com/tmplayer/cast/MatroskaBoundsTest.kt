package com.tmplayer.cast

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.zip.Deflater
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Crafted EBML sizes in a cast MKV (2026-12-07, audit L3): a size that truncates to a negative
 * Int, one near 2 GB, one past the file's end and a zlib frame that inflates past the cap each end
 * in an IOException, never in NegativeArraySizeException or OutOfMemoryError.
 */
class MatroskaBoundsTest {

    private fun id(v: Long): ByteArray {
        val n = when {
            v < 0x100 -> 1
            v < 0x10000 -> 2
            v < 0x1000000 -> 3
            else -> 4
        }
        return ByteArray(n) { i -> (v shr (8 * (n - 1 - i))).toByte() }
    }

    /** An 8-byte EBML size: any value up to 2^56 - 2, whatever the body really holds. */
    private fun size(v: Long): ByteArray = ByteBuffer.allocate(8).putLong(v or (1L shl 56)).array()

    private fun el(id: Long, vararg body: ByteArray): ByteArray {
        val b = body.fold(ByteArray(0)) { a, x -> a + x }
        return id(id) + size(b.size.toLong()) + b
    }

    /** An element that claims [claimed] bytes and holds [body]. */
    private fun lying(id: Long, claimed: Long, body: ByteArray = ByteArray(8)): ByteArray = id(id) + size(claimed) + body

    private fun uint(id: Long, v: Long) = el(id, ByteBuffer.allocate(8).putLong(v).array())
    private fun str(id: Long, s: String) = el(id, s.toByteArray())

    private fun file(trackBody: List<ByteArray>, cluster: ByteArray = el(Matroska.CLUSTER, uint(Matroska.TIMECODE, 0))): ByteArray {
        val ebml = el(Matroska.EBML, str(Matroska.DOC_TYPE, "matroska"))
        val info = el(Matroska.INFO, uint(Matroska.TIMECODE_SCALE, 1_000_000))
        val tracks = el(Matroska.TRACKS, el(Matroska.TRACK_ENTRY, *trackBody.toTypedArray()))
        return ebml + el(Matroska.SEGMENT, info, tracks, cluster)
    }

    private val audio = listOf(uint(Matroska.TRACK_NUMBER, 1), uint(Matroska.TRACK_TYPE, 2), str(Matroska.CODEC_ID, "A_AAC"))

    /** [bytes], then zeros up to [length]: a file that claims to be far bigger than the test holds. */
    private class PaddedSource(private val bytes: ByteArray, override val length: Long = bytes.size.toLong()) : CastSource {
        override fun open(position: Long): CastReader = object : CastReader {
            var at = position
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (at >= this@PaddedSource.length) return -1
                val n = minOf(length.toLong(), this@PaddedSource.length - at).toInt()
                for (i in 0 until n) buffer[offset + i] = if (at + i < bytes.size) bytes[(at + i).toInt()] else 0
                at += n
                return n
            }
            override fun close() = Unit
        }
    }

    private fun header(bytes: ByteArray, length: Long = bytes.size.toLong()) = Matroska.header(CastCursor(PaddedSource(bytes, length)))

    @Test
    fun `a codec private whose size truncates to a negative int is refused`() {
        val bytes = file(audio + listOf(lying(Matroska.CODEC_PRIVATE, (1L shl 32) - 5)))
        assertFailsWith<IOException> { header(bytes, 8L shl 30) }
    }

    @Test
    fun `a codec private near 2 GB is refused before it is allocated`() {
        val bytes = file(audio + listOf(lying(Matroska.CODEC_PRIVATE, 0x7FFF_FF00L)))
        // Inside a file that claims 8 GB, so only the cap stops it.
        assertFailsWith<IOException> { header(bytes, 8L shl 30) }
        // And past the end of a file that is only what it holds.
        assertFailsWith<IOException> { header(bytes) }
    }

    @Test
    fun `a huge string and an unknown-size uint are refused`() {
        assertFailsWith<IOException> { header(file(listOf(uint(Matroska.TRACK_NUMBER, 1), lying(Matroska.CODEC_ID, 0x4000_0000L))), 8L shl 30) }
        // A size of all ones is "unknown", which no number can have.
        val unknownUint = id(Matroska.TRACK_NUMBER) + byteArrayOf(0xFF.toByte()) + ByteArray(8)
        assertFailsWith<IOException> { header(file(listOf(unknownUint) + audio)) }
    }

    @Test
    fun `a block near 2 GB is refused`() {
        val cluster = el(Matroska.CLUSTER, uint(Matroska.TIMECODE, 0), lying(Matroska.SIMPLE_BLOCK, 0x7000_0000L, byteArrayOf(0x81.toByte(), 0, 0, 0x80.toByte())))
        val bytes = file(audio, cluster)
        val c = CastCursor(PaddedSource(bytes, 8L shl 30))
        val h = Matroska.header(c)
        assertFailsWith<IOException> { Matroska.Frames(c, h, h.firstCluster, setOf(1)).next() }
    }

    @Test
    fun `a zlib frame that inflates past the cap is refused`() {
        val deflater = Deflater(9)
        deflater.setInput(ByteArray(Matroska.MAX_INFLATED + 1024 * 1024))
        deflater.finish()
        val packed = ByteArrayOutputStream().also { out ->
            val buf = ByteArray(64 * 1024)
            while (!deflater.finished()) out.write(buf, 0, deflater.deflate(buf))
        }.toByteArray()
        deflater.end()
        assertTrue(packed.size < 256 * 1024, "the bomb is small: ${packed.size}")
        val zlib = el(
            Matroska.CONTENT_ENCODINGS,
            el(Matroska.CONTENT_ENCODING, el(Matroska.CONTENT_COMPRESSION, uint(Matroska.CONTENT_COMP_ALGO, 0))),
        )
        val block = byteArrayOf(0x81.toByte(), 0, 0, 0x80.toByte()) + packed
        val cluster = el(Matroska.CLUSTER, uint(Matroska.TIMECODE, 0), el(Matroska.SIMPLE_BLOCK, block))
        val bytes = file(audio + listOf(zlib), cluster)
        val c = CastCursor(PaddedSource(bytes))
        val h = Matroska.header(c)
        assertEquals(true, h.tracks.single().zlib)
        assertFailsWith<IOException> { Matroska.Frames(c, h, h.firstCluster, setOf(1)).next() }
    }

    private fun zlib(size: Int): ByteArray {
        val deflater = Deflater(9)
        deflater.setInput(ByteArray(size))
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (!deflater.finished()) out.write(buf, 0, deflater.deflate(buf))
        deflater.end()
        return out.toByteArray()
    }

    /** A zlib track's file whose one block laces [count] copies of [frame] at a fixed size. */
    private fun lacedZlib(frame: ByteArray, count: Int): ByteArray {
        val encodings = el(
            Matroska.CONTENT_ENCODINGS,
            el(Matroska.CONTENT_ENCODING, el(Matroska.CONTENT_COMPRESSION, uint(Matroska.CONTENT_COMP_ALGO, 0))),
        )
        val head = byteArrayOf(0x81.toByte(), 0, 0, (0x80 or 0x04).toByte(), (count - 1).toByte())
        val block = (0 until count).fold(head) { a, _ -> a + frame }
        val cluster = el(Matroska.CLUSTER, uint(Matroska.TIMECODE, 0), el(Matroska.SIMPLE_BLOCK, block))
        return file(audio + listOf(encodings), cluster)
    }

    @Test
    fun `a laced block of zlib frames that add up past the block cap is refused`() {
        // Each frame alone is under the per-frame cap; four of them pass the block's.
        val each = Matroska.MAX_BLOCK_BYTES / 3
        assertTrue(each < Matroska.MAX_INFLATED)
        val c = CastCursor(PaddedSource(lacedZlib(zlib(each), 4)))
        val h = Matroska.header(c)
        // The third frame's inflate is given only what is left of the block's budget, so it stops
        // there: the block never holds more than MAX_BLOCK_BYTES.
        val failure = assertFailsWith<IOException> { Matroska.Frames(c, h, h.firstCluster, setOf(1)).next() }
        assertTrue(failure.message.orEmpty().contains("past"), failure.message)
    }

    @Test
    fun `an honest laced block of zlib frames still reads`() {
        val c = CastCursor(PaddedSource(lacedZlib(zlib(1000), 3)))
        val h = Matroska.header(c)
        val frames = Matroska.Frames(c, h, h.firstCluster, setOf(1))
        val read = generateSequence { frames.next() }.toList()
        assertEquals(3, read.size)
        assertTrue(read.all { it.data.size == 1000 })
    }

    @Test
    fun `lacing sizes that point past the block are refused`() {
        // EBML lacing, two frames, the first claiming far more than the block holds.
        val block = byteArrayOf(0x81.toByte(), 0, 0, (0x80 or 0x06).toByte(), 1, 0x1F, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()) + ByteArray(4)
        val cluster = el(Matroska.CLUSTER, uint(Matroska.TIMECODE, 0), el(Matroska.SIMPLE_BLOCK, block))
        val bytes = file(audio, cluster)
        val c = CastCursor(PaddedSource(bytes))
        val h = Matroska.header(c)
        assertFailsWith<IOException> { Matroska.Frames(c, h, h.firstCluster, setOf(1)).next() }
    }
}
