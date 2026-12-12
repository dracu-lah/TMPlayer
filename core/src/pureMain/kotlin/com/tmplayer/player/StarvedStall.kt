package com.tmplayer.player

/**
 * A player Media3 found "stuck playing with no progress" while the stream was waiting for bytes
 * (TMP-9USY): a slow line, not the engine.
 *
 * Media3 fails a player that is ready, asked to play and has not moved for [STUCK_WINDOW_MS]. With
 * bytes loaded and no waits that is the render path's failure (TMP-8H4B), and the other engine is
 * worth a try. A Xiaomi Pad on a slow line met the same failure with the reader blocked nearly the
 * whole window, the sound in bursts and four seconds buffered: switching to VLC, or counting it
 * against ExoPlayer on this device, would have helped nothing, so it rebuffers in place and, the
 * second time in a video, says the line is too slow.
 */
object StarvedStall {

    /** Media3's own stuck-playing timeout (`ExoPlayer.Builder`'s default; the app sets none). */
    const val STUCK_WINDOW_MS = 10_000L

    /** How much the player buffers before it plays on after a starved stop: more than a rebuffer's four seconds. */
    const val REBUFFER_TARGET_MS = 10_000L

    /** What the player does about a starved stop. */
    enum class Answer {
        /** Waits for a larger buffer at the same place, and plays on. */
        Rebuffer,

        /** The slow-line sheet: Try again, Download first, a lighter copy. Never the other engine. */
        SlowSheet,
    }

    /**
     * Where the stall's waits are counted from: the last ready or seek ([markMs]), so the seek's own
     * open is not the stall, and never more than the stuck window back.
     */
    fun windowStart(markMs: Long, nowMs: Long): Long = maxOf(markMs, nowMs - STUCK_WINDOW_MS)

    /**
     * Whether the reader waited for bytes at least half of [windowMs]. Several readers at once (the
     * pieces of a joined video, a subtitle file) can add up to more than the window, so the sum is
     * held to it; a window of nothing is never starved.
     */
    fun starved(waitedMs: Long, windowMs: Long): Boolean {
        if (windowMs <= 0) return false
        // Half rounded up, which never overflows the way twice the wait would.
        return waitedMs.coerceIn(0L, windowMs) >= windowMs - windowMs / 2
    }

    /** The first starved stop in a video rebuffers; a repeat says the line is too slow. */
    fun answer(stopsInThisVideo: Int): Answer = if (stopsInThisVideo <= 1) Answer.Rebuffer else Answer.SlowSheet

    /**
     * The file a failure's log line names: the item opened, and for a joined video the piece the
     * reader was in ("file 2486, joined, reading 2485"), whose id is not the item's.
     */
    fun fileNote(fileId: Int, joined: Boolean, readingId: Int): String = when {
        !joined -> "file $fileId"
        readingId > 0 && readingId != fileId -> "file $fileId, joined, reading $readingId"
        else -> "file $fileId, joined"
    }
}

/**
 * The reader's waits for bytes over the last [KEEP_MS], as spans of time, and the ones still going
 * on. Immutable: the data source swaps in the next one atomically from its loading threads, and the
 * player asks it how long the stream waited inside a window ([within]).
 *
 * Bounded: spans older than [KEEP_MS] go, spans a moment apart join into one, and at most
 * [MAX_SPANS] are kept (the oldest go first), so a low-RAM stick keeps a few hundred longs at most.
 */
class ReaderWaits private constructor(
    private val spans: LongArray,
    private val open: Int,
    private val openSinceMs: Long,
) {

    /** A read started waiting for bytes at [atMs]: counted until it [ended]. */
    fun began(atMs: Long): ReaderWaits =
        ReaderWaits(spans, open + 1, if (open == 0) atMs else minOf(openSinceMs, atMs))

    /** A wait [began] at [startedAtMs] is over at [endedAtMs]. One that never began is only kept. */
    fun ended(startedAtMs: Long, endedAtMs: Long): ReaderWaits {
        val kept = waited(startedAtMs, endedAtMs)
        if (open <= 0) return kept
        val left = open - 1
        return ReaderWaits(kept.spans, left, if (left == 0) NOT_WAITING else openSinceMs)
    }

    /** A wait from [startedAtMs] to [endedAtMs], already over (an open of the file). Backwards or empty adds nothing. */
    fun waited(startedAtMs: Long, endedAtMs: Long): ReaderWaits {
        if (endedAtMs <= startedAtMs) return this
        val horizon = endedAtMs - KEEP_MS
        val out = LongArray(spans.size + 2)
        var n = 0
        var i = 0
        while (i + 1 < spans.size) {
            if (spans[i + 1] >= horizon) {
                out[n++] = spans[i]
                out[n++] = spans[i + 1]
            }
            i += 2
        }
        if (n >= 2 && startedAtMs <= out[n - 1] + MERGE_GAP_MS && endedAtMs >= out[n - 2] - MERGE_GAP_MS) {
            out[n - 2] = minOf(out[n - 2], startedAtMs)
            out[n - 1] = maxOf(out[n - 1], endedAtMs)
        } else {
            out[n++] = startedAtMs
            out[n++] = endedAtMs
        }
        return ReaderWaits(out.copyOfRange((n - MAX_SPANS * 2).coerceAtLeast(0), n), open, openSinceMs)
    }

    /**
     * The milliseconds waited between [fromMs] and [nowMs], the waits still going on included, held
     * to the window: overlapping readers never make it longer than the time that passed.
     */
    fun within(fromMs: Long, nowMs: Long): Long {
        if (nowMs <= fromMs) return 0L
        // Clocks are elapsed milliseconds; a gap past Long's range is only garbage, held at the top.
        val window = (nowMs - fromMs).let { if (it < 0) Long.MAX_VALUE else it }
        // A wait going on covers everything since it began; the spans count only before that.
        val spansTo = if (open > 0) openSinceMs.coerceIn(fromMs, nowMs) else nowMs
        var sum = if (open > 0) overlap(openSinceMs, nowMs, fromMs, nowMs) else 0L
        var i = 0
        while (i + 1 < spans.size) {
            sum += overlap(spans[i], spans[i + 1], fromMs, spansTo)
            i += 2
        }
        return sum.coerceIn(0L, window)
    }

    private fun overlap(start: Long, end: Long, from: Long, to: Long): Long =
        (minOf(end, to) - maxOf(start, from)).coerceAtLeast(0L)

    companion object {
        /** How far back waits are kept: past the stuck window, with room for a late question. */
        const val KEEP_MS = 3 * StarvedStall.STUCK_WINDOW_MS

        /** Spans closer than this join: the reader was all but blocked through the gap. */
        const val MERGE_GAP_MS = 50L

        /** At most this many spans; with [MERGE_GAP_MS] a stuck window cannot need more. */
        const val MAX_SPANS = 256

        private const val NOT_WAITING = 0L

        val NONE = ReaderWaits(LongArray(0), 0, NOT_WAITING)
    }
}
