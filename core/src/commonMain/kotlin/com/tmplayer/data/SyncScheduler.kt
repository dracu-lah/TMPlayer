package com.tmplayer.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * When the sync file may be read and written ([ResumeSync]), apart from how: the gap between writes,
 * the extra write on leaving the player, nothing in the background on a weak device, and the
 * manual and first runs that wait for nobody. Pure of Telegram and of the stores, so the rules are
 * tested with a fake [job] and a virtual clock.
 *
 * The rules:
 * - A run asked for by the viewer ([Why.Manual], [Why.TurnedOn]) goes at once, whatever else holds.
 * - Every other run waits the gap after the last run, and the [Why] 's own settle time
 *   ([Why.settleMs]), whichever comes later. Asks made while one waits replace it, so a burst of
 *   saves is one write; a burst that never pauses is written after [MAX_SETTLE_MS].
 * - The gap follows how often the file was written lately ([wrote]): [QUICK_GAP_MS] for the first
 *   [QUICK_WRITES], then doubled up to [MIN_GAP_MS] (Telegram's limits on editing one message), one
 *   step back for every [COOL_MS] without a write. While a video is open, and for
 *   a try after a failure, it is [MIN_GAP_MS].
 * - Leaving the player ([Why.LeftPlayer]) has a shorter gap, [LEAVE_GAP_MS]: the place just saved
 *   goes out soon, still never more than twice a minute.
 * - On a low end device ([lowEnd]) nothing runs while the app is in the background ([foreground]
 *   false): the run waits, and [foregrounded] picks it up when the app is back.
 * - Back in front ([foregrounded]) after [MIN_GAP_MS] without a run, one run is asked for. A change
 *   heard from Telegram ([hear]) is read within seconds, at least [HEARD_GAP_MS] apart. Neither
 *   runs in the background or during playback.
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
    /** True while a video is open in the player: no read asked for by [hear] or [foregrounded] runs then. */
    private val playing: () -> Boolean = { false },
) {
    enum class Why(val settleMs: Long) {
        /** The app started, or Telegram connected. */
        Start(START_DELAY_MS),

        /** The try by itself after a run that did not go through, at the time [holdUntil] gave. */
        Retry(0L),

        /** The player saved a place, or a list changed: let the saves settle first. */
        Settled(PUSH_SETTLE_MS),

        /** As [Settled], for a change noticed right after another device's file was taken in: it writes on the echo's budget ([SyncEars]). */
        Followed(PUSH_SETTLE_MS),

        /** The player is closing: the place is final. */
        LeftPlayer(LEAVE_SETTLE_MS),

        /** The app is back in front with nothing held, and the last run is a while ago. */
        Front(FRONT_SETTLE_MS),

        /** Telegram said the sync file was written by someone else ([hear]). */
        Heard(HEARD_SETTLE_MS),

        /** The viewer turned it on, or asked for Sync now. */
        TurnedOn(0L),
        Manual(0L),
    }

    private var pending: Job? = null
    private var held: Why? = null
    private var generation = 0L

    /** What [pending] still waits to run, null once it began; and when the first ask of a burst came. */
    private var waiting: Why? = null
    private var burstAt = 0L

    /** How far the gap is stretched, as of [wroteAt]. */
    private var level = 0
    private var wroteAt = 0L

    /** The read asked for by [hear], apart from [pending]; [hearing] while it still waits. */
    private var heard: Job? = null
    private var hearing = false
    private var heardGeneration = 0L

    /** Something was heard that could not be read then. */
    private var missed = false

    /** When the last run of any kind began. */
    @Volatile private var lastStartAt = 0L

    /** How many runs [job] has been given: for tests and logs. */
    var runs: Int = 0
        private set

    /** Asks for a sync. A newer ask replaces one still waiting. */
    fun ask(why: Why) {
        val settling = why == Why.Settled || why == Why.Followed
        val now = clock()
        var settle = why.settleMs
        val (previous, token) = synchronized(this) {
            // A run already due as soon or sooner takes this change with it: not pushed back.
            val ahead = waiting
            if (settling && ahead != null && ahead != why && pending?.isActive == true &&
                (ahead == Why.LeftPlayer || ahead == Why.Start || (ahead == Why.Settled && why == Why.Followed))
            ) {
                return
            }
            if (settling) {
                if (ahead != why || burstAt !in 1..now) burstAt = now
                settle = minOf(settle, burstAt + MAX_SETTLE_MS - now).coerceAtLeast(0L)
            }
            waiting = why
            val prev = pending
            held = null
            generation++
            prev to generation
        }
        previous?.cancel()
        val launched = scope.launch {
            val viewerAsked = why == Why.TurnedOn || why == Why.Manual
            delay(settle)
            // Time passed: the clock and the app's state may have changed, so look again.
            while (true) {
                // Only for a viewer looking at the app: dropped, not held, once that is over.
                if (why == Why.Front && (!foreground() || playing())) return@launch
                if (lowEnd && !foreground() && !viewerAsked) {
                    synchronized(this@SyncScheduler) {
                        if (generation == token) held = why
                    }
                    return@launch
                }
                // The gap, and the back off of a failure (looked at after every wait,
                // so a run that failed meanwhile moves the ones queued behind it).
                val more = if (viewerAsked) 0L else maxOf(gapLeft(why), holdLeft(why))
                if (more <= 0L) break
                delay(more)
            }
            // Only the wait is cancelled by a newer ask: a sync under way finishes.
            withContext(NonCancellable) {
                synchronized(this@SyncScheduler) {
                    if (generation != token) return@withContext
                    waiting = null
                }
                runs++
                lastStartAt = clock()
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

    /**
     * The sync file changed on another device ([SyncEars]): read soon, apart from the schedule of
     * writes, which it neither replaces nor pushes back. Never in the background or during
     * playback: what was heard then is read on [foregrounded] or [playbackEnded].
     */
    fun hear() {
        val token = synchronized(this) {
            // One read already waits, and it will see this change too.
            if (hearing) return
            hearing = true
            heardGeneration
        }
        val launched = scope.launch {
            delay(Why.Heard.settleMs)
            while (true) {
                if (!foreground() || playing()) {
                    synchronized(this@SyncScheduler) {
                        if (heardGeneration == token) {
                            missed = true
                            hearing = false
                        }
                    }
                    return@launch
                }
                val last = maxOf(lastStartAt, lastRunAt())
                val gap = if (last in 1..clock()) HEARD_GAP_MS - (clock() - last) else 0L
                val more = maxOf(gap, holdLeft(Why.Heard))
                if (more <= 0L) break
                delay(more)
            }
            withContext(NonCancellable) {
                synchronized(this@SyncScheduler) {
                    if (heardGeneration != token) return@withContext
                    // A change from here on is after this read: it asks for its own.
                    hearing = false
                    lastStartAt = clock()
                }
                runs++
                try {
                    job(Why.Heard)
                } catch (e: CancellationException) {
                    // A switch: nothing to do.
                } catch (e: Exception) {
                    // The job files its own failure.
                }
            }
        }
        synchronized(this) { if (heardGeneration == token) heard = launched else launched.cancel() }
    }

    /** The player closed: what was heard meanwhile is read. */
    fun playbackEnded() {
        if (foreground() && synchronized(this) { missed.also { missed = false } }) hear()
    }

    /**
     * The app came back to the front: a run held in the background goes on. With none held, what was
     * heard meanwhile is read, or else the file is when the last run is [MIN_GAP_MS] old.
     */
    fun foregrounded() {
        val why = synchronized(this) { held.also { held = null } }
        if (why != null) ask(why)
        if (playing()) return
        if (synchronized(this) { missed.also { missed = false } }) return hear()
        if (why != null || synchronized(this) { pending?.isActive == true }) return
        // Never run yet: the start's own ask is the first one.
        val last = lastRunAt()
        if (last > 0L && clock() - last >= MIN_GAP_MS) ask(Why.Front)
    }

    /** Drops any waiting or held run, for a profile switch (HX88): what waited was the last profile's. */
    fun reset() {
        val (prev, listening) = synchronized(this) {
            generation++
            heardGeneration++
            held = null
            hearing = false
            missed = false
            lastStartAt = 0L
            waiting = null
            burstAt = 0L
            level = 0
            wroteAt = 0L
            pending.also { pending = null } to heard.also { heard = null }
        }
        prev?.cancel()
        listening?.cancel()
    }

    /** A run wrote the file: the next ones keep further apart once there were several. */
    fun wrote() {
        synchronized(this) {
            val now = clock()
            level = (levelAt(now) + 1).coerceAtMost(MAX_LEVEL)
            wroteAt = now
        }
    }

    private fun levelAt(now: Long): Int =
        if (wroteAt in 1..now) (level - ((now - wroteAt) / COOL_MS)).coerceAtLeast(0L).toInt() else 0

    /** How far apart writes come now. */
    private fun writeGap(now: Long): Long {
        val at = synchronized(this) { levelAt(now) }
        return if (at < QUICK_WRITES) QUICK_GAP_MS else minOf(MIN_GAP_MS, QUICK_GAP_MS shl (at - QUICK_WRITES + 1))
    }

    /** How much of the pause after the last run a run for [why] still has to wait. */
    private fun gapLeft(why: Why): Long {
        val now = clock()
        val gap = when {
            why == Why.LeftPlayer -> LEAVE_GAP_MS
            // A video is up, or a try after a failure: no more often than before the quick writes.
            why == Why.Retry || playing() -> MIN_GAP_MS
            else -> writeGap(now)
        }
        val last = lastRunAt()
        return if (last in 1..now) (gap - (now - last)).coerceAtLeast(0L) else 0L
    }

    companion object {
        const val START_DELAY_MS = 8_000L
        const val PUSH_SETTLE_MS = 20_000L
        const val FRONT_SETTLE_MS = 1_000L
        const val HEARD_SETTLE_MS = 2_000L

        /** Reads asked for by [hear] come at least this far apart. */
        const val HEARD_GAP_MS = 10 * 1000L
        const val LEAVE_SETTLE_MS = 2_000L

        /** The widest the gap between writes grows: a few minutes. */
        const val MIN_GAP_MS = 3 * 60 * 1000L

        /** The gap while little was written lately, and how many writes get it. */
        const val QUICK_GAP_MS = 30 * 1000L
        const val QUICK_WRITES = 3

        /** The stretch goes back one step for each of these without a write; longer than [MIN_GAP_MS], or a busy hour would creep back. */
        const val COOL_MS = 4 * 60 * 1000L
        private const val MAX_LEVEL = 5

        /** A burst of changes that never pauses is written this long after its first. */
        const val MAX_SETTLE_MS = 60 * 1000L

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
