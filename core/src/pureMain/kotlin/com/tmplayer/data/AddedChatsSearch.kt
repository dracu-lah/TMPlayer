package com.tmplayer.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The chats-one-by-one half of the search inside the added chats ([ChatRepository.searchAddedChats]),
 * kept apart from TDLib so its rules can be tested: one chat that cannot be searched (a refusal, a
 * flood wait that outlasted the wait) never ends the page or hides what the others found.
 */
object AddedChatsSearch {

    /**
     * What a window of chats gave: [answers] of the chats that answered, and [failed] chats that
     * threw. A chat [read] was told to skip (null) is in neither.
     */
    class Reading<T>(val answers: List<T>, val failed: Int)

    /**
     * [ask] for each of [chats], [atOnce] at a time, in order. A chat that throws is counted in
     * [Reading.failed] and the rest are still read. When every chat that was asked threw, the first
     * refusal is thrown, so the screen says the search failed (with Retry) instead of "Nothing
     * found". Cancellation is never swallowed.
     */
    suspend fun <T : Any> read(chats: List<Long>, atOnce: Int, ask: suspend (Long) -> T?): Reading<T> {
        val answers = ArrayList<T>()
        var failed = 0
        var first: Throwable? = null
        for (chunk in chats.chunked(atOnce.coerceAtLeast(1))) {
            val results = coroutineScope {
                chunk.map { chatId ->
                    async {
                        try {
                            Result.success(ask(chatId))
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Result.failure(e)
                        }
                    }
                }.awaitAll()
            }
            for (result in results) {
                val error = result.exceptionOrNull()
                if (error != null) {
                    failed++
                    if (first == null) first = error
                } else {
                    result.getOrNull()?.let(answers::add)
                }
            }
        }
        if (failed > 0 && answers.isEmpty()) throw first!!
        return Reading(answers, failed)
    }

    /** Chats [stream] asks at once: three searches each, so twelve calls in flight. */
    const val AT_ONCE = 4

    /** A chat that has not answered in this long is let go and counted as slow ([Streamed.slow]). */
    const val CHAT_TIMEOUT_MS = 6_000L

    /** The longest wait Telegram asks for that [stream] sits out, every chat paused together. */
    const val MAX_SHARED_WAIT_S = 30

    /** Waits one chat sits out before it is counted as failed. */
    const val FLOOD_RETRIES = 2

    /**
     * How a [stream] ended. [next] chats were taken from the front of the list, and every one of
     * them finished: answered, failed or slow; the read carries on from there. [waitedOut] is a
     * wait Telegram asked for that was too long to sit out (0 when none), which ended the read.
     */
    class Streamed(
        val next: Int,
        val answered: Int,
        val failed: List<Long>,
        val slow: List<Long>,
        val firstError: Throwable?,
        val waitedOut: Int,
    )

    private class Box<T>(val value: T?)

    /**
     * [ask] for each of [chats], in order, [atOnce] at a time, each answer handed to [onDone] the
     * moment it comes (a chat that answered nothing, failed or was slow too, with null), so the
     * screen lists a chat's cards while the others are still being asked. One chat never waits
     * for another: a free place takes the next chat at once, rather than a batch waiting for its
     * slowest (what [read] does).
     *
     * - A chat that does not answer within [timeoutMs] is let go and counted in [Streamed.slow].
     * - A chat that throws is counted in [Streamed.failed] and the rest go on.
     * - A wait Telegram asks for ([floodSeconds]) of up to [MAX_SHARED_WAIT_S] pauses every chat,
     *   not only the one that got it (the others would only be told to wait too), then that chat
     *   is asked again, [FLOOD_RETRIES] times at most; [onWait] says the seconds, and 0 at the end.
     *   A longer one ends the read ([Streamed.waitedOut]).
     * - [fatal] failures (no connection) end the whole read and are thrown.
     * - [enough] is asked before each new chat: true stops taking chats; the ones under way finish.
     *
     * Cancelling the caller cancels every chat under way.
     */
    suspend fun <T : Any> stream(
        chats: List<Long>,
        atOnce: Int = AT_ONCE,
        timeoutMs: Long = CHAT_TIMEOUT_MS,
        floodSeconds: (Throwable) -> Int? = { Failures.floodWaitSeconds(it.message) },
        fatal: (Throwable) -> Boolean = { false },
        enough: () -> Boolean = { false },
        onWait: (Int) -> Unit = {},
        ask: suspend (Long) -> T?,
        onDone: suspend (chatId: Long, answer: T?) -> Unit,
    ): Streamed {
        val books = Mutex()
        val pause = Mutex()
        var next = 0
        var answered = 0
        var waitedOut = 0
        var first: Throwable? = null
        val failed = ArrayList<Long>()
        val slow = ArrayList<Long>()
        suspend fun take(): Long? = books.withLock {
            if (waitedOut > 0 || next >= chats.size || enough()) null else chats[next++]
        }
        coroutineScope {
            repeat(atOnce.coerceIn(1, chats.size.coerceAtLeast(1))) {
                launch {
                    while (true) {
                        val chatId = take() ?: break
                        var waits = 0
                        var answer: T? = null
                        while (true) {
                            // A pause for a wait Telegram asked for holds every chat here.
                            pause.withLock { }
                            val outcome: Any? = try {
                                withTimeoutOrNull(timeoutMs) { Box(ask(chatId)) }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                e
                            }
                            when (outcome) {
                                is Box<*> -> {
                                    @Suppress("UNCHECKED_CAST")
                                    answer = outcome.value as T?
                                    books.withLock { answered++ }
                                }
                                is Exception -> {
                                    if (fatal(outcome)) throw outcome
                                    val wait = floodSeconds(outcome)
                                    if (wait != null && wait in 1..MAX_SHARED_WAIT_S && waits < FLOOD_RETRIES) {
                                        waits++
                                        pause.withLock {
                                            onWait(wait)
                                            delay(wait * 1_000L)
                                            onWait(0)
                                        }
                                        continue
                                    }
                                    books.withLock {
                                        failed += chatId
                                        if (first == null) first = outcome
                                        if (wait != null && wait > MAX_SHARED_WAIT_S) waitedOut = wait
                                    }
                                }
                                else -> books.withLock { slow += chatId }
                            }
                            break
                        }
                        onDone(chatId, answer)
                    }
                }
            }
        }
        return Streamed(next, answered, failed, slow, first, waitedOut)
    }
}
