package com.tmplayer.desktop.os

import com.tmplayer.platform.Logger
import kotlinx.coroutines.delay
import org.jetbrains.skia.Canvas
import org.jetbrains.skiko.SkiaLayer
import org.jetbrains.skiko.SkikoRenderDelegate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Holds Skiko's `drawLock` while the window's content is drawn on the event thread.
 *
 * Skiko draws with one Skia `DirectContext` on a thread of its own, under `drawLock`. The video
 * surface (mediamp 0.5.2) draws into that same context from the Compose content, on the event
 * thread and with no lock, and a size change makes the two meet: on Windows the graphics device is
 * then lost and the app dies. mediamp 0.6.0 takes this lock itself, so this goes with that update.
 *
 * No deadlock: the event thread already waits for this lock on every resize, and the thread that
 * holds it never waits for the event thread. Windows only: macOS has the same two threads but no
 * known crash, and the lock could make its event thread wait during playback. Renderers without
 * the lock (OpenGL, software) are drawn as before.
 */
internal class SkiaDrawGuard(
    private val inner: SkikoRenderDelegate,
    private val redrawer: () -> Any?,
    private val warn: (String) -> Unit = { Logger.w(TAG, it) },
) : SkikoRenderDelegate {
    // Read and written on the event thread only.
    private var seen: Any? = null
    private var lock: Any? = null
    private var warned = false

    override fun onRender(canvas: Canvas, width: Int, height: Int, nanoTime: Long) {
        val held = lockNow() ?: return inner.onRender(canvas, width, height, nanoTime)
        synchronized(held) { inner.onRender(canvas, width, height, nanoTime) }
    }

    /** The lock of the redrawer drawing now, read once for each redrawer (Skiko can change it). */
    private fun lockNow(): Any? = try {
        val now = redrawer()
        if (now !== seen) {
            seen = now
            lock = null
            lock = now?.let(::drawLockOf)
        }
        lock
    } catch (e: Exception) {
        warnOnce("Cannot read Skiko's draw lock: ${e.javaClass.simpleName}")
        null
    }

    private fun drawLockOf(redrawer: Any): Any? = try {
        redrawer.javaClass.getDeclaredField("drawLock").apply { isAccessible = true }.get(redrawer)
    } catch (e: NoSuchFieldException) {
        if (redrawer.javaClass.simpleName in LOCKING) warnOnce("Skiko's ${redrawer.javaClass.simpleName} has no draw lock")
        null
    }

    private fun warnOnce(line: String) {
        if (warned) return
        warned = true
        warn(line)
    }

    companion object {
        private const val TAG = "Window"

        /** The Windows redrawers that draw on their own thread and so have the lock. */
        val LOCKING = setOf("Direct3DRedrawer", "AngleRedrawer")

        /** Puts the guard round [window]'s drawing. False while the window has nothing to guard yet. */
        fun install(window: java.awt.Component, windows: Boolean = OsInfo.isWindows): Boolean {
            if (!windows) return true
            val layer = RenderCheck.skiaLayer(window) ?: return false
            val inner = layer.renderDelegate ?: return false
            if (inner !is SkiaDrawGuard) {
                layer.renderDelegate = SkiaDrawGuard(inner, { redrawerOf(layer) })
            }
            return true
        }

        private fun redrawerOf(layer: SkiaLayer): Any? = SkiaLayer::class.java.getMethod("getRedrawer\$skiko").invoke(layer)

        /** Runs [block] on [window]'s draw lock, when it is one that is guarded; see [holding]. */
        fun locked(window: java.awt.Component, windows: Boolean = OsInfo.isWindows, block: () -> Unit) {
            val lock = if (!windows) null else runCatching {
                RenderCheck.skiaLayer(window)?.let(::redrawerOf)?.let { redrawer ->
                    redrawer.javaClass.getDeclaredField("drawLock").apply { isAccessible = true }.get(redrawer)
                }
            }.getOrNull()
            holding(lock, block = block)
        }

        /**
         * Runs [block] while holding [lock], or at once without one. A lock not free within [waitMs]
         * means a stuck draw thread: [block] is then skipped, so the caller can go on.
         */
        fun holding(lock: Any?, waitMs: Long = LOCK_WAIT_MS, block: () -> Unit) {
            if (lock == null) return block()
            // A monitor cannot be tried with a limit, so another thread waits for it to be free.
            val free = CountDownLatch(1)
            thread(isDaemon = true, name = "draw-lock-wait") { synchronized(lock) { free.countDown() } }
            if (!free.await(waitMs, TimeUnit.MILLISECONDS)) return Logger.w(TAG, "Skiko's draw lock stayed taken")
            synchronized(lock) { block() }
        }

        private const val LOCK_WAIT_MS = 1_000L

        /** [install] as soon as the window can take it, which is before any video can start. */
        suspend fun follow(window: java.awt.Component) {
            repeat(TRIES) {
                if (install(window)) return
                delay(TRY_MS)
            }
            Logger.w(TAG, "Skiko's draw lock is not held: the window never had a surface")
        }

        private const val TRIES = 500
        private const val TRY_MS = 10L
    }
}
