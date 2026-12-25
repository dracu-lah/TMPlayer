package com.tmplayer.data

import java.io.ByteArrayOutputStream

/**
 * RAR archives written byte by byte from the published block layouts, for the tests of
 * [RarArchive]: version 4 (`Rar!\u001a\u0007\u0000`) and version 5 (`Rar!\u001a\u0007\u0001\u0000`). Header checksums are
 * left zero, as the reader does not use them (the player only needs where the bytes are).
 */
object RarFixtures {

    /** One file in a fixture: [packed] is what sits in the archive, [unpacked] the size it unpacks to. */
    class Entry(
        val name: String,
        val packed: ByteArray,
        val unpacked: Long = packed.size.toLong(),
        /** 0 is store; anything else is a compression method. */
        val method: Int = 0,
        val encrypted: Boolean = false,
        val splitBefore: Boolean = false,
        val splitAfter: Boolean = false,
        val directory: Boolean = false,
    )

    fun rar4(vararg entries: Entry, headersLocked: Boolean = false, comment: Boolean = false, end: Boolean = true): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00))
        // Main header: base 7 bytes + reserved 2 + reserved 4.
        val mainFlags = if (headersLocked) 0x0080 else 0
        out.write(base4(0x73, mainFlags, 13))
        out.write(ByteArray(6))
        if (comment) {
            // A comment block (type 0x75) with data after it: 7 base + 4 data size, then the data.
            out.write(base4(0x75, 0x8000, 11))
            out.write(le32(5))
            out.write(ByteArray(5))
        }
        for (e in entries) {
            val name = e.name.toByteArray()
            val size = 32 + name.size
            var flags = 0x8000
            if (e.splitBefore) flags = flags or 0x01
            if (e.splitAfter) flags = flags or 0x02
            if (e.encrypted) flags = flags or 0x04
            if (e.directory) flags = flags or 0xE0
            out.write(base4(0x74, flags, size))
            out.write(le32(e.packed.size.toLong()))
            out.write(le32(e.unpacked))
            out.write(byteArrayOf(0)) // host OS
            out.write(le32(0)) // crc
            out.write(le32(0)) // time
            out.write(byteArrayOf(29)) // version needed
            out.write(byteArrayOf((0x30 + e.method).toByte()))
            out.write(le16(name.size))
            out.write(le32(0)) // attributes
            out.write(name)
            out.write(e.packed)
        }
        if (end) out.write(base4(0x7B, 0x4000, 7))
        return out.toByteArray()
    }

    fun rar5(vararg entries: Entry, headersLocked: Boolean = false, end: Boolean = true, volume: Long? = null): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00))
        if (headersLocked) {
            out.write(block5(4, 0, ByteArray(0), vint(0) + ByteArray(16)))
            return out.toByteArray()
        }
        out.write(block5(1, 0, ByteArray(0), if (volume == null) vint(0) else vint(3) + vint(volume)))
        for (e in entries) {
            var flags = 0x2L // a data area
            if (e.encrypted) flags = flags or 0x1L // an extra area
            if (e.splitBefore) flags = flags or 0x8L
            if (e.splitAfter) flags = flags or 0x10L
            val name = e.name.toByteArray()
            var fileFlags = 0x4L // a checksum
            if (e.directory) fileFlags = fileFlags or 0x1L
            val body = ByteArrayOutputStream()
            body.write(vint(fileFlags))
            body.write(vint(e.unpacked))
            body.write(vint(0)) // attributes
            body.write(le32(0)) // checksum
            body.write(vint(e.method.toLong() shl 7)) // compression information
            body.write(vint(0)) // host OS
            body.write(vint(name.size.toLong()))
            body.write(name)
            val extra = if (e.encrypted) {
                // One record: size, type 1 (file encryption), a few bytes of its data.
                val record = vint(1) + ByteArray(6)
                vint(record.size.toLong()) + record
            } else {
                ByteArray(0)
            }
            out.write(block5(2, flags, e.packed, body.toByteArray(), extra))
        }
        if (end) out.write(block5(5, 0, ByteArray(0), vint(0)))
        return out.toByteArray()
    }

    /** The offset of [needle] in [haystack], or -1: where a fixture's data sits. */
    fun indexOf(haystack: ByteArray, needle: ByteArray): Int {
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) if (haystack[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }

    private fun base4(type: Int, flags: Int, size: Int): ByteArray =
        byteArrayOf(0, 0, type.toByte()) + le16(flags) + le16(size)

    /**
     * A RAR 5 block: checksum, the size of the rest as a vint, then type, flags, [extra] size when
     * there is an extra area, data size when there is data, the [body], the [extra] area; the
     * [data] follows the header.
     */
    private fun block5(type: Int, flags: Long, data: ByteArray, body: ByteArray, extra: ByteArray = ByteArray(0)): ByteArray {
        val header = ByteArrayOutputStream()
        header.write(vint(type.toLong()))
        header.write(vint(flags))
        if (flags and 0x1L != 0L) header.write(vint(extra.size.toLong()))
        if (flags and 0x2L != 0L) header.write(vint(data.size.toLong()))
        header.write(body)
        header.write(extra)
        val bytes = header.toByteArray()
        return le32(0) + vint(bytes.size.toLong()) + bytes + data
    }

    fun vint(value: Long): ByteArray {
        val out = ByteArrayOutputStream()
        var v = value
        while (true) {
            val low = (v and 0x7F).toInt()
            v = v ushr 7
            if (v == 0L) {
                out.write(low)
                break
            }
            out.write(low or 0x80)
        }
        return out.toByteArray()
    }

    private fun le16(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte())
    private fun le32(v: Long) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())
}
