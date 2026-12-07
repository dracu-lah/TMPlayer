package com.tmplayer.online

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

/**
 * A count that moves on whenever an answer that could not be had is worth asking for again
 * (2026-12-07): a new network (Android's NetworkMonitor), Telegram reconnecting where nothing else
 * watches the network (the desktop, iOS), and a host whose breaker had opened answering again
 * ([SourceHealth.onRecovered]). [OnlineMetadata.epoch] is the one the screens use.
 *
 * Only what is waiting in [untilKnown] asks again: a tile on screen whose answer is unknown. A tile
 * with an answer (a poster, or "nothing matched") never asks again, and one that left the screen
 * stopped waiting when its coroutine was cancelled, so a 20,000-video grid re-asks for the handful
 * of tiles it has composed, through the providers' own rate limits.
 */
class MetaEpoch {
    private val count = MutableStateFlow(0)

    val value: StateFlow<Int> = count.asStateFlow()

    fun bump() = count.update { it + 1 }

    /** Suspends until the count is no longer [seen]. */
    suspend fun after(seen: Int) {
        val _ = count.first { it != seen }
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
}
