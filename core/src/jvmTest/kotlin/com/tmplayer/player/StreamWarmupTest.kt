package com.tmplayer.player

import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.Accounts
import com.tmplayer.data.MediaItem
import com.tmplayer.data.Profile
import dev.g000sha256.tdl.dto.File as TdFile
import dev.g000sha256.tdl.dto.LocalFile
import dev.g000sha256.tdl.dto.RemoteFile
import dev.g000sha256.tdl.dto.UpdateFile
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList

class StreamWarmupTest {

    private lateinit var dir: File

    @Before
    fun setUp() {
        Accounts.resetForTest(null)
        StreamWarmup.resetForTest()
        HotSliceCache.clear()
        dir = Files.createTempDirectory("tm-stream-warmup").toFile()
        StreamIndex.cacheDir = dir
        StreamIndex.clearAllCached()
    }

    @After
    fun tearDown() {
        StreamWarmup.resetForTest()
        HotSliceCache.clear()
        StreamIndex.clearAllCached()
        StreamIndex.cacheDir = null
        Accounts.resetForTest(null)
        dir.deleteRecursively()
    }

    private data class DownloadAsk(val fileId: Int, val priority: Int, val offset: Long, val limit: Long)

    private class FakeEntry(
        val fileId: Int,
        val diskFile: File,
        val size: Long,
        val remoteId: String,
        val uniqueId: String,
        val completed: Boolean = false,
    ) {
        val present = ArrayList<StreamIndex.Range>()
        var downloadOffset = 0L
        var downloadedPrefix = if (completed) size else 0L
        var active = false

        @Synchronized
        fun markDownloaded(offset: Long, length: Long) {
            val end = minOf(size, offset + length)
            if (end > offset) {
                present.add(StreamIndex.Range(offset, end))
                present.sortBy { it.start }
                val merged = ArrayList<StreamIndex.Range>()
                for (r in present) {
                    val last = merged.lastOrNull()
                    if (last != null && r.start <= last.end) {
                        merged[merged.lastIndex] = StreamIndex.Range(last.start, maxOf(last.end, r.end))
                    } else {
                        merged.add(r)
                    }
                }
                present.clear()
                present.addAll(merged)
            }
            downloadOffset = offset
            downloadedPrefix = prefixAt(offset)
        }

        @Synchronized
        fun prefixAt(offset: Long): Long {
            if (completed) return (size - offset).coerceAtLeast(0L)
            val hit = present.firstOrNull { offset >= it.start && offset < it.end } ?: return 0L
            return hit.end - offset
        }

        @Synchronized
        fun toTdFile(): TdFile = TdFile(
            id = fileId,
            size = size,
            expectedSize = size,
            local = LocalFile(
                path = diskFile.path,
                canBeDownloaded = true,
                canBeDeleted = true,
                isDownloadingActive = active,
                isDownloadingCompleted = completed,
                downloadOffset = downloadOffset,
                downloadedPrefixSize = downloadedPrefix,
                downloadedSize = if (completed) size else present.sumOf { it.length },
            ),
            remote = RemoteFile(
                id = remoteId,
                uniqueId = uniqueId,
                isUploadingActive = false,
                isUploadingCompleted = true,
                uploadedSize = size,
            ),
        )
    }

    private class FakeTdCalls : TdFileCalls {
        private val updates = MutableSharedFlow<UpdateFile>(extraBufferCapacity = 64)
        override val fileUpdates: Flow<UpdateFile> = updates
        val files = HashMap<Int, FakeEntry>()
        val downloads = CopyOnWriteArrayList<DownloadAsk>()
        val cancels = CopyOnWriteArrayList<Int>()
        val deletes = CopyOnWriteArrayList<Int>()
        @Volatile var cancelNextDownload = false

        override suspend fun getFile(fileId: Int): TdCallResult<TdFile> {
            val entry = files[fileId] ?: return TdCallResult.Failure(404, "Not found")
            return TdCallResult.Ok(entry.toTdFile())
        }

        override suspend fun getFileDownloadedPrefixSize(fileId: Int, offset: Long): Long =
            files[fileId]?.prefixAt(offset) ?: 0L

        override suspend fun downloadFile(
            fileId: Int,
            priority: Int,
            offset: Long,
            limit: Long,
            synchronous: Boolean,
        ): TdCallResult<TdFile> {
            downloads.add(DownloadAsk(fileId, priority, offset, limit))
            if (cancelNextDownload) {
                cancelNextDownload = false
                throw CancellationException("warm-up cancelled")
            }
            val entry = files[fileId] ?: return TdCallResult.Failure(404, "Not found")
            if (limit > 0L) {
                entry.active = false
                entry.markDownloaded(offset, limit)
            } else {
                entry.active = true
                // Simulate initial streaming chunk landing from [offset].
                entry.markDownloaded(offset, minOf(256L * 1024, entry.size - offset))
            }
            val snap = entry.toTdFile()
            updates.tryEmit(UpdateFile(snap))
            return TdCallResult.Ok(snap)
        }

        override suspend fun cancelDownloadFile(fileId: Int, onlyIfPending: Boolean) {
            cancels.add(fileId)
            files[fileId]?.active = false
        }

        override suspend fun deleteFile(fileId: Int) {
            deletes.add(fileId)
        }
    }

    private fun remoteIdForDc(dc: Int): String {
        val packed = byteArrayOf(5, 0, 3, dc.toByte(), 0, 3, 2, 2)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(packed)
    }

    private fun ebmlElement(id: IntArray, body: ByteArray): ByteArray = ByteArrayOutputStream().apply {
        id.forEach { write(it) }
        val len = body.size
        if (len < 0x7F) {
            write(0x80 or len)
        } else {
            write(0x40 or (len shr 8))
            write(len and 0xFF)
        }
        write(body)
    }.toByteArray()

    private fun uint(value: Long, bytes: Int) = ByteArray(bytes) { i -> (value shr (8 * (bytes - 1 - i))).toByte() }

    private fun writeMkvDiskFile(name: String, totalSize: Long, cuesOffsetInSeg: Long): Pair<File, ByteArray> {
        val segmentStart = 24L
        val cuesAbs = segmentStart + cuesOffsetInSeg
        val cues = ebmlElement(
            intArrayOf(0x1C, 0x53, 0xBB, 0x6B),
            ebmlElement(
                intArrayOf(0xBB),
                ebmlElement(intArrayOf(0xB3), uint(0L, 2)) +
                    ebmlElement(intArrayOf(0xB7), ebmlElement(intArrayOf(0xF1), uint(4096L, 4))),
            ) + ebmlElement(
                intArrayOf(0xBB),
                ebmlElement(intArrayOf(0xB3), uint(60_000L, 4)) +
                    ebmlElement(intArrayOf(0xB7), ebmlElement(intArrayOf(0xF1), uint(1_200_000L, 4))),
            ),
        )
        val tagsOffsetInSeg = cuesOffsetInSeg + cues.size.coerceAtLeast(32)
        val headOut = ByteArrayOutputStream()
        headOut.write(ebmlElement(intArrayOf(0x1A, 0x45, 0xDF, 0xA3), byteArrayOf(0x42, 0x82.toByte(), 0x84.toByte(), 0x77, 0x65, 0x62, 0x6D)))
        intArrayOf(0x18, 0x53, 0x80, 0x67, 0x01, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF).forEach(headOut::write)
        val seekCues = ebmlElement(
            intArrayOf(0x4D, 0xBB),
            ebmlElement(intArrayOf(0x53, 0xAB), byteArrayOf(0x1C, 0x53, 0xBB.toByte(), 0x6B)) +
                ebmlElement(intArrayOf(0x53, 0xAC), uint(cuesOffsetInSeg, 4)),
        )
        val seekTags = ebmlElement(
            intArrayOf(0x4D, 0xBB),
            ebmlElement(intArrayOf(0x53, 0xAB), byteArrayOf(0x12, 0x54, 0xC3.toByte(), 0x67)) +
                ebmlElement(intArrayOf(0x53, 0xAC), uint(tagsOffsetInSeg, 4)),
        )
        headOut.write(ebmlElement(intArrayOf(0x11, 0x4D, 0x9B, 0x74), seekCues + seekTags))
        val headBytes = headOut.toByteArray()

        val f = File(dir, name)
        RandomAccessFile(f, "rw").use { raf ->
            raf.setLength(totalSize)
            raf.seek(0L)
            raf.write(headBytes)
            raf.seek(cuesAbs)
            raf.write(cues)
        }
        return f to cues
    }

    private fun item(
        id: Int,
        fileName: String = "Video.$id.mkv",
        size: Long = 4L * 1024 * 1024,
        pieces: List<MediaItem> = emptyList(),
    ) = MediaItem(
        chatId = 10L,
        messageId = id.toLong(),
        fileId = id,
        title = fileName,
        sizeBytes = size,
        durationSec = 120,
        mimeType = "video/x-matroska",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = 1_700_000_000,
        fileName = fileName,
        pieces = pieces,
    )

    @Test
    fun `warm fetches 512 KiB head plus exact EBML Cues length into HotSliceCache and persists index`() = runBlocking {
        val fake = FakeTdCalls()
        val totalSize = 4L * 1024 * 1024
        val cuesInSeg = 3_500_000L
        val (disk, cues) = writeMkvDiskFile("ep1.mkv", totalSize, cuesInSeg)
        fake.files[11] = FakeEntry(11, disk, totalSize, remoteIdForDc(2), "AQADmkvUnique11")

        StreamWarmup.sessionProvider = { _, _ -> fake }
        StreamWarmup.allowed = { true }
        // Low storage keeps warm-up to head + index without the 20 s keepGoing sleep.
        StreamWarmup.lowStorage = { true }

        StreamWarmup.warm(item(11, size = totalSize))
        StreamWarmup.awaitIdleForTest()

        assertEquals(2, fake.downloads.size)
        // 1) 512 KiB head (down from 1 MiB)
        assertEquals(0L, fake.downloads[0].offset)
        assertEquals(512L * 1024, fake.downloads[0].limit)
        // 2) Exact Cues span bounded by SeekHead (well under 512 KiB, down from 3 MiB)
        assertEquals(24L + cuesInSeg, fake.downloads[1].offset)
        assertTrue("expected exact Cues fetch <= 64 KiB, got ${fake.downloads[1].limit}", fake.downloads[1].limit in cues.size.toLong()..64L * 1024)

        // Both head and Cues are immediately available in HotSliceCache.
        val stamp = Accounts.stamp
        assertEquals(512L * 1024, HotSliceCache.availableAt(stamp, 11, 0L))
        assertTrue(HotSliceCache.availableAt(stamp, 11, 24L + cuesInSeg) >= cues.size.toLong())

        // Compact container index was persisted on disk under remoteUniqueId for 0-RTT resumes.
        val cached = StreamIndex.loadCached("AQADmkvUnique11", totalSize, stamp)
        assertNotNull(cached)
        assertEquals(24L + 1_200_000L, cached!!.offsetAt(65_000L))
    }

    /** A warm-up of a 64 MB file, run until its stretch ahead is asked for. */
    private suspend fun warmAhead(id: Int): FakeTdCalls {
        val fake = FakeTdCalls()
        val total = 64L * 1024 * 1024
        val disk = File(dir, "ahead$id.mp4").apply { RandomAccessFile(this, "rw").use { it.setLength(total) } }
        fake.files[id] = FakeEntry(id, disk, total, remoteIdForDc(2), "AQADaheadUnique$id")
        StreamWarmup.sessionProvider = { _, _ -> fake }
        StreamWarmup.allowed = { true }
        StreamWarmup.lowStorage = { false }
        StreamWarmup.warm(item(id, size = total))
        val deadline = System.currentTimeMillis() + 3_000L
        while (fake.downloads.none { it.offset == 512L * 1024 } && System.currentTimeMillis() < deadline) delay(15L)
        return fake
    }

    @Test
    fun `a warm-up asks for a bounded stretch ahead and leaving the page cancels it`() = runBlocking {
        val fake = warmAhead(31)
        val stretch = fake.downloads.single { it.offset == 512L * 1024 }
        assertTrue("limit ${stretch.limit}", stretch.limit in 4L * 1024 * 1024..16L * 1024 * 1024)
        assertTrue(StreamWarmup.aheadOnly(31))
        StreamWarmup.leaveGraceMs = 10L
        StreamWarmup.leave(item(31, size = 64L * 1024 * 1024))
        withTimeout(3_000) { while (31 !in fake.cancels) delay(10L) }
        assertFalse(StreamWarmup.aheadOnly(31))
    }

    @Test
    fun `a player's claim keeps the download when the page is left`() = runBlocking {
        val fake = warmAhead(32)
        StreamWarmup.leaveGraceMs = 200L
        StreamWarmup.leave(item(32, size = 64L * 1024 * 1024))
        StreamWarmup.claim(32)
        StreamWarmup.awaitIdleForTest()
        delay(300L)
        assertFalse(32 in fake.cancels)
        StreamWarmup.release(32)
    }

    @Test
    fun `warmMediaDcs sends one 4 KiB ping per unseen DC and honours metered Save Data Low Storage and profile switch`() = runBlocking {
        val fake = FakeTdCalls()
        val dummyFile = File(dir, "dc.bin").apply { writeBytes(ByteArray(16 * 1024)) }
        // File 1 on DC 2 already has 8 KiB on disk, so warmMediaDcs skips it and pings File 2 on DC 2!
        fake.files[1] = FakeEntry(1, dummyFile, 2_000_000L, remoteIdForDc(2), "AQADdc2Cached").apply {
            markDownloaded(0L, 8192L)
        }
        fake.files[2] = FakeEntry(2, dummyFile, 2_000_000L, remoteIdForDc(2), "AQADdc2Fresh")
        fake.files[3] = FakeEntry(3, dummyFile, 2_000_000L, remoteIdForDc(4), "AQADdc4Fresh")
        fake.files[4] = FakeEntry(4, dummyFile, 2_000_000L, remoteIdForDc(4), "AQADdc4Dup")

        StreamWarmup.sessionProvider = { _, _ -> fake }
        StreamWarmup.allowed = { true }
        StreamWarmup.lowStorage = { false }

        // Metered network suppresses DC pre-warming.
        StreamWarmup.unmetered = { false }
        StreamWarmup.warmMediaDcsForItems(listOf(item(2, size = 2_000_000L)), delayMs = 10L)
        StreamWarmup.awaitIdleForTest()
        assertEquals(0, fake.downloads.size)

        // Low storage mode suppresses DC pre-warming.
        StreamWarmup.unmetered = { true }
        StreamWarmup.lowStorage = { true }
        StreamWarmup.warmMediaDcsForItems(listOf(item(2, size = 2_000_000L)), delayMs = 10L)
        StreamWarmup.awaitIdleForTest()
        assertEquals(0, fake.downloads.size)

        // Unmetered + normal storage: pings DC 2 (via file 2, skipping cached file 1) and DC 4 (once, via file 3).
        StreamWarmup.lowStorage = { false }
        StreamWarmup.warmMediaDcsForItems(
            listOf(
                item(1, size = 2_000_000L),
                item(2, size = 2_000_000L),
                item(3, size = 2_000_000L),
                item(4, size = 2_000_000L),
            ),
            delayMs = 20L,
        )
        StreamWarmup.awaitIdleForTest()
        assertEquals(2, fake.downloads.size)
        assertEquals(2, fake.downloads[0].fileId)
        assertEquals(StreamWarmup.DC_PING_BYTES, fake.downloads[0].limit)
        assertEquals(3, fake.downloads[1].fileId)
        assertEquals(StreamWarmup.DC_PING_BYTES, fake.downloads[1].limit)

        // Calling again with the same DCs does zero extra pings.
        StreamWarmup.warmMediaDcsForItems(listOf(item(2, size = 2_000_000L), item(4, size = 2_000_000L)), delayMs = 10L)
        StreamWarmup.awaitIdleForTest()
        assertEquals(2, fake.downloads.size)

        // A pending 1.5 s DC warm-up scheduled right before a profile switch is cancelled on switch!
        fake.files[5] = FakeEntry(5, dummyFile, 2_000_000L, remoteIdForDc(5), "AQADdc5Switch")
        StreamWarmup.warmMediaDcsForItems(listOf(item(5, size = 2_000_000L)), delayMs = 250L)
        delay(30L)
        val book = Accounts.open(dir)
        book.update { current ->
            val p2 = Profile(id = "p2", folder = "p2dir")
            current.copy(profiles = current.profiles + p2, activeId = "p2")
        }
        delay(300L)
        assertEquals("profile switch must cancel in-flight DC warm-up", 2, fake.downloads.size)
    }

    @Test
    fun `nothing is asked for before the download queue is read`() = runBlocking {
        val fake = FakeTdCalls()
        val dummyFile = File(dir, "dc.bin").apply { writeBytes(ByteArray(16 * 1024)) }
        fake.files[2] = FakeEntry(2, dummyFile, 2_000_000L, remoteIdForDc(2), "AQADdc2Fresh")
        StreamWarmup.sessionProvider = { _, _ -> fake }
        StreamWarmup.allowed = { true }
        StreamWarmup.queueRead = { false }

        StreamWarmup.warmMediaDcsForItems(listOf(item(2, size = 2_000_000L)), delayMs = 10L)
        StreamWarmup.warm(2, 2_000_000L)
        StreamWarmup.awaitIdleForTest()
        delay(3_500L)

        assertEquals(0, fake.downloads.size)
    }

    @Test
    fun `a queued video under another file id is not warmed`() = runBlocking {
        val fake = FakeTdCalls()
        val dummyFile = File(dir, "dc.bin").apply { writeBytes(ByteArray(16 * 1024)) }
        fake.files[2] = FakeEntry(2, dummyFile, 2_000_000L, remoteIdForDc(2), "AQADdc2Fresh")
        StreamWarmup.sessionProvider = { _, _ -> fake }
        StreamWarmup.allowed = { true }
        val wanted = item(2, size = 2_000_000L)
        val row = DownloadRequest(
            fileId = 99, title = "v", sizeBytes = 1, chatId = wanted.chatId, messageId = wanted.messageId,
            chatTitle = "c", durationSec = 1, mimeType = "video/mp4", fileName = "v.mp4",
        )
        OfflineDownloads.note(OfflineDownloads.Progress(row, 0, 1, OfflineDownloads.Stage.Paused))
        try {
            StreamWarmup.warmMediaDcsForItems(listOf(wanted), delayMs = 10L)
            StreamWarmup.awaitIdleForTest()
            assertEquals(0, fake.downloads.size)
        } finally {
            OfflineDownloads.forget(99)
        }
    }

    @Test
    fun `a cancelled ping leaves its data center to be warmed again`() = runBlocking {
        val fake = FakeTdCalls()
        val dummyFile = File(dir, "dc.bin").apply { writeBytes(ByteArray(16 * 1024)) }
        fake.files[2] = FakeEntry(2, dummyFile, 2_000_000L, remoteIdForDc(2), "AQADdc2Fresh")
        StreamWarmup.sessionProvider = { _, _ -> fake }
        StreamWarmup.allowed = { true }
        StreamWarmup.lowStorage = { false }
        StreamWarmup.unmetered = { true }
        fake.cancelNextDownload = true
        StreamWarmup.warmMediaDcsForItems(listOf(item(2, size = 2_000_000L)), delayMs = 0L)
        StreamWarmup.awaitIdleForTest()
        StreamWarmup.warmMediaDcsForItems(listOf(item(2, size = 2_000_000L)), delayMs = 0L)
        StreamWarmup.awaitIdleForTest()
        assertEquals(2, fake.downloads.size)
    }

    @Test
    fun `archives warm piece 0 head and ZIP or split tail into HotSliceCache`() = runBlocking {
        val fake = FakeTdCalls()
        val size = 3L * 1024 * 1024
        val zipDisk = File(dir, "movie.zip").apply {
            RandomAccessFile(this, "rw").use { it.setLength(size) }
        }
        fake.files[21] = FakeEntry(21, zipDisk, size, remoteIdForDc(2), "AQADzipSingle21")
        fake.files[31] = FakeEntry(31, zipDisk, size, remoteIdForDc(2), "AQADzipPart1")
        fake.files[32] = FakeEntry(32, zipDisk, size, remoteIdForDc(2), "AQADzipPart2")

        StreamWarmup.sessionProvider = { _, _ -> fake }
        StreamWarmup.allowed = { true }
        StreamWarmup.lowStorage = { true }

        // 1) Lone .zip warms 512 KiB head + 512 KiB tail.
        StreamWarmup.warm(item(21, fileName = "Show.S01E01.mkv.zip", size = size))
        StreamWarmup.awaitIdleForTest()
        assertEquals(2, fake.downloads.size)
        assertEquals(0L, fake.downloads[0].offset)
        assertEquals(512L * 1024, fake.downloads[0].limit)
        assertEquals(size - 512L * 1024, fake.downloads[1].offset)
        assertEquals(512L * 1024, fake.downloads[1].limit)
        assertEquals(512L * 1024, HotSliceCache.availableAt(Accounts.stamp, 21, size - 512L * 1024))

        // 2) Split .zip.001 + .zip.002 warms piece 0 head (file 31) and last piece tail (file 32).
        fake.downloads.clear()
        val p1 = item(31, fileName = "Movie.zip.001", size = size)
        val p2 = item(32, fileName = "Movie.zip.002", size = size)
        val joined = item(31, fileName = "Movie.zip.001", size = size * 2, pieces = listOf(p1, p2))
        StreamWarmup.warm(joined)
        StreamWarmup.awaitIdleForTest()
        val byId = fake.downloads.associateBy { it.fileId }
        assertEquals(0L, byId[31]?.offset)
        assertEquals(512L * 1024, byId[31]?.limit)
        assertEquals(size - 512L * 1024, byId[32]?.offset)
        assertEquals(512L * 1024, byId[32]?.limit)
    }

    @Test
    fun `persisted remoteUniqueId index enables 0-RTT resume mapping and warmDetail resolves copyToPlay`() = runBlocking {
        val fake = FakeTdCalls()
        val size = 800L * 1024 * 1024
        val disk = File(dir, "faststart.mp4").apply {
            RandomAccessFile(this, "rw").use { raf ->
                raf.setLength(2 * 1024 * 1024)
                // Write a fast-start MP4 header whose moov box claims 2 MiB (past the 512 KiB head).
                val ftyp = ByteArrayOutputStream().apply {
                    write(uint(24, 4))
                    write("ftyp".toByteArray(Charsets.ISO_8859_1))
                    write(ByteArray(16))
                }.toByteArray()
                val moovHead = ByteArrayOutputStream().apply {
                    write(uint(2L * 1024 * 1024, 4))
                    write("moov".toByteArray(Charsets.ISO_8859_1))
                }.toByteArray()
                raf.write(ftyp + moovHead)
            }
        }
        val uniqueId = "AQADfastStartResume99"
        // Pre-seed persisted container index under remoteUniqueId, as a prior session wrote it.
        StreamIndex.saveCached(
            uniqueId,
            StreamIndex.Entry(
                fileSize = size,
                indexRange = null,
                complete = true,
                cueTimesMs = longArrayOf(0L, 60_000L, 120_000L),
                cueOffsets = longArrayOf(3_000_000L, 250_000_000L, 500_000_000L),
            ),
        )
        // Head (512 KiB) is already on disk; without persisted cueOffsets, resumeFrom would have
        // had to fetch [512 KiB, 2 MiB) of moov before aiming the stream!
        fake.files[99] = FakeEntry(99, disk, size, remoteIdForDc(2), uniqueId).apply {
            markDownloaded(0L, 512L * 1024)
        }

        StreamWarmup.sessionProvider = { _, _ -> fake }
        StreamWarmup.allowed = { true }
        StreamWarmup.lowStorage = { false }

        val copyA = item(98, fileName = "Film.720p.mp4", size = 400_000_000L)
        val copyB = item(99, fileName = "Film.1080p.mp4", size = size)
        val folded = copyA.copy(versions = listOf(copyA, copyB))

        // Wire detailWarmer to resolve copyB (simulating SettingsStore.copyToPlay) and resume at 75 s.
        StreamWarmup.detailWarmer = { candidate, _ ->
            val picked = if (candidate.versions.size > 1) copyB else candidate
            StreamWarmup.warm(picked) { 75_000L }
        }
        StreamWarmup.warmDetail(folded)

        // Wait until keepGoing issues the streaming download (limit == 0) at the indexed resume point.
        val deadline = System.currentTimeMillis() + 3_000L
        while (fake.downloads.isEmpty() && System.currentTimeMillis() < deadline) delay(15L)

        // Zero moov network fetches: the very first downloadFile call is the stretch at the resume place
        // for copyB (file 99) at ResumeWindow.indexed(250_000_000L, size)!
        assertEquals(1, fake.downloads.size)
        assertEquals(99, fake.downloads[0].fileId)
        assertTrue("bounded ahead, got ${fake.downloads[0].limit}", fake.downloads[0].limit in 4L * 1024 * 1024..16L * 1024 * 1024)
        assertEquals(ResumeWindow.indexed(250_000_000L, size), fake.downloads[0].offset)

        // Claiming file 99 ends keepGoing immediately.
        StreamWarmup.claim(99)
        StreamWarmup.awaitIdleForTest()
    }
}
