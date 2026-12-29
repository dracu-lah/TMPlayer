package com.tmplayer.desktop.os

import com.tmplayer.platform.Logger

/**
 * A logout, a shutdown, `systemctl` or Ctrl+C. Left to the JVM it ran TDLib's destructors and
 * crashed in them; here it is the app's own quit, without the question about downloads.
 */
object SystemQuit {

    private const val GRACE_MS = 4_000L

    /** The window's quit, set while there is a window; run on its thread. */
    @Volatile
    var quit: (() -> Unit)? = null

    private val asked = java.util.concurrent.atomic.AtomicBoolean(false)

    fun install(signals: List<String> = listOf("TERM", "INT", "HUP")) {
        signals.forEach { name ->
            // A system without the signal (HUP on Windows) keeps the JVM's own way.
            val _ = runCatching { sun.misc.Signal.handle(sun.misc.Signal(name)) { asked(name) } }
        }
    }

    internal fun asked(name: String, exit: () -> Unit = { AppExit.now() }, graceMs: Long = GRACE_MS) {
        if (!asked.compareAndSet(false, true)) return
        Logger.i("SystemQuit", "SIG$name: quitting")
        val window = quit
        if (window != null) java.awt.EventQueue.invokeLater { val _ = runCatching(window) }
        Thread({
            // With no window there is nothing to save; with one, its quit ends the process sooner.
            if (window != null) {
                val _ = runCatching { Thread.sleep(graceMs) }
            }
            exit()
        }, "system-quit").start()
    }
}
