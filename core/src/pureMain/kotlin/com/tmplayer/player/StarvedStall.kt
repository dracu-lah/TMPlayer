package com.tmplayer.player

import com.tmplayer.platform.PlainLock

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

    /** Played since the last starved stop, after which the next one counts as the first again. */
    const val FORGIVEN_AFTER_MS = 60_000L

    /**
     * This stop's number in the video: one more than [previousStops], or the first again once a
     * minute played since the last ([playedSinceLastMs], the position's move; back after a seek
     * back, which forgives nothing).
     */
    fun nextStop(previousStops: Int, playedSinceLastMs: Long): Int =
        if (previousStops <= 0 || playedSinceLastMs >= FORGIVEN_AFTER_MS) 1 else previousStops + 1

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
 * The reader's latest waits for bytes, as spans of time, and the reads waiting now. Shared by the
 * data sources' loading threads (under one small lock) and asked by the player how long the stream
 * waited inside a window ([within]).
 *
 * Fixed size, allocated once, so a low-RAM stick pays nothing per wait: a ring of the newest
 * [MAX_SPANS] spans (spans a moment apart join into one) and [MAX_OPEN] reads waiting at once.
 */
class ReaderWaits {

    private val lock = PlainLock()

    /** Start and end of each span, oldest first from [head]. */
    private val spans = LongArray(MAX_SPANS * 2)
    private var head = 0
    private var count = 0

    /** When each read waiting now began; [openCount] of them are in use. */
    private val openStarts = LongArray(MAX_OPEN)
    private var openCount = 0

    /** A read started waiting for bytes at [atMs]: counted until it [ended]. */
    fun began(atMs: Long) = lock.locked {
        if (openCount < MAX_OPEN) openStarts[openCount++] = atMs
    }

    /** A wait [began] at [startedAtMs] is over at [endedAtMs]. One that never began is only kept. */
    fun ended(startedAtMs: Long, endedAtMs: Long) = lock.locked {
        for (i in 0 until openCount) {
            if (openStarts[i] == startedAtMs) {
                openStarts[i] = openStarts[--openCount]
                break
            }
        }
        add(startedAtMs, endedAtMs)
    }

    /** A wait from [startedAtMs] to [endedAtMs], already over (an open of the file). Backwards or empty adds nothing. */
    fun waited(startedAtMs: Long, endedAtMs: Long) = lock.locked { add(startedAtMs, endedAtMs) }

    private fun add(start: Long, end: Long) {
        if (end <= start) return
        if (count > 0) {
            val last = slot(count - 1)
            if (start <= spans[last + 1] + MERGE_GAP_MS && end >= spans[last] - MERGE_GAP_MS) {
                spans[last] = minOf(spans[last], start)
                spans[last + 1] = maxOf(spans[last + 1], end)
                return
            }
        }
        if (count == MAX_SPANS) {
            head = (head + 1) % MAX_SPANS
            count--
        }
        val at = slot(count)
        spans[at] = start
        spans[at + 1] = end
        count++
    }

    /** Index in [spans] of the [n]th span from the oldest. */
    private fun slot(n: Int): Int = ((head + n) % MAX_SPANS) * 2

    /**
     * The milliseconds waited between [fromMs] and [nowMs], the reads waiting now included, each
     * moment counted once however many readers waited through it, held to the window.
     */
    fun within(fromMs: Long, nowMs: Long): Long {
        if (nowMs <= fromMs) return 0L
        // Clocks are elapsed milliseconds; a gap past Long's range is only garbage, held at the top.
        val window = (nowMs - fromMs).let { if (it < 0) Long.MAX_VALUE else it }
        // Copied under the lock, summed outside it: asked once per failure, never per wait.
        val (clipped, open) = lock.locked {
            val out = ArrayList<LongArray>(count + 1)
            for (n in 0 until count) {
                val at = slot(n)
                out += longArrayOf(maxOf(spans[at], fromMs), minOf(spans[at + 1], nowMs))
            }
            out to (0 until openCount).minOfOrNull { openStarts[it] }
        }
        // The reads waiting now cover everything from the first of them to now.
        if (open != null) clipped += longArrayOf(maxOf(open, fromMs), nowMs)
        clipped.sortBy { it[0] }
        var sum = 0L
        var reach = Long.MIN_VALUE
        for (span in clipped) {
            val start = maxOf(span[0], reach)
            if (span[1] > start) {
                sum += span[1] - start
                reach = span[1]
            }
        }
        return sum.coerceIn(0L, window)
    }

    companion object {
        /** Spans closer than this join: the reader was all but blocked through the gap. */
        const val MERGE_GAP_MS = 50L

        /** The newest this many spans are kept; with [MERGE_GAP_MS] they reach past the stuck window. */
        const val MAX_SPANS = 256

        /** Reads waiting at once that are tracked; more is not a player's data source. */
        const val MAX_OPEN = 16
    }
}
