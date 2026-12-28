package com.tmplayer.cast

import com.tmplayer.platform.Logger
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * A stream made as it is sent ([CastResource.Stream]), kept in a bounded window so a DLNA TV can
 * close and come back for it, or probe with one request and play with another, without a second
 * producer starting from the beginning.
 *
 * The producer writes on its own thread and waits once it is [AHEAD_PART] of the window ahead of
 * the furthest byte any reader has taken, so the rest of the window stays behind for a reader
 * coming back. With nobody reading for [idleMs] it is stopped: its next write fails, which ends a
 * transcode or a rewrap rather than leaving it running for a TV that has gone.
 */
internal class StreamReplay(
    /** The request's query: another one is another stream. */
    val query: Map<String, String>,
    private val clock: () -> Long,
    capacity: Int = WINDOW,
    private val idleMs: Long = IDLE_MS,
) {
    private val block = minOf(BLOCK, maxOf(1, capacity / 8))
    private val capacity = maxOf(capacity, block * 4)
    private val ahead = this.capacity / AHEAD_PART

    private val lock = ReentrantLock()
    private val changed = lock.newCondition()

    /** The window: blocks of [block] bytes, the first starting at byte [base] of the stream. */
    private val blocks = ArrayDeque<ByteArray>()
    private var base = 0L
    private var end = 0L
    private var reached = 0L
    private var readers = 0
    private var leftAt = clock()
    private var tookAt = clock()
    private var done = false
    private var stopped = false

    /** The producer failed by itself (the source broke), rather than being stopped. */
    var failed = false
        private set
        get() = lock.withLock { field }

    /** How far the producer has got. */
    val made: Long get() = lock.withLock { end }

    val ended: Boolean get() = lock.withLock { done }

    /** Runs [produce] on a thread of its own; [onBreak] hears it fail by itself. */
    fun start(produce: (OutputStream) -> Unit, onBreak: (Exception) -> Unit) {
        Thread({
            var failure: Exception? = null
            try {
                produce(Sink())
            } catch (e: Exception) {
                failure = e
            } finally {
                val broke = lock.withLock {
                    val byItself = failure != null && !stopped
                    failed = byItself
                    done = true
                    changed.signalAll()
                    byItself
                }
                if (broke) failure?.let { e -> runCatching { onBreak(e) }.onFailure { Logger.w(TAG, "Listener failed", it) } }
            }
        }, "cast-replay").apply {
            isDaemon = true
            start()
        }
    }

    /** True when a request from byte [from] can be answered out of this producer. */
    fun canServe(from: Long): Boolean = lock.withLock { !stopped && !failed && from in base..end }

    /** A request is being answered out of it now. */
    val inUse: Boolean get() = lock.withLock { readers > 0 }

    /** How long since a reader last took anything. */
    val silentMs: Long get() = lock.withLock { clock() - tookAt }

    fun attach() = lock.withLock { readers++; Unit }

    fun detach() = lock.withLock {
        if (--readers == 0) leftAt = clock()
    }

    /** Waits until there is something past [from] (a fair piece of it while the producer runs) and says how far it reaches. */
    fun await(from: Long): Long = lock.withLock {
        // Asking for byte N says everything before it has arrived, so the producer may go on to it.
        took(from)
        val wanted = minOf(MIN_PIECE, ahead.toLong())
        var patience = PIECE_WAIT_MS
        while (!done && !stopped && (end <= from || (end - from < wanted && patience > 0))) {
            changed.await(WAIT_MS, TimeUnit.MILLISECONDS)
            patience -= WAIT_MS
        }
        end
    }

    /**
     * Copies what is at [position] into [buffer] and returns how much, waiting for the producer;
     * -1 once it has ended (or was stopped) with nothing more. Throws when [position] has already
     * left the window.
     */
    fun read(position: Long, buffer: ByteArray, length: Int): Int = lock.withLock {
        while (position >= end && !done && !stopped) changed.await(WAIT_MS, TimeUnit.MILLISECONDS)
        if (stopped || position >= end) return -1
        if (position < base) throw IOException("Byte $position has left the replay window")
        val offset = position - base
        val at = (offset % block).toInt()
        val n = minOf(length.toLong(), (block - at).toLong(), end - position).toInt()
        System.arraycopy(blocks[(offset / block).toInt()], at, buffer, 0, n)
        n
    }

    /** A reader has sent everything before [position]; the producer may go on. */
    fun took(position: Long) = lock.withLock {
        tookAt = clock()
        if (position > reached) {
            reached = position
            changed.signalAll()
        }
    }

    /** Ends it at once: the producer's next write fails and every reader stops. */
    fun stop() = lock.withLock { drop() }

    private fun drop() {
        stopped = true
        blocks.clear()
        changed.signalAll()
    }

    private fun append(bytes: ByteArray, offset: Int, length: Int) {
        var from = offset
        var left = length
        lock.withLock {
            while (left > 0) {
                while (true) {
                    if (stopped) throw IOException("The stream is not read any more")
                    if (readers == 0 && clock() - leftAt >= idleMs) {
                        Logger.i(TAG, "Nobody has read the stream for ${idleMs / 1000} s, stopping it")
                        drop()
                        continue
                    }
                    if (end - reached < ahead) break
                    changed.await(WAIT_MS, TimeUnit.MILLISECONDS)
                }
                val at = (end % block).toInt()
                if (at == 0) blocks.addLast(ByteArray(block))
                val n = minOf(left, block - at)
                System.arraycopy(bytes, from, blocks.last(), at, n)
                end += n
                from += n
                left -= n
                while (end - base > capacity && base + block <= reached) {
                    blocks.removeFirst()
                    base += block
                }
                changed.signalAll()
            }
        }
    }

    private inner class Sink : OutputStream() {
        override fun write(b: Int) = append(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) = append(b, off, len)
    }

    companion object {
        private const val TAG = "CastServer"
        const val WINDOW = 8 * 1024 * 1024
        const val IDLE_MS = 30_000L
        private const val AHEAD_PART = 2
        private const val BLOCK = 64 * 1024
        private const val MIN_PIECE = 256L * 1024
        private const val PIECE_WAIT_MS = 1_000L
        private const val WAIT_MS = 100L
    }
}
