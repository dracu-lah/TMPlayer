package com.tmplayer.player

import com.tmplayer.i18n.L

/**
 * When the player stops to ask "Still watching?", on every platform.
 *
 * Two ways for a session to run on with nobody there: autoplay walking a series on its own, and a
 * long film nobody has touched the remote for. A film of known length is never stopped in the
 * middle: its question waits for the end, where nothing new starts without an answer. Either way the card pauses playback and stops the
 * downloads, so a viewer who fell asleep does not wake to a finished season and a spent data plan.
 * Any input at all, a key, a touch, a click, counts as somebody being there and starts both
 * counts again.
 */
object StillWatching {

    /** Episodes autoplay may start in a row before the next one waits to be asked for. */
    const val AUTOPLAY_LIMIT = 3

    /** Two hours of playback with no input. */
    const val IDLE_LIMIT_MS = 2 * 60 * 60 * 1000L

    /** More than this still to play counts as a recording with no end in sight. */
    const val LONGEST_WAIT_MS = 3 * 60 * 60 * 1000L

    /**
     * Whether autoplay asks before starting another episode: [autoplayedInARow] is how many it has
     * started since anybody last pressed anything, and after [limitMs] without input ([idleMs])
     * nothing starts either, since nobody watched what just ended.
     */
    fun askBeforeAutoplay(autoplayedInARow: Int, idleMs: Long = 0L, limitMs: Long = IDLE_LIMIT_MS): Boolean =
        autoplayedInARow >= AUTOPLAY_LIMIT || idleMs >= limitMs

    /**
     * Whether to stop playback now, [idleMs] after the last input. Not while the end is in sight:
     * [leftMs] is what is still to play, 0 when the length is unknown or the stream is live, and
     * [repeats] says Repeat or A to B is on, so there is no end to wait for.
     */
    fun askAfterIdle(idleMs: Long, leftMs: Long = 0L, repeats: Boolean = false, limitMs: Long = IDLE_LIMIT_MS): Boolean =
        idleMs >= limitMs && (repeats || leftMs <= 0L || leftMs > LONGEST_WAIT_MS)

    /** What is still to play of [durationMs] at [positionMs]: 0 only when the length is unknown. */
    fun leftMs(durationMs: Long, positionMs: Long): Long =
        if (durationMs > 0L) (durationMs - positionMs).coerceAtLeast(1L) else 0L
}

/**
 * The player menu's sleep timer: a few fixed lengths, or the end of the video playing.
 *
 * Only in the menu, never on the picture (the 1.16.0 decision that took the countdown off the
 * screen stands). When it runs out playback pauses the same way "Still watching?" pauses it.
 */
object SleepTimer {

    /** Stops at the end of the video playing, rather than after a length of time. */
    const val END_OF_VIDEO = 0

    /** What the menu offers, in minutes, with [END_OF_VIDEO] last. */
    val CHOICES: List<Int> = listOf(15, 30, 45, 60, 90, END_OF_VIDEO)

    fun label(minutes: Int): String = when {
        minutes == END_OF_VIDEO -> L.sleepEndOfVideo
        minutes < 60 -> L.unitMinutes(minutes)
        minutes % 60 == 0 -> L.unitHours(minutes / 60)
        else -> L.sleepHoursMinutes(minutes / 60, minutes % 60)
    }

    /**
     * The menu line's detail while a timer runs: what is left, rounded up to the minute so it never
     * reads zero while there is still time on it.
     */
    fun remaining(leftMs: Long): String {
        val minutes = ((leftMs.coerceAtLeast(0L) + 59_999L) / 60_000L).coerceAtLeast(1L)
        return L.sleepMinutesLeft(minutes)
    }
}
