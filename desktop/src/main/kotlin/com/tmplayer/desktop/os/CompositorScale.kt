package com.tmplayer.desktop.os

import com.tmplayer.platform.Logger
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** The focused output's scale and widths: [physicalWidth] in device pixels, [logicalWidth] in compositor units. */
data class OutputScale(val scale: Double, val physicalWidth: Int, val logicalWidth: Int) {
    /** 1.25 and 1.5 are fractional, 1 and 2 are not. */
    val fractional: Boolean get() = CompositorScale.isFractional(scale)
}

/**
 * Asks the running compositor for the scale of the focused output (sway, Hyprland, niri), which a
 * Wayland client cannot read from AWT. The parsers are pure and take what the compositor's own
 * command prints; each returns null for anything it cannot use (empty, truncated, wrong type,
 * absurd numbers) and never throws. [query] is the one place that starts a process, with a 1.5 s
 * timeout.
 */
object CompositorScale {

    private const val TAG = "CompositorScale"
    private const val TIMEOUT_MS = 1_500L
    private const val MAX_TEXT = 1_000_000
    private const val MAX_WIDTH = 100_000

    enum class Kind { Sway, Hyprland, Niri }

    /** Which compositor's IPC to ask, by the variable only it sets; null for any other. */
    fun kind(env: Map<String, String>): Kind? = when {
        !env["SWAYSOCK"].isNullOrBlank() -> Kind.Sway
        !env["HYPRLAND_INSTANCE_SIGNATURE"].isNullOrBlank() -> Kind.Hyprland
        !env["NIRI_SOCKET"].isNullOrBlank() -> Kind.Niri
        else -> null
    }

    fun isFractional(scale: Double): Boolean =
        scale.isFinite() && scale > 1.0 && Math.abs(scale - Math.round(scale)) > 0.01

    private val json = Json { isLenient = false }

    private fun parse(text: String?): JsonElement? {
        if (text == null || text.isBlank() || text.length > MAX_TEXT) return null
        return runCatching { json.parseToJsonElement(text) }.getOrNull()
    }

    private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
    private fun JsonObject.num(key: String): Double? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
    private fun JsonObject.flag(key: String): Boolean? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull

    private fun make(scale: Double?, physical: Int?, logical: Int?): OutputScale? {
        if (scale == null || !scale.isFinite() || scale < 0.25 || scale > 16.0) return null
        if (physical == null || physical !in 1..MAX_WIDTH) return null
        val l = logical ?: Math.round(physical / scale).toInt()
        if (l !in 1..MAX_WIDTH) return null
        return OutputScale(scale, physical, l)
    }

    /** `swaymsg -t get_outputs -r`: the focused output, else the first active one. */
    fun parseSway(text: String?): OutputScale? {
        val outputs = (parse(text) as? JsonArray)?.mapNotNull { it.obj() } ?: return null
        val out = outputs.firstOrNull { it.flag("focused") == true }
            ?: outputs.firstOrNull { it.flag("active") == true } ?: return null
        val mode = out["current_mode"].obj()
        val scale = out.num("scale")
        val physical = mode?.int("width")
        val logical = out["rect"].obj()?.int("width")
        return make(scale, physical, logical)
    }

    /** `hyprctl monitors -j`: the focused monitor. */
    fun parseHyprland(text: String?): OutputScale? {
        val monitors = (parse(text) as? JsonArray)?.mapNotNull { it.obj() } ?: return null
        val m = monitors.firstOrNull { it.flag("focused") == true } ?: return null
        val scale = m.num("scale")
        val physical = m.int("width")
        return make(scale, physical, null)
    }

    /** `hyprctl getoption xwayland:force_zero_scaling -j`: true when Hyprland leaves XWayland unscaled. */
    fun parseForceZeroScaling(text: String?): Boolean? {
        val o = parse(text).obj() ?: return null
        val v = o.int("int") ?: return null
        return v != 0
    }

    /** `niri msg --json focused-output`. */
    fun parseNiri(text: String?): OutputScale? {
        val o = parse(text).obj() ?: return null
        val logical = o["logical"].obj() ?: return null
        val scale = logical.num("scale")
        val modes = o["modes"] as? JsonArray
        val index = o.int("current_mode")
        val physical = if (modes != null && index != null) modes.getOrNull(index).obj()?.int("width") else null
        return make(scale, physical, logical.int("width"))
    }

    /** The first number after `current` in `xrandr --current` ("Screen 0: ..., current 1920 x 1080, ..."). */
    fun parseXrandrWidth(text: String?): Int? {
        if (text == null || text.length > MAX_TEXT) return null
        val m = Regex("""current (\d{1,6}) x (\d{1,6})""").find(text) ?: return null
        return m.groupValues[1].toIntOrNull()?.takeIf { it in 1..MAX_WIDTH }
    }

    /** True when X11 gets the output's real pixels: its screen is as wide as the output, not the stretched logical size. */
    fun xIsUnscaled(output: OutputScale, xWidth: Int?): Boolean =
        xWidth != null && xWidth == output.physicalWidth

    fun query(env: Map<String, String> = System.getenv()): OutputScale? {
        val result = when (kind(env)) {
            Kind.Sway -> parseSway(run("swaymsg", "-t", "get_outputs", "-r"))
            Kind.Hyprland -> parseHyprland(run("hyprctl", "monitors", "-j"))
            Kind.Niri -> parseNiri(run("niri", "msg", "--json", "focused-output"))
            null -> null
        }
        if (result != null) Logger.i(TAG, "output scale ${result.scale}, ${result.physicalWidth} px, ${result.logicalWidth} logical")
        return result
    }

    /** Hyprland's `xwayland:force_zero_scaling`; null off Hyprland or when it cannot be read. */
    fun forceZeroScaling(env: Map<String, String> = System.getenv()): Boolean? =
        if (kind(env) != Kind.Hyprland) null
        else parseForceZeroScaling(run("hyprctl", "getoption", "xwayland:force_zero_scaling", "-j"))

    fun xrandrWidth(): Int? = parseXrandrWidth(run("xrandr", "--current"))

    /** Runs [cmd], returns its stdout (at most 1 MB) or null on failure, a non-zero exit or the timeout. */
    private fun run(vararg cmd: String): String? = runCatching {
        val p = ProcessBuilder(*cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        p.outputStream.close()
        val out = CompletableFuture.supplyAsync { p.inputStream.readNBytes(MAX_TEXT) }
        if (!p.waitFor(TIMEOUT_MS, TimeUnit.MILLISECONDS)) { p.destroyForcibly(); return@runCatching null }
        val bytes = out.get(TIMEOUT_MS, TimeUnit.MILLISECONDS)
        if (p.exitValue() != 0) null else String(bytes, Charsets.UTF_8)
    }.getOrNull()
}
