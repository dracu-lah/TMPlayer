package com.tmplayer.desktop.player

import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One thread for the calls into the native mpv handle, so a slow `setProperty` or `command` never
 * holds the UI thread. Jobs run in the order posted. After [close] nothing new runs, and [close]
 * waits a moment for a running job, so the handle is not destroyed under it.
 */
internal class MpvCommandQueue(name: String = "mpv-commands", private val onFailure: (Throwable) -> Unit = {}) {
    private val closed = AtomicBoolean(false)
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, name).apply { isDaemon = true }
    }

    val isClosed: Boolean get() = closed.get()

    /** Queues [block]; returns false when the queue is closed. A throwing job goes to [onFailure]. */
    fun post(block: () -> Unit): Boolean {
        if (closed.get()) return false
        return try {
            executor.execute {
                if (closed.get()) return@execute
                try {
                    block()
                } catch (t: Throwable) {
                    runCatching { onFailure(t) }
                }
            }
            true
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            false
        }
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        executor.shutdown()
        val _ = runCatching { executor.awaitTermination(CLOSE_WAIT_MS, TimeUnit.MILLISECONDS) }
    }

    private companion object {
        const val CLOSE_WAIT_MS = 500L
    }
}
