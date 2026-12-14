package com.tmplayer.player

import com.tmplayer.data.AccountStamp
import com.tmplayer.data.Accounts
import com.tmplayer.data.Profile
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import kotlin.random.Random

class StreamIndexTest {

    private lateinit var dir: File

    @Before
    fun setUp() {
        Accounts.resetForTest(null)
        dir = Files.createTempDirectory("tm-stream-index").toFile()
        StreamIndex.cacheDir = dir
        StreamIndex.clearAllCached()
    }

    @After
    fun tearDown() {
        StreamIndex.clearAllCached()
        StreamIndex.cacheDir = null
        Accounts.resetForTest(null)
        dir.deleteRecursively()
    }

    private fun ByteArrayOutputStream.bytes(vararg values: Int) = values.forEach { write(it) }

    /** An EBML element: [id] as written, a 1-to-4 byte VInt size, then [body]. */
    private fun element(id: IntArray, body: ByteArray): ByteArray = ByteArrayOutputStream().apply {
        id.forEach { write(it) }
        val len = body.size
        when {
            len < 0x7F -> write(0x80 or len)
            len < 0x3FFF -> {
                write(0x40 or (len shr 8))
                write(len and 0xFF)
            }
            else -> {
                write(0x10 or (len shr 24))
                write((len shr 16) and 0xFF)
                write((len shr 8) and 0xFF)
                write(len and 0xFF)
            }
        }
        write(body)
    }.toByteArray()

    private fun uint(value: Long, bytes: Int) = ByteArray(bytes) { i -> (value shr (8 * (bytes - 1 - i))).toByte() }

    /** A Matroska head whose SeekHead says the Cues are at [cuesInSegment] inside the Segment. */
    private fun matroska(cuesInSegment: Long, tagsInSegment: Long? = null, padTo: Int = 4096): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(element(intArrayOf(0x1A, 0x45, 0xDF, 0xA3), byteArrayOf(0x42, 0x82.toByte(), 0x84.toByte(), 0x77, 0x65, 0x62, 0x6D)))
        out.bytes(0x18, 0x53, 0x80, 0x67, 0x01, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF)
        val seekInfo = element(intArrayOf(0x15, 0x49, 0xA9, 0x66), ByteArray(4))
        val seekCues = element(
            intArrayOf(0x4D, 0xBB),
            element(intArrayOf(0x53, 0xAB), byteArrayOf(0x1C, 0x53, 0xBB.toByte(), 0x6B)) +
                element(intArrayOf(0x53, 0xAC), uint(cuesInSegment, 4)),
        )
        val seekInfoEntry = element(
            intArrayOf(0x4D, 0xBB),
            element(intArrayOf(0x53, 0xAB), byteArrayOf(0x15, 0x49, 0xA9.toByte(), 0x66)) +
                element(intArrayOf(0x53, 0xAC), uint(200, 2)),
        )
        val seekTagsEntry = if (tagsInSegment != null) {
            element(
                intArrayOf(0x4D, 0xBB),
                element(intArrayOf(0x53, 0xAB), byteArrayOf(0x12, 0x54, 0xC3.toByte(), 0x67)) +
                    element(intArrayOf(0x53, 0xAC), uint(tagsInSegment, 4)),
            )
        } else {
            ByteArray(0)
        }
        out.write(element(intArrayOf(0x11, 0x4D, 0x9B, 0x74), seekInfoEntry + seekTagsEntry + seekCues))
        out.write(seekInfo)
        while (out.size() < padTo) out.write(0)
        return out.toByteArray()
    }

    private fun buildCuesElement(points: List<Pair<Long, Long>>): ByteArray {
        val body = ByteArrayOutputStream()
        for ((timeMs, clusterPos) in points) {
            val point = element(intArrayOf(0xB3), uint(timeMs, 4)) +
                element(intArrayOf(0xB7), element(intArrayOf(0xF1), uint(clusterPos, 4)))
            body.write(element(intArrayOf(0xBB), point))
        }
        return element(intArrayOf(0x1C, 0x53, 0xBB, 0x6B), body.toByteArray())
    }

    @Test
    fun `an mkv's cues are right-sized to 512 KiB or bounded by following seek head element`() {
        val segmentStart = 12 + 12
        assertEquals(512L * 1024, StreamIndex.CUES_BYTES)
        val unbound = StreamIndex.locate(matroska(cuesInSegment = 900_000_000), size = 1_000_000_000)
        assertEquals(segmentStart + 900_000_000L, unbound?.start)
        assertEquals(StreamIndex.CUES_BYTES, unbound?.length)

        // When Tags follows Cues in SeekHead at +42,000 bytes, exact Cues span (42,000) is used.
        val bounded = StreamIndex.locate(
            matroska(cuesInSegment = 900_000_000, tagsInSegment = 900_042_000),
            size = 1_000_000_000,
        )
        assertEquals(segmentStart + 900_000_000L, bounded?.start)
        assertEquals(42_000L, bounded?.length)

        // Exact EBML Cues element length is also read off the Cues element header itself.
        val cues = buildCuesElement(listOf(0L to 4096L, 5_000L to 2_000_000L, 10_000L to 4_500_000L))
        assertEquals(cues.size.toLong(), StreamIndex.cuesElementLength(cues))
        assertEquals(cues.size.toLong(), StreamIndex.exactIndexLength(cues))
    }

    @Test
    fun `cues near the end are cut at the end of the file`() {
        val size = 900_100_000L
        val found = StreamIndex.locate(matroska(cuesInSegment = 900_000_000), size)
        assertEquals(size, found?.end)
    }

    @Test
    fun `cues inside the head need nothing more`() {
        assertNull(StreamIndex.locate(matroska(cuesInSegment = 100), size = 1_000_000_000))
    }

    private fun box(type: String, size: Long, body: Int = 0): ByteArray = ByteArrayOutputStream().apply {
        write(uint(size, 4))
        write(type.toByteArray(Charsets.ISO_8859_1))
        write(ByteArray(body))
    }.toByteArray()

    @Test
    fun `an mp4 with trailing moov caps initial fetch at 1 MiB and fits smaller trailing moov`() {
        assertEquals(1024L * 1024, StreamIndex.MOOV_BYTES)
        val ftyp = box("ftyp", 24, 16)
        val mdatSize = 700_000_000L
        val head = ftyp + box("mdat", mdatSize) + ByteArray(4000)

        val largeTail = StreamIndex.locate(head, size = 24 + mdatSize + 3_000_000)
        assertEquals(24 + mdatSize, largeTail?.start)
        assertEquals(StreamIndex.MOOV_BYTES, largeTail?.length)

        val smallTail = StreamIndex.locate(head, size = 24 + mdatSize + 400_000)
        assertEquals(24 + mdatSize, smallTail?.start)
        assertEquals(400_000L, smallTail?.length)

        val moovHeader = box("moov", 380_000, 16)
        assertEquals(380_000L, StreamIndex.mp4BoxLength(moovHeader, "moov"))
    }

    @Test
    fun `a fast start mp4 needs nothing more`() {
        val head = box("ftyp", 24, 16) + box("moov", 2000, 1992) + box("mdat", 700_000_000) + ByteArray(1000)
        assertNull(StreamIndex.locate(head, size = 700_100_000))
    }

    @Test
    fun `a 64 bit mdat size is read and capped to 1 MiB initial moov fetch`() {
        val ftyp = box("ftyp", 24, 16)
        val large = 5_000_000_000L
        val mdat = ByteArrayOutputStream().apply {
            write(uint(1, 4))
            write("mdat".toByteArray(Charsets.ISO_8859_1))
            write(uint(large, 8))
        }.toByteArray()
        val found = StreamIndex.locate(ftyp + mdat + ByteArray(4000), size = 24 + large + 5_000_000)
        assertEquals(24 + large, found?.start)
        assertEquals(StreamIndex.MOOV_BYTES, found?.length)
    }

    @Test
    fun `anything else is left alone`() {
        assertNull(StreamIndex.locate(ByteArray(4096) { 0x47 }, size = 10_000_000))
        assertNull(StreamIndex.locate(ByteArray(4), size = 10_000_000))
    }

    @Test
    fun `persisted compact index round-trips cue offsets per account and bounds folder to 500 LRU files`() {
        val segmentStart = 24L
        val cuesInSeg = 900_000_000L
        val fileSize = 901_000_000L
        val head = matroska(cuesInSegment = cuesInSeg)
        val cues = buildCuesElement(
            listOf(
                0L to 5_000L,
                30_000L to 25_000_000L,
                60_000L to 50_000_000L,
                120_000L to 110_000_000L,
            ),
        )
        val range = StreamIndex.Range(segmentStart + cuesInSeg, segmentStart + cuesInSeg + cues.size)
        val entry = StreamIndex.extractEntry(head, cues, range, fileSize)
        assertNotNull(entry)
        assertEquals(segmentStart + 50_000_000L, entry!!.offsetAt(75_000L))
        assertEquals(segmentStart + 110_000_000L, entry.offsetAt(180_000L))

        StreamIndex.saveCached("AQADuniqueVideo01", entry)
        val loaded = StreamIndex.loadCached("AQADuniqueVideo01", fileSize)
        assertNotNull(loaded)
        assertEquals(range, loaded!!.indexRange)
        assertEquals(segmentStart + 50_000_000L, loaded.offsetAt(75_000L))
        // Size mismatch invalidates lookup.
        assertNull(StreamIndex.loadCached("AQADuniqueVideo01", fileSize + 1))

        // Per-account isolation: switching profiles cannot see the first profile's entry, and
        // writes into `stream-index-<folder>`.
        val book = Accounts.open(dir)
        book.update { current ->
            val p2 = Profile(id = "p2", folder = "acct2")
            current.copy(profiles = current.profiles + p2, activeId = "p2")
        }
        assertNull(StreamIndex.loadCached("AQADuniqueVideo01", fileSize))
        StreamIndex.saveCached("AQADuniqueVideo02", entry)
        assertTrue(File(dir, "stream-index-acct2").isDirectory)
        assertNotNull(StreamIndex.loadCached("AQADuniqueVideo02", fileSize))

        runBlocking { Accounts.purge("acct2") }
        assertNull(StreamIndex.loadCached("AQADuniqueVideo02", fileSize))

        // Switch back to adopted profile, clear its folder, and verify exact 500-file LRU bound.
        book.update { it.copy(activeId = it.profiles.first().id) }
        StreamIndex.clearCached(null)
        val folder = File(dir, "stream-index")
        val baseTime = 1_700_000_000_000L
        for (i in 0 until 505) {
            val key = "AQADlruKey_%04d".format(i)
            StreamIndex.saveCached(key, entry)
            val f = File(folder, com.tmplayer.data.HomeThumbs.fileName(key) + ".idx")
            if (f.isFile) f.setLastModified(baseTime + i * 1000L)
        }
        // Keys 0000..0004 were evicted during writes 500..504; touch 0005 (oldest surviving) and add 5 more.
        val key0File = File(folder, com.tmplayer.data.HomeThumbs.fileName("AQADlruKey_0000") + ".idx")
        val key5File = File(folder, com.tmplayer.data.HomeThumbs.fileName("AQADlruKey_0005") + ".idx")
        assertTrue(key5File.isFile)
        assertFalse(key0File.isFile)
        key5File.setLastModified(baseTime + 999_000L)

        for (i in 505 until 510) {
            val key = "AQADlruKey_%04d".format(i)
            StreamIndex.saveCached(key, entry)
            val f = File(folder, com.tmplayer.data.HomeThumbs.fileName(key) + ".idx")
            if (f.isFile) f.setLastModified(baseTime + i * 1000L)
        }
        val remaining = folder.listFiles()!!.filter { it.name.endsWith(".idx") }
        assertEquals(StreamIndex.MAX_CACHED_FILES, remaining.size)
        assertTrue("touched entry 0005 survives LRU eviction", key5File.isFile)
        val key6File = File(folder, com.tmplayer.data.HomeThumbs.fileName("AQADlruKey_0006") + ".idx")
        assertFalse("untouched oldest entry 0006 was evicted", key6File.isFile)
    }

    @Test
    fun `corrupt truncated oversized and random disk index files never throw and are cleaned up`() {
        val folder = File(dir, "stream-index").apply { mkdirs() }
        val rng = Random(20261214)

        val valid = StreamIndex.Entry(
            fileSize = 500_000_000L,
            indexRange = StreamIndex.Range(499_000_000L, 499_050_000L),
            complete = true,
            cueTimesMs = longArrayOf(0L, 10_000L, 20_000L),
            cueOffsets = longArrayOf(1024L, 5_000_000L, 12_000_000L),
        )
        val encoded = StreamIndex.encodeEntry(valid)
        assertNotNull(StreamIndex.decodeEntry(encoded))

        val corruptBlobs = buildList {
            add(ByteArray(0))
            add(ByteArray(10) { 0xFF.toByte() })
            add(encoded.copyOf(33)) // truncated header
            add(encoded.copyOf(encoded.size - 3)) // truncated cue record
            add(encoded + byteArrayOf(1)) // trailing garbage byte
            add(encoded.copyOf().also { it[0] = 0 }) // wrong magic
            add(encoded.copyOf().also { it[4] = 99 }) // wrong version
            add(encoded.copyOf().also { it[5] = 0x7F }) // invalid flags
            // Out-of-bounds byte offset >= fileSize
            add(
                StreamIndex.encodeEntry(
                    StreamIndex.Entry(1000L, null, true, longArrayOf(0L), longArrayOf(5000L)),
                ),
            )
            // Non-monotonic timestamps forged directly in binary
            add(
                StreamIndex.encodeEntry(
                    StreamIndex.Entry(500_000_000L, null, true, longArrayOf(5_000L, 6_000L), longArrayOf(100L, 200L)),
                ).also {
                    it[34 + 12] = 0
                    it[34 + 13] = 0
                    it[34 + 14] = 0
                    it[34 + 15] = 1
                },
            )
            repeat(50) {
                add(rng.nextBytes(rng.nextInt(1, 512)))
            }
        }

        for ((idx, blob) in corruptBlobs.withIndex()) {
            assertNull("blob $idx should fail decode", StreamIndex.decodeEntry(blob))
            val key = "AQADcorrupt_%03d".format(idx)
            val diskFile = File(folder, com.tmplayer.data.HomeThumbs.fileName(key) + ".idx")
            diskFile.writeBytes(blob)
            assertNull(StreamIndex.loadCached(key, 500_000_000L))
            assertFalse("corrupt file $idx should be deleted on read", diskFile.exists())
        }

        // Oversized file on disk (> MAX_ENTRY_BYTES) is rejected and deleted without reading whole.
        val hugeKey = "AQADoversizedFile"
        val hugeFile = File(folder, com.tmplayer.data.HomeThumbs.fileName(hugeKey) + ".idx")
        hugeFile.writeBytes(ByteArray(100_000) { 0x54 })
        assertNull(StreamIndex.loadCached(hugeKey, 500_000_000L))
        assertFalse(hugeFile.exists())

        // Unsafe keys and stale AccountStamp are rejected cleanly.
        for (badKey in listOf(null, "", "../escape", "a/b/c", "x\u0000y")) {
            StreamIndex.saveCached(badKey, valid)
            assertNull(StreamIndex.loadCached(badKey, valid.fileSize))
        }
        val stale = AccountStamp(Accounts.stamp.generation + 99, "stale")
        StreamIndex.saveCached("AQADstaleWrite", valid, stale)
        assertNull(StreamIndex.loadCached("AQADstaleWrite", valid.fileSize))
    }
}
