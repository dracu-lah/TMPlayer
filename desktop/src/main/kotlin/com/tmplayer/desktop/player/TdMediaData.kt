package com.tmplayer.desktop.player

import com.tmplayer.platform.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.openani.mediamp.io.SeekableInput
import org.openani.mediamp.source.MediaExtraFiles
import org.openani.mediamp.source.SeekableInputMediaData
import java.io.EOFException
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.CoroutineContext

/**
 * A Telegram file (or anything else behind [StreamBytes]) as mediamp's seekable media.
 *
 * The desktop twin of Android's `TdDataSource`: mpv's demuxer thread calls [StreamInput.read],
 * which blocks until TDLib has the bytes, and a seek simply moves the read position so the next
 * read points TDLib there. Owns [bytes] and closes them once, however many times mediamp calls
 * [close] (it calls it twice).
 *
 * The index at the far end of a Matroska file is [com.tmplayer.player.StreamWarmup]'s to bring
 * early, and a read of it [com.tmplayer.player.TdByteWindow]'s to serve without moving the stream.
 *
 * @param onClose runs once, after the bytes are closed: where the caller stops the download.
 */
class TdMediaData(
    internal val bytes: StreamBytes,
    override val uri: String,
    private val onClose: () -> Unit = {},
) : SeekableInputMediaData {

    override val extraFiles: MediaExtraFiles = MediaExtraFiles()
    override val options: List<String> = emptyList()

    private val closed = AtomicBoolean(false)

    /** The inputs mpv reads through now, for [waitingAt] and [askAgainWhereWaiting]. */
    private val inputs = CopyOnWriteArrayList<StreamInput>()

    override fun fileLength(): Long = bytes.size

    override suspend fun createInput(coroutineContext: CoroutineContext): SeekableInput {
        if (closed.get()) throw IOException("Media closed")
        // The scrub preview's own decoder reads only what is on the disk ([PreviewReads]).
        if (PreviewReads.media === this) return DiskOnlyInput(bytes)
        return StreamInput(bytes, coroutineContext[Job], onClosed = ::forget).also { inputs += it }
    }

    /** A closed input leaves the list, and what it learned of Telegram stays here. */
    private fun forget(input: StreamInput) {
        if (input.gaveUpOnTelegram) gaveUp = true
        inputs.remove(input)
    }

    /** Where a read of this video waits on Telegram now, or null when none does. */
    fun waitingAt(): Long? = inputs.firstNotNullOfOrNull { it.waitingAt }

    /**
     * Whether a read of this video gave up waiting on Telegram (the read timeout, or "Telegram
     * stopped sending"): mpv hears a failed read as the end of the file and names a format error,
     * which said nothing true to a viewer whose bytes simply never came (HX111). The player says
     * this instead.
     */
    fun gaveUpOnTelegram(): Boolean = gaveUp || inputs.any { it.gaveUpOnTelegram }

    @Volatile
    private var gaveUp = false

    /**
     * Try again while a read waits: TDLib asked afresh for the bytes there, the read left waiting
     * rather than the video opened again, which cancelled the very reads the retry was for and
     * started the opening over (HX111). False when no read waits, for the caller to reopen instead.
     */
    suspend fun askAgainWhereWaiting(): Boolean {
        var asked = false
        for (input in inputs) {
            val at = input.waitingAt ?: continue
            bytes.askAgain(at)
            asked = true
        }
        return asked
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        if (inputs.any { it.gaveUpOnTelegram }) gaveUp = true
        val _ = runCatching { bytes.close() }
        val _ = runCatching { onClose() }
    }
}

/**
 * Every byte a [StreamInput] has handed mpv's demuxer, across files: the opening loader's line
 * ([com.tmplayer.player.OpeningProgress]) counts its own wait from the value when it began.
 */
object StreamReads {
    val delivered = java.util.concurrent.atomic.AtomicLong()
}

/**
 * Whether mpv's end of a video is really a read that gave up on Telegram: mpv takes a failed read
 * for the end of the file, and without this a minute's stall mid-video marked it watched, cleared
 * its place and played the next one (HX111).
 */
object StarvedEnd {
    /** How near the end a stop may come and still be the end, whatever the reads did. */
    const val END_SLACK_MS = 5_000L

    /**
     * True when a read of the video gave up on Telegram ([gaveUp]) and the stop at [positionMs] is
     * short of the end of [durationMs]. An unknown duration (0 or less) or a garbled position
     * (negative) is taken as the end, as before.
     */
    fun isStarved(gaveUp: Boolean, positionMs: Long, durationMs: Long): Boolean =
        gaveUp && durationMs > 0 && positionMs >= 0 && positionMs < durationMs - END_SLACK_MS
}

/**
 * Set while the engine asks mediamp's frame preview for a picture of one media: an input that
 * media makes then is the preview decoder's (mediamp makes it lazily inside that call), and [TdMediaData] hands it a
 * [DiskOnlyInput] instead of a reader that would move the playing video's download. The playing
 * video's own input is made inside the engine's open, never inside a preview call.
 */
object PreviewReads {
    /**
     * The media a preview call is decoding now, or null. Tied to the media, not a counter: a video
     * opened meanwhile (Next) must get its real input, not a disk-only one that fails at once.
     */
    @Volatile
    var media: TdMediaData? = null
}

/**
 * A read of the file for the scrub preview: only bytes already on the disk, nothing asked of
 * TDLib's download. A part of the video not here yet fails at once, and the preview has no picture
 * for that moment rather than a wait or a stolen download.
 */
class DiskOnlyInput(private val bytes: StreamBytes) : SeekableInput {
    @Volatile
    private var pos = 0L

    @Volatile
    private var closed = false

    override val position: Long get() = pos
    override val size: Long get() = bytes.size
    override val bytesRemaining: Long get() = (bytes.size - pos).coerceAtLeast(0)

    override fun seekTo(position: Long) {
        if (position < 0) throw IOException("Negative seek $position")
        if (closed) throw IOException("Input closed")
        pos = position
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (closed) throw IOException("Input closed")
        if (length == 0) return 0
        if (pos >= bytes.size) return -1
        val n = runBlocking { bytes.readOnDisk(pos, buffer, offset, length) }
        if (n < 0) return -1
        if (n == 0) throw NotOnDiskYet(pos)
        pos += n
        return n
    }

    override fun close() {
        closed = true
    }
}

/**
 * One open read of the file, positioned by [seekTo] and read by mpv's demuxer thread.
 *
 * A read that has to wait blocks that thread, which is what mpv expects of a stream. The wait is a
 * child of the session job mediamp hands [TdMediaData.createInput], and of this input's own job,
 * so stopping the playback or closing the input ends a stuck read at once instead of leaving
 * mpv's teardown waiting for TDLib. A read ended that way throws [ReadStopped], one line with no
 * frames. A read that gives up on Telegram (the timeout, "Telegram stopped sending") throws its own
 * IOException, and is noted in [gaveUpOnTelegram] for the player's message (HX111).
 */
class StreamInput(
    private val bytes: StreamBytes,
    sessionJob: Job?,
    private val onClosed: (StreamInput) -> Unit = {},
) : SeekableInput {

    private val inputJob = SupervisorJob(sessionJob)

    @Volatile
    private var pos = 0L

    @Volatile
    private var closed = false

    /** Where a read waits on the bytes now, or null. */
    @Volatile
    var waitingAt: Long? = null
        private set

    /** Whether a read gave up waiting on Telegram's bytes ([isStall]). */
    @Volatile
    var gaveUpOnTelegram = false
        private set

    /**
     * 64 KiB read-ahead buffer for small (< 4 KiB) FFmpeg/mpv demuxer probe and Cues/moov reads,
     * serving consecutive or nearby seeks within the block from memory without hitting JNI or NIO.
     */
    private val ahead = ByteArray(AHEAD_BYTES)
    private var aheadAt = -1L
    private var aheadLength = 0

    override val position: Long get() = pos
    override val size: Long get() = bytes.size
    override val bytesRemaining: Long get() = (bytes.size - pos).coerceAtLeast(0)

    override fun seekTo(position: Long) {
        if (position < 0) throw IOException("Negative seek $position")
        if (closed) throw IOException("Input closed")
        pos = position
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (closed) throw ReadStopped("the input was closed")
        if (length == 0) return 0
        val at = pos
        if (at >= bytes.size) return -1

        if (aheadAt >= 0 && at >= aheadAt && at < aheadAt + aheadLength) {
            val from = (at - aheadAt).toInt()
            val count = minOf(length.toLong(), (aheadLength - from).toLong(), bytes.size - at).toInt()
            if (count > 0) {
                System.arraycopy(ahead, from, buffer, offset, count)
                pos = at + count
                StreamReads.delivered.addAndGet(count.toLong())
                return count
            }
        }

        if (length < SMALL_READ_BYTES) {
            val filled = readThrough(at, ahead, 0, AHEAD_BYTES)
            if (filled <= 0) return -1
            aheadAt = at
            aheadLength = filled
            val count = minOf(length, filled)
            System.arraycopy(ahead, 0, buffer, offset, count)
            pos = at + count
            StreamReads.delivered.addAndGet(count.toLong())
            return count
        }

        val read = readThrough(at, buffer, offset, length)
        if (read <= 0) return -1
        pos = at + read
        StreamReads.delivered.addAndGet(read.toLong())
        return read
    }

    private fun readThrough(at: Long, buffer: ByteArray, offset: Int, length: Int): Int {
        repeat(SHORT_READ_RETRIES) {
            if (at >= bytes.size) return -1

            // Fast path: no coroutine and no TDLib round trip, which is nearly every read.
            val available = bytes.cachedAvailable(at) ?: try {
                waitingAt = at
                blocking { bytes.awaitBytesAt(at) }
            } catch (e: ReadStopped) {
                throw e
            } catch (e: IOException) {
                // The source closed under a waiting read is the player letting go too.
                if (closed || !inputJob.isActive) throw ReadStopped("the video was closed")
                if (isStall(e)) gaveUpOnTelegram = true
                throw e
            } finally {
                waitingAt = null
            }
            val wanted = minOf(length.toLong(), available, bytes.size - at).toInt()
            try {
                return bytes.read(at, buffer, offset, wanted)
            } catch (e: EOFException) {
                // The file on disk was shorter than TDLib said: the window was dropped, so the
                // next turn asks TDLib afresh instead of ending the stream for mpv.
                Logger.w(TAG, "Short read at $at, asking again", e)
            }
        }
        throw IOException("Could not read at $at")
    }

    override fun close() {
        if (closed) return
        closed = true
        aheadAt = -1L
        aheadLength = 0
        inputJob.cancel()
        onClosed(this)
    }

    /**
     * Runs [block] on this thread until it returns. Throws [ReadStopped] when the session or this
     * input is cancelled, and an IOException when the wait outlives the read timeout or [block]
     * gives up.
     */
    private fun <T> blocking(block: suspend () -> T): T {
        val job = Job(inputJob)
        try {
            return runBlocking(job) { withTimeout(READ_TIMEOUT_MS) { block() } }
        } catch (e: TimeoutCancellationException) {
            throw IOException("Telegram did not respond in time", e)
        } catch (_: CancellationException) {
            // The player closed (Back, the next video) while mpv's demuxer waited: expected.
            throw ReadStopped("the player closed the stream")
        } finally {
            job.complete()
        }
    }

    companion object {
        private const val TAG = "StreamInput"

        /**
         * Whether [e] is a wait on Telegram that ran out: this input's own timeout, or
         * [com.tmplayer.player.TdByteWindow.awaitBytesAt]'s "Telegram stopped sending". Anything
         * else (a refused request, a file gone) keeps its own words.
         */
        fun isStall(e: IOException): Boolean =
            e.cause is TimeoutCancellationException || e.message.orEmpty().startsWith("Telegram stopped sending")

        /** A little above [com.tmplayer.player.TdByteWindow.STALL_TIMEOUT_MS], which decides first. */
        const val READ_TIMEOUT_MS = 70_000L

        /** How much a small read buffers ahead from the source, and what counts as small. */
        const val AHEAD_BYTES = 64 * 1024
        const val SMALL_READ_BYTES = 4 * 1024

        private const val SHORT_READ_RETRIES = 3
    }
}

/**
 * A read that ended because the player let go of the stream, not because Telegram failed. libmpv
 * prints what a read throws to the log as a stack trace, every time (four to six on each close in a
 * Windows log, 2026-12-03, where they read as the failure itself), so this one carries no frames
 * and no cause: one line that says what happened.
 */
class ReadStopped(why: String) : IOException("Read stopped: $why") {
    override fun fillInStackTrace(): Throwable = this
}

/**
 * A preview read of a part not on the disk yet. Like [ReadStopped] it carries no frames: libmpv
 * prints a read's stack trace on every miss, which read as the failure itself (RAYD, 2026-12-20).
 */
class NotOnDiskYet(at: Long) : IOException("Not on the disk yet at $at") {
    override fun fillInStackTrace(): Throwable = this
}
