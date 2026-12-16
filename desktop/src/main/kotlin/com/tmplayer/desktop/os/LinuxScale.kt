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

    fun isWayland(env: Map<String, String>): Boolean =
        env["XDG_SESSION_TYPE"].equals("wayland", ignoreCase = true) || !env["WAYLAND_DISPLAY"].isNullOrEmpty()

    fun applyIfNeeded(
        env: Map<String, String> = System.getenv(),
        linux: Boolean = OsInfo.isLinux,
        query: () -> String? = ::xrdbQuery,
    ) {
        if (!linux) return
        if (System.getProperty(PROPERTY) != null || env["GDK_SCALE"] != null) return
        val override = env["TMPLAYER_UI_SCALE"]
        // On Wayland the compositor may still stretch XWayland, so Xft.dpi would scale twice: only the user's override applies.
        val scale = when {
            override != null -> parseOverride(override)
            isWayland(env) -> null
            else -> runCatching { parseXftDpi(query()) }.getOrNull()
        }
        if (scale == null) return
        System.setProperty(PROPERTY, scale.toString())
        Logger.i(TAG, "$PROPERTY=$scale")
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
