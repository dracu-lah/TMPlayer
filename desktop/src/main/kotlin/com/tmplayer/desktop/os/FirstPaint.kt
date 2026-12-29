package com.tmplayer.desktop.os

import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.platform.unix.X11
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.ptr.IntByReference
import com.tmplayer.platform.Logger
import java.awt.Color
import java.awt.EventQueue
import java.awt.SplashScreen
import javax.swing.RootPaneContainer

/**
 * The opening: the splash with the logo (`-splash`, packaging/splash) stays up until the window has
 * painted its first picture, and the window is kept out of sight until then where the system can do
 * that: cloaked on Windows, fully transparent on an X11 compositor (GNOME, KDE; sway and other
 * window managers without one show the window as before). Whatever goes wrong, the window is shown
 * after [LIMIT_MS] at the latest. `-Dtmplayer.firstPaint=off` leaves it all to Java.
 */
object FirstPaint {

    /** Graphite: the splash's ground and the loader's, in both themes. */
    const val GRAPHITE = 0xFF3A3A46.toInt()

    private const val LIMIT_MS = 1_500
    private const val SPLASH_LIMIT_MS = 15_000L
    private const val TAG = "FirstPaint"

    private val enabled: Boolean get() = System.getProperty("tmplayer.firstPaint") != "off"

    /** How the window is kept unseen; null from [Veil.drop] when this system cannot. */
    fun interface Veil {
        fun drop(window: java.awt.Window): (() -> Unit)?
    }

    /** One window's reveal: [show] happens once, by the second painted frame or the timer. */
    class Reveal(private var lift: (() -> Unit)?, private val after: () -> Unit) {
        private var done = false
        val shown: Boolean get() = done

        fun show() {
            if (done) return
            done = true
            val _ = runCatching { lift?.invoke() }.onFailure { Logger.w(TAG, "could not uncover the window: ${it.message}") }
            lift = null
            val _ = runCatching(after)
        }
    }

    /**
     * Keeps Java's splash up when the first window is shown; [closeSplash] then closes it. Java
     * closes it about 30 ms before anything is painted. Where the field cannot be reached
     * (`--add-opens java.desktop/java.awt` missing) Java's own behaviour stays.
     */
    fun holdSplash() {
        if (!enabled) return
        val _ = runCatching {
            if (SplashScreen.getSplashScreen() == null) return
            val field = java.awt.Window::class.java.getDeclaredField("beforeFirstWindowShown")
            field.isAccessible = true
            (field.get(null) as java.util.concurrent.atomic.AtomicBoolean).set(false)
            // Held by us, so ended by us: should no window ever get to cover(), it still goes.
            java.util.Timer("splash-limit", true).schedule(
                object : java.util.TimerTask() {
                    override fun run() = closeSplash()
                },
                SPLASH_LIMIT_MS,
            )
        }.onFailure { Logger.i(TAG, "the splash closes as Java does it: ${it.javaClass.simpleName}") }
    }

    fun closeSplash() {
        val _ = runCatching { SplashScreen.getSplashScreen()?.close() }
    }

    /**
     * Called before [window] is first shown: the Graphite ground under it, the veil over it and the
     * timer. The caller shows the returned [Reveal] once a picture is on screen.
     */
    fun cover(window: java.awt.Window, veil: Veil = platformVeil, limitMs: Int = LIMIT_MS): Reveal {
        if (!enabled) return Reveal(null) {}.also { it.show() }
        ground(window, GRAPHITE)
        val lift = if (window.isShowing) null else runCatching { veil.drop(window) }.getOrNull()
        Logger.i(TAG, "covering the window: visible=${window.isShowing}, veiled=${lift != null}")
        val reveal = Reveal(lift, ::closeSplash)
        javax.swing.Timer(limitMs) { reveal.show() }.apply { isRepeats = false }.start()
        return reveal
    }

    /** The colour of whatever Swing shows before and between Compose's pictures. */
    fun ground(window: java.awt.Window, argb: Int) {
        val colour = Color(argb, false)
        val apply = {
            val _ = runCatching {
                window.background = colour
                (window as? RootPaneContainer)?.let {
                    it.rootPane.background = colour
                    it.contentPane.background = colour
                }
            }
            Unit
        }
        if (EventQueue.isDispatchThread()) apply() else EventQueue.invokeLater(apply)
    }

    private val platformVeil = Veil { window ->
        when {
            OsInfo.isWindows -> cloak(window)
            OsInfo.isLinux -> transparent(window)
            else -> null
        }
    }

    private interface Dwm : com.sun.jna.Library {
        fun DwmSetWindowAttribute(hwnd: WinDef.HWND, attribute: Int, value: IntByReference, size: Int): Int
    }

    private const val DWMWA_CLOAK = 13

    private fun cloak(window: java.awt.Window): (() -> Unit)? {
        if (!window.isDisplayable) window.addNotify()
        val api = Native.load("dwmapi", Dwm::class.java)
        val hwnd = NativeFullscreen.windowsHandle(window as java.awt.Frame) ?: return null
        if (api.DwmSetWindowAttribute(hwnd, DWMWA_CLOAK, IntByReference(1), 4) != 0) return null
        return { val _ = api.DwmSetWindowAttribute(hwnd, DWMWA_CLOAK, IntByReference(0), 4) }
    }

    private fun transparent(window: java.awt.Window): (() -> Unit)? {
        if (!window.isDisplayable) window.addNotify()
        val x = X11.INSTANCE
        val display = x.XOpenDisplay(null) ?: return null
        val id = X11.Window(Native.getWindowID(window))
        val property = x.XInternAtom(display, "_NET_WM_WINDOW_OPACITY", false)
        val value = com.sun.jna.Memory(NativeLong.SIZE.toLong()).apply { setNativeLong(0, NativeLong(0)) }
        x.XChangeProperty(display, id, property, X11.XA_CARDINAL, 32, X11.PropModeReplace, value, 1)
        x.XFlush(display)
        return {
            x.XDeleteProperty(display, id, property)
            x.XFlush(display)
            val _ = x.XCloseDisplay(display)
        }
    }
}
