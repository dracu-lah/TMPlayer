package com.tmplayer.data

import com.tmplayer.data.RarFixtures.Entry
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A video stored in a RAR (version 4 and 5): found from the block headers, played in place, never trusted. */
class RarArchiveTest {

    private class Bytes(val data: ByteArray) : ZipSource {
        override val size get() = data.size.toLong()
        override suspend fun read(offset: Long, length: Int): ByteArray? {
            if (offset < 0 || offset > data.size) return null
            return data.copyOfRange(offset.toInt(), minOf(data.size.toLong(), offset + length).toInt())
        }
    }

    private fun payload(size: Int, seed: Int = 1) = Random(seed).nextBytes(size)

    private val builders: Map<String, (Array<out Entry>, Boolean) -> ByteArray> = mapOf(
        "RAR 4" to { entries, locked -> RarFixtures.rar4(*entries, headersLocked = locked) },
        "RAR 5" to { entries, locked -> RarFixtures.rar5(*entries, headersLocked = locked) },
    )

    private fun each(check: (String, (Array<out Entry>, Boolean) -> ByteArray) -> Unit) = builders.forEach { (name, build) -> check(name, build) }

    @Test
    fun `a stored video plays out of the archive, its bytes where the headers say`() = each { version, build ->
        runBlocking {
            val video = payload(200_000)
            val archive = build(arrayOf(Entry("Release.1080p.mkv", video), Entry("info.nfo", payload(30, 2))), false)
            val source = Bytes(archive)
            val verdict = ZipArchive.inspect(source)
            assertEquals(ZipVerdict.Kind.Playable, verdict.kind, version)
            assertTrue(verdict.rar, version)
            val entry = assertNotNull(verdict.entry)
            assertEquals("Release.1080p.mkv", entry.name)
            val start = assertNotNull(ZipArchive.dataOffset(source, entry), version)
            assertEquals(RarFixtures.indexOf(archive, video.copyOf(64)).toLong(), start, version)
            assertContentEquals(video, archive.copyOfRange(start.toInt(), start.toInt() + video.size), version)
            assertEquals(video.size.toLong(), entry.uncompressedSize)
        }
    }

    @Test
    fun `the largest stored video is the one played`() = each { version, build ->
        runBlocking {
            val big = payload(90_000, 3)
            val archive = build(arrayOf(Entry("Sample/sample.mkv", payload(5_000, 4)), Entry("Show.S01E02.mkv", big), Entry("readme.txt", payload(10, 5))), false)
            val verdict = ZipArchive.inspect(Bytes(archive))
            assertEquals("Show.S01E02.mkv", verdict.entry?.name, version)
            assertEquals(ZipVerdict.Kind.Playable, verdict.kind, version)
        }
    }

    @Test
    fun `a compressed video says it needs unpacking`() = each { version, build ->
        runBlocking {
            val archive = build(arrayOf(Entry("Release.mkv", payload(10_000), unpacked = 80_000, method = 3)), false)
            val verdict = ZipArchive.inspect(Bytes(archive))
            assertEquals(ZipVerdict.Kind.Compressed, verdict.kind, version)
            assertEquals(com.tmplayer.i18n.L.playerRarCompressed, verdict.reason, version)
            assertFalse(verdict.retryable)
        }
    }

    @Test
    fun `a locked video or locked headers say a password is needed`() = each { version, build ->
        runBlocking {
            val locked = build(arrayOf(Entry("Release.mkv", payload(4_000), encrypted = true)), false)
            assertEquals(ZipVerdict.Kind.Encrypted, ZipArchive.inspect(Bytes(locked)).kind, version)
            assertEquals(com.tmplayer.i18n.L.playerRarEncrypted, ZipArchive.inspect(Bytes(locked)).reason, version)
            val hidden = build(arrayOf(Entry("Release.mkv", payload(4_000))), true)
            assertEquals(ZipVerdict.Kind.Encrypted, ZipArchive.inspect(Bytes(hidden)).kind, version)
        }
    }

    @Test
    fun `a video cut over volumes plays its first part alone, and a later part is named`() = each { version, build ->
        runBlocking {
            val first = build(arrayOf(Entry("Release.mkv", payload(5_000), unpacked = 50_000, splitAfter = true)), false)
            val verdict = ZipArchive.inspect(Bytes(first))
            assertEquals(ZipVerdict.Kind.Playable, verdict.kind, version)
            assertEquals(com.tmplayer.i18n.L.playerRarPartMissing(2), verdict.notice, version)
            val later = build(arrayOf(Entry("Release.mkv", payload(5_000), unpacked = 50_000, splitBefore = true, splitAfter = true)), false)
            assertEquals(ZipVerdict.Kind.Volumes, ZipArchive.inspect(Bytes(later)).kind, version)
            assertEquals(com.tmplayer.i18n.L.playerRarFirstMissing, ZipArchive.inspect(Bytes(later)).reason, version)
        }
    }

    @Test
    fun `a small stored sample beside a large compressed video is not what plays`() = each { version, build ->
        runBlocking {
            val archive = build(
                arrayOf(Entry("Sample/sample.mkv", payload(3_000, 4)), Entry("Release.2160p.mkv", payload(9_000, 5), unpacked = 400_000, method = 3)),
                false,
            )
            val verdict = ZipArchive.inspect(Bytes(archive))
            assertEquals(ZipVerdict.Kind.Compressed, verdict.kind, version)
            assertEquals("Release.2160p.mkv", verdict.entry?.name, version)
        }
    }

    @Test
    fun `an archive with no video, or a directory only, has none`() = each { version, build ->
        runBlocking {
            val archive = build(arrayOf(Entry("docs/", ByteArray(0), directory = true), Entry("docs/readme.txt", payload(100))), false)
            assertEquals(ZipVerdict.Kind.NoVideo, ZipArchive.inspect(Bytes(archive)).kind, version)
            assertEquals(com.tmplayer.i18n.L.playerRarNoVideo, ZipArchive.inspect(Bytes(archive)).reason, version)
        }
    }

    @Test
    fun `a comment block and a missing end block do not hide the video`() = runBlocking {
        val video = payload(3_000)
        val withComment = RarFixtures.rar4(Entry("a.mkv", video), comment = true)
        assertEquals(ZipVerdict.Kind.Playable, ZipArchive.inspect(Bytes(withComment)).kind)
        val noEnd = RarFixtures.rar4(Entry("a.mkv", video), end = false)
        assertEquals(ZipVerdict.Kind.Playable, ZipArchive.inspect(Bytes(noEnd)).kind)
        val noEnd5 = RarFixtures.rar5(Entry("a.mkv", video), end = false)
        assertEquals(ZipVerdict.Kind.Playable, ZipArchive.inspect(Bytes(noEnd5)).kind)
    }

    @Test
    fun `a raw byte cut archive plays once its pieces are joined`() = each { version, build ->
        runBlocking {
            val video = payload(120_000, 7)
            val archive = build(arrayOf(Entry("Release.2160p.mkv", video)), false)
            // Three pieces of unequal length put back together are the same bytes.
            val joined = archive.copyOfRange(0, 40_000) + archive.copyOfRange(40_000, 100_000) + archive.copyOfRange(100_000, archive.size)
            val source = Bytes(joined)
            val entry = assertNotNull(ZipArchive.inspect(source).entry, version)
            val start = assertNotNull(ZipArchive.dataOffset(source, entry), version).toInt()
            assertContentEquals(video, joined.copyOfRange(start, start + video.size), version)
        }
    }

    @Test
    fun `an archive cut short or lying about its sizes is unreadable, never a crash`() = each { version, build ->
        runBlocking {
            val archive = build(arrayOf(Entry("Release.mkv", payload(20_000))), false)
            for (cut in listOf(0, 3, 7, 8, 9, 20, 40, 70, 100, 10_000, archive.size - 30)) {
                val verdict = ZipArchive.inspect(Bytes(archive.copyOf(cut.coerceAtMost(archive.size))))
                assertTrue(verdict.kind != ZipVerdict.Kind.Playable || cut >= archive.size - 30, "$version cut at $cut")
            }
            // A size field that claims more than the archive holds.
            val lying = archive.copyOf()
            val nameAt = RarFixtures.indexOf(lying, "Release.mkv".toByteArray())
            for (offset in 0 until 12) lying[nameAt - 1 - offset] = 0x7F
            val verdict = ZipArchive.inspect(Bytes(lying))
            assertTrue(verdict.kind != ZipVerdict.Kind.Playable, version)
        }
    }

    @Test
    fun `a stream that fails to read is unreadable and can be retried`() = runBlocking {
        val archive = RarFixtures.rar4(Entry("a.mkv", payload(100)))
        val failing = object : ZipSource {
            override val size = archive.size.toLong()
            override suspend fun read(offset: Long, length: Int): ByteArray? = if (offset == 0L) archive.copyOf(8) else null
        }
        val verdict = ZipArchive.inspect(failing)
        assertEquals(ZipVerdict.Kind.Unreadable, verdict.kind)
        assertTrue(verdict.rar)
        assertTrue(verdict.retryable)
    }

    @Test
    fun `too many blocks are named and left unopened`() = runBlocking {
        val many = Array(RarArchive.MAX_BLOCKS + 5) { Entry("f$it.txt", ByteArray(1)) }
        assertEquals(ZipVerdict.Kind.TooLarge, ZipArchive.inspect(Bytes(RarFixtures.rar4(*many))).kind)
        assertEquals(ZipVerdict.Kind.TooLarge, ZipArchive.inspect(Bytes(RarFixtures.rar5(*many))).kind)
    }

    @Test
    fun `signatures are told apart and an ordinary zip is still a zip`() = runBlocking {
        assertEquals(4, RarArchive.versionOf(RarFixtures.rar4()))
        assertEquals(5, RarArchive.versionOf(RarFixtures.rar5()))
        assertEquals(0, RarArchive.versionOf(byteArrayOf(0x50, 0x4B, 3, 4, 0, 0, 0, 0)))
        assertEquals(0, RarArchive.versionOf(ByteArray(0)))
        assertFalse(RarArchive.looksLikeRar(byteArrayOf(0x52, 0x61, 0x72)))
        assertNull(RarArchive.entries(Bytes(payload(500))))
        val entries = assertNotNull(RarArchive.entries(Bytes(RarFixtures.rar5(Entry("a.mkv", payload(10))))))
        assertEquals(listOf("a.mkv"), entries.map { it.name })
    }

    @Test
    fun `the names of a RAR in a chat are told apart`() {
        // A whole RAR, one cut as raw bytes or a set's volume is opened by the player; old style volumes are not.
        assertNull(Archives.blockedOnOpen("Release.1080p.rar"))
        assertNull(Archives.blockedOnOpen("Release.1080p.rar.001"))
        assertNull(Archives.blockedOnOpen("Release.1080p.part1.rar"))
        assertNotNull(Archives.blockedOnOpen("Release.1080p.r00"))
        assertNotNull(Archives.blockedOnOpen("Release.1080p.7z"))
        assertTrue(MediaText.looksLikeVideoArchive("Night.Train.2019.1080p.BluRay.rar", 2_000L * 1024 * 1024))
        assertTrue(MediaText.looksLikeVideoArchive("Night.Train.2019.1080p.BluRay.part1.rar", 2_000L * 1024 * 1024))
        assertFalse(MediaText.looksLikeVideoArchive("holiday-photos.rar", 2_000L * 1024 * 1024))
        assertFalse(MediaText.looksLikeVideoArchive("Night.Train.2019.1080p.BluRay.rar", 3_000_000L))
        assertEquals(2, SplitPieces.pieceOf("Night.Train.2019.1080p.rar.002")?.number)
        assertNull(SplitPieces.pieceOf("Night.Train.2019.rar.part001"))
        assertNull(SplitPieces.pieceOf("Night.Train.2019.7z.001"))
        // A video-sized whole RAR and a release-named set are video rows; an old style volume keeps its reason.
        assertFalse(Archives.worthListing("Night.Train.2019.1080p.BluRay.rar", 2_000L * 1024 * 1024))
        assertFalse(Archives.worthListing("Night.Train.2019.1080p.BluRay.part1.rar", 2_000L * 1024 * 1024))
        assertTrue(Archives.worthListing("Night.Train.2019.1080p.BluRay.r00", 2_000L * 1024 * 1024))
    }
}
