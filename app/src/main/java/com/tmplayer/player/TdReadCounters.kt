package com.tmplayer.player

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * What the data source spent on TDLib since the last reading (reliability plan L1): milliseconds
 * blocked waiting for bytes, and opens (a reopen or a seek makes one). The recorder takes both
 * every few seconds, so a slow line (long waits, underruns) reads differently from a slow decoder
 * (no waits, dropped frames).
 *
 * One process-wide object because Media3 makes its data sources itself and several can be alive at
 * once; the counters are atomics, the loading thread adds with one `addAndGet` and the recorder's
 * [take] swaps them back to zero. Nothing here holds a title or a path; the one file id is the
 * last one waited on, for a failure's log line ([StarvedStall.fileNote]).
 *
 * The latest waits are also kept as spans of time ([ReaderWaits]), so the player
 * can tell a stall that waited for bytes from one that did not (TMP-9USY), without the recorder's
 * [take] or a tick of its own.
 */
object TdReadCounters {

    /** The two figures [take] hands over. */
    data class Reading(val waitMs: Long, val opens: Int) {
        companion object {
            val NONE = Reading(0L, 0)
        }
    }

    /** One wait is capped here, so a clock that jumped cannot fill a sample. */
    const val MAX_ONE_WAIT_MS = 3_600_000L

    private val waited = AtomicLong()

    /** Every wait since the process began (or [reset]): the stats overlay reads this, so it never steals the recorder's [take]. */
    private val waitedTotal = AtomicLong()
    private val opened = AtomicInteger()

    /** A read or an open that blocked for [ms] waiting on TDLib. A negative or absurd value is held to range. */
    fun waited(ms: Long) {
        if (ms > 0) {
            val held = ms.coerceAtMost(MAX_ONE_WAIT_MS)
            waited.addAndGet(held)
            waitedTotal.addAndGet(held)
        }
    }

    private val recent = ReaderWaits()
    private val lastWaitFile = AtomicInteger()

    /** A read began waiting for bytes at [atMs] (elapsed realtime); [waitEnded] ends it. */
    fun waitBegan(atMs: Long) {
        recent.began(atMs)
    }

    /** The read that [waitBegan] at [startedAtMs] has its bytes at [endedAtMs]. */
    fun waitEnded(startedAtMs: Long, endedAtMs: Long, fileId: Int) {
        recent.ended(startedAtMs, endedAtMs)
        noted(startedAtMs, endedAtMs, fileId)
    }

    /** An open of [fileId] that blocked from [startedAtMs] to [endedAtMs]. */
    fun openWaited(startedAtMs: Long, endedAtMs: Long, fileId: Int) {
        recent.waited(startedAtMs, endedAtMs)
        noted(startedAtMs, endedAtMs, fileId)
    }

    private fun noted(startedAtMs: Long, endedAtMs: Long, fileId: Int) {
        lastWaitFile.set(fileId)
        waited(endedAtMs - startedAtMs)
    }

    /** The milliseconds the readers waited between [fromMs] and [nowMs], waits still going on included, held to the window. */
    fun waitedWithin(fromMs: Long, nowMs: Long): Long = recent.within(fromMs, nowMs)

    /** The file the last wait was for: for a joined video, the piece being read. 0 before any. */
    fun lastWaitFileId(): Int = lastWaitFile.get()

    /** The milliseconds waited so far in total, for a reader that takes differences ([PlaybackStatsText]). */
    fun totalWaitedMs(): Long = waitedTotal.get()

    private val heads = LinkedHashMap<Int, String>()

    /** What [fileId]'s first bytes are, as one word ([VideoRun.headWord]), for "nothing could read it". */
    @Synchronized
    fun head(fileId: Int, word: String) {
        heads.remove(fileId)
        heads[fileId] = word
        while (heads.size > MAX_HEADS) heads.remove(heads.keys.first())
    }

    @Synchronized
    fun headOf(fileId: Int): String? = heads[fileId]

    private const val MAX_HEADS = 8

    /** The source was opened: the first time, a reopen after a close, or a seek. */
    fun opened() {
        opened.incrementAndGet()
    }

    /** What happened since the last [take], and starts the next count from zero. */
    fun take(): Reading = Reading(waited.getAndSet(0L), opened.getAndSet(0))

    /** Forgets what was counted: a new playback starts from nothing. */
    fun reset() {
        waited.set(0L)
        opened.set(0)
    }
}
