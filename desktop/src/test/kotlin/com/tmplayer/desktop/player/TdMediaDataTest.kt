package com.tmplayer.desktop.player

import com.tmplayer.platform.LogSink
import com.tmplayer.platform.Logger
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import kotlin.concurrent.thread
import kotlin.random.Random

/** The streaming input against a file that fills while it is read, like TDLib's partial file. */
class TdMediaDataTest {

    private lateinit var dir: File
    private lateinit var source: File
    private val opened = mutableListOf<GrowingFileBytes>()

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("tdmediadata").toFile()
        source = File(dir, "source.mkv")
        source.writeBytes(Random(42).nextBytes(SIZE))
    }

    @After
    fun tearDown() {
        opened.forEach { it.close() }
        dir.deleteRecursively()
    }

    private fun growing(rate: Long = 8L * 1024 * 1024, latency: Long = 100) =
        GrowingFileBytes(source, File(dir, "part-${opened.size}"), rate, latency).also { opened += it }

    private fun expected(at: Long, length: Int): ByteArray = RandomAccessFile(source, "r").use {
        ByteArray(length).also { b ->
            it.seek(at)
            it.readFully(b)
        }
    }

    private fun readFully(input: StreamInput, length: Int): ByteArray {
        val out = ByteArray(length)
        var done = 0
        while (done < length) {
            val n = input.read(out, done, length - done)
            if (n < 0) break
            done += n
        }
        return out.copyOf(done)
    }

    @Test
    fun `sequential reads return the file`() {
        val input = StreamInput(growing(), Job())
        assertEquals(SIZE.toLong(), input.size)
        val head = readFully(input, 3 * MB)
        assertArrayEquals(expected(0, 3 * MB), head)
        assertEquals(3L * MB, input.position)
    }

    @Test
    fun `a far seek re-aims the download and reads the right bytes`() {
        val bytes = growing()
        val input = StreamInput(bytes, Job())
        readFully(input, 64 * 1024)
        val far = 15L * MB + 123
        input.seekTo(far)
        val got = readFully(input, 100_000)
        assertArrayEquals(expected(far, 100_000), got)
        assertTrue("download should have moved", bytes.reaims >= 1)
    }

    @Test
    fun `the end of the file reads as -1`() {
        val input = StreamInput(growing(rate = 64L * 1024 * 1024), Job())
        input.seekTo(SIZE.toLong() - 10)
        assertArrayEquals(expected(SIZE.toLong() - 10, 10), readFully(input, 10))
        assertEquals(-1, input.read(ByteArray(4), 0, 4))
        assertEquals(0L, input.bytesRemaining)
    }

    @Test
    fun `a blocked read ends quietly when the session is cancelled`() {
        // A trickle, so the far read is certainly still waiting when the session ends.
        val session = Job()
        val input = StreamInput(growing(rate = 1024, latency = 60_000), session)
        input.seekTo(20L * MB)
        var result: Any? = null
        val reader = thread {
            result = try {
                input.read(ByteArray(16), 0, 16)
            } catch (e: Throwable) {
                e
            }
        }
        Thread.sleep(300)
        session.cancel()
        reader.join(5_000)
        assertTrue("reader should have returned", !reader.isAlive)
        // The end of the stream, not an exception mediamp's bridge would print as a stack trace.
        assertEquals(-1, result)
        assertFalse(input.gaveUpOnTelegram)
    }

    @Test
    fun `close stops a waiting read and reads after it end quietly`() {
        val input = StreamInput(growing(rate = 1024, latency = 60_000), Job())
        input.seekTo(20L * MB)
        var result: Any? = null
        val reader = thread {
            result = try {
                input.read(ByteArray(16), 0, 16)
            } catch (e: Throwable) {
                e
            }
        }
        Thread.sleep(300)
        input.close()
        input.close()
        reader.join(5_000)
        assertEquals(-1, result)
        assertEquals(-1, input.read(ByteArray(1), 0, 1))
    }

    @Test
    fun `the reads the player lets go of are logged once, not once a retry`() {
        val lines = mutableListOf<String>()
        val before = Logger.sink
        Logger.sink = object : LogSink {
            override fun i(tag: String, message: String) {
                synchronized(lines) { lines += "$tag $message" }
            }

            override fun w(tag: String, message: String, error: Throwable?) {
                synchronized(lines) { lines += "$tag $message ${error?.javaClass?.simpleName}" }
            }
        }
        try {
            val session = Job()
            val input = StreamInput(growing(rate = 1024, latency = 60_000), session)
            input.seekTo(20L * MB)
            val reader = thread { runCatching { input.read(ByteArray(16), 0, 16) } }
            Thread.sleep(300)
            session.cancel()
            reader.join(5_000)
            // mpv asks again a few times after a failed read: each is the end, and silent.
            repeat(4) { assertEquals(-1, input.read(ByteArray(16), 0, 16)) }
            val ours = synchronized(lines) { lines.filter { it.startsWith("StreamInput") } }
            assertEquals(ours.toString(), 1, ours.size)
            assertTrue(ours.single(), ours.single().contains("Reads ended"))
        } finally {
            Logger.sink = before
        }
    }

    @Test
    fun `a read waiting on Telegram says where, and Try again asks there without cancelling it`() {
        val bytes = Scripted(size = 10L * MB)
        val data = TdMediaData(bytes, "test/scripted.mkv")
        val input = runBlocking { data.createInput(Job()) } as StreamInput
        input.seekTo(3L * MB)
        var result: Any? = null
        val reader = thread {
            result = try {
                input.read(ByteArray(16), 0, 16)
            } catch (e: Throwable) {
                e
            }
        }
        val deadline = System.currentTimeMillis() + 5_000
        while (data.waitingAt() == null && System.currentTimeMillis() < deadline) Thread.sleep(10)
        assertEquals(3L * MB, data.waitingAt())
        assertTrue(runBlocking { data.askAgainWhereWaiting() })
        assertEquals(listOf(3L * MB), bytes.askedAgain)
        // The read is still the same read, and gets its bytes once they come.
        assertTrue(reader.isAlive)
        bytes.arrive()
        reader.join(5_000)
        assertEquals(16, result)
        assertEquals(null, data.waitingAt())
        // Nothing waits now: Try again reopens instead.
        assertFalse(runBlocking { data.askAgainWhereWaiting() })
        data.close()
    }

    @Test
    fun `a read that gives up on Telegram still fails, and the media says why`() {
        val bytes = Scripted(size = 10L * MB, failWith = IOException("Telegram stopped sending file 7 at byte 0"))
        val data = TdMediaData(bytes, "test/scripted.mkv")
        val input = runBlocking { data.createInput(Job()) } as StreamInput
        try {
            input.read(ByteArray(16), 0, 16)
            fail("a stall is a failure for mpv")
        } catch (_: IOException) {
        }
        assertTrue(input.gaveUpOnTelegram)
        assertTrue(data.gaveUpOnTelegram())
        // Remembered past the close, which mediamp does before the player reads the error.
        input.close()
        data.close()
        assertTrue(data.gaveUpOnTelegram())
    }

    @Test
    fun `a refused request keeps its own words and is not taken for a stall`() {
        val bytes = Scripted(size = 10L * MB, failWith = IOException("File 7 disappeared"))
        val data = TdMediaData(bytes, "test/scripted.mkv")
        val input = runBlocking { data.createInput(Job()) } as StreamInput
        try {
            input.read(ByteArray(16), 0, 16)
            fail("expected the failure")
        } catch (e: IOException) {
            assertEquals("File 7 disappeared", e.message)
        }
        assertFalse(data.gaveUpOnTelegram())
    }

    @Test
    fun `garbage failures never count as a stall and never throw`() {
        assertFalse(StreamInput.isStall(IOException()))
        assertFalse(StreamInput.isStall(IOException("")))
        assertFalse(StreamInput.isStall(IOException("\u0000".repeat(10_000))))
        assertFalse(StreamInput.isStall(IOException("telegram stopped sending")))
        assertTrue(StreamInput.isStall(IOException("Telegram stopped sending file 1 at byte 2")))
    }

    @Test
    fun `an end short of the video after a stall is not the end`() {
        assertTrue(StarvedEnd.isStarved(gaveUp = true, positionMs = 600_000, durationMs = 3_600_000))
        // The real end, or near enough, is the end whatever the reads did.
        assertFalse(StarvedEnd.isStarved(gaveUp = true, positionMs = 3_597_000, durationMs = 3_600_000))
        // No stall: mpv's end is the end.
        assertFalse(StarvedEnd.isStarved(gaveUp = false, positionMs = 600_000, durationMs = 3_600_000))
        // Garbage: unknown duration, negative position, huge values.
        assertFalse(StarvedEnd.isStarved(gaveUp = true, positionMs = 0, durationMs = 0))
        assertFalse(StarvedEnd.isStarved(gaveUp = true, positionMs = -5, durationMs = 3_600_000))
        assertFalse(StarvedEnd.isStarved(gaveUp = true, positionMs = 10, durationMs = Long.MIN_VALUE))
        assertTrue(StarvedEnd.isStarved(gaveUp = true, positionMs = 0, durationMs = Long.MAX_VALUE))
    }

    /**
     * Bytes that never arrive until [arrive], or fail at once with [failWith]: a read that waits
     * on Telegram, without a file.
     */
    private class Scripted(override val size: Long, private val failWith: IOException? = null) : StreamBytes {
        val askedAgain = java.util.concurrent.CopyOnWriteArrayList<Long>()
        private val here = kotlinx.coroutines.CompletableDeferred<Unit>()

        fun arrive() {
            here.complete(Unit)
        }

        override fun cachedAvailable(position: Long): Long? = if (here.isCompleted) size - position else null

        override suspend fun awaitBytesAt(position: Long): Long {
            failWith?.let { throw it }
            here.await()
            return size - position
        }

        override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int = length

        override suspend fun askAgain(position: Long) {
            askedAgain += position
        }

        override fun close() = Unit
    }

    @Test
    fun `media data closes its bytes once however often it is closed`() {
        var closes = 0
        val data = TdMediaData(growing(), "test/source.mkv") { closes++ }
        assertEquals(SIZE.toLong(), data.fileLength())
        data.close()
        data.close()
        assertEquals(1, closes)
        try {
            runBlocking { data.createInput(Job()) }
            fail("createInput after close")
        } catch (_: IOException) {
        }
    }

    private companion object {
        const val MB = 1024 * 1024
        const val SIZE = 24 * MB
    }
}
