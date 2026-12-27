package com.tmplayer.player

import com.tmplayer.data.ArchiveWindows
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.Priorities
import com.tmplayer.data.RarFixtures
import com.tmplayer.data.ZipSource
import dev.g000sha256.tdl.dto.File as TdFile
import dev.g000sha256.tdl.dto.LocalFile
import dev.g000sha256.tdl.dto.RemoteFile
import dev.g000sha256.tdl.dto.UpdateFile
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.CoroutineContext
import kotlin.random.Random
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bounded header reads of an archive (N6 finding 1), against a TDLib that keeps one download a file. */
class ArchiveHeadReaderTest {

    private val dir = kotlin.io.path.createTempDirectory("heads").toFile()

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private data class Ask(val id: Int, val offset: Long, val limit: Long, val priority: Int = Priorities.PLAYBACK)

    /** Each file's [contents]; an ask brings its bytes [delayPolls] looks later, or never. */
    private class FakeTd(val dir: File, val contents: Map<Int, ByteArray>) : TdFileCalls {
        override val fileUpdates: Flow<UpdateFile> = emptyFlow()
        val asks = CopyOnWriteArrayList<Ask>()
        val cancels = CopyOnWriteArrayList<Int>()
        val running = HashSet<Int>()
        var mostAtOnce = 0
        var delayPolls = 0
        var silent = false
        var refuse = false
        private val pending = HashMap<Int, Pair<Ask, Int>>()
        private val have = HashMap<Int, MutableList<LongRange>>()

        private fun disk(id: Int) = File(dir, "f$id")

        fun seed(id: Int, offset: Long, length: Long) = synchronized(this) {
            val bytes = contents.getValue(id)
            val end = minOf(bytes.size.toLong(), offset + length)
            RandomAccessFile(disk(id), "rw").use {
                it.seek(offset)
                it.write(bytes, offset.toInt(), (end - offset).toInt())
            }
            val _ = have.getOrPut(id) { ArrayList() }.add(offset until end)
        }

        private fun prefix(id: Int, offset: Long): Long = have[id].orEmpty().filter { offset in it }.maxOfOrNull { it.last + 1 - offset } ?: 0L

        override suspend fun getFile(fileId: Int): TdCallResult<TdFile> = synchronized(this) {
            val size = contents.getValue(fileId).size.toLong()
            TdCallResult.Ok(
                TdFile(
                    fileId, size, size,
                    LocalFile(disk(fileId).path, true, true, fileId in running, false, 0, 0, 0),
                    RemoteFile("r$fileId", "u$fileId", false, true, size),
                ),
            )
        }

        override suspend fun getFileDownloadedPrefixSize(fileId: Int, offset: Long): Long {
            synchronized(this) {
                val waiting = pending[fileId]
                if (waiting != null && !silent) {
                    if (waiting.second <= 0) {
                        val ask = waiting.first
                        seed(fileId, ask.offset, if (ask.limit > 0) ask.limit else Long.MAX_VALUE / 2)
                        val _ = pending.remove(fileId)
                    } else {
                        pending[fileId] = waiting.first to waiting.second - 1
                    }
                }
                return prefix(fileId, offset)
            }
        }

        override suspend fun downloadFile(fileId: Int, priority: Int, offset: Long, limit: Long, synchronous: Boolean): TdCallResult<TdFile> {
            synchronized(this) {
                asks += Ask(fileId, offset, limit, priority)
                if (refuse) return TdCallResult.Failure(429, "Too Many Requests: retry after 30")
                running += fileId
                mostAtOnce = maxOf(mostAtOnce, running.size)
                pending[fileId] = Ask(fileId, offset, limit) to delayPolls
            }
            return getFile(fileId)
        }

        override suspend fun cancelDownloadFile(fileId: Int, onlyIfPending: Boolean) {
            synchronized(this) {
                cancels += fileId
                running -= fileId
                val _ = pending.remove(fileId)
            }
        }

        override suspend fun deleteFile(fileId: Int) = Unit
    }

    private val clock = AtomicLong()

    /** Every look at the clock is half a second later. */
    private fun reader(td: FakeTd, played: Set<Int> = emptySet(), fetching: Set<Int> = emptySet()) = ArchiveHeadReader(
        td,
        td.contents.keys.sorted().map { ArchivePiece(td.contents.getValue(it).size.toLong(), it) },
        played = { it in played },
        fetching = { it in fetching },
        clockMs = { clock.addAndGet(500) },
        pollMs = 1,
    )

    private fun bytes(size: Int, seed: Int = 1) = Random(seed).nextBytes(size)

    @Test
    fun `a read asks for a bounded stretch, cancels it, and serves the next small read from memory`() = runBlocking {
        val data = bytes(3_000_000)
        val td = FakeTd(dir, mapOf(1 to data))
        val reader = reader(td)
        assertArrayEquals(data.copyOfRange(10, 17), reader.read(10, 7))
        assertArrayEquals(data.copyOfRange(100, 200), reader.read(100, 100))
        assertEquals(listOf(Ask(1, 0, ArchiveHeadReader.MIN_ASK)), td.asks.toList())
        assertEquals(listOf(1), td.cancels.toList())
        assertArrayEquals(data.copyOfRange(1_000_000, 2_800_000), reader.read(1_000_000, 1_800_000))
        assertTrue(td.asks.all { it.limit in ArchiveHeadReader.MIN_ASK..ArchiveHeadReader.MAX_ASK })
        assertTrue(td.running.isEmpty())
    }

    @Test
    fun `bytes on the disk ask nothing`() = runBlocking {
        val data = bytes(200_000)
        val td = FakeTd(dir, mapOf(1 to data))
        td.seed(1, 0, data.size.toLong())
        assertArrayEquals(data.copyOfRange(70_000, 70_100), reader(td).read(70_000, 100))
        assertTrue(td.asks.isEmpty() && td.cancels.isEmpty())
    }

    @Test
    fun `a file a player or a download has is asked without an end and never cancelled`() = runBlocking {
        val data = bytes(200_000)
        val td = FakeTd(dir, mapOf(1 to data, 2 to data))
        val reader = reader(td, played = setOf(1), fetching = setOf(2))
        assertArrayEquals(data.copyOfRange(0, 7), reader.read(0, 7))
        assertArrayEquals(data.copyOfRange(0, 7), reader.read(data.size.toLong(), 7))
        assertEquals(listOf(Ask(1, 0, 0), Ask(2, 0, 0, Priorities.DOWNLOAD)), td.asks.toList())
        assertTrue(td.cancels.isEmpty())
    }

    @Test
    fun `a whole fetch and an iOS stream count as a player`() = runBlocking {
        val data = bytes(200_000)
        val td = FakeTd(dir, mapOf(1 to data, 2 to data))
        val reader = ArchiveHeadReader(td, listOf(ArchivePiece(200_000, 1), ArchivePiece(200_000, 2)), pollMs = 1)
        OfflineDownloads.playerHas = { it == 2 }
        try {
            OfflineDownloads.playerFetching(1) { assertArrayEquals(data.copyOfRange(0, 7), reader.read(0, 7)) }
            assertArrayEquals(data.copyOfRange(0, 7), reader.read(200_000, 7))
        } finally {
            OfflineDownloads.playerHas = { false }
        }
        assertEquals(listOf(Ask(1, 0, 0), Ask(2, 0, 0)), td.asks.toList())
        assertTrue(td.cancels.isEmpty())
    }

    @Test
    fun `the disk is read on the reader's own dispatcher`() = runBlocking {
        val data = bytes(200_000)
        val td = FakeTd(dir, mapOf(1 to data))
        td.seed(1, 0, data.size.toLong())
        val dispatched = AtomicInteger()
        val io = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                dispatched.incrementAndGet()
                Dispatchers.IO.dispatch(context, block)
            }
        }
        assertArrayEquals(data.copyOfRange(0, 7), ArchiveHeadReader(td, listOf(ArchivePiece(200_000, 1)), io = io).read(0, 7))
        assertTrue(dispatched.get() > 0)
    }

    @Test
    fun `a slow line is waited for without a second ask`() = runBlocking {
        val data = bytes(200_000)
        val td = FakeTd(dir, mapOf(1 to data)).apply { delayPolls = 10 } // 5 s of the fake clock
        assertArrayEquals(data.copyOfRange(0, 7), reader(td).read(0, 7))
        assertEquals(1, td.asks.size)
    }

    @Test
    fun `a part that never answers is asked again three times, then given up and cancelled`() = runBlocking {
        val td = FakeTd(dir, mapOf(1 to bytes(200_000))).apply { silent = true }
        assertNull(reader(td).read(0, 7))
        assertEquals(4, td.asks.size)
        assertTrue(td.running.isEmpty())
    }

    @Test
    fun `a flood wait refusal is not asked again`() = runBlocking {
        val td = FakeTd(dir, mapOf(1 to bytes(200_000))).apply { refuse = true }
        assertNull(reader(td).read(0, 7))
        assertEquals(1, td.asks.size)
    }

    @Test
    fun `an open given up leaves nothing downloading`() = runBlocking {
        val td = FakeTd(dir, mapOf(1 to bytes(200_000))).apply { silent = true }
        val reader = ArchiveHeadReader(td, listOf(ArchivePiece(200_000, 1)), pollMs = 1)
        val read = async(Dispatchers.Default) { reader.read(0, 7) }
        while (td.asks.isEmpty()) delay(1)
        read.cancelAndJoin()
        assertTrue(td.running.isEmpty())
    }

    @Test
    fun `a read across pieces, a local one among them, and past the end`() = runBlocking {
        val first = bytes(100_000, 2)
        val second = bytes(100_000, 3)
        val td = FakeTd(dir, mapOf(1 to first))
        val local = object : ZipSource {
            override val size = second.size.toLong()
            override suspend fun read(offset: Long, length: Int) = second.copyOfRange(offset.toInt(), minOf(second.size, offset.toInt() + length))
        }
        val reader = ArchiveHeadReader(td, listOf(ArchivePiece(first.size.toLong(), 1), ArchivePiece(local.size, local = local)), pollMs = 1)
        assertArrayEquals((first + second).copyOfRange(99_990, 100_010), reader.read(99_990, 20))
        assertEquals(0, reader.read(200_000, 5)?.size)
        assertNull(reader.read(-1, 5))
    }

    @Test
    fun `a 26 part set opens with four parts at once, one far place a part, and nothing left behind`() = runBlocking {
        val video = bytes(26 * 300_000, 4)
        val sets = (0 until 26).map { index ->
            val entry = RarFixtures.Entry(
                "v.mkv", video.copyOfRange(index * 300_000, (index + 1) * 300_000), unpacked = video.size.toLong(),
                splitBefore = index > 0, splitAfter = index < 25,
            )
            RarFixtures.rar5(entry)
        }
        val td = FakeTd(dir, sets.withIndex().associate { (i, b) -> i + 1 to b }).apply { delayPolls = 3 }
        val opened = ArchiveWindows.open(reader(td), sets.map { it.size.toLong() })
        assertTrue("$opened", opened is ArchiveWindows.Opened.Plays)
        assertEquals(video.size.toLong(), (opened as ArchiveWindows.Opened.Plays).windows.sumOf { it.length })
        assertTrue("${td.mostAtOnce} at once", td.mostAtOnce in 2..4)
        // Only the first part's walk goes past its video to the end of its volume.
        assertTrue("${td.asks.size} asks", td.asks.size <= 27)
        assertTrue(td.asks.all { it.limit > 0 })
        assertTrue(td.running.isEmpty())
    }
}
