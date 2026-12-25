package com.tmplayer.desktop.os

import com.tmplayer.platform.Logger
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Gives the window an unscaled X server on a fractional output scale, where the compositor would
 * otherwise stretch XWayland (sway and the other wlroots compositors) and the text turns soft.
 *
 * xwayland-satellite is a small Wayland client that runs its own rootless Xwayland and hands each
 * X11 window to the compositor as a normal Wayland surface at the output's real pixel size. This
 * starts it on a free display before AWT loads and points `DISPLAY` at it, so [LinuxScale] can
 * then apply the output's scale to the UI itself.
 *
 * It runs only when all of these hold: Linux on a Wayland session; a wlroots-family compositor
 * (sway, river, wayfire, labwc, or Hyprland with `force_zero_scaling` off; niri 25.08+ runs a
 * satellite of its own); the focused output's scale is fractional; the X screen is smaller than
 * the output's pixels (stretched); and the user did not set `TMPLAYER_XWAYLAND=system`. Any
 * failure kills the helper and keeps `DISPLAY` as it was. The helper dies with this process (a
 * stdin watchdog in the shell that starts it, and a shutdown hook).
 *
 * The binary is `TMPLAYER_SATELLITE_BIN` (for testing), else the one packaged in `lib/satellite`
 * beside the launcher, else `xwayland-satellite` on PATH.
 */
object XwaylandSatellite {

    private const val TAG = "XwaylandSatellite"
    const val OPT_OUT = "TMPLAYER_XWAYLAND"
    const val BIN_OVERRIDE = "TMPLAYER_SATELLITE_BIN"
    private const val READY_TIMEOUT_MS = 3_000L
    private const val EXIT_CHECK_MS = 20L
    private val DISPLAYS = 32..99

    /** Compositors that stretch XWayland and cannot be told not to (Hyprland is decided by its option). */
    private val WLROOTS = setOf("sway", "river", "wayfire", "labwc")

    /** Pure gate: should a satellite be started for this session. */
    fun shouldRun(
        env: Map<String, String>,
        output: OutputScale?,
        forceZero: Boolean?,
        xWidth: Int?,
    ): Boolean {
        if (!sessionQualifies(env, forceZero)) return false
        if (output == null || !output.fractional) return false
        // X already as wide as the output's pixels: nothing is stretched, nothing to do.
        if (xWidth != null && xWidth == output.physicalWidth) return false
        return true
    }

    /** The checks that need no question to the compositor; [forceZero] is Hyprland's option, null when unknown. */
    internal fun sessionQualifies(env: Map<String, String>, forceZero: Boolean?): Boolean {
        if (env[OPT_OUT].equals("system", ignoreCase = true)) return false
        if (env["WAYLAND_DISPLAY"].isNullOrBlank()) return false
        if (!env["NIRI_SOCKET"].isNullOrBlank()) return false
        val desktops = listOf("XDG_CURRENT_DESKTOP", "XDG_SESSION_DESKTOP")
            .flatMap { env[it].orEmpty().lowercase(Locale.ROOT).split(':').map(String::trim) }
        if (desktops.any { it in setOf("gnome", "kde", "plasma", "x-cinnamon", "xfce", "niri") }) return false
        val hypr = !env["HYPRLAND_INSTANCE_SIGNATURE"].isNullOrBlank() || "hyprland" in desktops
        val wlroots = !env["SWAYSOCK"].isNullOrBlank() || desktops.any { it in WLROOTS }
        // Hyprland scales XWayland itself unless force_zero_scaling is explicitly off.
        if (hypr) return forceZero == false
        return wlroots
    }

    /** The first display number in 32..99 with no socket in [socketDir] and no lock file in [lockDir], or null. */
    fun pickDisplay(socketDir: File, lockDir: File): Int? =
        DISPLAYS.firstOrNull { n -> !File(socketDir, "X$n").exists() && !File(lockDir, ".X$n-lock").exists() }

    /** Satellite's `Connected to Xwayland on :N` log line for display [display]. */
    fun isReadyLine(line: String?, display: Int): Boolean {
        if (line == null || line.length > 2_000) return false
        return Regex("""Connected to Xwayland on :$display(\s|$)""").containsMatchIn(line)
    }

    /** The cursor size the X11 clients get: the session's (or 24) times the scale. */
    fun cursorSize(env: Map<String, String>, scale: Double): Int {
        val base = env["XCURSOR_SIZE"]?.toIntOrNull()?.takeIf { it in 8..256 } ?: 24
        return (base * scale).roundToInt().coerceIn(8, 512)
    }

    /** The helper's binary: the override, the packaged one under [appRoot]/lib/satellite, then PATH. */
    fun findBinary(env: Map<String, String>, appRoot: File?, path: String? = env["PATH"]): File? {
        env[BIN_OVERRIDE]?.takeIf { it.isNotBlank() }?.let { return File(it).takeIf { f -> f.canExecute() && f.isFile } }
        if (appRoot != null) File(appRoot, "lib/satellite/xwayland-satellite").takeIf { it.canExecute() && it.isFile }?.let { return it }
        return path.orEmpty().split(':').filter { it.isNotBlank() }
            .map { File(it, "xwayland-satellite") }.firstOrNull { it.canExecute() && it.isFile }
    }

    /** The launcher's folder (`bin/TMPlayer`'s parent), from jpackage's own property; null for a dev run. */
    private fun appRoot(): File? = System.getProperty("jpackage.app-path")?.let { File(it).absoluteFile.parentFile?.parentFile }

    fun applyIfNeeded(
        env: Map<String, String> = System.getenv(),
        linux: Boolean = OsInfo.isLinux,
    ) {
        if (!linux) return
        runCatching { start(env) }.onFailure { Logger.w(TAG, "not started: ${it.message}") }
    }

    private fun start(env: Map<String, String>) {
        // Cheap checks first: nothing is asked of the compositor on a session that never qualifies.
        if (!sessionQualifies(env, forceZero = false)) return
        val binary = findBinary(env, appRoot()) ?: run { Logger.i(TAG, "no xwayland-satellite binary, X11 stays as it is"); return }
        val output = CompositorScale.query(env)
        val forceZero = CompositorScale.forceZeroScaling(env)
        if (!shouldRun(env, output, forceZero, CompositorScale.xrandrWidth()) || output == null) return
        val (display, child) = launchOnFreeDisplay(binary, cursorSize(env, output.scale)) ?: return
        if (!NonReparentingWm.setProcessEnv("DISPLAY", ":$display")) {
            child.stop()
            return
        }
        Runtime.getRuntime().addShutdownHook(Thread { child.stop() })
        LinuxScale.nativeX = true
        Logger.i(TAG, "DISPLAY=:$display through ${binary.path}")
    }

    /** Picks a free display and starts the helper on it; when the number was taken in the race, tries the next free one once. */
    internal fun launchOnFreeDisplay(
        binary: File,
        cursor: Int,
        socketDir: File = File("/tmp/.X11-unix"),
        lockDir: File = File("/tmp"),
        timeoutMs: Long = READY_TIMEOUT_MS,
    ): Pair<Int, Child>? {
        var skip = 0
        repeat(2) {
            val display = DISPLAYS.filter { n -> !File(socketDir, "X$n").exists() && !File(lockDir, ".X$n-lock").exists() }
                .drop(skip).firstOrNull() ?: return null
            launch(binary, display, cursor, timeoutMs)?.let { return display to it }
            skip++
        }
        return null
    }

    /** Starts the helper and waits for it; a helper that exits or stays silent is stopped and null comes back. */
    internal fun launch(binary: File, display: Int, cursor: Int, timeoutMs: Long = READY_TIMEOUT_MS): Child? {
        val child = spawn(binary, display, cursor) ?: return null
        if (waitReady(child, display, timeoutMs)) return child
        Logger.w(TAG, "satellite not ready on :$display, X11 stays as it is")
        child.stop()
        return null
    }

    internal class Child(val process: Process, val lines: java.util.concurrent.LinkedBlockingQueue<String>) {
        fun stop() {
            // Closing the pipe lets the shell kill the helper itself; killing the shell first would orphan it.
            runCatching { process.outputStream.close() }
            runCatching { if (!process.waitFor(1_000, TimeUnit.MILLISECONDS)) process.destroyForcibly() }
        }
    }

    /**
     * Starts it through `sh`, whose second job is to wait on its own stdin: when this JVM dies (even
     * killed) the pipe closes, `cat` ends and the helper is killed with it.
     */
    private fun spawn(binary: File, display: Int, cursor: Int): Child? = runCatching {
        val script = "\"\$0\" \"\$1\" </dev/null & p=\$!; cat >/dev/null; kill \$p 2>/dev/null"
        val pb = ProcessBuilder("sh", "-c", script, binary.absolutePath, ":$display").redirectErrorStream(true)
        pb.environment()["XCURSOR_SIZE"] = cursor.toString()
        val p = pb.start()
        val lines = java.util.concurrent.LinkedBlockingQueue<String>()
        Thread({
            runCatching { p.inputStream.bufferedReader().useLines { seq -> seq.forEach { if (lines.size < 500) lines.add(it) } } }
        }, "xwayland-satellite-log").apply { isDaemon = true }.start()
        Child(p, lines)
    }.onFailure { Logger.w(TAG, "could not start: ${it.message}") }.getOrNull()

    private fun waitReady(child: Child, display: Int, timeoutMs: Long): Boolean {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (System.nanoTime() < deadline) {
            if (!child.process.isAlive) return false
            // Wakes on the line itself; the limit is only so a child that died silently is noticed.
            val line = child.lines.poll(EXIT_CHECK_MS, TimeUnit.MILLISECONDS) ?: continue
            if (isReadyLine(line, display)) return true
        }
        return false
    }
}
