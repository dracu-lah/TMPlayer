package com.tmplayer.data

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a joined set's first bytes say: a video plays raw whatever its name, an archive opens as one. */
class ArchiveSniffTest {
    private val ebml = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 0x9F.toByte()) + ByteArray(100)
    private val mp4 = byteArrayOf(0, 0, 0, 0x20) + "ftypisom".encodeToByteArray() + ByteArray(100)
    private val ts = ByteArray(ArchiveSniff.HEAD_BYTES).also { it[0] = 0x47; it[188] = 0x47 }
    private val zip = byteArrayOf(0x50, 0x4B, 3, 4, 0, 0, 0, 0, 9)
    private val rar = "Rar!".encodeToByteArray() + byteArrayOf(0x1A, 7, 1, 0)

    @Test fun `EBML, ftyp and transport stream heads are video`() {
        assertTrue(ArchiveSniff.videoHead(ebml))
        assertTrue(ArchiveSniff.videoHead(mp4))
        assertTrue(ArchiveSniff.videoHead(ts))
    }

    @Test fun `PK and Rar heads are archives, not video`() {
        assertFalse(ArchiveSniff.videoHead(zip))
        assertFalse(ArchiveSniff.videoHead(rar))
        assertEquals(ArchiveSniff.Kind.Zip, ArchiveSniff.kind(zip))
        assertEquals(ArchiveSniff.Kind.Rar5, ArchiveSniff.kind(rar))
    }

    @Test fun `garbage and heads of 0 to 3 bytes are neither`() {
        for (size in 0..3) {
            val head = ByteArray(size) { 0x1A }
            assertFalse(ArchiveSniff.videoHead(head))
            assertNull(ArchiveSniff.kind(head))
        }
        val noise = Random(5).nextBytes(4096).also { it[0] = 0; it[4] = 0 }
        assertFalse(ArchiveSniff.videoHead(noise))
        assertNull(ArchiveSniff.kind(noise))
        assertFalse(ArchiveSniff.videoHead(ByteArray(188) { 0x47 }), "a sync byte with no second packet is not a transport stream")
    }

    @Test fun `a video head plays raw even when the name says ZIP, and the name or an archive head otherwise opens one`() {
        assertFalse(ArchiveSniff.archiveOrRaw(nameIsArchive = true, head = ebml))
        assertFalse(ArchiveSniff.archiveOrRaw(nameIsArchive = true, head = mp4))
        assertFalse(ArchiveSniff.archiveOrRaw(nameIsArchive = true, head = ts))
        assertTrue(ArchiveSniff.archiveOrRaw(nameIsArchive = true, head = zip))
        assertTrue(ArchiveSniff.archiveOrRaw(nameIsArchive = false, head = zip))
        assertTrue(ArchiveSniff.archiveOrRaw(nameIsArchive = false, head = rar))
        // A name that says ZIP over bytes that say nothing stays on the archive path (unreadable, not a video to try).
        assertTrue(ArchiveSniff.archiveOrRaw(nameIsArchive = true, head = ByteArray(0)))
        assertFalse(ArchiveSniff.archiveOrRaw(nameIsArchive = false, head = ByteArray(0)))
    }
}
