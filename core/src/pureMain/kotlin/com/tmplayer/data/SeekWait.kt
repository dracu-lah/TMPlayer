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

    /**
     * Where a player whose seek went past the bytes there are (a part not in the chat, TMP-5XBU)
     * goes back to: [beforeSeekMs], where that seek left from, once the video has shown a frame.
     * Null for a start that fails there, no seek yet, or the place it already went back to
     * ([lastBackMs]), so a stream failing there too ends on the sheet instead of looping.
     */
    fun backBeforePastEnd(playing: Boolean, beforeSeekMs: Long, lastBackMs: Long): Long? =
        beforeSeekMs.takeIf { playing && it >= 0 && it != lastBackMs }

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

    /** How far a video must have played past a broken-file failure for the next one to be another spot. */
    const val PLAYED_ON_MS = 10_000L

    /** The most tries broken-file failures get in one video, wherever they are: no seek can loop for ever. */
    const val MAX_BROKEN_TRIES = 8

    /**
     * Tries a broken file's failure may take, never refilled (TMP-K3EE: 256 KB read from the disk
     * between tries earned the budget back every time). One at first, for the read that caught a
     * moving file; [base] once the video played on [PLAYED_ON_MS] past the last such failure with a
     * picture up; one again at a place more than [PLAYED_ON_MS] before it (a rewind); none at the same
     * spot again, and none after [MAX_BROKEN_TRIES] in the video ([tries]). [lastAtMs] is below 0
     * before the first.
     */
    fun brokenFileAttempts(base: Int, lastAtMs: Long, placeMs: Long, pictureShown: Boolean, tries: Int = 0): Int = when {
        tries >= MAX_BROKEN_TRIES -> 0
        lastAtMs < 0 -> 1
        !pictureShown || placeMs < 0 -> 0
        placeMs >= lastAtMs && placeMs - lastAtMs >= PLAYED_ON_MS -> base.coerceAtLeast(0)
        lastAtMs - placeMs > PLAYED_ON_MS -> 1
        else -> 0
    }

    /**
     * Whether a stall is worded as a video that stopped arriving: a picture has been up, or the
     * words already were mid-play. Never "hasn't started" for a video that was playing.
     */
    fun midPlay(pictureShown: Boolean, alreadyMid: Boolean): Boolean = pictureShown || alreadyMid
}

/** The broken-file tries of one video: where the last one was and how many there were ([SeekWait.brokenFileAttempts]). */
class BrokenSpot {
    private var lastAtMs = -1L
    private var tries = 0

    fun attempts(base: Int, placeMs: Long, pictureShown: Boolean): Int =
        SeekWait.brokenFileAttempts(base, lastAtMs, placeMs, pictureShown, tries)

    /** A try was made for a failure at [placeMs]. */
    fun tried(placeMs: Long) {
        lastAtMs = placeMs.coerceAtLeast(0L)
        tries++
    }

    /** Another video, or the viewer asked to try again. */
    fun reset() {
        lastAtMs = -1L
        tries = 0
    }
}

/**
 * What a wait for bytes has seen so far: when the last new byte arrived (or the wait began), and
 * the buffered position and byte count it is measured against. One for the opening's watch and the
 * mid-play one, so a seek is told to it the same way ([seeked]).
 *
 * A seek moves the buffered position to the new place, which after a jump back is lower than the
 * old one: measured against the old one, the bytes of the new place would not count as arriving
 * until they passed it, and a wait that is answering would read as one that is not. So a seek
 * forgets the buffered position it was compared with.
 */
class ArrivalClock {
    /** When the last new byte arrived, or the wait or the last seek began; 0 before any. */
    var lastProgressAtMs = 0L
        private set
    private var lastBufferedMs = -1L
    private var lastReadBytes = -1L

    /** A wait begins now: nothing has been seen yet. */
    fun begin(nowMs: Long) {
        lastProgressAtMs = nowMs
        lastBufferedMs = -1L
        lastReadBytes = -1L
    }

    /** A seek was made: the count starts again, against whatever the new place buffers. */
    fun seeked(nowMs: Long) {
        lastProgressAtMs = nowMs
        lastBufferedMs = -1L
    }

    /** A byte arrived at [nowMs] (told by a download update). */
    fun arrived(nowMs: Long) {
        lastProgressAtMs = nowMs
    }

    /** The player's buffered position now: true when it moved on from the last look (not the first). */
    fun sampleBuffered(bufferedMs: Long): Boolean {
        if (bufferedMs <= lastBufferedMs) return false
        val first = lastBufferedMs < 0
        lastBufferedMs = bufferedMs
        return !first
    }

    /** The bytes the player has read in all: true when more than at the last look (not the first). */
    fun sampleRead(readBytes: Long): Boolean {
        if (readBytes <= lastReadBytes) return false
        val first = lastReadBytes < 0
        lastReadBytes = readBytes
        return !first
    }
}
