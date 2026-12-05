package com.tmplayer.data

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * RAR headers written by someone who wants the reader to loop, wrap a number round or read outside
 * its bytes: huge and endless variable length numbers, lengths bigger than the file, a zero
 * length, truncation in the middle of a number, and ten thousand headers. Each must end at once
 * with a verdict (never a crash, never Playable on lies) and never touch memory sized by a header.
 */
class RarHostileHeadersTest {

    private class Bytes(val data: ByteArray) : ZipSource {
        override val size get() = data.size.toLong()
        override suspend fun read(offset: Long, length: Int): ByteArray? {
            if (offset < 0 || offset > data.size) return null
            return data.copyOfRange(offset.toInt(), minOf(data.size.toLong(), offset + length).toInt())
        }
    }

    private val sig4 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00)
    private val sig5 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00)

    /** Nine bytes with every continue bit set: a number that never ends within what is read. */
    private val endless = ByteArray(9) { 0xFF.toByte() }

    /** The biggest number the reader accepts, 2^63 - 1, in nine bytes. */
    private val biggest = ByteArray(8) { 0xFF.toByte() } + byteArrayOf(0x7F)

    private fun vint(value: Long): ByteArray = RarFixtures.vint(value)

    private fun le32(v: Long) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())

    private fun raw5(type: Long, flags: Long, body: ByteArray, extra: ByteArray = ByteArray(0), dataSize: ByteArray? = null, data: ByteArray = ByteArray(0)): ByteArray {
        val header = vint(type) + vint(flags) +
            (if (flags and 1L != 0L) vint(extra.size.toLong()) else ByteArray(0)) +
            (if (flags and 2L != 0L) dataSize ?: vint(data.size.toLong()) else ByteArray(0)) +
            body + extra
        return le32(0) + vint(header.size.toLong()) + header + data
    }

    private fun fileBody5(name: String = "Release.mkv", unpacked: ByteArray = vint(1000), nameLength: ByteArray? = null): ByteArray {
        val n = name.toByteArray()
        return vint(4) + unpacked + vint(0) + le32(0) + vint(0) + vint(0) + (nameLength ?: vint(n.size.toLong())) + n
    }

    private fun main5() = raw5(1, 0, vint(0))

    private fun raw4(type: Int, flags: Int, size: Int, rest: ByteArray = ByteArray(0)): ByteArray {
        val base = byteArrayOf(0, 0, type.toByte(), flags.toByte(), (flags shr 8).toByte(), size.toByte(), (size shr 8).toByte())
        return base + rest
    }

    private fun file4(flags: Int, packed: Long, packedHigh: Long? = null, nameSize: Int = 11, name: String = "Release.mkv"): ByteArray {
        val large = packedHigh != null
        val f = flags or (if (large) 0x100 else 0) or 0x8000
        val size = 32 + (if (large) 8 else 0) + name.length
        val rest = le32(packed) + le32(1000) + byteArrayOf(0) + le32(0) + le32(0) + byteArrayOf(20, 0x30) +
            byteArrayOf(nameSize.toByte(), (nameSize shr 8).toByte()) + le32(0) +
            (if (large) le32(packedHigh!!) + le32(0) else ByteArray(0)) + name.toByteArray()
        return raw4(0x74, f, size, rest)
    }

    private fun main4() = raw4(0x73, 0, 13, ByteArray(6))

    private fun verdict(bytes: ByteArray): ZipVerdict {
        var out: ZipVerdict? = null
        val started = System.nanoTime()
        runBlocking { out = ZipArchive.inspect(Bytes(bytes)) }
        val millis = (System.nanoTime() - started) / 1_000_000
        assertTrue(millis < 3_000, "took $millis ms")
        return out!!
    }

    private fun assertNeverPlayable(bytes: ByteArray, label: String) {
        assertNotEquals(ZipVerdict.Kind.Playable, verdict(bytes).kind, label)
    }

    @Test
    fun `endless numbers where a header size is read end the walk`() {
        assertNeverPlayable(sig5 + ByteArray(4) + endless + ByteArray(40), "rar5 header size")
        assertNeverPlayable(sig5 + ByteArray(4) + biggest + ByteArray(40), "rar5 header size, the biggest")
        assertNeverPlayable(sig5 + ByteArray(200) { 0xFF.toByte() }, "rar5 all 0xFF")
        assertNeverPlayable(sig4 + ByteArray(200) { 0xFF.toByte() }, "rar4 all 0xFF")
    }

    @Test
    fun `endless numbers inside a rar5 file header end the walk`() {
        for ((label, body) in mapOf(
            "name length" to fileBody5(nameLength = endless),
            "name length the biggest" to fileBody5(nameLength = biggest),
            "unpacked size" to fileBody5(unpacked = endless),
            "all 0xFF body" to ByteArray(60) { 0xFF.toByte() },
        )) {
            assertNeverPlayable(sig5 + main5() + raw5(2, 2, body, data = ByteArray(50)), label)
        }
        // Type and flags as numbers that do not fit their size.
        assertNeverPlayable(sig5 + main5() + raw5(0x1_0000_0002L, 2, fileBody5(), data = ByteArray(50)), "type wrapping to a file")
        assertNeverPlayable(sig5 + main5() + raw5(0x1_0000_0005L, 0, vint(0)) + raw5(2, 2, fileBody5(), data = ByteArray(50)), "type wrapping to the end block")
    }

    @Test
    fun `a data size past the end or past 2 to the 63 neither wraps nor loops`() {
        for ((label, size) in mapOf("biggest" to biggest, "2^62" to vint(1L shl 62), "endless" to endless, "one past the end" to vint(51))) {
            val whole = sig5 + main5() + raw5(2, 2, fileBody5(), dataSize = size, data = ByteArray(50))
            assertNeverPlayable(whole, "data $label")
            // The same claim in a volume that goes on in the next one ends without a loop, and is not played.
            val split = sig5 + main5() + raw5(2, 2 or 0x10, fileBody5(), dataSize = size, data = ByteArray(50)) + raw5(2, 2, fileBody5("two.mkv"), data = ByteArray(5))
            assertNeverPlayable(split, "split data $label")
        }
    }

    @Test
    fun `extra area records with a huge, zero, too long or cut length end the walk`() {
        val cases = mapOf(
            "endless length" to endless + byteArrayOf(1, 0, 0),
            "biggest length" to biggest + byteArrayOf(1, 0, 0),
            "zero length" to byteArrayOf(0, 1, 0, 0),
            "length longer than the area" to byteArrayOf(0x7F, 2, 0, 0),
            "cut in the middle of a number" to byteArrayOf(0x80.toByte()),
            "length 1 forever" to ByteArray(300) { if (it % 2 == 0) 1 else 7 },
            "records that go nowhere" to ByteArray(2_000) { 0 },
            "a record of length 2^31" to vint(1L shl 31) + byteArrayOf(1, 0),
            "a record of length 2^32 + 1" to vint((1L shl 32) + 1) + byteArrayOf(1, 0),
        )
        for ((label, extra) in cases) {
            // The area itself is honest (its size is the bytes given); only the record inside lies. None is an encryption record.
            val archive = sig5 + main5() + raw5(2, 3, fileBody5(), extra = extra, data = ByteArray(50))
            val kind = verdict(archive).kind
            assertNotEquals(ZipVerdict.Kind.Encrypted, kind, label)
        }
    }

    @Test
    fun `an encryption record is still found among honest ones`() {
        val record = vint(7) + vint(1) + ByteArray(6)
        val before = vint(3) + vint(9) + ByteArray(2)
        val archive = sig5 + main5() + raw5(2, 3, fileBody5(), extra = before + record, data = ByteArray(50))
        assertEquals(ZipVerdict.Kind.Encrypted, verdict(archive).kind)
    }

    @Test
    fun `a header cut in the middle of a number or a field is unreadable`() {
        val whole = sig5 + main5() + raw5(2, 2, fileBody5(), data = ByteArray(50))
        for (cut in sig5.size until whole.size - 40) {
            val v = verdict(whole.copyOf(cut))
            assertNotEquals(ZipVerdict.Kind.Playable, v.kind, "cut at $cut")
        }
    }

    @Test
    fun `ten thousand headers end at the block cap`() {
        val tiny5 = raw5(3, 0, vint(0))
        val out5 = java.io.ByteArrayOutputStream().apply { write(sig5 + main5()); repeat(10_000) { write(tiny5) } }.toByteArray()
        assertEquals(ZipVerdict.Kind.TooLarge, verdict(out5).kind)
        val out4 = java.io.ByteArrayOutputStream().apply { write(sig4); write(main4()); repeat(10_000) { write(raw4(0x75, 0, 7)) } }.toByteArray()
        assertEquals(ZipVerdict.Kind.TooLarge, verdict(out4).kind)
    }

    @Test
    fun `rar4 sizes that wrap, overflow or stand still end the walk`() {
        // A packed size of 2^63 - 1 (LARGE) with and without a continued volume.
        assertNeverPlayable(sig4 + main4() + file4(0, 0xFFFFFFFFL, packedHigh = 0x7FFFFFFFL) + ByteArray(30), "huge packed")
        assertNeverPlayable(sig4 + main4() + file4(0x02, 0xFFFFFFFFL, packedHigh = 0x7FFFFFFFL) + ByteArray(30), "huge packed, continued")
        // High half with the top bit set is negative once joined: refused.
        assertNeverPlayable(sig4 + main4() + file4(0, 0, packedHigh = 0xFFFFFFFFL) + ByteArray(30), "negative packed")
        // A name longer than its header.
        assertNeverPlayable(sig4 + main4() + file4(0, 10, nameSize = 0xFFFF) + ByteArray(30), "name longer than the header")
        // A block that claims less than its own base, and one that claims more than the file.
        assertNeverPlayable(sig4 + main4() + raw4(0x74, 0, 0), "zero size")
        assertNeverPlayable(sig4 + main4() + raw4(0x74, 0, 6), "size under the base")
        assertNeverPlayable(sig4 + main4() + raw4(0x74, 0, 0xFFFF), "size past the end")
        // An unknown block with an added size of 2^32 - 1 moves to the end, once.
        assertNeverPlayable(sig4 + main4() + raw4(0x76, 0x8000, 11, le32(0xFFFFFFFFL)) + raw4(0x76, 0x8000, 11, le32(0xFFFFFFFFL)), "added size")
    }
}
