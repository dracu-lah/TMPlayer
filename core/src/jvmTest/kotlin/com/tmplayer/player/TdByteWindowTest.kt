package com.tmplayer.player

import com.tmplayer.data.Accounts
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.Profile
import dev.g000sha256.tdl.dto.File as TdFile
import dev.g000sha256.tdl.dto.LocalFile
import dev.g000sha256.tdl.dto.RemoteFile
import dev.g000sha256.tdl.dto.UpdateFile
import com.tmplayer.data.StreamPulse
import com.tmplayer.platform.LogSink
import com.tmplayer.platform.Logger
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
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
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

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
        val deletes = AtomicInteger(0)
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
            val end = minOf(fileSize, offset + length)
            if (end <= offset) return
            onDiskRanges.add(StreamIndex.Range(offset, end))
            onDiskRanges.sortBy { it.start }
            val merged = ArrayList<StreamIndex.Range>(onDiskRanges.size)
            for (r in onDiskRanges) {
                val last = merged.lastOrNull()
                if (last != null && r.start <= last.end) {
                    merged[merged.lastIndex] = StreamIndex.Range(last.start, maxOf(last.end, r.end))
                } else {
                    merged.add(r)
                }
            }
            onDiskRanges.clear()
            onDiskRanges.addAll(merged)
        }

        fun deliverMore(fileId: Int, offset: Long, totalFromOffset: Long) {
            seedOnDisk(offset, totalFromOffset)
            activeOffset = offset
            activePrefix = prefixAt(offset)
            active = false
            updates.tryEmit(UpdateFile(snapshot(fileId)))
        }

        @Synchronized
        private fun prefixAt(offset: Long): Long {
            val r = onDiskRanges.firstOrNull { offset >= it.start && offset < it.end } ?: return 0L
            return r.end - offset
        }

        /** Every byte on the disk, holes not counted: what TDLib reports as the downloaded size. */
        @Synchronized
        fun heldBytes(): Long = onDiskRanges.sumOf { it.end - it.start }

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
                downloadedSize = heldBytes(),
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

        override suspend fun deleteFile(fileId: Int) {
            synchronized(this) { onDiskRanges.clear() }
            activePrefix = 0L
            deletes.incrementAndGet()
        }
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

    /** [fake] with every ask and cancel written down, in the order TDLib hears them. */
    private fun recording(fake: FakeWindowCalls, order: MutableList<String>): TdFileCalls = object : TdFileCalls by fake {
        override suspend fun downloadFile(fileId: Int, priority: Int, offset: Long, limit: Long, synchronous: Boolean): TdCallResult<TdFile> {
            order += "ask $offset limit $limit"
            return fake.downloadFile(fileId, priority, offset, limit, synchronous)
        }

        override suspend fun cancelDownloadFile(fileId: Int, onlyIfPending: Boolean) {
            order += "cancel"
            fake.cancelDownloadFile(fileId, onlyIfPending)
        }
    }

    @Test
    fun `a player closed in a probe leaves no whole file request behind`() = runBlocking {
        TdByteWindow.warmGraceMs = 50L
        val total = 64L * MB
        val tail = 60L * MB
        val disk = File(dir, "closed-in-probe.avi").apply { RandomAccessFile(this, "rw").use { it.setLength(total) } }
        val fake = FakeWindowCalls(diskFile = disk, fileSize = total)
        fake.seedOnDisk(0L, 128L * 1024)
        fake.activePrefix = 128L * 1024
        fake.active = true
        val order = CopyOnWriteArrayList<String>()
        val calls = recording(fake, order)
        val window = TdByteWindow(calls, Any())
        window.watch(57)
        window.lookUp()
        val buf = ByteArray(8192)
        window.read(0L, buf, 0, buf.size)
        assertTrue(window.awaitBytesAt(tail) >= 4096L)
        // The player's own stop goes out before the loader thread has closed its source.
        calls.cancelDownloadFile(57, onlyIfPending = false)
        window.close()
        delay(1_000)
        assertEquals("what TDLib was told: $order", "cancel", order.last())
    }

    @Test
    fun `a close keeps the fetch for a hop, another player, a download or a warm-up`() = runBlocking {
        TdByteWindow.warmGraceMs = 100L
        val total = 64L * MB
        val disk = File(dir, "still-wanted.mkv").apply { RandomAccessFile(this, "rw").use { it.setLength(total) } }
        val fake = FakeWindowCalls(diskFile = disk, fileSize = total)
        val order = CopyOnWriteArrayList<String>()
        val calls = recording(fake, order)
        val identity = Any()
        fun open(id: Int) = TdByteWindow(calls, identity).also { it.watch(id); runBlocking { val _ = it.lookUp() } }

        val first = open(58)
        first.close()
        val hop = open(58)
        delay(300)
        assertEquals("a hop", emptyList<String>(), order.toList())

        val second = open(58)
        hop.close()
        delay(300)
        assertEquals("a second player", emptyList<String>(), order.toList())
        second.close()
        delay(300)
        assertEquals("the last player", listOf("cancel"), order.toList())

        order.clear()
        TdByteWindow.isFetching = { it == 59 }
        try {
            open(59).close()
            delay(300)
            assertFalse("a running download: $order", "cancel" in order)
        } finally {
            TdByteWindow.isFetching = OfflineDownloads::isFetching
        }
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

    /** A play from byte 0 of a 200 MB file whose head has been read, as before any seek. */
    private fun playing(id: Int, name: String): Pair<FakeWindowCalls, TdByteWindow> = runBlocking {
        val total = 200L * MB
        val disk = File(dir, name).apply { RandomAccessFile(this, "rw").use { it.setLength(total) } }
        val calls = FakeWindowCalls(diskFile = disk, fileSize = total)
        calls.seedOnDisk(0L, MB)
        calls.activePrefix = MB
        calls.active = true
        val window = TdByteWindow(calls, Any())
        window.watch(id)
        window.lookUp()
        val buf = ByteArray(8192)
        window.read(0L, buf, 0, buf.size)
        calls to window
    }

    private fun TdByteWindow.readAt(position: Long) = runBlocking {
        val _ = awaitBytesAt(position)
        val buf = ByteArray(8192)
        val _ = read(position, buf, 0, buf.size)
    }

    @Test
    fun `a seek to the middle is one ask with no limit`() {
        val (calls, window) = playing(62, "middle.mkv")
        window.readAt(100 * MB)
        assertEquals(listOf(DownloadReq(62, 100 * MB, 0L)), calls.downloads.toList())
        window.close()
    }

    @Test
    fun `an open at a resume place is one ask with no limit`() = runBlocking {
        val (calls, window) = playing(63, "resume.mp4")
        window.requestUnlessOnDisk(100 * MB)
        window.readAt(100 * MB)
        assertEquals(listOf(DownloadReq(63, 100 * MB, 0L)), calls.downloads.toList())
        window.close()
    }

    @Test
    fun `an index known before the last 8 MB is still a probe`() {
        val (calls, window) = playing(64, "moov.mp4")
        LowStorageStreams.knowIndex(64, 180 * MB, 200 * MB)
        window.readAt(180 * MB)
        assertTrue(calls.downloads[0].limit > 0L)
        window.close()
        LowStorageStreams.forgetIndex(64)
    }

    @Test
    fun `a file read in two places turns to probes and stops moving the download`() {
        val (calls, window) = playing(65, "apart.avi")
        window.readAt(100 * MB)
        assertEquals("the first far read", 0L, calls.downloads[0].limit)
        window.readAt(MB + 4096)
        val before = calls.downloads.size
        window.readAt(101 * MB)
        val after = calls.downloads.drop(before)
        assertTrue("$after", after.first().offset == 101 * MB && after.first().limit > 0L)
        window.close()
    }

    @Test
    fun `a skip far and back leaves the next seek a seek`() {
        val (calls, window) = playing(68, "skip-back.mkv")
        window.readAt(100 * MB)
        window.readAt(MB + 4096)
        val before = calls.downloads.size
        window.readAt(170 * MB)
        assertEquals(listOf(DownloadReq(68, 170 * MB, 0L)), calls.downloads.drop(before))
        window.close()
    }

    @Test
    fun `a long straight run ends reading in two places`() {
        val (calls, window) = playing(69, "straight.avi")
        window.readAt(100 * MB)
        window.readAt(MB + 4096)
        window.readAt(101 * MB)
        calls.seedOnDisk(101 * MB, 20 * MB)
        calls.deliverMore(69, 101 * MB, 20 * MB)
        runBlocking { delay(200L) }
        val chunk = ByteArray(MB.toInt())
        var at = 101 * MB
        while (at < 119 * MB) at += window.read(at, chunk, 0, chunk.size)
        val before = calls.downloads.size
        window.readAt(170 * MB)
        val after = calls.downloads.drop(before)
        assertTrue("$after", after.any { it.offset == 170 * MB && it.limit == 0L })
        window.close()
    }

    @Test
    fun `two places are told by their returns however long each fetch takes`() {
        var now = 0L
        TdByteWindow.clockNs = { now }
        try {
            val (calls, window) = playing(70, "slow-apart.avi")
            window.readAt(100 * MB)
            now += 30_000_000_000L
            window.readAt(MB + 4096)
            now += 30_000_000_000L
            val before = calls.downloads.size
            window.readAt(101 * MB)
            val after = calls.downloads.drop(before)
            assertTrue("$after", after.first().limit > 0L)
            window.close()
        } finally {
            TdByteWindow.clockNs = System::nanoTime
        }
    }

    @Test
    fun `an open covered by a warm-up's stretch asks for the rest of the file`() = runBlocking {
        val total = 64L * MB
        val disk = File(dir, "warmed.mp4").apply { RandomAccessFile(this, "rw").use { it.setLength(total) } }
        val calls = FakeWindowCalls(diskFile = disk, fileSize = total, probeDeliverBytes = MB)
        calls.activePrefix = MB
        calls.active = true
        calls.seedOnDisk(0L, MB)
        StreamWarmup.sessionProvider = { _, _ -> calls }
        StreamWarmup.allowed = { true }
        StreamWarmup.lowStorage = { false }
        StreamWarmup.warm(66, total)
        val deadline = System.currentTimeMillis() + 3_000L
        while (!StreamWarmup.aheadOnly(66) && System.currentTimeMillis() < deadline) delay(10L)
        val window = TdByteWindow(calls, Any())
        window.watch(66)
        window.lookUp()
        window.requestUnlessOnDisk(MB / 2)
        assertEquals(0L, calls.downloads.last().limit)
        assertFalse(StreamWarmup.aheadOnly(66))
        window.close()
    }

    @Test
    fun `an open naming no place takes a warm-up's stretch over`() = runBlocking {
        val total = 64L * MB
        val disk = File(dir, "desktop-warmed.mp4").apply { RandomAccessFile(this, "rw").use { it.setLength(total) } }
        val calls = FakeWindowCalls(diskFile = disk, fileSize = total, probeDeliverBytes = MB)
        calls.activePrefix = MB
        calls.active = true
        calls.seedOnDisk(0L, MB)
        StreamWarmup.sessionProvider = { _, _ -> calls }
        StreamWarmup.allowed = { true }
        StreamWarmup.lowStorage = { false }
        StreamWarmup.warm(67, total)
        val deadline = System.currentTimeMillis() + 3_000L
        while (calls.downloads.none { it.offset > 0L } && System.currentTimeMillis() < deadline) delay(10L)
        val window = TdByteWindow(calls, Any())
        window.watch(67)
        window.lookUp()
        window.takeOverWarmUp()
        assertEquals(0L, calls.downloads.last().limit)
        assertFalse(StreamWarmup.aheadOnly(67))
        window.close()
    }

    @Test
    fun `a file update with growing prefix notes the stream pulse and a same size one does not`() = runBlocking {
        val totalSize = 16L * 1024 * 1024
        val disk = File(dir, "pulse.mkv").apply { RandomAccessFile(this, "rw").use { it.setLength(totalSize) } }
        val calls = FakeWindowCalls(diskFile = disk, fileSize = totalSize)
        val w = TdByteWindow(calls, Any())
        w.watch(91)
        delay(300)
        StreamPulse.resetForTest()
        calls.deliverMore(91, 0L, 64L * 1024)
        var waited = 0
        while (!StreamPulse.flowing(System.currentTimeMillis(), Accounts.stamp) && waited++ < 100) delay(20)
        assertTrue(StreamPulse.flowing(System.currentTimeMillis(), Accounts.stamp))
        StreamPulse.resetForTest()
        calls.deliverMore(91, 0L, 64L * 1024)
        delay(300)
        assertFalse(StreamPulse.flowing(System.currentTimeMillis(), Accounts.stamp))
        calls.deliverMore(91, 0L, 128L * 1024)
        waited = 0
        while (!StreamPulse.flowing(System.currentTimeMillis(), Accounts.stamp) && waited++ < 100) delay(20)
        assertTrue(StreamPulse.flowing(System.currentTimeMillis(), Accounts.stamp))
        w.close()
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

    @Test
    fun `background probeJob restores TDLib cursor to mainAt upon completion without cancelling itself`() = runBlocking {
        val totalSize = 64L * 1024 * 1024
        val tailOffset = 60L * 1024 * 1024
        val disk = File(dir, "probe-job-complete.avi")
        RandomAccessFile(disk, "rw").use { raf ->
            raf.setLength(totalSize)
            raf.seek(0L)
            raf.write(ByteArray(128 * 1024) { 0x44 })
            raf.seek(tailOffset)
            raf.write(ByteArray(512 * 1024) { 0x55 })
        }
        // Deliver 96 KiB initially so probeAt returns early and leaves ph.probeJob waiting for 512 KiB.
        val calls = FakeWindowCalls(diskFile = disk, fileSize = totalSize, probeDeliverBytes = 96L * 1024)
        calls.seedOnDisk(0L, 128L * 1024)
        calls.activeOffset = 0L
        calls.activePrefix = 128L * 1024
        calls.active = true

        val window = TdByteWindow(calls, Any())
        window.watch(61)
        window.lookUp()

        val buf = ByteArray(12 * 1024)
        window.read(0L, buf, 0, buf.size) // mainAt = 12,288
        assertTrue(window.awaitBytesAt(tailOffset) >= 96L * 1024)
        assertEquals(1, calls.downloads.size)

        // Now deliver the full 512 KiB probe while the reader has not yet read back at mainAt:
        // probeJob itself must complete putBackOnSession and call downloadFile(offset = 12,288, limit = 0).
        calls.deliverMore(fileId = 61, offset = tailOffset, totalFromOffset = 512L * 1024)
        val deadline = System.currentTimeMillis() + 2_000L
        while (calls.downloads.size < 2 && System.currentTimeMillis() < deadline) delay(10L)
        assertEquals("probeJob must invoke downloadFile back at mainAt", 2, calls.downloads.size)
        assertEquals(12L * 1024, calls.downloads[1].offset)
        assertEquals(0L, calls.downloads[1].limit)
        window.close()
    }

    @Test
    fun `protected media never persists disk index even when warm-up is disallowed or skipped`() = runBlocking {
        val totalSize = 64L * 1024 * 1024
        val cuesInSeg = 60L * 1024 * 1024 - 24L
        val cuesAbs = 24L + cuesInSeg
        val cues = buildSmallCues()
        fun ebml(id: IntArray, body: ByteArray): ByteArray = ByteArrayOutputStream().apply {
            id.forEach(::write)
            write(0x80 or body.size)
            write(body)
        }.toByteArray()
        val ebmlHeader = ebml(intArrayOf(0x1A, 0x45, 0xDF, 0xA3), byteArrayOf(0x42, 0x82.toByte(), 0x84.toByte(), 0x77, 0x65, 0x62, 0x6D))
        val segHeader = byteArrayOf(
            0x18, 0x53, 0x80.toByte(), 0x67,
            0x01, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
        )
        val cuesPosBytes = ByteArray(4) { i -> (cuesInSeg shr (8 * (3 - i))).toByte() }
        val seekEntry = ebml(
            intArrayOf(0x4D, 0xBB),
            ebml(intArrayOf(0x53, 0xAB), byteArrayOf(0x1C, 0x53, 0xBB.toByte(), 0x6B)) +
                ebml(intArrayOf(0x53, 0xAC), cuesPosBytes),
        )
        val seekHead = ebml(intArrayOf(0x11, 0x4D, 0x9B, 0x74), seekEntry)
        val headBytes = ebmlHeader + segHeader + seekHead + ByteArray(8192)

        val disk = File(dir, "protected.mkv")
        RandomAccessFile(disk, "rw").use { raf ->
            raf.setLength(totalSize)
            raf.seek(0L)
            raf.write(headBytes)
            raf.seek(cuesAbs)
            raf.write(cues)
        }

        // 1) StreamWarmup.allowed is FALSE (e.g. Save Mobile Data), and a !canBeSaved item is passed.
        StreamWarmup.allowed = { false }
        val protectedItem = com.tmplayer.data.MediaItem(
            chatId = 1L,
            messageId = 90L,
            fileId = 90,
            title = "Protected.mkv",
            sizeBytes = totalSize,
            durationSec = 60,
            mimeType = "video/x-matroska",
            thumbnailFileId = 0,
            miniThumbnail = null,
            date = 1,
            fileName = "Protected.mkv",
            canBeSaved = false,
        )
        StreamWarmup.warm(protectedItem)

        fun freshCalls() = FakeWindowCalls(diskFile = disk, fileSize = totalSize).apply {
            seedOnDisk(0L, 64L * 1024)
            activeOffset = 0L
            activePrefix = 64L * 1024
            active = true
        }

        val w1 = TdByteWindow(freshCalls(), Any())
        w1.watch(90)
        w1.lookUp()
        w1.read(0L, ByteArray(4096), 0, 4096)
        w1.awaitBytesAt(cuesAbs)
        w1.close()
        org.junit.Assert.assertNull(
            "protected item must never persist .idx even when warm-up was disallowed",
            StreamIndex.loadCached("AQADwindowUnique90", totalSize),
        )

        // 2) Completely cold unwarmed open with unknown protection (fileId 91) also fails closed (no .idx).
        val w2 = TdByteWindow(freshCalls(), Any())
        w2.watch(91)
        w2.lookUp()
        w2.read(0L, ByteArray(4096), 0, 4096)
        w2.awaitBytesAt(cuesAbs)
        w2.close()
        org.junit.Assert.assertNull(
            "cold open with unknown canBeSaved must not guess savable",
            StreamIndex.loadCached("AQADwindowUnique91", totalSize),
        )

        // 3) Savable item (canBeSaved = true) noted even while warm-up is disallowed DOES persist .idx on probe.
        StreamWarmup.warm(protectedItem.copy(messageId = 92L, fileId = 92, canBeSaved = true))
        val w3 = TdByteWindow(freshCalls(), Any())
        w3.watch(92)
        w3.lookUp()
        w3.read(0L, ByteArray(4096), 0, 4096)
        w3.awaitBytesAt(cuesAbs)
        w3.close()
        assertNotNull(
            "known savable item persists .idx on cold probe",
            StreamIndex.loadCached("AQADwindowUnique92", totalSize),
        )
    }

    /** A TDLib that calls the download active and never sends a byte. */
    private class DeadLineCalls(
        private val fileSize: Long = 10L * 1024 * 1024,
        private val failGetFileAfter: Int = Int.MAX_VALUE,
    ) : TdFileCalls {
        override val fileUpdates: Flow<UpdateFile> = MutableSharedFlow<UpdateFile>(extraBufferCapacity = 8)
        val ups = kotlinx.coroutines.flow.MutableStateFlow(0L)
        override val linkUps: kotlinx.coroutines.flow.StateFlow<Long> = ups
        @Volatile var up = true
        override val lineUp: Boolean get() = up
        /** Runs at each look at the file, on the looking thread. */
        @Volatile var onLook: () -> Unit = {}
        val downloads = CopyOnWriteArrayList<DownloadReq>()
        private val getFileCalls = AtomicInteger(0)
        val cancels = AtomicInteger(0)

        private fun snap(id: Int) = TdFile(
            id = id, size = fileSize, expectedSize = fileSize,
            local = LocalFile(path = "", canBeDownloaded = true, canBeDeleted = true, isDownloadingActive = true,
                isDownloadingCompleted = false, downloadOffset = 0, downloadedPrefixSize = 0, downloadedSize = 0),
            remote = RemoteFile(id = "r$id", uniqueId = "u$id", isUploadingActive = false, isUploadingCompleted = true, uploadedSize = fileSize),
        )

        override suspend fun getFile(fileId: Int): TdCallResult<TdFile> {
            onLook()
            return if (getFileCalls.incrementAndGet() > failGetFileAfter) TdCallResult.Failure(404, "gone") else TdCallResult.Ok(snap(fileId))
        }
        override suspend fun getFileDownloadedPrefixSize(fileId: Int, offset: Long): Long = 0
        override suspend fun downloadFile(fileId: Int, priority: Int, offset: Long, limit: Long, synchronous: Boolean): TdCallResult<TdFile> {
            downloads.add(DownloadReq(fileId, offset, limit))
            return TdCallResult.Ok(snap(fileId))
        }
        override suspend fun cancelDownloadFile(fileId: Int, onlyIfPending: Boolean) = Unit
        override suspend fun deleteFile(fileId: Int) = Unit
    }

    /**
     * A download that runs and brings 1 MB elsewhere at each look. A cancel is told at once and a
     * new ask only at the next look, as TDLib does. The window at [start] grows by [step] a look,
     * and after an ask it holds [afterAsk] bytes from the place asked.
     */
    private class BusyElsewhereCalls(
        private val disk: File,
        private val start: Long = 0,
        private val step: Long = 0,
        private val afterAsk: Long = 0,
    ) : TdFileCalls {
        private val updates = MutableSharedFlow<UpdateFile>(extraBufferCapacity = 64)
        override val fileUpdates: Flow<UpdateFile> = updates
        val log = CopyOnWriteArrayList<String>()
        private var offset = start
        private var prefix = 0L
        private var held = 0L
        private var active = true

        @Synchronized
        private fun snap(id: Int) = TdFile(
            id, disk.length(), disk.length(), LocalFile(disk.path, true, true, active, false, offset, prefix, held),
            RemoteFile("r$id", "u$id", false, true, disk.length()),
        )

        override suspend fun getFile(fileId: Int): TdCallResult<TdFile> {
            synchronized(this) {
                held += 1L shl 20
                prefix += step
            }
            return TdCallResult.Ok(snap(fileId))
        }

        override suspend fun getFileDownloadedPrefixSize(fileId: Int, offset: Long): Long = 0

        override suspend fun downloadFile(fileId: Int, priority: Int, offset: Long, limit: Long, synchronous: Boolean): TdCallResult<TdFile> {
            log.add("ask $offset")
            synchronized(this) {
                this.offset = offset
                prefix = afterAsk
                active = true
            }
            return TdCallResult.Ok(snap(fileId))
        }

        override suspend fun cancelDownloadFile(fileId: Int, onlyIfPending: Boolean) {
            log.add("cancel")
            synchronized(this) { active = false }
            updates.tryEmit(UpdateFile(snap(fileId)))
            // Long enough for the window to take the update in before the read goes on.
            delay(50)
        }

        override suspend fun deleteFile(fileId: Int) = Unit
    }

    private fun waitAt(calls: BusyElsewhereCalls, id: Int, target: Long) = runBlocking {
        fastClock()
        try {
            val window = TdByteWindow(calls, Any())
            window.watch(id)
            window.lookUp()
            assertTrue(window.awaitBytesAt(target) > 0)
            window.close()
        } finally {
            slowClock()
        }
    }

    @Test
    fun `one nudge is one cancel and one ask`() {
        val disk = File(dir, "nudge.mkv").apply { RandomAccessFile(this, "rw").use { it.setLength(200 * MB) } }
        val calls = BusyElsewhereCalls(disk, afterAsk = 2 * MB)
        waitAt(calls, 37, MB)
        assertEquals(listOf("cancel", "ask $MB"), calls.log.toList())
    }

    @Test
    fun `a download climbing to the read is not nudged`() {
        val disk = File(dir, "climb.mkv").apply { RandomAccessFile(this, "rw").use { it.setLength(200 * MB) } }
        // 1.5 MB to go at 4 KB a look: far more than 3 s of the fake clock.
        val calls = BusyElsewhereCalls(disk, step = 4L * 1024)
        waitAt(calls, 38, 3 * MB / 2)
        assertEquals(emptyList<String>(), calls.log.toList())
    }

    /** The stream's clock is a counter: 20 ms per look. Polls come every 2 ms. */
    private fun fastClock() {
        val ticks = AtomicLong(0)
        // Each look at the clock is 20 ms later: virtual time, no wall time, no wrap.
        TdByteWindow.clockNs = { ticks.addAndGet(20_000_000L) }
        TdByteWindow.pollIntervalMs = 2
    }

    private fun slowClock() {
        TdByteWindow.clockNs = System::nanoTime
        TdByteWindow.pollIntervalMs = 1_000
        TdByteWindow.stallTimeoutMs = TdByteWindow.STALL_TIMEOUT_MS
        LineWatch.set(true)
    }

    @Test
    fun `a wait with nothing arriving asks again three times then gives up`() = runBlocking {
        fastClock()
        try {
            val calls = DeadLineCalls()
            val window = TdByteWindow(calls, Any())
            window.watch(31)
            window.lookUp()
            val before = calls.downloads.size
            val e = runCatching { window.awaitBytesAt(1_000_000L) }.exceptionOrNull()
            assertTrue(e is IOException && e !is LineDownException)
            assertTrue(e!!.message!!.contains("stopped sending"))
            // Idle asks at 8, 16 and 24 s of the fake clock, then the timeout: exactly three.
            val asks = calls.downloads.drop(before).count { it.offset == 1_000_000L }
            assertEquals(3, asks)
        } finally {
            slowClock()
        }
    }

    @Test
    fun `the line coming back while waiting asks again`() = runBlocking {
        fastClock()
        TdByteWindow.stallTimeoutMs = 6_000
        try {
            val calls = DeadLineCalls()
            val window = TdByteWindow(calls, Any())
            window.watch(32)
            window.lookUp()
            val before = calls.downloads.size
            // From inside the read, at its second look: it is waiting then, however slow the machine.
            var looks = 0
            calls.onLook = { if (++looks == 2) calls.ups.value += 1 }
            val e = runCatching { window.awaitBytesAt(1_000_000L) }.exceptionOrNull()
            assertTrue(e is IOException)
            assertTrue(calls.downloads.drop(before).any { it.offset == 1_000_000L })
        } finally {
            slowClock()
        }
    }

    @Test
    fun `a flapping link while bytes move re-asks without cancelling`() = runBlocking {
        fastClock()
        try {
            // The whole wait (1.5 s of the fake clock) sits inside the 2 s quiet window.
            TdByteWindow.stallTimeoutMs = 1_500
            val calls = DeadLineCalls()
            val window = TdByteWindow(calls, Any())
            window.watch(35)
            window.lookUp()
            val before = calls.downloads.size
            val read = async(kotlinx.coroutines.Dispatchers.Default) {
                runCatching { window.awaitBytesAt(1_000_000L) }.exceptionOrNull()
            }
            repeat(3) { calls.ups.update { it + 1 }; delay(1) }
            read.await()
            assertEquals(0, calls.cancels.get())
            assertTrue(calls.downloads.size > before)
        } finally {
            slowClock()
        }
    }

    @Test
    fun `a read that gives up with the line down says so`() = runBlocking {
        fastClock()
        try {
            val calls = DeadLineCalls()
            calls.up = false
            val window = TdByteWindow(calls, Any())
            window.watch(33)
            window.lookUp()
            val e = runCatching { window.awaitBytesAt(1_500_000L) }.exceptionOrNull()
            assertTrue(e is LineDownException)
        } finally {
            slowClock()
        }
    }

    @Test
    fun `garbage and a flapping link never hang a read`() = runBlocking {
        fastClock()
        TdByteWindow.stallTimeoutMs = 15_000
        try {
            val calls = DeadLineCalls(failGetFileAfter = 6)
            val window = TdByteWindow(calls, Any())
            window.watch(34)
            window.lookUp()
            val flap = launch(kotlinx.coroutines.Dispatchers.Default) {
                repeat(40) { calls.ups.value += 1; calls.up = it % 2 == 0; delay(1) }
            }
            // File vanishes mid-wait: an IOException, not a hang.
            val gone = runCatching { window.awaitBytesAt(2_000_000L) }.exceptionOrNull()
            assertTrue(gone is IOException)
            flap.join()
            // A negative target and a zero-size file also end.
            val neg = runCatching { window.awaitBytesAt(-5L) }.exceptionOrNull()
            assertTrue(neg == null || neg is IOException)
        } finally {
            slowClock()
        }
    }

    @Test
    fun `shouldReask follows 8, 16, 24 seconds and the link`() {
        assertFalse(DownloadWindow.shouldReask(7_999, 0, false))
        assertTrue(DownloadWindow.shouldReask(8_000, 0, false))
        assertFalse(DownloadWindow.shouldReask(15_999, 1, false))
        assertTrue(DownloadWindow.shouldReask(16_000, 1, false))
        assertTrue(DownloadWindow.shouldReask(24_000, 2, false))
        assertFalse(DownloadWindow.shouldReask(99_000, 3, false))
        assertTrue(DownloadWindow.shouldReask(0, 3, true))
        assertFalse(DownloadWindow.shouldReask(-1, 0, false))
        assertFalse(DownloadWindow.shouldReask(99_000, -1, false))
    }

    @Test
    fun `many far seeks in Low storage mode that fetched little delete nothing`() = runBlocking {
        val mb = 1024L * 1024
        val calls = FakeWindowCalls(File(dir, "low.mkv").apply { writeBytes(ByteArray(16)) }, fileSize = 4_000 * mb)
        LowStorageStreams.allow(77, LowStorageWindow.WINDOW_BYTES)
        val window = TdByteWindow(calls, Any())
        try {
            window.watch(77)
            window.lookUp()
            for (at in listOf(0L, 700L, 1_400L, 2_100L, 2_800L, 3_500L)) window.requestDownloadFrom(at * mb)
            assertEquals(0, calls.deletes.get())
            assertEquals(6, calls.downloads.size)
            assertTrue(calls.downloads.all { it.limit in 1..LowStorageWindow.WINDOW_BYTES })
        } finally {
            window.close()
            LowStorageStreams.revoke(77)
        }
    }

    @Test
    fun `an index read after far seeks in Low storage mode is still a probe`() = runBlocking {
        val mb = 1024L * 1024
        val size = 4_000 * mb
        val calls = FakeWindowCalls(File(dir, "probe.mkv").apply { writeBytes(ByteArray(16)) }, fileSize = size)
        LowStorageStreams.allow(78, LowStorageWindow.WINDOW_BYTES)
        val window = TdByteWindow(calls, Any())
        try {
            window.watch(78)
            window.lookUp()
            window.requestUnlessOnDisk(0L)
            window.requestUnlessOnDisk(700 * mb)
            window.awaitBytesAt(size - mb)
            val probe = calls.downloads.first { it.offset == size - mb }
            assertTrue("asked ${probe.limit}", probe.limit in 1..mb)
            assertEquals(0, calls.deletes.get())
        } finally {
            window.close()
            LowStorageStreams.revoke(78)
        }
    }

    @Test
    fun `a jump given up with no bytes is logged once`() = runBlocking {
        val lines = CopyOnWriteArrayList<String>()
        val before = Logger.sink
        Logger.sink = object : LogSink {
            override fun i(tag: String, message: String) {
                lines.add(message)
            }

            override fun w(tag: String, message: String, error: Throwable?) = Unit
        }
        try {
            val window = TdByteWindow(DeadLineCalls(fileSize = 200 * MB), Any())
            window.watch(36)
            window.lookUp()
            window.requestUnlessOnDisk(20 * MB)
            window.requestUnlessOnDisk(100 * MB)
            window.requestUnlessOnDisk(100 * MB)
            val given = lines.filter { "given up" in it }
            assertEquals(given.toString(), 1, given.size)
            assertTrue(given[0], given[0].startsWith("File 36: no bytes at ${20 * MB} after "))
            assertTrue(given[0], given[0].endsWith("1 asks, 1 cancels"))
            window.close()
        } finally {
            Logger.sink = before
        }
    }

    private companion object {
        const val MB = 1024L * 1024
    }
}
