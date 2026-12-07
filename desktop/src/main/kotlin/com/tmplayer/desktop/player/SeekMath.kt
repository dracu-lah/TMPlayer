package com.tmplayer.desktop.player

import com.tmplayer.i18n.L
import com.tmplayer.player.PlaybackSpeed
import com.tmplayer.player.StreamStats
import kotlin.math.abs
import kotlin.math.roundToInt

/** The arithmetic behind seeks, volume and speed, kept out of the composable so it can be tested. */
object SeekMath {

    /** Never seek into the very last frame, which mpv answers with an end of file. */
    const val END_GUARD_MS = 1_000L

    const val MIN_SPEED = 0.25f
    const val MAX_SPEED = 4f
    const val FINE_SPEED_STEP = 0.1f

    /** [position] moved by [delta], kept inside the video. */
    fun clampSeek(position: Long, delta: Long, duration: Long): Long =
        clampTarget(position + delta, duration)

    fun clampTarget(target: Long, duration: Long): Long {
        val floor = target.coerceAtLeast(0)
        return if (duration > END_GUARD_MS) floor.coerceAtMost(duration - END_GUARD_MS) else floor
    }

    /** 0 is the start, 5 halfway; null while the length is unknown, since a tenth of that is no place. */
    fun tenth(duration: Long, digit: Int): Long? =
        if (duration <= 0) null else duration * digit.coerceIn(0, 9) / 10

    /** The time under the cursor on a bar [width] wide, at [x]. */
    fun timeAt(x: Float, width: Float, duration: Long): Long {
        if (width <= 0f || duration <= 0) return 0
        return ((x / width).coerceIn(0f, 1f) * duration).toLong()
    }

    fun fraction(position: Long, duration: Long): Float =
        if (duration <= 0) 0f else (position.toFloat() / duration).coerceIn(0f, 1f)

    fun volume(current: Int, delta: Int): Int = (current + delta).coerceIn(0, 100)

    /** What a volume key or wheel notch does: the volume to set, or [boostTo] on or off instead (null: the volume). */
    data class VolumeMove(val volume: Int, val boostTo: Boolean?)

    /**
     * Up and the wheel continue past 100 into Volume boost, the one boost of the More menu (mpv's
     * volume-max goes to 200 with it): from 100 a further step up turns it on, and a step down with
     * it on turns it off first, as the phone's swipe does. A press that follows another within
     * [BOOST_QUIET_MS] never crosses (a held key or a fast wheel stops at 100): a lift of the whole
     * range has to be a decision, not an overshoot. [boostable] is false where the boost cannot act.
     */
    fun volumeMove(current: Int, delta: Int, boost: Boolean, quietMs: Long, boostable: Boolean = true): VolumeMove {
        val at = current.coerceIn(0, 100)
        if (boostable && at == 100 && delta > 0 && !boost && quietMs >= BOOST_QUIET_MS) return VolumeMove(100, true)
        if (at == 100 && delta < 0 && boost) return VolumeMove(100, false)
        return VolumeMove(volume(current, delta), null)
    }

    /**
     * The one figure of the heard level, in whole per cent: the HUD, the slider's description and the warning
     * rule all read it. [volume] is the slider's 0 to 100 (garbage held to that, NaN is 0), lifted to
     * [BOOSTED_VOLUME_MAX] per cent at the top with [boost] (rounded half up, so slider 67 is the first 101),
     * and [muted] is silence.
     */
    fun heardVolumePercent(volume: Int, boost: Boolean, muted: Boolean): Int {
        if (muted) return 0
        return (volume.coerceIn(0, 100) * (if (boost) BOOSTED_VOLUME_MAX else 100) + 50) / 100
    }

    /** The same for a slider figure that came as a float (a drag's raw value): NaN is 0, infinities are held. */
    fun heardVolumePercent(volume: Float, boost: Boolean, muted: Boolean): Int =
        heardVolumePercent(if (volume.isNaN()) 0 else volume.coerceIn(0f, 100f).roundToInt(), boost, muted)

    /** How long the volume must have been left alone before a step up from 100 turns the boost on. */
    const val BOOST_QUIET_MS = 600L

    /**
     * Where a key pressed on the focused time bar goes (WP-47): Left and Right step
     * [PlayerKeys.SEEK_SHORT_MS], Home the start, End the end (kept off the last frame). Null for
     * any other key, which the bar leaves alone.
     */
    fun barKey(key: androidx.compose.ui.input.key.Key, position: Long, duration: Long): Long? = when (key) {
        androidx.compose.ui.input.key.Key.DirectionLeft -> clampSeek(position, -PlayerKeys.SEEK_SHORT_MS, duration)
        androidx.compose.ui.input.key.Key.DirectionRight -> clampSeek(position, PlayerKeys.SEEK_SHORT_MS, duration)
        androidx.compose.ui.input.key.Key.MoveHome -> 0L
        androidx.compose.ui.input.key.Key.MoveEnd -> clampTarget(duration, duration)
        else -> null
    }

    /**
     * A wheel turn: volume by default, a seek with Shift held or on a horizontal wheel. [notches]
     * is the scroll delta, positive away from the viewer as Compose reports it (down).
     */
    fun wheel(notches: Float, seek: Boolean, stepVolume: Int = PlayerKeys.VOLUME_STEP, stepMs: Long = PlayerKeys.SEEK_MEDIUM_MS): PlayerAction? {
        if (notches == 0f) return null
        val direction = if (notches < 0) 1 else -1
        return if (seek) PlayerAction.SeekBy(direction * stepMs) else PlayerAction.VolumeBy(direction * stepVolume)
    }

    /**
     * What a wheel event over the picture does, from its raw deltas.
     *
     * By default the vertical wheel is volume and Shift+wheel seeks; [wheelSeeks] (the setting)
     * swaps the two. Compose Desktop delivers Shift+wheel as a horizontal delta, so a horizontal
     * delta with Shift held is that swapped vertical wheel and keeps its sign; without Shift it is
     * a real horizontal wheel or a touchpad swipe, which always seeks, right going forward.
     */
    fun wheelAction(dx: Float, dy: Float, shift: Boolean, wheelSeeks: Boolean): PlayerAction? = when {
        dy != 0f -> wheel(dy, seek = shift != wheelSeeks)
        dx != 0f && shift -> wheel(dx, seek = !wheelSeeks)
        dx != 0f -> wheel(-dx, seek = true)
        else -> null
    }

    /**
     * What one wheel event does once [stepper] has counted it (WP-48): the action of
     * [wheelAction], once for each whole step the event completed (none for the small deltas of a
     * trackpad swipe until they add up, two at most for one event).
     */
    fun wheelActions(stepper: WheelStepper, dx: Float, dy: Float, shift: Boolean, wheelSeeks: Boolean, nowMs: Long): List<PlayerAction> {
        val (sx, sy) = stepper.feed(dx, dy, nowMs)
        val action = wheelAction(sx.toFloat(), sy.toFloat(), shift, wheelSeeks) ?: return emptyList()
        return List(maxOf(abs(sy), if (sy == 0) abs(sx) else 0)) { action }
    }

    /** ] and [: a tenth at a time, rounded so 1.1 does not become 1.0999999. */
    fun fineSpeed(current: Float, up: Boolean): Float {
        val next = current + if (up) FINE_SPEED_STEP else -FINE_SPEED_STEP
        return ((next * 100).roundToInt() / 100f).coerceIn(MIN_SPEED, MAX_SPEED)
    }

    /** The chip: the same seven stops as the phone. */
    fun nextSpeedStop(current: Float): Float = PlaybackSpeed.next(current)

    fun speedLabel(speed: Float): String {
        val stop = PlaybackSpeed.CHOICES.firstOrNull { abs(it - speed) < 0.001f }
        if (stop != null) return PlaybackSpeed.label(stop)
        val rounded = java.math.BigDecimal(speed.toDouble()).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros()
        return L.formatSpeedFactor(L.messages.formatter.number(rounded))
    }

    fun clock(ms: Long): String = StreamStats.formatClock(ms)

    /** "-1:29:18": what is left, for the remaining time toggle. */
    fun remaining(position: Long, duration: Long): String =
        "-" + StreamStats.formatClock((duration - position).coerceAtLeast(0))
}
