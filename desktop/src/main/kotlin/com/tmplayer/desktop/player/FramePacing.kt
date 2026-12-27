package com.tmplayer.desktop.player

/**
 * Counts the frames mpv published against the frames the window drew, and how long each stayed, so
 * one log line says whether a video stuttered. Fed at draw time with mediamp's packed frame state
 * (generation 16 bits, buffer index 4, width 14, height 14, serial 16): plain numbers only, nothing
 * is allocated and no thread is started.
 *
 * A hold is the time between the draws of two frames. It is uneven when it is longer than the
 * video's frame time by more than half a refresh, so the 3:2 cadence of 24 fps on 60 Hz is even and
 * one late frame counts once. The first frame after a [cut] is only where counting starts again.
 */
internal class FramePacing {

    private var serial = NONE
    private var generation = 0
    private var shownAt = 0L
    private var fps = 0.0
    private var speed = 1f
    private var displayHz = 0.0

    private var shown = 0L
    private var skipped = 0L
    private var uneven = 0L
    private var judged = 0L
    private var longestNs = 0L

    /** What the video should do: its [rate] in frames a second and the display's [hz]; either may be unknown. */
    @Synchronized
    fun timing(rate: Double?, hz: Double?) {
        fps = rate?.takeIf { it.isFinite() && it > 0 } ?: 0.0
        displayHz = hz?.takeIf { it.isFinite() && it > 0 } ?: 0.0
    }

    /** A new playback speed: the frame time changes with it. */
    @Synchronized
    fun speed(value: Float) {
        if (value == speed) return
        speed = value
        cut()
    }

    /** A pause, a seek, a wait for data or a new file: the time and the frames across it count for nothing. */
    @Synchronized
    fun cut() {
        serial = NONE
    }

    /** The window drew [state] at [nowNs]. [running] is false while the video is meant to stand still. */
    @Synchronized
    fun drawn(state: Long, nowNs: Long, running: Boolean) {
        val index = (state ushr 44).toInt() and 0xF
        val width = (state ushr 30).toInt() and 0x3FFF
        if (!running || index == 0xF || width == 0) {
            cut()
            return
        }
        val next = state.toInt() and 0xFFFF
        val ring = (state ushr 48).toInt() and 0xFFFF
        val step = if (serial == NONE || ring != generation) NONE else (next - serial) and 0xFFFF
        if (step == 0) return
        val hold = nowNs - shownAt
        serial = next
        generation = ring
        shownAt = nowNs
        // No baseline, a counter gone backwards, or so long without a draw that the window was
        // hidden or the computer asleep.
        if (step == NONE || step > 0x8000 || hold > MAX_HOLD_NS) return
        shown++
        skipped += step - 1
        if (hold > longestNs) longestNs = hold
        if (fps > 0) {
            judged++
            val refresh = SECOND_NS / (if (displayHz > 0) displayHz else 60.0)
            if (hold > SECOND_NS / (fps * speed) + refresh / 2 + SLACK_NS) uneven++
        }
    }

    /** The counts for the log line. */
    @Synchronized
    fun line(): String {
        if (shown == 0L) return "shown=unknown skipped=unknown uneven=unknown longest hold=unknown"
        val late = if (judged == 0L) "unknown" else uneven.toString()
        return "shown=$shown skipped=$skipped uneven=$late longest hold=${longestNs / 1_000_000} ms"
    }

    /** A clean start for the next video's counts. The speed stays: it is the player's, set before this runs as a video opens. */
    @Synchronized
    fun reset() {
        cut()
        fps = 0.0
        displayHz = 0.0
        shown = 0
        skipped = 0
        uneven = 0
        judged = 0
        longestNs = 0
    }

    private companion object {
        const val NONE = -1
        const val SECOND_NS = 1_000_000_000.0

        /** How far the draw itself may wander, on top of the half refresh. */
        const val SLACK_NS = 2_000_000.0
        const val MAX_HOLD_NS = 2_000_000_000L
    }
}
