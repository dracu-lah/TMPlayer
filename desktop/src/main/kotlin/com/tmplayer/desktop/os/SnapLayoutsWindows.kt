package com.tmplayer.desktop.os

import com.sun.jna.CallbackReference
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.win32.StdCallLibrary
import com.tmplayer.platform.Logger
import java.awt.Frame

/**
 * The Win32 side of [SnapLayouts]: window procedures put in front of the frame's window and the
 * windows inside it (`GWLP_WNDPROC` subclassing), and the pointer's place in client pixels. Only
 * Windows 11 calls this; the logic it carries lives in [SnapLayouts] and is tested with a fake.
 *
 * Subclassing under the JetBrains Runtime is the fragile part (WP-51 review): a handler that
 * throws is switched off for good and the original procedure answers from then on, so a bug here
 * costs the flyout, never the window.
 */
internal class SnapLayoutsWindows(private val frame: Frame) : WindowProcHooks {

    /** The frame's place on screen, for the pointer's client position and the leave notice. */
    val host: SnapHost get() = hostImpl

    private val hostImpl = object : SnapHost {
        // The handle and the window's rectangles are looked up once and kept until a move, resize
        // or scale message says otherwise: the hit test runs on every mouse move.
        @Volatile private var hwndCache: WinDef.HWND? = null
        @Volatile private var winRect: WinDef.RECT? = null
        @Volatile private var client: Pair<Int, Int>? = null
        @Volatile private var scaleCache: Double? = null

        private fun hwnd(): WinDef.HWND? = hwndCache ?: NativeFullscreen.windowsHandle(frame)?.also { hwndCache = it }

        /** The frame's window can change (fullscreen, a recreated peer): look it up again. */
        fun resetHandle() {
            hwndCache = null
            invalidate()
        }

        override fun invalidate() {
            winRect = null
            client = null
            scaleCache = null
        }

        override fun toClient(screenX: Int, screenY: Int): Pair<Int, Int>? {
            val rect = winRect ?: run {
                val hwnd = hwnd() ?: return null
                val r = WinDef.RECT()
                if (!User32.INSTANCE.GetWindowRect(hwnd, r)) return null
                r.also { winRect = it }
            }
            // An undecorated window has no frame around its client area, so the two share a corner.
            return (screenX - rect.left) to (screenY - rect.top)
        }

        override fun clientSize(): Pair<Int, Int>? {
            client?.let { return it }
            val hwnd = hwnd() ?: return null
            val r = WinDef.RECT()
            if (!User32.INSTANCE.GetClientRect(hwnd, r)) return null
            return (r.right - r.left to r.bottom - r.top).also { client = it }
        }

        override fun scale(): Double {
            scaleCache?.let { return it }
            // Compose draws in the AWT scale's pixels; Windows reports the same physical pixels when
            // the process is per monitor DPI aware. Measure instead of assuming: client width over
            // the drawn width, and 1.0 when the two agree within rounding or make no sense.
            val drawn = frame.width * (frame.graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0)
            val physical = clientSize()?.first ?: return 1.0
            val ratio = if (drawn > 0) physical / drawn else 1.0
            val value = if (ratio.isNaN() || ratio < 0.5 || ratio > 4.0 || kotlin.math.abs(ratio - 1.0) < 0.02) 1.0 else ratio
            return value.also { scaleCache = it }
        }

        override fun trackLeave() {
            val _ = runCatching {
                val hwnd = hwnd() ?: return
                val track = TrackMouseEvent().apply {
                    cbSize = size()
                    dwFlags = TME_LEAVE or TME_NONCLIENT
                    hwndTrack = hwnd.pointer
                }
                ext.TrackMouseEvent(track)
            }
        }
    }

    override fun install(top: WindowProc, child: WindowProc): AutoCloseable? {
        if (!OsInfo.isWindows || !frame.isDisplayable) return null
        val hwnd = NativeFullscreen.windowsHandle(frame) ?: return null
        val hooks = mutableListOf<Hook>()
        val tracker = ChildHookTracker<Long>()
        var lastCheck = 0L

        // Only the drawing surface needs the "ask the window behind" answer, and it is the largest
        // window inside the frame: every other child keeps its own procedure and costs no callback.
        fun hookLargestChild() {
            var surface: WinDef.HWND? = null
            var area = 0L
            User32.INSTANCE.EnumChildWindows(hwnd, { h, _ ->
                val r = WinDef.RECT()
                if (User32.INSTANCE.GetWindowRect(h, r)) {
                    val a = (r.right - r.left).toLong() * (r.bottom - r.top)
                    if (a > area) {
                        area = a
                        surface = h
                    }
                }
                true
            }, null)
            val kid = surface ?: return
            val id = Pointer.nativeValue(kid.pointer)
            if (!tracker.shouldHook(id)) return
            val hook = Hook(kid, child)
            if (hook.attach()) {
                synchronized(hooks) { hooks += hook }
                tracker.hooked(id)
            }
        }

        // A recreated canvas (fullscreen, a DPI change) is a new window: look again on those messages.
        val watching: WindowProc = { msg, w, l ->
            if (SnapRehook.isRelayout(msg)) {
                val now = System.nanoTime() / 1_000_000
                if (SnapRehook.due(msg, now, lastCheck)) {
                    lastCheck = now
                    hostImpl.resetHandle()
                    runCatching { hookLargestChild() }
                }
            }
            top(msg, w, l)
        }
        val first = Hook(hwnd, watching)
        if (!first.attach()) return null
        synchronized(hooks) { hooks += first }
        hookLargestChild()
        return AutoCloseable { synchronized(hooks) { hooks.asReversed().toList() }.forEach { it.detach() } }
    }

    /** One window's procedure: [proc] first, the procedure that was there before for everything else. */
    private class Hook(private val hwnd: WinDef.HWND, private val proc: WindowProc) : WinUser.WindowProc {
        @Volatile private var old: Pointer? = null
        @Volatile private var broken = false

        fun attach(): Boolean {
            val previous = runCatching {
                User32.INSTANCE.SetWindowLongPtr(hwnd, GWLP_WNDPROC, CallbackReference.getFunctionPointer(this))
            }.onFailure { Logger.w(TAG, "could not subclass a window: ${it.message}") }.getOrNull()
            old = previous
            return previous != null
        }

        fun detach() {
            broken = true
            val previous = old ?: return
            val _ = runCatching {
                val current = User32.INSTANCE.GetWindowLongPtr(hwnd, GWLP_WNDPROC).toPointer()
                // Someone else subclassed after us: ours stays in the chain, passing everything on.
                if (current == CallbackReference.getFunctionPointer(this)) {
                    User32.INSTANCE.SetWindowLongPtr(hwnd, GWLP_WNDPROC, previous)
                }
            }
        }

        override fun callback(h: WinDef.HWND, msg: Int, wParam: WinDef.WPARAM, lParam: WinDef.LPARAM): WinDef.LRESULT {
            if (!broken) {
                try {
                    proc(msg, wParam.toLong(), lParam.toLong())?.let { return WinDef.LRESULT(it) }
                } catch (t: Throwable) {
                    broken = true
                    Logger.w(TAG, "a window message handler failed and is off: ${t.message}")
                }
            }
            val previous = old ?: return User32.INSTANCE.DefWindowProc(h, msg, wParam, lParam)
            return User32.INSTANCE.CallWindowProc(previous, h, msg, wParam, lParam)
        }
    }

    @Structure.FieldOrder("cbSize", "dwFlags", "hwndTrack", "dwHoverTime")
    class TrackMouseEvent : Structure() {
        @JvmField var cbSize: Int = 0
        @JvmField var dwFlags: Int = 0
        @JvmField var hwndTrack: Pointer? = null
        @JvmField var dwHoverTime: Int = 0
    }

    private interface User32Ext : StdCallLibrary {
        fun TrackMouseEvent(track: TrackMouseEvent): Boolean
    }

    private companion object {
        val ext: User32Ext by lazy { Native.load("user32", User32Ext::class.java) }
        const val TAG = "SnapLayouts"
        const val GWLP_WNDPROC = -4
        const val TME_LEAVE = 0x2
        const val TME_NONCLIENT = 0x10
    }
}

/** Remembers which windows already carry a hook, so a re-check hooks only a new one. */
internal class ChildHookTracker<T> {
    private val seen = HashSet<T>()
    fun shouldHook(candidate: T): Boolean = synchronized(seen) { candidate !in seen }
    fun hooked(candidate: T) { synchronized(seen) { seen += candidate } }
}

/** Which messages mean the drawing window may have changed, and how often to look. */
internal object SnapRehook {
    const val WM_SIZE = 0x0005
    const val WM_WINDOWPOSCHANGED = 0x0047
    const val WM_DPICHANGED = 0x02E0
    private const val MIN_GAP_MS = 250L

    fun isRelayout(msg: Int): Boolean = msg == WM_SIZE || msg == WM_WINDOWPOSCHANGED || msg == WM_DPICHANGED

    /** A DPI change always checks; size and move messages come in bursts, so at most every 250 ms. */
    fun due(msg: Int, nowMs: Long, lastMs: Long): Boolean = msg == WM_DPICHANGED || nowMs - lastMs >= MIN_GAP_MS
}
