package com.tmplayer.player

import com.tmplayer.data.Accounts
import com.tmplayer.data.Profile
import dev.g000sha256.tdl.dto.File as TdFile
import dev.g000sha256.tdl.dto.LocalFile
import dev.g000sha256.tdl.dto.RemoteFile
import dev.g000sha256.tdl.dto.UpdateFile
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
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
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class TdByteWindowTest {

    private lateinit var dir: File

    @Before
    fun setUp() {
        Accounts.resetForTest(null)
        TdByteWindow.purgeWarmState()
        TdByteWindow.warmGraceMs = TdByteWindow.WARM_CLOSE_GRACE_MS
        HotSliceCache.clear()
        StreamWarmup.resetForTest()
        dir = Files.createTempDirectory("tm-byte-window").toFile()
        StreamIndex.cacheDir = dir
        StreamIndex.clearAllCached()
    }

    @After
    fun tearDown() {
        TdByteWindow.purgeWarmState()
        TdByteWindow.warmGraceMs = TdByteWindow.WARM_CLOSE_GRACE_MS
        HotSliceCache.clear()
        StreamWarmup.resetForTest()
        StreamIndex.clearAllCached()
        StreamIndex.cacheDir = null
        Accounts.resetForTest(null)
        dir.deleteRecursively()
    }

    private data class DownloadReq(val fileId: Int, val offset: Long, val limit: Long)

    private class FakeWindowCalls(
        private val diskFile: File?,
        private val fileSize: Long,
        private val probeDeliverBytes: Long = 96L * 1024,
    ) : TdFileCalls {
        private val updates = MutableSharedFlow<UpdateFile>(extraBufferCapacity = 64)
        override val fileUpdates: Flow<UpdateFile> = updates
        val getFileCalls = AtomicInteger(0)
        val downloads = CopyOnWriteArrayList<DownloadReq>()
        private val onDiskRanges = ArrayList<StreamIndex.Range>()

        @Volatile
        var activeOffset = 0L

        @Volatile
        var activePrefix = 0L

        @Volatile
        var active = false

        @Synchronized
        fun seedOnDisk(offset: Long, length: Long) {
            onDiskRanges.add(StreamIndex.Range(offset, minOf(fileSize, offset + length)))
        }

        @Synchronized
        private fun prefixAt(offset: Long): Long {
            val r = onDiskRanges.firstOrNull { offset >= it.start && offset < it.end } ?: return 0L
            return r.end - offset
        }

        fun snapshot(fileId: Int): TdFile = TdFile(
            id = fileId,
            size = fileSize,
            expectedSize = fileSize,
            local = LocalFile(
                path = diskFile?.path.orEmpty(),
                canBeDownloaded = true,
                canBeDeleted = true,
                isDownloadingActive = active,
                isDownloadingCompleted = false,
                downloadOffset = activeOffset,
                downloadedPrefixSize = activePrefix,
                downloadedSize = activePrefix,
            ),
            remote = RemoteFile(
                id = "remote-$fileId",
                uniqueId = "AQADwindowUnique$fileId",
                isUploadingActive = false,
                isUploadingCompleted = true,
                uploadedSize = fileSize,
            ),
        )

        override suspend fun getFile(fileId: Int): TdCallResult<TdFile> {
            getFileCalls.incrementAndGet()
            return TdCallResult.Ok(snapshot(fileId))
        }

        override suspend fun getFileDownloadedPrefixSize(fileId: Int, offset: Long): Long = prefixAt(offset)

        override suspend fun downloadFile(
            fileId: Int,
            priority: Int,
            offset: Long,
            limit: Long,
            synchronous: Boolean,
        ): TdCallResult<TdFile> {
            downloads.add(DownloadReq(fileId, offset, limit))
            activeOffset = offset
            if (limit > 0L) {
                val land = minOf(limit, probeDeliverBytes, fileSize - offset)
                seedOnDisk(offset, land)
                activePrefix = land
                active = land < limit
            } else {
                val land = minOf(256L * 1024, fileSize - offset)
                seedOnDisk(offset, land)
                activePrefix = land
                active = true
            }
            val snap = snapshot(fileId)
            updates.tryEmit(UpdateFile(snap))
            return TdCallResult.Ok(snap)
        }

        override suspend fun cancelDownloadFile(fileId: Int, onlyIfPending: Boolean) {
            active = false
        }

        override suspend fun deleteFile(fileId: Int) = Unit
    }

    private fun buildSmallCues(): ByteArray = ByteArrayOutputStream().apply {
        // CUES element ID (0x1C53BB6B) + 1-byte length (12 bytes body) + 1 CuePoint.
        intArrayOf(0x1C, 0x53, 0xBB, 0x6B).forEach(::write)
        write(0x80 or 12)
        intArrayOf(0xBB, 0x8A, 0xB3, 0x82, 0x00, 0x10, 0xB7, 0x84, 0xF1, 0x82, 0x10, 0x00).forEach(::write)
    }.toByteArray()

    @Test
    fun `HotSliceCache serves warmed head and index bytes in 0 ms even before disk path exists`() = runBlocking {
        val totalSize = 50L * 1024 * 1024
        // Notice diskFile is null: TDLib has not even created a local file path yet!
        val calls = FakeWindowCalls(diskFile = null, fileSize = totalSize)
        val stamp = Accounts.stamp
        val head = ByteArray(512 * 1024) { (it * 3 + 1).toByte() }
        val cuesStart = 49L * 1024 * 1024
        val cues = ByteArray(32 * 1024) { (it * 5 + 7).toByte() }
        HotSliceCache.put(stamp, fileId = 9, offset = 0L, bytes = head)
        HotSliceCache.put(stamp, fileId = 9, offset = cuesStart, bytes = cues)

        val clientKey = Any()
        val window = TdByteWindow(calls, clientKey)
        window.watch(9)
        assertEquals(totalSize, window.lookUp())

        assertEquals(head.size.toLong(), window.cachedAvailable(0L))
        assertEquals(cues.size.toLong(), window.cachedAvailable(cuesStart))

        val readHead = ByteArray(1024)
        assertEquals(1024, window.read(0L, readHead, 0, 1024))
        assertArrayEquals(head.copyOfRange(0, 1024), readHead)

        val readCues = ByteArray(1024)
        assertEquals(1024, window.read(cuesStart, readCues, 0, 1024))
        assertArrayEquals(cues.copyOfRange(0, 1024), readCues)
        window.close()
    }

    @Test
    fun `probeAt immediately restores TDLib cursor to mainAt once exact Cues bytes land`() = runBlocking {
        val totalSize = 64L * 1024 * 1024
        val cuesOffset = 60L * 1024 * 1024 // 64 KiB-aligned
        val cues = buildSmallCues()
        val disk = File(dir, "probe-exact.mkv")
        RandomAccessFile(disk, "rw").use { raf ->
            raf.setLength(totalSize)
            raf.seek(0L)
            raf.write(ByteArray(128 * 1024) { 0x11 })
            raf.seek(cuesOffset)
            raf.write(cues)
        }
        val calls = FakeWindowCalls(diskFile = disk, fileSize = totalSize, probeDeliverBytes = 96L * 1024)
        calls.seedOnDisk(0L, 128L * 1024)
        calls.activeOffset = 0L
        calls.activePrefix = 128L * 1024
        calls.active = true

        val window = TdByteWindow(calls, Any())
        window.watch(55)
        window.lookUp()

        // Read 16 KiB at head so mainAt = 16,384.
        val scratch = ByteArray(16 * 1024)
        assertEquals(16 * 1024, window.read(0L, scratch, 0, scratch.size))

        // Far read at cuesOffset triggers probeAt. Because exact EBML Cues length (17 bytes) is
        // already inside the first 96 KiB delivered, probeAt must immediately put TDLib back to
        // mainAt (16,384) before returning!
        val avail = window.awaitBytesAt(cuesOffset)
        assertTrue(avail >= cues.size)
        assertEquals("probe fetch + immediate putBack to mainAt", 2, calls.downloads.size)
        assertEquals(cuesOffset, calls.downloads[0].offset)
        assertTrue("probe ask limit > 0", calls.downloads[0].limit > 0L)
        assertEquals(16L * 1024, calls.downloads[1].offset)
        assertEquals(0L, calls.downloads[1].limit)
        window.close()
    }

    @Test
    fun `non-EBML tail probe puts TDLib back to mainAt immediately when reader returns to main stream`() = runBlocking {
        val totalSize = 64L * 1024 * 1024
        val tailOffset = 60L * 1024 * 1024
        val disk = File(dir, "probe-tail.avi")
        RandomAccessFile(disk, "rw").use { raf ->
            raf.setLength(totalSize)
            raf.seek(0L)
            raf.write(ByteArray(128 * 1024) { 0x22 })
            raf.seek(tailOffset)
            // Arbitrary non-EBML, non-moov bytes so exactIndexLength is null and probeJob waits for 512 KiB.
            raf.write(ByteArray(96 * 1024) { 0x7A })
        }
        // Only 96 KiB of the 512 KiB probe arrives, so without early release TDLib would stay pinned at tailOffset!
        val calls = FakeWindowCalls(diskFile = disk, fileSize = totalSize, probeDeliverBytes = 96L * 1024)
        calls.seedOnDisk(0L, 128L * 1024)
        calls.activeOffset = 0L
        calls.activePrefix = 128L * 1024
        calls.active = true

        val window = TdByteWindow(calls, Any())
        window.watch(56)
        window.lookUp()

        val buf = ByteArray(8192)
        window.read(0L, buf, 0, buf.size) // mainAt = 8192

        val probeAvail = window.awaitBytesAt(tailOffset)
        assertTrue(probeAvail >= 4096L)
        window.read(tailOffset, buf, 0, 4096)
        assertEquals("still only the probe download before returning to mainAt", 1, calls.downloads.size)

        // Reader seeks back to 8192 (cached on disk!) and reads: must immediately cancel probeJob and restore mainAt!
        window.read(8192L, buf, 0, buf.size)
        val deadline = System.currentTimeMillis() + 2_000L
        while (calls.downloads.size < 2 && System.currentTimeMillis() < deadline) delay(10L)
        assertEquals(2, calls.downloads.size)
        assertEquals(16384L, calls.downloads[1].offset)
        assertEquals(0L, calls.downloads[1].limit)
        window.close()
    }

    @Test
    fun `close keeps FileChannel and fileUpdates warm across same-file hops and purges immediately on switch or other file`() = runBlocking {
        val totalSize = 16L * 1024 * 1024
        val disk = File(dir, "warm-hop.mkv").apply {
            RandomAccessFile(this, "rw").use { raf ->
                raf.setLength(totalSize)
                raf.write(ByteArray(64 * 1024) { 0x33 })
            }
        }
        val calls = FakeWindowCalls(diskFile = disk, fileSize = totalSize)
        calls.seedOnDisk(0L, 64L * 1024)
        calls.activeOffset = 0L
        calls.activePrefix = 64L * 1024
        calls.active = true
        val clientIdentity = Any()

        // Hop 1: open, lookUp (1 getFile call), read (opens FileChannel), close.
        val hop1 = TdByteWindow(calls, clientIdentity)
        hop1.watch(77)
        assertEquals(totalSize, hop1.lookUp())
        assertEquals(1, calls.getFileCalls.get())
        val scratch = ByteArray(1024)
        assertEquals(1024, hop1.read(0L, scratch, 0, scratch.size))
        hop1.close()

        assertTrue(TdByteWindow.hasWarmSessionForTest(77))
        assertTrue(TdByteWindow.isWarmChannelOpenForTest(77))

        // Hop 2 on same (AccountStamp, client, fileId): reclaims warm session with 0 extra getFile calls!
        val hop2 = TdByteWindow(calls, clientIdentity)
        hop2.watch(77)
        assertNotNull(hop2.knownSizeOrNull())
        assertTrue(hop2.satisfiedForOpen(4096L))
        assertEquals(1, calls.getFileCalls.get())
        assertEquals(1024, hop2.read(1024L, scratch, 0, scratch.size))
        hop2.close()
        assertTrue(TdByteWindow.hasWarmSessionForTest(77))

        // Opening a different fileId immediately purges file 77's warm channel and collector!
        val other = TdByteWindow(calls, clientIdentity)
        other.watch(88)
        assertFalse(TdByteWindow.hasWarmSessionForTest(77))
        assertEquals(totalSize, other.lookUp())
        other.close()
        assertTrue(TdByteWindow.hasWarmSessionForTest(88))

        // Switching account profiles immediately purges file 88's warm channel and collector!
        val book = Accounts.open(dir)
        book.update { current ->
            val p2 = Profile(id = "p2", folder = "acct2")
            current.copy(profiles = current.profiles + p2, activeId = "p2")
        }
        assertFalse(TdByteWindow.hasWarmSessionForTest(88))
        assertFalse(TdByteWindow.isWarmChannelOpenForTest(88))
    }
}
