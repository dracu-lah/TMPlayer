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

    /**
     * Queues [block] and then, from that job, hands [edtBlock] to the UI thread. A later job on
     * this queue can not run before [edtBlock] was handed over, and the UI thread runs in the
     * order handed, so a seek posted before a play stays before it.
     */
    fun postThenEdt(
        edtBlock: () -> Unit,
        block: () -> Unit = {},
        toEdt: (Runnable) -> Unit = { javax.swing.SwingUtilities.invokeLater(it) },
    ): Boolean = post {
        try {
            block()
        } finally {
            toEdt(Runnable { runCatching { edtBlock() } })
        }
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        executor.shutdown()
        val _ = runCatching { executor.awaitTermination(CLOSE_WAIT_MS, TimeUnit.MILLISECONDS) }
    }

    /**
     * Closes, and runs [action] once the running job truly ended, on a helper thread so the caller
     * (maybe the UI thread) never blocks. Queued jobs that did not start are dropped.
     */
    fun closeThen(action: () -> Unit) {
        closed.set(true)
        executor.shutdown()
        Thread({
            val _ = runCatching { executor.awaitTermination(Long.MAX_VALUE, TimeUnit.MILLISECONDS) }
            runCatching { action() }
        }, "mpv-destroy").apply { isDaemon = true }.start()
    }

    private companion object {
        const val CLOSE_WAIT_MS = 500L
    }
}
