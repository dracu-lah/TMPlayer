package com.tmplayer.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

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
}
