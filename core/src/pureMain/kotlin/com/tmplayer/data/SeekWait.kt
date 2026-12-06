package com.tmplayer.data

/**
 * The wait after a seek on a video that is still arriving from Telegram.
 *
 * A jump past what has been downloaded makes Telegram start again at the new place: its first
 * bytes take longer than a stream already running, and a burst of jumps (a double tap held down, a
 * remote's Right pressed over and over) starts it again each time. Counted like the opening wait
 * ([OpeningStall], 10 s with no new byte) that ended in the sheet "This video hasn't started" with
 * Try again, Download first and Go back, on a video that was playing a moment before (a group report,
 * Android TV 1.29.0). So a wait that began with a seek:
 * - starts its count again at every seek ([stalled] counts from the last one),
 * - is given [STALL_MS] before the sheet speaks, and the connections are only reopened by themselves
 *   at [NUDGE_MS] ([OpeningStall.nudgeDue] reopened them at 6 s, which in a burst of jumps threw away
 *   the very request that was about to be answered),
 * - may fail and be tried again more often ([attemptsAllowed]), and a try that brought bytes in
 *   again earns its budget back ([progressed]), so a burst of cancelled and re-asked reads never
 *   spends the budget of a real failure,
 * - and is worded as a video that stopped arriving, never one that has not started: a picture has
 *   been up ([midPlay]).
 * A failure that goes on past all of that still ends in the error screen, as before.
 *
 * Kept here, free of the player, so the phone, the television and the desktop decide it alike and a
 * test can check it. Times are in one clock's milliseconds; 0 or less for "never" ([lastSeekAtMs]).
 */
object SeekWait {

    /** How long a wait that began with a seek may go with no new bytes before the sheet says so. */
    const val STALL_MS = 30_000L

    /** How long after a seek the wait is still its wait: past it the plain [OpeningStall] counts. */
    const val GRACE_MS = 120_000L

    /** How long a seek wait goes with no new bytes before Telegram's connections are reopened once. */
    const val NUDGE_MS = 12_000L

    /** Tries a failure met during a seek wait may take beyond the usual ones. */
    const val EXTRA_ATTEMPTS = 4

    /** A try brought bytes in again when the player read this much since the last try. */
    const val PROGRESS_BYTES = 256L * 1024

    /** How many times a try that brought bytes in again may refill the budget before the failure is final. */
    const val MAX_REFILLS = 3

    /** Whether the wait now is a seek's: a seek was made within [GRACE_MS]. */
    fun isSeekWait(lastSeekAtMs: Long, nowMs: Long): Boolean =
        lastSeekAtMs > 0 && nowMs >= lastSeekAtMs && nowMs - lastSeekAtMs <= GRACE_MS

    /** Milliseconds with no new byte that a wait may go before the sheet says so. */
    fun stallMs(lastSeekAtMs: Long, nowMs: Long): Long =
        if (isSeekWait(lastSeekAtMs, nowMs)) STALL_MS else OpeningStall.STALL_MS

    /** The wait's count starts at the later of the last new byte and the last seek. */
    private fun since(lastProgressAtMs: Long, lastSeekAtMs: Long, nowMs: Long): Long {
        val from = if (isSeekWait(lastSeekAtMs, nowMs)) maxOf(lastProgressAtMs, lastSeekAtMs) else lastProgressAtMs
        // A clock that went backwards, or a start in the future, has waited no time at all.
        return when {
            nowMs < from -> 0L
            // Saturating, so a garbage start (a huge negative) cannot wrap round into "no time".
            from < 0 && nowMs > Long.MAX_VALUE + from -> Long.MAX_VALUE
            else -> nowMs - from
        }
    }

    /** [OpeningStall.stalled] for a wait that may have begun with a seek. */
    fun stalled(local: Boolean, lastProgressAtMs: Long, lastSeekAtMs: Long, nowMs: Long): Boolean =
        !local && since(lastProgressAtMs, lastSeekAtMs, nowMs) >= stallMs(lastSeekAtMs, nowMs)

    /** [OpeningStall.nudgeDue] for a wait that may have begun with a seek. */
    fun nudgeDue(local: Boolean, lastProgressAtMs: Long, lastSeekAtMs: Long, nowMs: Long): Boolean {
        val after = if (isSeekWait(lastSeekAtMs, nowMs)) NUDGE_MS else OpeningStall.NUDGE_MS
        return !local && since(lastProgressAtMs, lastSeekAtMs, nowMs) >= after
    }

    /** Tries a failure may take: [base], and [EXTRA_ATTEMPTS] more while the wait is a seek's and a picture has been up. */
    fun attemptsAllowed(base: Int, lastSeekAtMs: Long, nowMs: Long, pictureShown: Boolean): Int {
        val usual = base.coerceAtLeast(0)
        return if (pictureShown && isSeekWait(lastSeekAtMs, nowMs)) usual + EXTRA_ATTEMPTS else usual
    }

    /** Whether the player read bytes between the last try and now: the last try worked, if only a little. */
    fun progressed(bytesNow: Long, bytesAtLastTry: Long): Boolean =
        bytesAtLastTry >= 0 && bytesNow >= 0 && bytesNow >= bytesAtLastTry && bytesNow - bytesAtLastTry >= PROGRESS_BYTES

    /** Whether the budget may be refilled once more, for a try that [progressed]. */
    fun mayRefill(refillsSoFar: Int): Boolean = refillsSoFar < MAX_REFILLS

    /**
     * Whether a stall is worded as a video that stopped arriving: a picture has been up, or the
     * words already were mid-play. Never "hasn't started" for a video that was playing.
     */
    fun midPlay(pictureShown: Boolean, alreadyMid: Boolean): Boolean = pictureShown || alreadyMid
}
