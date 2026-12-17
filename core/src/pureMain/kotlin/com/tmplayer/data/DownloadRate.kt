package com.tmplayer.data

import kotlin.math.exp
import kotlin.math.roundToLong

/**
 * Pure maths behind "about 3 min left" on a download: a rate smoothed over about 20 seconds and
 * an estimate that stays hidden until it means something. Every input may be garbage (negative,
 * NaN, a clock that went back, a size of Long.MAX_VALUE); the answer is then "no estimate".
 */
object DownloadRate {
    /** Time constant of the smoothing: a change in speed is mostly believed after about this long. */
    const val WINDOW_MS = 20_000L

    /** No estimate before this much running time has been measured. */
    const val MIN_SPAN_MS = 5_000L

    /** Under this rate the estimate would swing wildly, so none is shown. */
    const val MIN_RATE = 50 * 1024L

    /** Longer than this is not an estimate worth drawing. */
    const val MAX_SECONDS = 99L * 3600

    /** The next smoothed rate after [dtMs] of running that moved [instant] bytes per second. */
    fun smooth(previous: Double, instant: Double, dtMs: Long): Double {
        val prev = previous.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        val now = instant.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        if (dtMs <= 0) return prev
        if (prev == 0.0) return now
        val alpha = 1.0 - exp(-dtMs.toDouble() / WINDOW_MS)
        return prev * (1 - alpha) + now * alpha
    }

    /** Rounds to what a person reads: 5 s steps, then whole minutes, then 5 minute steps past an hour. */
    fun round(seconds: Long): Long = when {
        seconds < 60 -> (((seconds + 2) / 5) * 5).coerceAtLeast(5)
        seconds < 3600 -> ((seconds + 30) / 60) * 60
        else -> ((seconds + 150) / 300) * 300
    }

    /** Rounded seconds left, or null when the rate or the data behind it is too thin to say. */
    fun etaSeconds(remainingBytes: Long, bytesPerSecond: Long, spanMs: Long): Long? {
        if (remainingBytes <= 0) return null
        if (spanMs < MIN_SPAN_MS) return null
        if (bytesPerSecond < MIN_RATE) return null
        val raw = remainingBytes / bytesPerSecond
        if (raw > MAX_SECONDS) return null
        return round(raw.coerceAtLeast(1)).takeIf { it <= MAX_SECONDS }
    }

    /** Whole bytes per second from a double that may not be a number. */
    fun toRate(value: Double): Long = if (value.isFinite() && value > 0.0) value.roundToLong() else 0L
}
