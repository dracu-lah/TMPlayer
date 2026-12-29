package com.tmplayer.player

import dev.g000sha256.tdl.dto.File as TdFile
import dev.g000sha256.tdl.dto.LocalFile
import dev.g000sha256.tdl.dto.RemoteFile
import dev.g000sha256.tdl.dto.UpdateFile
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.Priorities
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** A download begun at byte 0 may be on Telegram's CDN, where TDLib ignores a later offset (N6 finding 2). */
class TdByteWindowJumpTest {

    private val disk = File.createTempFile("jump", ".mkv").also { RandomAccessFile(it, "rw").use { f -> f.setLength(SIZE) } }

    @After
    fun tearDown() {
        TdByteWindow.purgeWarmState()
        TdByteWindow.clockNs = System::nanoTime
        TdByteWindow.pollIntervalMs = 1_000
        TdByteWindow.leaveTheStart = true
        TdByteWindow.warmGraceMs = TdByteWindow.WARM_CLOSE_GRACE_MS
        TdByteWindow.isFetching = OfflineDownloads::isFetching
        disk.delete()
    }

    /** A CDN download: once asked from 0, later offsets change what it says and nothing else. */
    private class CdnTd(val path: String) : TdFileCalls {
        override val fileUpdates: Flow<UpdateFile> = MutableSharedFlow()
        val calls = CopyOnWriteArrayList<String>()
        private var offset = 0L
        private var prefix = 0L
        private var active = false
        private var cdn = false
        private var held = 0L
        @Volatile var priority = 0

        override suspend fun getFile(fileId: Int): TdCallResult<TdFile> {
            if (cdn) held += 1L shl 20
            return TdCallResult.Ok(
                TdFile(
                    fileId, SIZE, SIZE, LocalFile(path, true, true, active, false, offset, prefix, held),
                    RemoteFile("r", "u$fileId", false, true, SIZE),
                ),
            )
        }

        override suspend fun getFileDownloadedPrefixSize(fileId: Int, offset: Long): Long =
            if (offset == this.offset) prefix else 0L

        override suspend fun downloadFile(fileId: Int, priority: Int, offset: Long, limit: Long, synchronous: Boolean): TdCallResult<TdFile> {
            this.priority = priority
            calls += "ask $offset"
            this.offset = offset
            active = true
            if (offset == 0L) cdn = true
            prefix = if (cdn) 0 else 1L shl 20
            return getFile(fileId)
        }

        override suspend fun cancelDownloadFile(fileId: Int, onlyIfPending: Boolean) {
            calls += "cancel"
            active = false
            cdn = false
        }

        override suspend fun deleteFile(fileId: Int) = Unit
    }

    private fun open(td: TdFileCalls, id: Int, tickMs: Long = 20): TdByteWindow {
        val ticks = AtomicLong()
        TdByteWindow.clockNs = { ticks.addAndGet(tickMs * 1_000_000) }
        TdByteWindow.pollIntervalMs = 2
        return TdByteWindow(td, Any()).also { it.watch(id); runBlocking { val _ = it.lookUp() } }
    }

    @Test
    fun `a far jump from a download begun at 0 cancels before it asks`() = runBlocking {
        val td = CdnTd(disk.path)
        val window = open(td, 77)
        window.requestDownloadFrom(0)
        val far = 100L * 1024 * 1024
        val _ = withTimeout(10_000) { window.awaitBytesAt(far) }
        assertEquals(listOf("ask 0", "cancel", "ask $far"), td.calls.toList())
        window.close()
    }

    @Test
    fun `byte 0 stuck with bytes arriving is asked from byte 1 once`() = runBlocking {
        val td = CdnTd(disk.path)
        // The first part is read from 0 although the download was asked from 1.
        val reading = object : TdFileCalls by td {
            override suspend fun getFileDownloadedPrefixSize(fileId: Int, offset: Long): Long =
                if (offset == 0L && td.calls.lastOrNull() == "ask 1") 1L shl 20 else 0L
        }
        val window = open(reading, 78, tickMs = 200)
        window.requestDownloadFrom(0)
        assertEquals(1L shl 20, withTimeout(10_000) { window.awaitBytesAt(0) })
        assertEquals(listOf("ask 0", "cancel", "ask 1"), td.calls.toList())
        window.close()
    }

    @Test
    fun `switched off, a jump asks without a cancel`() = runBlocking {
        TdByteWindow.leaveTheStart = false
        val td = CdnTd(disk.path)
        val window = open(td, 79)
        window.requestDownloadFrom(0)
        val far = 100L * 1024 * 1024
        window.requestUnlessOnDisk(far)
        assertEquals(listOf("ask 0", "ask $far"), td.calls.toList())
        window.close()
    }

    /** [td], with Telegram's speed limit on or off. */
    private fun limited(td: CdnTd, on: Boolean): TdFileCalls = object : TdFileCalls by td {
        override val speedLimited: Boolean get() = on
    }

    /** A download running from 1 MB, then seeks far from it: what TDLib heard. */
    private fun seeksFrom1Mb(calls: TdFileCalls, td: CdnTd, id: Int, tickMs: Long, vararg to: Long): List<String> = runBlocking {
        val window = open(calls, id, tickMs)
        window.requestDownloadFrom(MB)
        // What TDLib says of it, as its updates would: the download is running.
        val _ = window.awaitBytesAt(MB)
        for (target in to) window.requestUnlessOnDisk(target)
        window.close()
        td.calls.toList()
    }

    @Test
    fun `limited, a seek cancels before it asks`() {
        val td = CdnTd(disk.path)
        assertEquals(listOf("ask $MB", "cancel", "ask ${100 * MB}"), seeksFrom1Mb(limited(td, true), td, 81, 1, 100 * MB))
    }

    @Test
    fun `not limited and just asked, a seek asks without a cancel`() {
        val td = CdnTd(disk.path)
        assertEquals(listOf("ask $MB", "ask ${100 * MB}"), seeksFrom1Mb(limited(td, false), td, 82, 1, 100 * MB))
    }

    @Test
    fun `a download quiet for half a second is cancelled at a seek`() {
        val td = CdnTd(disk.path)
        assertEquals(listOf("ask $MB", "cancel", "ask ${100 * MB}"), seeksFrom1Mb(limited(td, false), td, 83, 600, 100 * MB))
    }

    @Test
    fun `limited, five seeks in a row are five cancels and five asks`() {
        val td = CdnTd(disk.path)
        val places = longArrayOf(30 * MB, 60 * MB, 90 * MB, 120 * MB, 150 * MB)
        val heard = seeksFrom1Mb(limited(td, true), td, 84, 1, *places)
        assertEquals(listOf("ask $MB") + places.flatMap { listOf("cancel", "ask $it") }, heard)
    }

    @Test
    fun `limited, a queued download is never cancelled`() {
        val id = 85
        val row = DownloadRequest(
            fileId = id, title = "v", sizeBytes = SIZE, chatId = 1, messageId = 2,
            chatTitle = "c", durationSec = 1, mimeType = "video/mp4", fileName = "v.mp4",
        )
        OfflineDownloads.note(OfflineDownloads.Progress(row, 0, SIZE, OfflineDownloads.Stage.Queued))
        try {
            val td = CdnTd(disk.path)
            assertEquals(listOf("ask $MB", "ask ${100 * MB}"), seeksFrom1Mb(limited(td, true), td, id, 600, 100 * MB))
        } finally {
            OfflineDownloads.forget(id)
        }
    }

    @Test
    fun `the last player of a downloading file puts the download's priority back`() = runBlocking {
        TdByteWindow.warmGraceMs = 0
        TdByteWindow.isFetching = { it == 80 }
        val td = CdnTd(disk.path)
        val first = open(td, 80)
        val second = TdByteWindow(td, Any()).also { it.watch(80) }
        first.close()
        delay(100)
        assertEquals(emptyList<String>(), td.calls.toList())
        second.close()
        withTimeout(5_000) { while (td.calls.isEmpty()) delay(5) }
        assertEquals(listOf("ask 0"), td.calls.toList())
        assertEquals(Priorities.DOWNLOAD, td.priority)
    }

    private companion object {
        const val SIZE = 200L * 1024 * 1024
        const val MB = 1024L * 1024
    }
}
