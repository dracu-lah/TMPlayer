package com.tmplayer.desktop.os

import com.tmplayer.platform.Logger
import java.util.concurrent.TimeUnit

/**
 * Sets `sun.java2d.uiScale` from the desktop's scale on Linux, before AWT loads, so the window is
 * drawn at its real size where the compositor lets X11 apps scale themselves (KDE "apply scaling
 * themselves", GNOME 47+ with xwayland-native-scaling) instead of being stretched soft.
 *
 * On plain X11 the scale is `Xft.dpi / 96`. On a Wayland session Xft.dpi is ignored (the compositor may
 * stretch XWayland as well, which would scale twice); only `TMPLAYER_UI_SCALE` applies there. A value the user set (`TMPLAYER_UI_SCALE`, `sun.java2d.uiScale`, `GDK_SCALE`)
 * always wins. Every failure means doing nothing.
 */
object LinuxScale {

    private const val TAG = "LinuxScale"
    private const val PROPERTY = "sun.java2d.uiScale"
    private const val MIN = 1.0
    private const val MAX = 4.0
    private const val TIMEOUT_MS = 1_500L

    /** `Xft.dpi:\t144` out of `xrdb -query` (or any resource text) as a scale, or null when not usable. */
    fun parseXftDpi(text: String?): Double? {
        if (text == null || text.length > 200_000) return null
        val line = text.lineSequence().firstOrNull { it.startsWith("Xft.dpi:") } ?: return null
        val raw = line.substringAfter(':').trim()
        if (!Regex("""\d{1,4}(\.\d{1,3})?""").matches(raw)) return null
        return validScale(raw.toDouble() / 96.0)
    }

    /** A plain number such as `1.5` from the user's own override, or null. */
    fun parseOverride(text: String?): Double? {
        val raw = text?.trim() ?: return null
        if (!Regex("""\d{1,2}(\.\d{1,3})?""").matches(raw)) return null
        return validScale(raw.toDouble())
    }

    /** In range and not 1.0 (nothing to set), rounded to 2 decimals; otherwise null. */
    fun validScale(n: Double): Double? {
        if (!n.isFinite() || n < MIN || n > MAX) return null
        val r = Math.round(n * 100.0) / 100.0
        return if (r == 1.0) null else r
    }

    /** The scale split in two: [whole] for `sun.java2d.uiScale` (JDK 21 on X11 truncates it to an int, so only 2 and up do anything) and [extra], the rest, which the UI applies to its own density. */
    data class Split(val whole: Int, val extra: Double)

    fun split(scale: Double): Split {
        val whole = Math.floor(scale).toInt().coerceAtLeast(1)
        return Split(whole, Math.round(scale / whole * 1000.0) / 1000.0)
    }

    /** The factor the UI multiplies its density by (1 when nothing was applied). */
    @Volatile
    var extraDensity: Float = 1f
        private set

    /** The total scale that was applied, for Chromium's `--force-device-scale-factor`; null when none. */
    @Volatile
    var appliedScale: Double? = null
        private set

    internal fun resetForTest() { extraDensity = 1f; appliedScale = null; nativeX = false }

    /** Set by [XwaylandSatellite] when it gave this process an unscaled X server of the output's own size. */
    @Volatile
    var nativeX: Boolean = false

    fun isWayland(env: Map<String, String>): Boolean =
        env["XDG_SESSION_TYPE"].equals("wayland", ignoreCase = true) || !env["WAYLAND_DISPLAY"].isNullOrEmpty()

    fun applyIfNeeded(
        env: Map<String, String> = System.getenv(),
        linux: Boolean = OsInfo.isLinux,
        output: () -> OutputScale? = { CompositorScale.query(env) },
        xWidth: () -> Int? = { CompositorScale.xrandrWidth() },
        forceZero: () -> Boolean? = { CompositorScale.forceZeroScaling(env) },
        query: () -> String? = ::xrdbQuery,
    ) {
        if (!linux) return
        if (System.getProperty(PROPERTY) != null || env["GDK_SCALE"] != null) return
        val override = env["TMPLAYER_UI_SCALE"]
        // On Wayland the compositor may still stretch XWayland, so Xft.dpi would scale twice: the
        // override applies, and so does the compositor's own scale where X11 is known to be unscaled.
        val scale = when {
            override != null -> parseOverride(override)
            isWayland(env) -> runCatching { waylandScale(output, xWidth, forceZero) }.getOrNull()
            else -> runCatching { parseXftDpi(query()) }.getOrNull()
        }
        if (scale == null) return
        val parts = split(scale)
        if (parts.whole >= 2) System.setProperty(PROPERTY, parts.whole.toString())
        extraDensity = parts.extra.toFloat()
        appliedScale = scale
        Logger.i(TAG, "scale $scale: $PROPERTY=${parts.whole.takeIf { it >= 2 }}, extra density ${parts.extra}")
    }

    /** The compositor's fractional scale when X11 draws at the output's real pixels, else null (the compositor stretches it). */
    private fun waylandScale(output: () -> OutputScale?, xWidth: () -> Int?, forceZero: () -> Boolean?): Double? {
        val o = output() ?: return null
        val s = validScale(o.scale) ?: return null
        val unscaled = nativeX || forceZero() == true || CompositorScale.xIsUnscaled(o, xWidth())
        return if (unscaled) s else null
    }

    private fun xrdbQuery(): String? = runCatching {
        val p = ProcessBuilder("xrdb", "-query").redirectErrorStream(false)
            .redirectError(ProcessBuilder.Redirect.DISCARD).start()
        p.outputStream.close()
        // Read on another thread: a hung xrdb (dead X server) must not stall the launch past the timeout.
        val out = java.util.concurrent.CompletableFuture.supplyAsync { p.inputStream.readNBytes(200_000) }
        if (!p.waitFor(TIMEOUT_MS, TimeUnit.MILLISECONDS)) { p.destroyForcibly(); return@runCatching null }
        val bytes = out.get(TIMEOUT_MS, TimeUnit.MILLISECONDS)
        if (p.exitValue() != 0) null else String(bytes, Charsets.UTF_8)
    }.getOrNull()
}
