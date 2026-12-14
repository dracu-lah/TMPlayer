package com.tmplayer.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * When the sync file may be read and written ([ResumeSync]), apart from how: the few-minutes cap,
 * the extra write on leaving the player, nothing in the background on a weak device, and the
 * manual and first runs that wait for nobody. Pure of Telegram and of the stores, so the rules are
 * tested with a fake [job] and a virtual clock.
 *
 * The rules:
 * - A run asked for by the viewer ([Why.Manual], [Why.TurnedOn]) goes at once, whatever else holds.
 * - Every other run goes at most once in [MIN_GAP_MS] after the last run, and after
 *   the [Why] 's own settle time ([Why.settleMs]), whichever comes later. Asks made while one
 *   waits replace it, so a burst of saves is one write.
 * - Leaving the player ([Why.LeftPlayer]) has a shorter gap, [LEAVE_GAP_MS]: the place just saved
 *   goes out soon, still never more than twice a minute.
 * - On a low end device ([lowEnd]) nothing runs while the app is in the background ([foreground]
 *   false): the run waits, and [foregrounded] picks it up when the app is back.
 * - A run that did not go through is tried again by itself ([Why.Retry]) once [holdUntil] says so
 *   (the back off with jitter, or a flood wait, [SyncRetry]); every other run nobody pressed for
 *   waits for it too, except a start (the app opened, Telegram connected), which waits only for a
 *   flood wait. Nothing stops for good on a count of failures (T11).
 */
class SyncScheduler(
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    private val foreground: () -> Boolean,
    private val lowEnd: Boolean,
    /** When this device last ran a sync; 0 before. Survives a restart where the caller keeps it. */
    private val lastRunAt: () -> Long,
    /** Runs a sync, which writes the file when something changed; false when it did nothing at all (sync is off). Never throws. */
    private val job: suspend (Why) -> Boolean,
    private val onRan: (Long) -> Unit = {},
    /**
     * Until when a run nobody pressed for waits after the last one did not go through (T11, see
     * [SyncRetry.holdUntil]): the back off, or a flood wait. Asked again after each run: a time
     * still ahead then is a try of its own ([Why.Retry]), so a failure is tried again by itself.
     * 0 for no wait. A run the viewer asked for ([Why.Manual], [Why.TurnedOn]) never waits. Never throws.
     */
    private val holdUntil: suspend (Why) -> Long = { 0L },
) {
    enum class Why(val settleMs: Long) {
        /** The app started, or Telegram connected. */
        Start(START_DELAY_MS),

        /** The try by itself after a run that did not go through, at the time [holdUntil] gave. */
        Retry(0L),

        /** The player saved a place, or a list changed: let the saves settle first. */
        Settled(PUSH_SETTLE_MS),

        /** The player is closing: the place is final. */
        LeftPlayer(LEAVE_SETTLE_MS),

        /** The viewer turned it on, or asked for Sync now. */
        TurnedOn(0L),
        Manual(0L),
    }

    private var pending: Job? = null
    private var held: Why? = null
    private var generation = 0L

    /** How many runs [job] has been given: for tests and logs. */
    var runs: Int = 0
        private set

    /** Asks for a sync. A newer ask replaces one still waiting. */
    fun ask(why: Why) {
        val (previous, token) = synchronized(this) {
            val prev = pending
            held = null
            generation++
            prev to generation
        }
        previous?.cancel()
        val launched = scope.launch {
            val viewerAsked = why == Why.TurnedOn || why == Why.Manual
            delay(why.settleMs)
            // Time passed: the clock and the app's state may have changed, so look again.
            while (true) {
                if (lowEnd && !foreground() && !viewerAsked) {
                    synchronized(this@SyncScheduler) {
                        if (generation == token) held = why
                    }
                    return@launch
                }
                // The few-minutes gap, and the back off of a failure (looked at after every wait,
                // so a run that failed meanwhile moves the ones queued behind it).
                val more = if (viewerAsked) 0L else maxOf(gapLeft(why), holdLeft(why))
                if (more <= 0L) break
                delay(more)
            }
            // Only the wait is cancelled by a newer ask: a sync under way finishes.
            withContext(NonCancellable) {
                if (synchronized(this@SyncScheduler) { generation != token }) return@withContext
                runs++
                // A run that was cancelled (a switch) did not run: its pause does not start.
                val ran = try {
                    job(why)
                } catch (e: CancellationException) {
                    false
                } catch (e: Exception) {
                    true
                }
                if (ran) onRan(clock())
                // Did not go through: tried again by itself at the time given, unless a newer ask or reset happened.
                if (ran && synchronized(this@SyncScheduler) { generation == token } && holdLeft(Why.Retry) > 0L) {
                    if (synchronized(this@SyncScheduler) { generation == token }) ask(Why.Retry)
                }
            }
        }
        val stale = synchronized(this) {
            if (generation == token) {
                pending = launched
                false
            } else {
                true
            }
        }
        if (stale) launched.cancel()
    }

    /** How long the back off after a failed run still holds a run for [why]; never throws. */
    private suspend fun holdLeft(why: Why): Long {
        val until = try {
            holdUntil(why)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            0L
        }
        return (until - clock()).coerceAtLeast(0L)
    }

    /**
     * A run outside this scheduler (Sync now, Try again) did not go through: tried again by itself
     * at the time [holdUntil] gives, unless a run already waits or runs here.
     */
    fun retryLater() {
        if (synchronized(this) { pending?.isActive == true }) return
        ask(Why.Retry)
    }

    /** The app came back to the front: a run held in the background goes on. */
    fun foregrounded() {
        val why = synchronized(this) { held.also { held = null } } ?: return
        ask(why)
    }

    /** Drops any waiting or held run, for a profile switch (HX88): what waited was the last profile's. */
    fun reset() {
        val prev = synchronized(this) {
            generation++
            held = null
            pending.also { pending = null }
        }
        prev?.cancel()
    }

    /** How much of the pause after the last write a run for [why] still has to wait. */
    private fun gapLeft(why: Why): Long {
        val now = clock()
        val gap = if (why == Why.LeftPlayer) LEAVE_GAP_MS else MIN_GAP_MS
        val last = lastRunAt()
        return if (last in 1..now) (gap - (now - last)).coerceAtLeast(0L) else 0L
    }

    companion object {
        const val START_DELAY_MS = 8_000L
        const val PUSH_SETTLE_MS = 20_000L
        const val LEAVE_SETTLE_MS = 2_000L

        /** Writes come at least this far apart on their own: a few minutes. */
        const val MIN_GAP_MS = 3 * 60 * 1000L

        /** On leaving the player: twice a minute at most. */
        const val LEAVE_GAP_MS = 30 * 1000L
    }
}

/**
 * [call], with a FLOOD_WAIT waited out by this call alone, up to [maxWaitS] seconds and [tries]
 * times; any other answer, or a longer wait, is handed back as it came. [floodSeconds] reads the
 * wait from an answer (null when it is not one). [pause] is `delay`, replaced in tests.
 */
suspend fun <T> waitingOutFlood(
    tries: Int,
    maxWaitS: Int,
    floodSeconds: (T) -> Int?,
    pause: suspend (Long) -> Unit = { delay(it) },
    call: suspend () -> T,
): T {
    repeat(tries - 1) {
        val result = call()
        val wait = floodSeconds(result) ?: return result
        if (wait > maxWaitS) return result
        pause(wait * 1000L + 250L)
    }
    return call()
}
