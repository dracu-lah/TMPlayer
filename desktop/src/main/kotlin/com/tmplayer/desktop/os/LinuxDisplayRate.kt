package com.tmplayer.desktop.os

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.Pointer
import com.tmplayer.platform.Logger
import org.jetbrains.skiko.SkiaLayer
import java.awt.Rectangle
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Linux: the real refresh rate of the display the window is on, handed to Skiko's frame limiter.
 *
 * Skiko 0.150.2 opens `libXrandr.so`, which only the development package brings, and then answers
 * 60 Hz; with several displays it takes the last one rather than the window's (Skiko PR 1393). Here
 * the rate is read from `libXrandr.so.2` over a connection of our own, off the event thread, and the
 * limiter of the window's redrawer asks it first. Nothing is written to disk and no environment
 * variable is set. Anything missing (no X server, no XRandR, another renderer, a Skiko that renamed
 * a field, a rate that makes no sense) leaves Skiko's own limiter as it was.
 *
 * `-Dtmplayer.displayRate=off` switches it off. Remove with the Skiko release that carries PR 1393.
 */
internal object LinuxDisplayRate {

    private const val TAG = "DisplayRate"
    private const val SWITCH = "tmplayer.displayRate"

    /** The rate last read for the window's display, for the playback log line. */
    private const val MEASURED = "tmplayer.display.hz"
    private const val SETTLE_MS = 500
    private const val REREAD_MS = 5_000L
    private const val MIN_HZ = 30.0
    private const val MAX_HZ = 1000.0
    private const val INTERLACE = 1L shl 4
    private const val DOUBLE_SCAN = 1L shl 5

    const val REDRAWER = "org.jetbrains.skiko.redrawer.LinuxOpenGLRedrawer"

    /** One lit display: where it is on the X screen, in pixels, and its mode's timings. */
    data class Crtc(
        val x: Int,
        val y: Int,
        val width: Int,
        val height: Int,
        val dotClock: Long,
        val hTotal: Int,
        val vTotal: Int,
        val flags: Long = 0,
    )

    /** The mode's refresh rate, or null when the timings make no sense. */
    fun rate(c: Crtc): Double? {
        var lines = c.vTotal.toDouble()
        if (c.flags and DOUBLE_SCAN != 0L) lines *= 2
        if (c.flags and INTERLACE != 0L) lines /= 2
        if (c.dotClock <= 0 || c.hTotal <= 0 || lines <= 0) return null
        val hz = c.dotClock / (c.hTotal * lines)
        return hz.takeIf { it.isFinite() && it >= MIN_HZ && it <= MAX_HZ }
    }

    /**
     * The rate of the display holding [window]'s centre, else of the one it overlaps most, else of
     * the fastest. Null when there is none, or the chosen one's timings make no sense.
     */
    fun pick(crtcs: List<Crtc>, window: Rectangle): Double? {
        val lit = crtcs.filter { it.width > 0 && it.height > 0 }
        val cx = window.x + window.width / 2
        val cy = window.y + window.height / 2
        lit.firstOrNull { Rectangle(it.x, it.y, it.width, it.height).contains(cx, cy) }?.let { return rate(it) }
        val overlapping = lit.map { it to area(window.intersection(Rectangle(it.x, it.y, it.width, it.height))) }
            .filter { it.second > 0 }
        overlapping.maxByOrNull { it.second }?.let { return rate(it.first) }
        return lit.mapNotNull(::rate).maxOrNull()
    }

    /**
     * [hz] for those who ask what the window's screen does ([RenderCheck.displayHz]). An unknown
     * rate, a 24 Hz screen's among them, takes the last screen's away, so Java's own is asked.
     */
    fun note(hz: Double?) {
        if (hz == null) System.clearProperty(MEASURED) else System.setProperty(MEASURED, "%.2f".format(java.util.Locale.ROOT, hz))
    }

    private fun area(r: Rectangle): Long = if (r.width <= 0 || r.height <= 0) 0 else r.width.toLong() * r.height

    /**
     * Skiko's frame time, answered from [hz] while there is a rate and by Skiko's own [original]
     * otherwise. Skiko's limiter calls it only while the window draws, and our answer stops Skiko
     * from asking the display again, so it [ask]s for a new read itself, at most every [REREAD_MS]:
     * the rate can change with no window event (battery, mains).
     */
    class FrameMillis(
        val original: () -> Long,
        @Volatile var hz: Double?,
        @Volatile var ask: () -> Unit = {},
        private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    ) : () -> Long {
        private var askedAt = now()

        override fun invoke(): Long {
            val at = now()
            if (at - askedAt >= REREAD_MS) {
                askedAt = at
                val _ = runCatching { ask() }
            }
            return hz?.let { (1000.0 / it).toLong().coerceAtLeast(1) } ?: original()
        }
    }

    /**
     * Puts [hz] in front of the `frameMillis` of a Skiko `FrameLimiter`; a limiter that already has
     * one only gets the new rate. Without a rate an untouched limiter stays untouched.
     */
    fun patch(limiter: Any, hz: Double?, ask: () -> Unit = {}) {
        val field = limiter.javaClass.getDeclaredField("frameMillis").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val current = field.get(limiter) as () -> Long
        if (current is FrameMillis) {
            current.hz = hz
            current.ask = ask
        } else if (hz != null) {
            field.set(limiter, FrameMillis(current, hz, ask))
        }
    }

    /** Skiko's limiter and its own idea of the rate, when the layer draws with OpenGL on Linux. */
    private fun applyTo(layer: SkiaLayer, hz: Double?, ask: () -> Unit): String? {
        val redrawer = SkiaLayer::class.java.getMethod("getRedrawer\$skiko").invoke(layer) ?: return null
        if (redrawer.javaClass.name != REDRAWER) return null
        fun field(name: String): Any? = redrawer.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(redrawer)
        val limiter = field("frameLimiter") ?: return null
        patch(limiter, hz, ask)
        return field("frameLimit")?.toString()
    }

    /**
     * Keeps the limiter on the rate of the window's display: now, after the window moved, changed
     * size or display, and after Skiko changed renderer (a new redrawer has a new limiter). Call on
     * the event thread; answers what undoes the listeners.
     */
    fun follow(window: androidx.compose.ui.awt.ComposeWindow): () -> Unit {
        if (!OsInfo.isLinux || System.getProperty(SWITCH) == "off") return {}
        val gone = AtomicBoolean(false)
        var logged: String? = null
        var ask: () -> Unit = {}
        val timer = javax.swing.Timer(SETTLE_MS) { _ ->
            if (gone.get() || !window.isShowing) return@Timer
            val bounds = runCatching { inPixels(window) }.getOrNull() ?: return@Timer
            Thread({
                val hz = runCatching { pick(read(), bounds) }
                    .onFailure { Logger.w(TAG, "Cannot read the display's rate: ${it.javaClass.simpleName}") }
                    .getOrNull()
                javax.swing.SwingUtilities.invokeLater {
                    if (gone.get()) return@invokeLater
                    runCatching {
                        note(hz)
                        val layer = RenderCheck.skiaLayer(window) ?: return@runCatching
                        val skiko = applyTo(layer, hz, ask) ?: return@runCatching
                        val line = "Display rate: Skiko $skiko Hz, window's display ${hz?.let { "%.2f".format(java.util.Locale.ROOT, it) } ?: "unknown"} Hz"
                        if (line != logged) {
                            logged = line
                            Logger.i(TAG, line)
                        }
                    }.onFailure { Logger.w(TAG, "Display rate not applied: ${it.javaClass.simpleName}") }
                }
            }, "display-rate").apply { isDaemon = true }.start()
        }.apply { isRepeats = false }
        ask = { javax.swing.SwingUtilities.invokeLater { if (!gone.get()) timer.restart() } }
        val moved = object : java.awt.event.ComponentAdapter() {
            override fun componentMoved(e: java.awt.event.ComponentEvent) = timer.restart()
            override fun componentResized(e: java.awt.event.ComponentEvent) = timer.restart()
            override fun componentShown(e: java.awt.event.ComponentEvent) = timer.restart()
        }
        val screen = java.beans.PropertyChangeListener { timer.restart() }
        window.addComponentListener(moved)
        window.addPropertyChangeListener("graphicsConfiguration", screen)
        window.onRenderApiChanged { if (!gone.get()) timer.restart() }
        timer.restart()
        return {
            gone.set(true)
            timer.stop()
            window.removeComponentListener(moved)
            window.removePropertyChangeListener("graphicsConfiguration", screen)
        }
    }

    /** The window's bounds in X pixels, which AWT's user space is not on a scaled desktop. */
    private fun inPixels(window: java.awt.Window): Rectangle {
        val scale = window.graphicsConfiguration?.defaultTransform
        val sx = scale?.scaleX ?: 1.0
        val sy = scale?.scaleY ?: 1.0
        val b = window.bounds
        return Rectangle((b.x * sx).toInt(), (b.y * sy).toInt(), (b.width * sx).toInt(), (b.height * sy).toInt())
    }

    @Suppress("FunctionName")
    private interface X11 : Library {
        fun XOpenDisplay(name: String?): Pointer?
        fun XDefaultRootWindow(display: Pointer): NativeLong
        fun XCloseDisplay(display: Pointer): Int
    }

    @Suppress("FunctionName")
    private interface Xrandr : Library {
        fun XRRGetScreenResourcesCurrent(display: Pointer, window: NativeLong): Pointer?
        fun XRRFreeScreenResources(resources: Pointer)
        fun XRRGetCrtcInfo(display: Pointer, resources: Pointer, crtc: NativeLong): Pointer?
        fun XRRFreeCrtcInfo(info: Pointer)
    }

    /**
     * The lit displays, from XRandR. The offsets are those of `XRRScreenResources`, `XRRModeInfo`
     * and `XRRCrtcInfo` on 64 bit Linux, the only kind the app is built for. AWT's X error handler
     * is process wide and ignores an error it did not ask for, so a display unplugged mid read
     * cannot end the process.
     */
    private fun read(): List<Crtc> {
        if (Native.LONG_SIZE != 8 || Native.POINTER_SIZE != 8) return emptyList()
        val x11 = Native.load("libX11.so.6", X11::class.java)
        val xrandr = Native.load("libXrandr.so.2", Xrandr::class.java)
        val display = x11.XOpenDisplay(null) ?: return emptyList()
        try {
            val resources = xrandr.XRRGetScreenResourcesCurrent(display, x11.XDefaultRootWindow(display)) ?: return emptyList()
            try {
                val ncrtc = resources.getInt(16).coerceIn(0, 64)
                val crtcIds = resources.getPointer(24) ?: return emptyList()
                val nmode = resources.getInt(48).coerceIn(0, 4096)
                val modes = resources.getPointer(56) ?: return emptyList()
                return (0 until ncrtc).mapNotNull { i ->
                    val info = xrandr.XRRGetCrtcInfo(display, resources, crtcIds.getNativeLong(i * 8L)) ?: return@mapNotNull null
                    try {
                        val mode = info.getNativeLong(24).toLong()
                        if (mode == 0L) return@mapNotNull null
                        val at = (0 until nmode).map { it * 80L }.firstOrNull { modes.getNativeLong(it).toLong() == mode }
                            ?: return@mapNotNull null
                        Crtc(
                            x = info.getInt(8),
                            y = info.getInt(12),
                            width = info.getInt(16),
                            height = info.getInt(20),
                            dotClock = modes.getNativeLong(at + 16).toLong(),
                            hTotal = modes.getInt(at + 32),
                            vTotal = modes.getInt(at + 48),
                            flags = modes.getNativeLong(at + 72).toLong(),
                        )
                    } finally {
                        xrandr.XRRFreeCrtcInfo(info)
                    }
                }
            } finally {
                xrandr.XRRFreeScreenResources(resources)
            }
        } finally {
            x11.XCloseDisplay(display)
        }
    }
}
