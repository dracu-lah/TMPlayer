package com.tmplayer.desktop.player

import com.tmplayer.data.StutterReport

/**
 * What one video did, for one log line when it closes: how the window drew, on which card and
 * display, how the video was decoded, and what was dropped, late or stood still. Numbers, codec,
 * decoder, renderer and card names only: no title, path or name. Fed from the engine's poll, so
 * nothing is asked of mpv at the close; anything missing reads as "unknown".
 */
internal class PlaybackMeter(private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {

    /** The window's side of it, read while it was still up. */
    data class Screen(val renderer: String? = null, val surface: String? = null, val card: String? = null, val displayHz: Double? = null)

    /** Frames published against frames drawn; the draw itself feeds it. */
    val pacing = FramePacing()

    private var screen = Screen()
    /** The display's rate as the video began, and the lowest and highest seen while it played. */
    private var firstHz: Double? = null
    private var lowHz: Double? = null
    private var highHz: Double? = null
    private var codec: String? = null
    private var width = 0
    private var height = 0
    private var depth: Int? = null
    private var fps: Double? = null
    private var hwdec: String? = null
    private var dropped: Int? = null
    private var decoderDropped: Int? = null
    private var late: Int? = null
    private var playedMs = 0L
    private var lastAt: Long? = null
    private var pauses = 0
    private var pausedMs = 0L
    private var wasPaused = false
    private var longestStallMs = 0L
    private var stalls = 0

    /** True until the surface's name has been seen, so it is looked for no longer than needed. */
    @Synchronized
    fun wantsSurface(): Boolean = screen.surface == null

    /** [current] says, under this lock, whether the video read is still the open one; if not, nothing is kept. */
    @Synchronized
    fun sample(p: MpvFormats.Props, playing: Boolean, pausedForCache: Boolean, seen: Screen, current: () -> Boolean = { true }) {
        if (!current()) return
        val at = now()
        val since = lastAt?.let { (at - it).coerceIn(0, MAX_GAP_MS) } ?: 0
        lastAt = at
        if (pausedForCache) {
            if (!wasPaused) pauses++
            pausedMs += since
        } else if (playing) {
            playedMs += since
        }
        wasPaused = pausedForCache

        seen.displayHz?.takeIf { it.isFinite() && it > 0 }?.let { hz ->
            firstHz = firstHz ?: hz
            lowHz = minOf(lowHz ?: hz, hz)
            highHz = maxOf(highHz ?: hz, hz)
        }
        screen = Screen(
            renderer = seen.renderer ?: screen.renderer,
            surface = seen.surface ?: screen.surface,
            card = seen.card ?: screen.card,
        )
        // mpv 0.41 has no video-codec-name any more.
        codec = p.string("video-codec-name") ?: p.string("video-format") ?: codec
        width = p.int("video-params/w")?.takeIf { it > 0 } ?: width
        height = p.int("video-params/h")?.takeIf { it > 0 } ?: height
        (p.string("video-params/hw-pixelformat") ?: p.string("video-params/pixelformat"))?.let { format ->
            depth = BIT_DEPTH.find(format)?.groupValues?.get(1)?.toIntOrNull() ?: 8
        }
        fps = (p.double("container-fps") ?: p.double("estimated-vf-fps"))?.takeIf { it.isFinite() && it > 0 } ?: fps
        hwdec = p.string("hwdec-current") ?: hwdec
        dropped = p.int("frame-drop-count")?.takeIf { it >= 0 } ?: dropped
        decoderDropped = p.int("decoder-frame-drop-count")?.takeIf { it >= 0 } ?: decoderDropped
        late = p.int("vo-delayed-frame-count")?.takeIf { it >= 0 } ?: late
        pacing.timing(fps, seen.displayHz)
    }

    /** The event thread answered a ping [ms] after it was posted. */
    @Synchronized
    fun stall(ms: Long, current: () -> Boolean = { true }) {
        if (!current()) return
        longestStallMs = maxOf(longestStallMs, ms)
        if (ms > STALL_MS) stalls++
    }

    /** The line so far, or null when nothing has played. */
    @Synchronized
    fun line(): String? {
        if (codec == null && playedMs == 0L) return null
        fun text(value: String?) = value?.let(StutterReport::clean)?.takeIf { it.isNotBlank() } ?: UNKNOWN
        fun number(value: Any?) = value?.toString() ?: UNKNOWN
        val decoder = when {
            hwdec == null -> UNKNOWN
            hwdec == "no" -> "software"
            else -> text(hwdec)
        }
        return "Playback: renderer=${text(screen.renderer)} surface=${text(screen.surface)} " +
            "card=${text(screen.card)} display=${displayRate()} Hz, " +
            "${text(codec)} ${width}x$height ${number(depth)}-bit ${number(fps?.let(::oneDecimal))} fps, decoder=$decoder, " +
            "played ${playedMs / 1000} s, dropped=${number(dropped)} decoder-dropped=${number(decoderDropped)} late=${number(late)}, " +
            "${pacing.line()}, " +
            "cache pauses=$pauses (${pausedMs / 1000} s), longest stall=$longestStallMs ms, stalls over $STALL_MS ms=$stalls"
    }

    /** [line], and a clean start for the next video. */
    @Synchronized
    fun take(): String? {
        val line = line()
        screen = Screen()
        firstHz = null
        lowHz = null
        highHz = null
        codec = null
        width = 0
        height = 0
        depth = null
        fps = null
        hwdec = null
        dropped = null
        decoderDropped = null
        late = null
        playedMs = 0
        lastAt = null
        pauses = 0
        pausedMs = 0
        wasPaused = false
        longestStallMs = 0
        stalls = 0
        pacing.reset()
        return line
    }

    /** "144.0", or "144.0 (60.0 to 144.0)" when it changed under the video. */
    private fun displayRate(): String {
        val first = firstHz?.let(::oneDecimal) ?: return UNKNOWN
        val low = lowHz?.let(::oneDecimal)
        val high = highHz?.let(::oneDecimal)
        return if (low == high) first else "$first ($low to $high)"
    }

    private fun oneDecimal(value: Double): String = "%.1f".format(java.util.Locale.ROOT, value)

    private companion object {
        const val UNKNOWN = "unknown"
        const val STALL_MS = 100L

        /** A longer gap between polls is the computer asleep, not the video playing. */
        const val MAX_GAP_MS = 2_000L
        val BIT_DEPTH = Regex("p0?(\\d{2})(?:le|be)?$")
    }
}
