package com.tmplayer.data

/**
 * The two storage popups (2026-12-07), as rules only: when each is due, and what it remembers.
 * Popups only: no notification, no toast and no Settings row ask about storage.
 *
 * - **The migration popup.** An install updated from before Stream was the default has no
 *   stored answer for it (the setting was never written). It is asked once after the update:
 *   Stream, Download while playing, or Ask me later (once, [LATER_DAYS] days). Nobody changes without a tap,
 *   and a stored answer, either way, is never asked about: [unset] says whether any answer exists.
 *   A fresh install is given Stream by its first sign in screen, so it is never unset.
 * - **The size popup.** When what TMPlayer can clean up (the copies, not the downloads kept on
 *   purpose) passes [limitBytes], the device's own limit: a tenth of its storage, at least 1 GB and
 *   at most 10 GB. Choices: Clean up, Switch to Stream (while still on Download while playing), Not now.
 *   Every ask waits longer than the one before ([LADDER_DAYS]: 7, 14, 30 days), a fourth ask is the
 *   last, and Don't ask again stops it at any rung. Cleaning up below the limit starts the ladder
 *   over for the next time, but never undoes Don't ask again.
 *
 * Pure: the store ([SettingsStore]) keeps the text from [encode], the host asks [migrationDue] and
 * [sizeDue] and records what happened with the functions here. Everything stored is outside data:
 * a stamp in the future (the clock was set back) counts as passed, never as a wait of years.
 */
object StorageNudge {

    private const val DAY_MS = 24L * 60 * 60 * 1000
    private const val GIB = 1024L * 1024 * 1024

    /** The smallest and largest the size popup's limit gets, however small or large the device. */
    const val MIN_LIMIT_BYTES = GIB
    const val MAX_LIMIT_BYTES = 10 * GIB

    /** The wait after "Ask me later" on the migration popup, its only snooze. */
    const val LATER_DAYS = 7

    /** The wait after the first, second and third size ask. */
    val LADDER_DAYS: List<Int> = listOf(7, 14, 30)

    /** Asks in all: the first, then one after each wait of the ladder. */
    val MAX_ASKS: Int = LADDER_DAYS.size + 1

    /** How the migration popup stands. */
    enum class Migration(val key: String) {
        /** Not asked, or asked and closed without an answer the first time. */
        Pending("p"),

        /** "Ask me later" was pressed: asked again once, after [LATER_DAYS] days. */
        Later("l"),

        /** Answered, or asked twice: never asked again. */
        Done("d"),
    }

    /** What is stored. [laterUntil] and [sizeUntil] are epoch milliseconds, 0 for none. */
    data class State(
        val migration: Migration = Migration.Pending,
        val laterUntil: Long = 0L,
        val sizeAsks: Int = 0,
        val sizeUntil: Long = 0L,
        val sizeNever: Boolean = false,
    )

    /**
     * The limit for a device of [totalBytes]: a tenth of it, at least 1 GB, at most 10 GB. A total
     * that is not known (zero or less) gets the smallest, so the rule still has a number.
     */
    fun limitBytes(totalBytes: Long): Long = (totalBytes.coerceAtLeast(0L) / 10).coerceIn(MIN_LIMIT_BYTES, MAX_LIMIT_BYTES)

    /**
     * What the size popup measures: the copies TMPlayer can clean up, which is everything the chart
     * lists but the downloads the viewer kept. Saturates, so a wild figure cannot wrap negative.
     */
    fun cacheBytes(figures: StorageChart.Figures): Long =
        listOf(figures.unfinished, figures.recent, figures.unmatched, figures.pictures)
            .fold(0L) { sum, bytes -> saturatedAdd(sum, bytes.coerceAtLeast(0L)) }

    // ---- where a popup may come ----------------------------------------------------------------

    /** What the platform knows about the moment. Every field is a reason to wait. */
    data class Surroundings(
        /** Not signed in, not in front of the person, or the setup, the chats question or the quick tour is still to come. */
        val notSettled: Boolean = false,
        /** The player is up (the phone's player is another screen, the desktop's a layer). */
        val playing: Boolean = false,
        /** The app lock or a profile's PIN is asking, or has not been read yet. */
        val locked: Boolean = false,
        /** The kids lock is in force: a child is not asked to change storage. */
        val kidsLock: Boolean = false,
        /** A first use ask (the notification question, the TV home screen question) is up: one prompt per moment. */
        val firstUseAsk: Boolean = false,
        /** Another window or sheet is up: an update, the language card, the crash question, What's new, the support window, a room prompt. */
        val anotherWindow: Boolean = false,
        /** Not a list page the person is browsing (a chat, Settings, Downloads and the like). */
        val offPage: Boolean = false,
    )

    /** A popup may come only when nothing in [c] says to wait. Never over the player, a lock, the kids lock, a first use ask or another window. */
    fun mayAsk(c: Surroundings): Boolean =
        !c.notSettled && !c.playing && !c.locked && !c.kidsLock && !c.firstUseAsk && !c.anotherWindow && !c.offPage

    // ---- the migration popup ------------------------------------------------------------------

    /**
     * Whether the migration popup is due. [unset]: the Stream setting has no stored answer.
     * Never again after an answer, a second ask, or any stored answer; "Ask me later" waits its days.
     */
    fun migrationDue(unset: Boolean, state: State, now: Long): Boolean {
        if (!unset) return false
        return when (state.migration) {
            Migration.Done -> false
            Migration.Pending -> true
            Migration.Later -> passed(state.laterUntil, now, LATER_DAYS)
        }
    }

    /** Whether "Ask me later" is on the popup: only the first time. The second is the last. */
    fun laterOffered(state: State): Boolean = state.migration == Migration.Pending

    /**
     * The popup was closed without a choice (Ask me later, or Back, or a tap outside): the first
     * time it waits [LATER_DAYS] days, the second time it is done. It never changes the setting.
     */
    fun migrationLater(state: State, now: Long): State =
        if (state.migration == Migration.Pending) {
            state.copy(migration = Migration.Later, laterUntil = saturatedAdd(now.coerceAtLeast(0L), LATER_DAYS * DAY_MS))
        } else {
            state.copy(migration = Migration.Done, laterUntil = 0L)
        }

    /** Stream or Download while playing was pressed: the popup is done for good. */
    fun migrationAnswered(state: State): State = state.copy(migration = Migration.Done, laterUntil = 0L)

    // ---- the size popup ----------------------------------------------------------------------

    /** Whether the size ladder could ask at all now: not turned off, asks left, the last wait over. No measuring needed to know. */
    fun sizeMayAsk(state: State, now: Long): Boolean {
        if (state.sizeNever || state.sizeAsks >= MAX_ASKS) return false
        if (state.sizeAsks <= 0) return true
        return passed(state.sizeUntil, now, LADDER_DAYS.last())
    }

    /**
     * Whether the size popup is due: [cacheBytes] is past [limit], it was not turned off, the asks
     * are not used up and the wait after the last one has passed.
     */
    fun sizeDue(cacheBytes: Long, limit: Long, state: State, now: Long): Boolean =
        limit > 0L && cacheBytes > limit && sizeMayAsk(state, now)

    /** The size popup was shown at [now], whatever was pressed: the next ask waits its rung. */
    fun sizeAsked(state: State, now: Long): State {
        val asks = (state.sizeAsks.coerceAtLeast(0) + 1).coerceAtMost(MAX_ASKS)
        val wait = LADDER_DAYS.getOrNull(asks - 1) ?: LADDER_DAYS.last()
        return state.copy(sizeAsks = asks, sizeUntil = saturatedAdd(now.coerceAtLeast(0L), wait * DAY_MS))
    }

    /** "Don't ask again": the size popup stops, for good. */
    fun sizeNever(state: State): State = state.copy(sizeNever = true)

    /**
     * Called after each measurement: back under the limit, the ladder starts over (a later
     * refill is a new matter), and Don't ask again is kept. Unchanged otherwise.
     */
    fun sizeMeasured(state: State, cacheBytes: Long, limit: Long): State =
        if (limit > 0L && cacheBytes <= limit && (state.sizeAsks != 0 || state.sizeUntil != 0L)) {
            state.copy(sizeAsks = 0, sizeUntil = 0L)
        } else {
            state
        }

    // ---- what is stored ----------------------------------------------------------------------

    /** `p;0;0;0;0` : migration key, laterUntil, sizeAsks, sizeUntil, sizeNever (1 or 0). Null for the untouched state. */
    fun encode(state: State): String? {
        if (state == State()) return null
        return listOf(
            state.migration.key, state.laterUntil.coerceAtLeast(0L), state.sizeAsks.coerceIn(0, MAX_ASKS),
            state.sizeUntil.coerceAtLeast(0L), if (state.sizeNever) 1 else 0,
        ).joinToString(";")
    }

    /** The stored text. Anything unreadable is the untouched state, so garbage asks nothing worse than a fresh ask. */
    fun decode(raw: String?): State {
        if (raw.isNullOrBlank() || raw.length > 128) return State()
        val parts = raw.split(';')
        if (parts.size != 5) return State()
        val migration = Migration.entries.firstOrNull { it.key == parts[0] } ?: return State()
        val laterUntil = parts[1].toLongOrNull()?.takeIf { it >= 0L } ?: return State()
        val asks = parts[2].toIntOrNull()?.takeIf { it in 0..MAX_ASKS } ?: return State()
        val sizeUntil = parts[3].toLongOrNull()?.takeIf { it >= 0L } ?: return State()
        val never = when (parts[4]) {
            "1" -> true
            "0" -> false
            else -> return State()
        }
        return State(migration, laterUntil, asks, sizeUntil, never)
    }

    /**
     * Whether a wait ending at [until] is over at [now]. An [until] further off than the longest
     * wait [maxDays] can be is a stamp from a clock that was set back, and counts as over.
     */
    private fun passed(until: Long, now: Long, maxDays: Int): Boolean {
        if (until <= 0L) return true
        val at = now.coerceAtLeast(0L)
        if (until - at > maxDays * DAY_MS) return true
        return at >= until
    }

    private fun saturatedAdd(a: Long, b: Long): Long = if (a > Long.MAX_VALUE - b) Long.MAX_VALUE else a + b
}
