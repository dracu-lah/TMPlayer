package com.tmplayer.player

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The volume above 100 per cent: its one colour and the warning that comes with it, on every
 * platform (phone, TV, desktop, web), as plain functions so each rule is tested away from a screen.
 *
 * The part of the level over 100 per cent, the figure and the icon are [YELLOW_ARGB]; the part
 * from 0 to 100 keeps the plain look. The colour changes exactly at 100 (101 is the first yellow
 * figure), with a [CROSSFADE_MS] crossfade, none under reduce motion.
 *
 * The warning is one short line next to the gauge, never a dialog and never in the way of the
 * gesture. [VolumeWarningRule] decides when it is shown: when a level first passes 100, not again
 * while it stays above, again only after it was back at 100 or below, and at most once per
 * [GAP_MS]. The viewer can turn it off in Settings ([enabled]); the colour stays.
 */
object VolumeWarning {
    /** Per cent: 100 is the file's own level under the device's maximum. Above it the sound is boosted. */
    const val LIMIT = 100

    /** The most the swipe, the switch or the web's levels reach. */
    const val MAX_PERCENT = 200

    /**
     * Material yellow A700 (`#FFD600`). On the gauge's dark scrim (`#CC101014`) it measures about 13:1, on pure
     * black 14:1, and it is only ever drawn over the player's dark surfaces (the gauge, the overlay's
     * slider and flash, the web player's sheet, in the light theme too, because the player is dark in
     * both), so the AA 3:1 for UI graphics holds with room to spare. One token for every platform.
     */
    const val YELLOW_ARGB: Long = 0xFFFFD600L

    /** The same as a CSS colour, for the web player's stylesheet and its test. */
    const val YELLOW_HEX: String = "#FFD600"

    /** The colour crossfade at 100, in milliseconds. */
    const val CROSSFADE_MS = 150

    /** How long the warning line stays. */
    const val SHOW_MS = 2_500L

    /** The first warning on an install stays longer, so there is time to read it. */
    const val FIRST_SHOW_MS = 4_000L

    /** The least time between two warnings. */
    const val GAP_MS = 10_000L

    /** A level (per cent, any garbage) as a whole figure from 0 to [MAX_PERCENT]: NaN is 0, 500 is 200, below 0 is 0. */
    fun clamp(percent: Float): Int = if (percent.isNaN()) 0 else percent.coerceIn(0f, MAX_PERCENT.toFloat()).roundToInt()

    /** The same for a figure that is already whole. */
    fun clamp(percent: Int): Int = percent.coerceIn(0, MAX_PERCENT)

    /** A gauge level, 0 to 2 (1.5 is 150 per cent), as per cent. */
    fun percentOfLevel(level: Float): Int = if (level.isNaN()) 0 else clamp(level * 100f)

    /** Whether [percent] is in the yellow zone: 101 and up, never 100. */
    fun isAbove(percent: Int): Boolean = clamp(percent) > LIMIT

    /** The share of a full bar the part above 100 fills, 0 to 1 (150 per cent fills half of it). */
    fun aboveShare(percent: Int): Float = (clamp(percent) - LIMIT).coerceAtLeast(0) / LIMIT.toFloat()

    /** The colour crossfade's length: none when the viewer reduces motion. */
    fun crossfadeMs(reduceMotion: Boolean): Int = if (reduceMotion) 0 else CROSSFADE_MS

    /**
     * The haptic tick at the crossing: a phone only (a television, a desktop and a web page have no
     * motor to play it on), when the warning is on and the app's own haptics are on. Reduce motion
     * does not mute it: that setting is about the screen, and the system's touch feedback switch
     * (asked by the platform when it plays) and "Vibrate on tap" are the gates.
     */
    fun hapticAllowed(phone: Boolean, warningOn: Boolean, appHaptics: Boolean): Boolean =
        phone && warningOn && appHaptics

    /** What the rule decided for one new level. */
    data class Decision(val show: Boolean, val holdMs: Long, val haptic: Boolean) {
        companion object {
            val NONE = Decision(show = false, holdMs = 0L, haptic = false)
        }
    }
}

/**
 * The rule for when the warning shows. One per player; feed it every level the viewer reaches
 * ([observe]) and tell it where a gesture starts from ([sync]) so a drag that begins above 100 does
 * not count as a crossing.
 *
 * - Passing 100 upwards shows the line (and asks for the haptic tick).
 * - Staying above does not show it again; going down to 100 or below re-arms it.
 * - At most one line per [VolumeWarning.GAP_MS]; a crossing inside the gap is lost, not queued.
 * - [enabled] false (the Settings switch) or [applied] false (a Dolby or DTS bitstream, where the
 *   boost does nothing and says so in its own note) shows nothing, but the level is still followed.
 */
class VolumeWarningRule(private val gapMs: Long = VolumeWarning.GAP_MS) {
    private var last: Int? = null
    private var shownAt: Long? = null

    /** The level the viewer is at without judging it: a gesture's start, the video's start. */
    fun sync(percent: Float) {
        last = VolumeWarning.clamp(percent)
    }

    /** The level now ([percent], any garbage) at [nowMs] (a monotonic clock). */
    fun observe(
        percent: Float,
        nowMs: Long,
        enabled: Boolean = true,
        applied: Boolean = true,
        firstTime: Boolean = false,
    ): VolumeWarning.Decision {
        val now = VolumeWarning.clamp(percent)
        val before = last ?: now
        last = now
        val crossed = before <= VolumeWarning.LIMIT && now > VolumeWarning.LIMIT
        if (!crossed || !enabled || !applied) return VolumeWarning.Decision.NONE
        val since = shownAt?.let { nowMs - it }
        // A clock that went backwards (a restarted timer) counts as long ago, never as a lock for ever.
        if (since != null && since >= 0 && abs(since) < gapMs) return VolumeWarning.Decision.NONE
        shownAt = nowMs
        return VolumeWarning.Decision(
            show = true,
            holdMs = if (firstTime) VolumeWarning.FIRST_SHOW_MS else VolumeWarning.SHOW_MS,
            haptic = true,
        )
    }
}
