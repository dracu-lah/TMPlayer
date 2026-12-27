package com.tmplayer.data

/**
 * The player's opening wait that has gone on with nothing arriving.
 *
 * Telegram that is out of reach, or slow to start sending a file, leaves the opening loader on
 * "Starting" with no error at all: TDLib does not fail a download it cannot begin, it waits. After
 * [STALL_MS] with no new bytes the player says so and offers Try again, Download first and Back.
 * Kept here, free of the player, so the phone, the television and the desktop decide it alike and
 * a test can check it.
 */
object OpeningStall {

    /** How long the opening may go with no new bytes before the player says so. */
    const val STALL_MS = 10_000L

    /**
     * How long a wait goes with no new bytes before Telegram's connections are reopened once by
     * themselves, as Try again does: a connection that had quietly stopped held a video on the
     * stall sheet until Try again, after which it opened in 8 s (desktop, 2026-10-28).
     */
    const val NUDGE_MS = 6_000L

    /** Why nothing is arriving, which decides the words on the sheet. */
    enum class Reason {
        /** No line to Telegram: offline, blocked, or a proxy that is not answering. */
        NoLine,

        /** Connected, and Telegram has not started sending this video. */
        Slow,
    }

    /**
     * Whether the opening has stalled: still opening, the file not on this device in full, and the
     * last new byte (or the start of the wait, when none has come) at least [STALL_MS] ago.
     */
    fun stalled(opening: Boolean, local: Boolean, lastProgressAtMs: Long, nowMs: Long, stallMs: Long = STALL_MS): Boolean =
        opening && !local && nowMs - lastProgressAtMs >= stallMs

    /** Whether the wait has gone [NUDGE_MS] with no new bytes, the file not on this device in full. */
    fun nudgeDue(local: Boolean, lastProgressAtMs: Long, nowMs: Long): Boolean =
        !local && nowMs - lastProgressAtMs >= NUDGE_MS

    fun reason(link: TelegramLink): Reason = if (link.isUp) Reason.Slow else Reason.NoLine

    /**
     * The log line for reopening Telegram's connections. A nudge for a stalled video reopens them
     * on a line that is up, which must not read as "no line to Telegram" (a Windows report,
     * 2026-12-03, had the line Ready throughout).
     */
    fun reopenLine(link: TelegramLink): String =
        if (link.isUp) {
            "line to Telegram is up (${link.name}); reopening connections anyway"
        } else {
            "no line to Telegram (${link.name}); reopening connections"
        }

    /**
     * What TDLib says of a stalled video's file when the nudge comes, for the log: a download
     * TDLib calls active with nothing at the read position tells a dead download from a slow line
     * or no download at all. Sizes in KB, which a log reader can compare at a glance.
     */
    fun downloadStateLine(
        fileId: Int,
        active: Boolean,
        completed: Boolean,
        offset: Long,
        prefix: Long,
        downloaded: Long,
        size: Long,
    ): String {
        val state = when {
            completed -> "complete"
            active -> "active"
            else -> "not running"
        }
        return "file $fileId: TDLib's download $state, from byte $offset with ${prefix / 1024} KB there, " +
            "${downloaded / 1024} KB of ${size / 1024} KB on the disk"
    }

    /**
     * How long the nudge watches TDLib's count of a file's bytes before it decides the download is
     * stuck rather than slow ([stillArriving]).
     */
    const val ARRIVING_SAMPLE_MS = 1_500L

    /**
     * Whether a download the player waits on is still bringing bytes, however slowly: TDLib calls
     * it active and its count of bytes on the disk grew from [before] to [after] over
     * [ARRIVING_SAMPLE_MS]. Such a download is Telegram's cap on an account without Premium, or a
     * slow line, and the nudge leaves it running: dropping it throws away the parts in flight, and
     * a stall that is only slow became one that never ended (HX111, desktop on Windows, 2026-12-03).
     * Negative counts (a garbled answer) say nothing is arriving.
     */
    fun stillArriving(active: Boolean, before: Long, after: Long): Boolean =
        active && before >= 0 && after > before

    /**
     * The nudge for a stalled video: Telegram's connections are reopened only on a silent line.
     * Reopening drops every connection with the parts in flight, so bytes arriving for this file
     * ([fileArriving]) or for the video's other reads ([othersArriving]) keep them. The
     * stalled file's own download is still dropped when it brought nothing.
     */
    suspend fun nudge(
        fileArriving: Boolean,
        othersArriving: () -> Boolean,
        reopen: suspend () -> Unit,
        drop: suspend () -> Unit,
    ) {
        if (!fileArriving && !othersArriving()) reopen()
        if (!fileArriving) drop()
    }

    /**
     * Runs [reopen] unless the video's own bytes arrived during the last sample. A download's bytes
     * do not count: it may come from another data centre while the video's connection is dead.
     * True when it ran.
     */
    fun reopenUnlessPlaying(nowMs: Long, owner: AccountStamp, reopen: () -> Unit): Boolean {
        if (StreamPulse.playedFlowing(nowMs, owner, ARRIVING_SAMPLE_MS)) return false
        reopen()
        return true
    }

    /**
     * Whether the stall panel should say the longer line: Try again was pressed in this wait already
     * ([tries]) and the line to Telegram is up, so it is not the connection. What is left is a
     * network that blocks the server holding this video, or Telegram not sending it, and the viewer
     * is told so with what to try, instead of the same "hasn't started yet" every ten seconds.
     */
    fun saysBlocked(tries: Int, link: TelegramLink): Boolean = tries > 0 && link.isUp
}
