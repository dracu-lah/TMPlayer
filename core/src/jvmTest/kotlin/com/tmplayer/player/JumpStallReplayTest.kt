package com.tmplayer.player

import com.tmplayer.data.OfflineDownloads
import com.tmplayer.platform.LogSink
import com.tmplayer.platform.Logger
import dev.g000sha256.tdl.dto.File as TdFile
import dev.g000sha256.tdl.dto.LocalFile
import dev.g000sha256.tdl.dto.RemoteFile
import dev.g000sha256.tdl.dto.UpdateFile
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Bytes pour in elsewhere while the part at the read hangs: what is asked for, and when the line is reopened. */
class JumpStallReplayTest {
    private val disk = File.createTempFile("stall", ".mkv").also { RandomAccessFile(it, "rw").use { f -> f.setLength(200 * MB) } }

    @After
    fun tearDown() {
        TdByteWindow.purgeWarmState()
        TdByteWindow.clockNs = System::nanoTime
        TdByteWindow.pollIntervalMs = 1_000
        TdByteWindow.stallTimeoutMs = TdByteWindow.STALL_TIMEOUT_MS
        TdByteWindow.reopenOnStall = false
        TdByteWindow.reopenedNs = null
        TdByteWindow.isDownloading = OfflineDownloads::isDownloading
        Logger.sink = sink
        disk.delete()
    }

    private val sink = Logger.sink
    private val ticks = AtomicLong()

    /**
     * The part lands at ask number [landsAfter]; the first ask is the jump to [target] itself, the
     * rest are nudges. With [elsewhere] 0 nothing arrives anywhere.
     */
    private inner class PartsTd(val target: Long, val landsAfter: Int, val elsewhere: Long = MB) : TdFileCalls {
        override val fileUpdates: Flow<UpdateFile> = MutableSharedFlow()
        val log = CopyOnWriteArrayList<String>()
        private var offset = 0L
        private var held = 0L
        private var asks = 0
        private val landed get() = asks >= landsAfter
        private val partEnd = (target / PART + 1) * PART

        override suspend fun getFile(fileId: Int): TdCallResult<TdFile> {
            held += elsewhere
            // TDLib counts one run from the place asked for: a missing part there hides the rest.
            val prefix = if (landed && offset / PART == target / PART) partEnd - offset else 0L
            return TdCallResult.Ok(
                TdFile(
                    fileId, disk.length(), disk.length(), LocalFile(disk.path, true, true, true, false, offset, prefix, held),
                    RemoteFile("r", "u$fileId", false, true, disk.length()),
                ),
            )
        }

        override suspend fun getFileDownloadedPrefixSize(fileId: Int, offset: Long): Long =
            if (landed && offset / PART == target / PART) partEnd - offset else 0L

        override suspend fun downloadFile(fileId: Int, priority: Int, offset: Long, limit: Long, synchronous: Boolean): TdCallResult<TdFile> {
            log += "ask $offset"
            this.offset = offset
            asks++
            return getFile(fileId)
        }

        override suspend fun cancelDownloadFile(fileId: Int, onlyIfPending: Boolean) {
            log += "cancel"
        }

        override suspend fun deleteFile(fileId: Int) = Unit

        override suspend fun reopenLine(): Boolean {
            log += "reopen"
            return true
        }
    }

    private fun waitAt(td: PartsTd, id: Int) = runBlocking {
        TdByteWindow.clockNs = { ticks.addAndGet(20_000_000L) }
        TdByteWindow.pollIntervalMs = 2
        val window = TdByteWindow(td, Any())
        window.watch(id)
        val _ = window.lookUp()
        val _ = withTimeout(20_000) { window.awaitBytesAt(td.target) }
        window.close()
    }

    @Test
    fun `the missing part is asked for from its own place every time`() {
        val td = PartsTd(TARGET, landsAfter = 3)
        waitAt(td, 91)
        assertEquals(List(3) { listOf("cancel", "ask $TARGET") }.flatten(), td.log.toList())
    }

    @Test
    fun `a part missing while others arrive reopens the line once`() {
        TdByteWindow.reopenOnStall = true
        val td = PartsTd(TARGET, landsAfter = 3)
        waitAt(td, 92)
        assertEquals(JUMP + listOf("cancel", "reopen", "ask $TARGET", "cancel", "ask $TARGET"), td.log.toList())
    }

    @Test
    fun `not reopened again within 30 s of the last one`() {
        TdByteWindow.reopenOnStall = true
        waitAt(PartsTd(TARGET, landsAfter = 2), 93)
        val soon = PartsTd(TARGET, landsAfter = 2)
        waitAt(soon, 94)
        assertEquals(JUMP + listOf("cancel", "ask $TARGET"), soon.log.toList())
        ticks.addAndGet(30_000_000_000L)
        val later = PartsTd(TARGET, landsAfter = 2)
        waitAt(later, 95)
        assertEquals(JUMP + listOf("cancel", "reopen", "ask $TARGET"), later.log.toList())
    }

    @Test
    fun `not reopened for a file being downloaded`() {
        TdByteWindow.reopenOnStall = true
        TdByteWindow.isDownloading = { true }
        val td = PartsTd(TARGET, landsAfter = 2)
        waitAt(td, 96)
        assertEquals(JUMP + "ask $TARGET", td.log.toList())
    }

    @Test
    fun `not reopened when nothing arrives anywhere`() {
        TdByteWindow.reopenOnStall = true
        TdByteWindow.stallTimeoutMs = 8_000
        val td = PartsTd(TARGET, landsAfter = Int.MAX_VALUE, elsewhere = 0)
        val _ = assertThrows(IOException::class.java) { waitAt(td, 97) }
        assertFalse("reopen" in td.log)
    }

    @Test
    fun `not reopened when switched off`() {
        val td = PartsTd(TARGET, landsAfter = 2)
        waitAt(td, 98)
        assertEquals(JUMP + listOf("cancel", "ask $TARGET"), td.log.toList())
    }

    @Test
    fun `reopening tells no other reader that the line is back`() {
        TdByteWindow.reopenOnStall = true
        val before = LineWatch.ups.value
        val td = PartsTd(TARGET, landsAfter = 2)
        waitAt(td, 99)
        assertTrue("reopen" in td.log)
        assertEquals(before, LineWatch.ups.value)
    }

    @Test
    fun `the log says what was asked, what was missing and when it landed`() {
        TdByteWindow.reopenOnStall = true
        val lines = CopyOnWriteArrayList<String>()
        Logger.sink = object : LogSink {
            override fun i(tag: String, message: String) {
                lines += message
            }

            override fun w(tag: String, message: String, error: Throwable?) = Unit
        }
        waitAt(PartsTd(TARGET, landsAfter = 2), 100)
        for (want in listOf(
            "File 100: ask $TARGET limit 0",
            "File 100: missing $TARGET, \\d+ KB elsewhere in \\d+ ms, reopened yes",
            "File 100: $TARGET landed after 1 nudges, \\d+ ms since the last ask, reopened \\d+ ms ago",
        )) {
            assertTrue("$want not in $lines", lines.any { Regex(want).matches(it) })
        }
    }

    private companion object {
        const val MB = 1024L * 1024
        const val PART = 512L * 1024
        const val TARGET = 201 * PART + 1_000
        val JUMP = listOf("cancel", "ask $TARGET")
    }
}
