package com.tmplayer.data

import com.tmplayer.platform.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.random.Random

/**
 * The retry rule for a load that failed for a reason that passes by itself, so a viewer rarely or
 * never reads "Telegram didn't answer" (as Telegram's own app: what is cached stays, a quiet status
 * says what is happening, tries repeat silently, nothing blocks).
 *
 * Waits 1, 2, 4, 8 and 16 seconds (capped at [CAP_MS], each with jitter), at most [MAX_TRIES]
 * tries, a flood wait waited out when it is short ([MAX_FLOOD_WAIT_S]). Pure, so a fake clock tests
 * it: [nextWaitMs] only counts, [run] sleeps through the caller's [sleep]. The count starts again
 * with [reset], which the caller calls when the connection becomes Ready, the app resumes or the
 * network is back.
 *
 * TDLib keeps a request queued while it has no line, so a fixed timeout is no verdict: "Request
 * aborted" (the client was closed under the request, tdlib/td#2334) and the timeouts are
 * transient, and a retry after the line is back is what answers them.
 */
class TransientRetry(
    private val random: () -> Double = { Random.nextDouble() },
    val maxTries: Int = MAX_TRIES,
) {
    /** How many failures this run of tries has had. */
    var failures: Int = 0
        private set

    /** The count starts again: the line is back (Ready), the app resumed or the network returned. */
    fun reset() {
        failures = 0
    }

    /**
     * Counts [error] and returns how long to wait before the next try, or null when the failure is
     * not transient or the tries are used up (the viewer is then told, with Try again).
     */
    fun nextWaitMs(error: Throwable?): Long? {
        if (error is CancellationException) return null
        if (!isTransient(error)) return null
        if (failures >= maxTries) return null
        val flood = Failures.floodWaitSeconds(error?.message)
        if (flood != null && flood > MAX_FLOOD_WAIT_S) return null
        failures += 1
        val backoff = delayMs(failures, random())
        return if (flood != null && flood > 0) maxOf(backoff, flood * 1000L + 1000L) else backoff
    }

    /**
     * Runs [block] until it answers or the tries run out, when its last failure is thrown. Before
     * each try [awaitConnected] returns once the line is up; [onWait] says a wait starts (for the
     * status line) with the wait in milliseconds, and [sleep] spends it.
     */
    suspend fun <T> run(
        awaitConnected: suspend () -> Unit = {},
        onWait: (Long) -> Unit = {},
        sleep: suspend (Long) -> Unit = { delay(it) },
        block: suspend () -> T,
    ): T {
        while (true) {
            awaitConnected()
            try {
                return block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                val wait = nextWaitMs(error) ?: throw error
                onWait(wait)
                sleep(wait)
            }
        }
    }

    companion object {
        const val MAX_TRIES = 5
        const val CAP_MS = 30_000L
        private const val BASE_MS = 1_000L

        /** A flood wait longer than this is not waited out inside a load: the rate limit line says it. */
        const val MAX_FLOOD_WAIT_S = 60

        /**
         * The wait before try number [attempt] (1 for the first retry): 1, 2, 4, 8, 16 s, held to
         * [CAP_MS]. [random] in 0..1 takes off up to a quarter; out of range or NaN is held to range.
         */
        fun delayMs(attempt: Int, random: Double): Long {
            if (attempt <= 0) return 0L
            val shift = (attempt - 1).coerceAtMost(20)
            val base = (BASE_MS shl shift).coerceAtMost(CAP_MS)
            val r = if (random.isNaN()) 0.0 else random.coerceIn(0.0, 1.0)
            return (base - (base * 0.25 * (1.0 - r)).toLong()).coerceAtLeast(1L)
        }

        /**
         * Whether [message] is a failure that passes by itself: TDLib's "Request aborted", a
         * timeout, a 5xx, a failure of the line, a flood wait, or no answer at all (blank text, or
         * text nothing maps). A signed-out session, a missing chat or a full disk is not.
         */
        fun isTransient(message: String?): Boolean {
            val raw = message?.trim().orEmpty()
            if (raw.isEmpty()) return true
            if (Failures.floodWaitSeconds(raw) != null) return true
            if (raw.contains("Request aborted", ignoreCase = true)) return true // i18n-ok: TDLib text, matched
            if (SERVER_ERROR.containsMatchIn(raw)) return true
            if (Failures.isNetwork(raw)) return true
            // TDLib's other 4xx are verdicts (bad request, not found, unauthorized): retrying repeats them.
            if (CLIENT_ERROR.containsMatchIn(raw)) return false
            return Failures.isNoAnswer(raw)
        }

        /** [isTransient] for a thrown failure: an I/O failure is always the line. */
        fun isTransient(error: Throwable?): Boolean = when (error) {
            null -> true
            is CancellationException -> false
            is IOException -> true
            else -> isTransient(error.message)
        }

        private val CLIENT_ERROR = Regex("""TDLib\D{0,4}4\d\d\b""", RegexOption.IGNORE_CASE)
        private val SERVER_ERROR = Regex("""(?:TDLib|code|error|Internal Server Error)\D{0,4}5\d\d\b""", RegexOption.IGNORE_CASE)
    }
}
