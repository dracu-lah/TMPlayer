package com.tmplayer.online

import com.tmplayer.platform.monotonicMillis
import kotlin.concurrent.Volatile

/**
 * The limits on asking for a show's episode dates for New releases
 * ([OnlineMetadata.askEpisodeDates]): the only requests the row ever makes.
 */
object EpisodeDates {
    /** Requests a day at most, and on a weak television. */
    const val PER_DAY = 8
    const val PER_DAY_WEAK = 4

    /** Home has to rest this long before a request. */
    const val REST_MS = 30_000L

    /** How often the rest is looked at. */
    const val TICK_MS = 5_000L

    /** Only shows with an upload this recent are asked about. */
    const val RECENT_DAYS = 30

    /** Only shows that began longer ago than this: a newer one is dated by its premiere. */
    const val PREMIERE_DAYS = 365

    fun limit(weak: Boolean): Int = if (weak) PER_DAY_WEAK else PER_DAY

    enum class Outcome {
        /** A request went out, or kept days were applied: the index may hold new dates. */
        Learnt,

        /** Nothing to ask about. */
        Nothing,

        /** The day's requests are used up. */
        Spent,

        /** [mayAsk][OnlineMetadata.askEpisodeDates] said no while the shows were read: try again. */
        Later,
    }
}

/** Whether Home has rested [EpisodeDates.REST_MS]: on screen, nothing playing, a free line, no key or touch. */
class HomeRest(private var since: Long) {
    fun due(now: Long, shown: Boolean, playing: Boolean, metered: Boolean, lastInput: Long): Boolean {
        if (!shown || playing || metered) {
            since = now
            return false
        }
        return now - maxOf(since, lastInput) >= EpisodeDates.REST_MS
    }

    /** One request at a time: the next waits a whole rest again. */
    fun restart(now: Long) {
        since = now
    }
}

/**
 * What the platform knows and Home's shared code does not. Where no platform says it watches the
 * keys and touches ([watched] false, iOS), nothing is ever asked.
 */
object HomeInput {
    @Volatile var watched = false

    /** When a key, a click or a touch was last heard, by [monotonicMillis]. */
    @Volatile var lastMs = 0L

    @Volatile var playing: () -> Boolean = { false }

    fun touched() {
        lastMs = monotonicMillis()
    }
}
