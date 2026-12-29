package com.tmplayer.online

import com.tmplayer.platform.monotonicMillis
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A count that moves on whenever an answer that could not be had is worth asking for again
 * (2026-12-07): a new network (Android's NetworkMonitor), Telegram reconnecting where nothing else
 * watches the network (the desktop, iOS), a host whose breaker had opened answering again
 * ([SourceHealth.onRecovered]), and a source's pause (a 429) running out ([resumeAfter]).
 * [OnlineMetadata.epoch] is the one the screens use.
 *
 * Only what is waiting in [untilKnown] asks again: a tile on screen whose answer is unknown. A tile
 * with an answer (a poster, or "nothing matched") never asks again, and one that left the screen
 * stopped waiting when its coroutine was cancelled, so a 20,000-video grid re-asks for the handful
 * of tiles it has composed, through the providers' own rate limits.
 */
class MetaEpoch(private val now: () -> Long = { monotonicMillis() }) {
    private val count = MutableStateFlow(0)

    /** When the pauses still to be waited out end, by [now]. */
    private val resumes = MutableStateFlow(emptyList<Long>())

    /** Moves with either of the two above, for [after] to wait on. */
    private val changes = MutableStateFlow(0)

    /** False while the app is in the background: a pause that ends then is acted on when it is back. */
    val foreground = MutableStateFlow(true)

    val value: StateFlow<Int> = count.asStateFlow()

    fun bump() {
        count.update { it + 1 }
        changes.update { it + 1 }
    }

    /**
     * A source was paused for [ms]: the count moves once when that is over. Never sooner than
     * [MIN_RESUME_MS], so a source that keeps saying "wait" is not asked in a tight loop, and ends
     * within [SAME_END_MS] of each other count as one. Only a waiter in [after] spends it, so no
     * timer runs while nothing on screen is waiting.
     */
    fun resumeAfter(ms: Long) {
        val end = now() + maxOf(ms, MIN_RESUME_MS)
        resumes.update { ends ->
            val near = ends.filter { it - end in -SAME_END_MS..SAME_END_MS }
            (ends - near.toSet() + (near + end).max()).sorted()
        }
        changes.update { it + 1 }
    }

    /** Another network: the pauses are gone with the old one. */
    fun forgetPauses() {
        resumes.value = emptyList()
        changes.update { it + 1 }
    }

    /** Suspends until the count is no longer [seen]. */
    suspend fun after(seen: Int) {
        while (true) {
            val at = changes.value
            if (count.value != seen) return
            val end = resumes.value.firstOrNull()
            val wait = if (end == null) null else end - now()
            if (wait == null) {
                val _ = changes.first { it != at }
            } else if (wait > 0) {
                val _ = withTimeoutOrNull(wait) { changes.first { it != at } }
            } else {
                val _ = foreground.first { it }
                resume()
            }
        }
    }

    /** Moves the count for the pauses that have ended; of the waiters woken together, one does it. */
    private fun resume() {
        var ended = false
        resumes.update { ends ->
            val at = now()
            ended = ends.any { it <= at }
            ends.filter { it > at }
        }
        if (ended) bump()
    }

    /**
     * Asks with [ask] and hands each answer to [answer]; while [unknown] says it is not in, waits for
     * the next bump and asks again. Returns once an answer is in; cancelled with its caller. A bump
     * during an ask is not missed: the count is read before each one.
     */
    suspend fun <T> untilKnown(ask: suspend () -> T, unknown: (T) -> Boolean, answer: (T) -> Unit) {
        while (true) {
            val seen = count.value
            val got = ask()
            answer(got)
            if (!unknown(got)) return
            after(seen)
        }
    }

    companion object {
        const val MIN_RESUME_MS = 5_000L
        const val SAME_END_MS = 1_000L
    }
}
