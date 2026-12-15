package com.tmplayer.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

/** How a wait for Telegram's logout answer ended ([LogOutWait.run]). */
enum class LogOutEnd {
    /** Telegram's side answered: the session is ended there. */
    Done,

    /** Nothing answered in time (a line that will not come up): the sign out goes on here only. */
    TimedOut,

    /** The request itself failed (a client being replaced, a refused call). */
    Failed,

    /** The viewer pressed "Sign out here anyway" while it waited. */
    Skipped,
}

/**
 * The logout request with an end (GitHub #25): on a line that would not come up the answer never
 * came and the sign out sat on "taking longer than usual" for good. Whatever happens the wait ends
 * after [LogOutWait.run]'s timeout, or sooner when the viewer skips it.
 */
object LogOutWait {
    /** How long Telegram is given to answer before the sign out goes on without it. */
    const val ANSWER_MS = 15_000L

    /** How long the wait runs before the screen offers "Sign out here anyway". */
    const val OFFER_SKIP_MS = 4_000L

    /**
     * Telegram's time to answer when there is no connection as the logout is sent (D23): the
     * request cannot get through, so the local half of the sign out goes on after a short wait.
     */
    const val OFFLINE_ANSWER_MS = 3_000L

    /** How long the logout waits for Telegram: [OFFLINE_ANSWER_MS] with no connection, else [ANSWER_MS]. */
    fun answerMs(offline: Boolean): Long = if (offline) OFFLINE_ANSWER_MS else ANSWER_MS

    /** When "Sign out here anyway" shows after the wait starts: at once with no connection, else after [OFFER_SKIP_MS]. */
    fun offerSkipAfterMs(offline: Boolean): Long = if (offline) 0L else OFFER_SKIP_MS

    /**
     * Sends [request] (true when Telegram answered ok) at once, whatever the caller's state, and
     * waits for it, for [skip], or for [timeoutMs]. The request is never awaited past that: a late
     * answer lands nowhere. Never throws except for the caller's own cancellation.
     */
    suspend fun run(timeoutMs: Long, skip: CompletableDeferred<Unit>, request: suspend () -> Boolean): LogOutEnd = coroutineScope {
        // Undispatched: the request is on its way before the first suspension, as a plain call was.
        val call = async(start = CoroutineStart.UNDISPATCHED) {
            try {
                request()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
        }
        val end = withTimeoutOrNull(timeoutMs) {
            select<LogOutEnd> {
                call.onAwait { ok -> if (ok) LogOutEnd.Done else LogOutEnd.Failed }
                skip.onAwait { LogOutEnd.Skipped }
            }
        } ?: LogOutEnd.TimedOut
        call.cancel()
        end
    }
}
