package com.tmplayer.player

import com.tmplayer.data.Accounts
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.OwnedSessions
import com.tmplayer.data.Priorities
import com.tmplayer.data.StreamPulse
import com.tmplayer.data.ZipSource
import com.tmplayer.platform.Logger
import dev.g000sha256.tdl.TdlClient
import dev.g000sha256.tdl.dto.File as TdFile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile

/**
 * One piece of an archive as [ArchiveHeadReader] reads it: a Telegram file ([fileId]), or one
 * already on this device, read through [local].
 */
class ArchivePiece(val size: Long, val fileId: Int = 0, val local: ZipSource? = null)

/**
 * The reader of an archive's headers, for opening it: every ask of Telegram is bounded
 * ([MIN_ASK] to [MAX_ASK]) and cancelled once its bytes are here, so no part is left downloading
 * beside the video (TMP-9VCK: 26 parts each asked to their end). Reads of different pieces may run
 * side by side, and the disk is read on [io], so any thread may call. A file the viewer's download
 * is pulling, or a player has, is asked for without an end and never cancelled: TDLib keeps one
 * download a file, and that one is theirs.
 */
class ArchiveHeadReader internal constructor(
    private val calls: TdFileCalls,
    private val pieces: List<ArchivePiece>,
    private val played: (Int) -> Boolean = OfflineDownloads::hasPlayer,
    private val fetching: (Int) -> Boolean = OfflineDownloads::isFetching,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000 },
    private val pollMs: Long = POLL_MS,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ZipSource {

    constructor(td: TdlClient, pieces: List<ArchivePiece>) : this(RealTdFileCalls(td), pieces)

    private val owner = Accounts.stamp

    override val size: Long = pieces.sumOf { it.size }

    private class Held(val start: Long, val bytes: ByteArray) {
        fun covers(at: Long) = at >= start && at < start + bytes.size
    }

    /** The last stretch read of each piece: a header walk takes many small reads from one place. */
    private val last = arrayOfNulls<Held>(pieces.size)

    override suspend fun read(offset: Long, length: Int): ByteArray? {
        if (offset < 0 || length < 0) return null
        val want = minOf(length.toLong(), size - offset).coerceAtLeast(0).toInt()
        val out = ByteArray(want)
        var got = 0
        var index = 0
        var start = 0L
        while (got < want) {
            val at = offset + got
            while (index < pieces.size - 1 && at >= start + pieces[index].size) start += pieces[index++].size
            val inside = at - start
            val n = minOf((want - got).toLong(), pieces[index].size - inside).toInt()
            if (n <= 0) return null
            val piece = pieces[index]
            val local = piece.local
            val part = if (local != null) withContext(io) { local.read(inside, n) } else readTelegram(index, inside, n)
            if (part == null || part.isEmpty()) return null
            val copied = minOf(part.size, n)
            part.copyInto(out, got, 0, copied)
            got += copied
        }
        return out
    }

    /** Some of the [length] bytes at [at] of piece [index], at least one, or null when they cannot be had. */
    private suspend fun readTelegram(index: Int, at: Long, length: Int): ByteArray? {
        val kept = last[index]?.takeIf { it.covers(at) } ?: fetch(index, at, length)?.also { last[index] = it } ?: return null
        val from = (at - kept.start).toInt()
        if (from < 0 || from >= kept.bytes.size) return null
        return kept.bytes.copyOfRange(from, minOf(kept.bytes.size, from + length))
    }

    private suspend fun fetch(index: Int, at: Long, length: Int): Held? {
        val piece = pieces[index]
        val id = piece.fileId
        if (id <= 0 || !OwnedSessions.mayAct(owner)) return null
        val start = at - at % MIN_ASK
        val need = minOf(piece.size - start, (at - start + length).coerceIn(MIN_ASK, MAX_ASK))
        val file = calls.getFile(id).valueOrNull ?: return null
        if (file.local.isDownloadingCompleted || calls.getFileDownloadedPrefixSize(id, start) >= need) {
            return fromDisk(file, start, need)
        }
        val theirs = held(id)
        if (!theirs) StreamWarmup.claim(id)
        var asked = false
        suspend fun ask(): Boolean {
            asked = true
            // A download keeps its own priority: asked higher it would stay above the next piece.
            val priority = if (fetching(id) && !played(id)) Priorities.DOWNLOAD else Priorities.PLAYBACK
            val result = calls.downloadFile(id, priority, start, if (held(id)) 0 else need, false)
            result.errorMessage?.let { Logger.i(TAG, "file $id: a header read was refused: $it") }
            return result.errorMessage == null
        }
        try {
            if (!ask()) return null
            var have = 0L
            var movedAt = clockMs()
            var asks = 0
            while (true) {
                val now = calls.getFileDownloadedPrefixSize(id, start)
                if (now > have) {
                    have = now
                    movedAt = clockMs()
                    StreamPulse.notePlayed(System.currentTimeMillis(), owner)
                }
                if (have >= need) break
                if (!OwnedSessions.mayAct(owner)) return null
                val idle = clockMs() - movedAt
                if (idle >= TdByteWindow.STALL_TIMEOUT_MS) {
                    Logger.i(TAG, "file $id: no bytes for a header read at $start, giving up")
                    return null
                }
                if (DownloadWindow.shouldReask(idle, asks, false)) {
                    asks++
                    if (!held(id)) calls.cancelDownloadFile(id, onlyIfPending = false)
                    if (!ask()) return null
                }
                delay(pollMs)
            }
            val now = calls.getFile(id).valueOrNull ?: return null
            return fromDisk(now, start, need)
        } finally {
            // Also when the open was given up (Back, the app closed): nothing is left downloading.
            if (asked && !theirs) {
                withContext(NonCancellable) { if (!held(id)) calls.cancelDownloadFile(id, onlyIfPending = false) }
            }
        }
    }

    private fun held(id: Int) = played(id) || fetching(id)

    private suspend fun fromDisk(file: TdFile, start: Long, need: Long): Held? = withContext(io) {
        val path = file.local.path.takeIf { it.isNotBlank() } ?: return@withContext null
        runCatching {
            RandomAccessFile(File(path), "r").use { disk ->
                val n = minOf(need, disk.length() - start).toInt()
                if (n <= 0) return@use null
                disk.seek(start)
                Held(start, ByteArray(n).also { disk.readFully(it) })
            }
        }.getOrNull()
    }

    companion object {
        /** What one ask of Telegram brings, at least and at most. */
        const val MIN_ASK = 64L * 1024
        const val MAX_ASK = 512L * 1024

        private const val POLL_MS = 30L
        private const val TAG = "Archive"
    }
}
