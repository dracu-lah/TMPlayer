package com.tmplayer.data

import com.tmplayer.platform.localHour
import com.tmplayer.platform.systemZone
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first

/**
 * Asking for support: the one switch that turns every donation link off, and the rules for the
 * Buy Me a Coffee window and the rare notification that points at it.
 *
 * Both wait for real use, never the first day, and both stop for good at "Don't ask again" (or
 * the older "I already support", which also turns the About heading into a thank you). Every
 * place that may ask (see [SponsorPlace]) shares ONE clock, the rules of [SponsorPrompt]:
 *
 * - The window, after [MIN_WATCHES] finished videos, or [MIN_DAYS] days of use with at least one
 *   finished video, then no other ask for [SponsorPrompt.SHOWN_GAP_DAYS] days. "Remind me in N
 *   days" (7, then 14, then 30, then only the Settings row) moves that on, for every place at
 *   once. Only at a good moment: back on the chat list or Downloads after a video was watched to
 *   the end, or after a download finished. Never over a playing video, during the setup or sign
 *   in, while another window is up, or twice in one run of the app.
 * - The notification, on a phone and the desktop only, one ask under the same clock (never within
 *   a week of any other), not between 22:00 and 08:00, and only while the "Sponsor reminders"
 *   switch is on (on from the start, CP76; the viewer can turn it off). Its first rung asks only
 *   for a star on GitHub ([NudgeRung.Star]), which costs nothing and is that one ask, not an extra
 *   one; the ones after it are "Don't forget to sponsor" ([NudgeRung.Coffee]). Once Star on
 *   GitHub has been pressed, here or on the window, no star is asked for again. Its buttons are
 *   Buy me a coffee, Star on GitHub (until it has been pressed) and Not now; pressing the
 *   notification itself opens the window.
 *
 * An install that saw the old three card ladder to its end was told it would not be asked again,
 * and that holds: [Counters.ladderDone] keeps it quiet.
 */
object SupportReminder {

    /** The window and the cards may ask. On in Play too (its pay button is Play Billing). */
    @Volatile
    var asking: Boolean = true

    /**
     * UPI, Buy Me a Coffee and GitHub links, the QR and the strings that name them. Off in the
     * Play build, which may not point outside its own billing.
     */
    @Volatile
    var links: Boolean = true

    /** The notification. Off in the Play build until its policy text is verified. */
    @Volatile
    var notify: Boolean = true

    /**
     * The old single switch: on only while [asking], [links] and [notify] all are; setting it sets
     * all three, as it always turned everything on or off together. The app moves to the three
     * gates in the sponsor flow's wiring task.
     */
    @Deprecated("Use asking, links and notify")
    var enabled: Boolean
        get() = asking && links && notify
        set(value) {
            asking = value
            links = value
            notify = value
        }

    /**
     * Shows the window whatever the counters say, for screenshots and for checking it by eye: a
     * debug build's `--ei support_rung N`, the promo fixture's same extra, or the desktop's
     * `-Dtmplayer.supportRung=N`. 0 is off, any other number is on (the old ladder's rungs are
     * gone). Still nothing when [asking] is off, and a forced window leaves the counters alone.
     */
    @Volatile
    var forcedRung: Int = 0

    /** The older switch: `--ez support_reminder true` forces the window. */
    var forced: Boolean
        get() = forcedRung > 0
        set(value) {
            forcedRung = if (value) 1 else 0
        }

    const val MIN_WATCHES = SponsorPrompt.MIN_WATCHES
    const val MIN_DAYS = SponsorPrompt.MIN_DAYS

    /** The old ladder's length: an install that was asked this often heard its last ask. */
    const val LADDER_ASKS = 3

    /** Which of the two wordings kept in en.json is shown ("a" or "b"). */
    const val COPY_VARIANT = "a"

    private const val DAY_MS = 24L * 60 * 60 * 1000
    private const val HOUR_MS = 60L * 60 * 1000

    /** The most watch time one progress report may add: a report is a few seconds of playing. */
    private const val MAX_STEP_MS = 60_000L
    private const val RECENT_LIMIT = 16

    /** What the store remembers. [firstSeenAt] is 0 until the first count. */
    data class Counters(
        val firstSeenAt: Long = 0L,
        val completedWatches: Int = 0,
        val watchTimeMs: Long = 0L,
        /** How many cards the old ladder showed, 0 to [LADDER_ASKS]. */
        val asked: Int = 0,
        /** The next window may not appear before this. */
        val snoozedUntil: Long = 0L,
        /** "Don't show again", and the old "Don't ask again". Silent, with no thank you. */
        val neverAgain: Boolean = false,
        /** The old "I already support", or the last card's "Done": silent, and About says thanks. */
        val supporter: Boolean = false,
        /** When the window was last shown, or 0. */
        val askedAt: Long = 0L,
        /** How many windows have been shown. */
        val windows: Int = 0,
        /** When the last notification went out, or 0. */
        val nudgedAt: Long = 0L,
        /** When the notification's star rung went out, or 0. */
        val starAskedAt: Long = 0L,
        /** Star on GitHub was pressed: no star is asked for again. */
        val starred: Boolean = false,
        /** How many "Remind me" were used, 0 to [SponsorSnooze.MAX_STEP]. */
        val snoozeStep: Int = 0,
        /** The setup step was shown: no other place asks before this. */
        val armedAt: Long = 0L,
        /** When the badge was earned, or 0. */
        val supporterSince: Long = 0L,
        /** Downloads that finished. */
        val downloads: Int = 0,
        /** How often each place was shown, tapped and put off. */
        val places: Map<SponsorPlace, SponsorPlaceCount> = emptyMap(),
    ) {
        /** The old ladder ran to its end before the window replaced it: "we will not ask again". */
        val ladderDone: Boolean get() = asked >= LADDER_ASKS

        /** Nothing may ask any more. The last snooze step is separate: only the Settings row stays then (see [sponsor]). */
        val finished: Boolean get() = neverAgain || supporter || ladderDone

        /** What the shared rules decide from. */
        val sponsor: SponsorState
            get() = SponsorState(
                firstSeenAt = firstSeenAt,
                watches = completedWatches,
                downloads = downloads,
                snoozedUntil = snoozedUntil,
                step = snoozeStep,
                never = neverAgain,
                supporter = supporter,
                ladderDone = ladderDone,
                armedAt = armedAt,
                supporterSince = supporterSince,
                places = places,
            )
    }

    /** The local hour of [now] on this device, for the notification's quiet hours. */
    fun localHourOf(now: Long): Int = localHour(now, systemZone())

    /**
     * Whether the viewer has really used the app: past its first day, and either [MIN_WATCHES]
     * videos watched to the end, or [MIN_DAYS] days since the first launch with one of them.
     */
    fun realUse(counters: Counters, now: Long): Boolean = SponsorPrompt.realUse(counters.sponsor, now)

    /** When the next ask, from any place, may first appear after the one shown at [now]. */
    fun snoozedUntil(now: Long): Long = now + SponsorPrompt.SHOWN_GAP_DAYS * DAY_MS

    /**
     * Whether [place] (by default the chat list after a finished video) may ask at [now].
     * [sessionShown] is whether one already appeared in this run of the app.
     */
    fun due(
        counters: Counters,
        now: Long,
        asking: Boolean = this.asking,
        forcedRung: Int = this.forcedRung,
        sessionShown: Boolean = this.sessionShown,
        place: SponsorPlace = SponsorPlace.FinishedVideo,
        gates: SponsorGates = SponsorGates(),
    ): Boolean {
        if (!asking) return false
        if (forcedRung > 0) return true
        return SponsorPrompt.shouldAsk(place, now, counters.sponsor, gates.copy(sessionAsked = gates.sessionAsked || sessionShown))
    }

    /**
     * Whether to show [place] now. If so it counts as asked at once, in ONE store edit that
     * checks the rules again, so two places cannot both pass: an ask the viewer never answered
     * (the app closed under it) is still one they saw. A forced one leaves the counters alone.
     */
    suspend fun claim(
        store: SettingsStore,
        now: Long,
        place: SponsorPlace = SponsorPlace.FinishedVideo,
        gates: SponsorGates = SponsorGates(),
    ): Boolean {
        if (!asking) return false
        if (forcedRung > 0) return true
        val won = store.claimSponsorAsk(place, now, gates.copy(sessionAsked = gates.sessionAsked || sessionShown))
        if (won && place != SponsorPlace.Setup && place != SponsorPlace.Settings && place != SponsorPlace.Thanks) sessionShown = true
        return won
    }

    /**
     * Whether the "Don't forget to sponsor" notification may go out at [now]: one ask under the
     * shared clock (see [SponsorPrompt.shouldAsk]), not at night ([localHour], by default this
     * device's). [switchOn] is the "Sponsor reminders" setting. A TV never asks: its notifications
     * are mostly out of sight.
     */
    fun nudgeDue(
        counters: Counters,
        now: Long,
        switchOn: Boolean,
        asking: Boolean = this.asking,
        notify: Boolean = this.notify,
        localHour: Int = localHourOf(now),
        gates: SponsorGates = SponsorGates(),
    ): Boolean {
        if (!asking || !notify || !switchOn) return false
        return SponsorPrompt.shouldAsk(SponsorPlace.Notification, now, counters.sponsor, gates.copy(localHour = localHour))
    }

    /** Which notification goes out: a star first, on its own, and money only after it. */
    enum class NudgeRung {
        /** "Enjoying TMPlayer?": Star on GitHub and Not now. */
        Star,

        /** "Don't forget to sponsor TMPlayer": Buy me a coffee, Star on GitHub, Not now. */
        Coffee,
    }

    /**
     * The rung the notification would take: [NudgeRung.Star] until a star has been asked for once
     * or given, [NudgeRung.Coffee] after.
     */
    fun nudgeRung(counters: Counters): NudgeRung =
        if (!counters.starred && counters.starAskedAt <= 0L) NudgeRung.Star else NudgeRung.Coffee

    /** Whether a notification of [rung] offers Star on GitHub: never once it has been pressed. */
    fun offersStar(counters: Counters, rung: NudgeRung): Boolean = rung == NudgeRung.Star || !counters.starred

    /**
     * The notification, if due, and which rung it is: recorded as sent at once, so a second check
     * cannot repeat it. Null when none is due.
     */
    suspend fun claimNudgeRung(store: SettingsStore, now: Long, localHour: Int = localHourOf(now)): NudgeRung? {
        if (!asking || !notify || !store.sponsorRemindersNow()) return null
        val rung = nudgeRung(store.supportCountersNow())
        val gates = gatesNow(localHour)
        if (!store.claimSponsorAsk(SponsorPlace.Notification, now, gates, nudge = true, star = rung == NudgeRung.Star)) return null
        return rung
    }

    /**
     * The gates the notification is judged by: the kids lock and the open profile's PIN, each
     * counted as on while it has not been read (fails closed, so no reminder and no Buy me a
     * coffee action goes out for a kids or PIN profile), and the hour.
     */
    suspend fun gatesNow(localHour: Int): SponsorGates {
        val allowed = runCatchingCancellable { ChatGate.awaitReady() }.getOrNull()
        val kids = allowed != null || !ChatGate.loaded.value
        val pin = runCatchingCancellable { ProfileUnlock.activeHasPin().first() }.getOrDefault(true)
        return SponsorGates(kidsLock = kids, pinProfile = pin, localHour = localHour)
    }

    /**
     * Whether a pressed notification button may open the support page: asking is on and neither
     * the kids lock nor a PIN profile is (or may be) in force now, so a notice posted before the
     * profile changed cannot link out.
     */
    suspend fun mayLinkOut(): Boolean {
        if (!asking) return false
        val gates = gatesNow(localHour = 12)
        return !gates.kidsLock && !gates.pinProfile
    }

    /** The notification, if due: recorded as sent at once, so a second check cannot repeat it. */
    suspend fun claimNudge(store: SettingsStore, now: Long, localHour: Int = localHourOf(now)): Boolean =
        claimNudgeRung(store, now, localHour) != null

    /**
     * A press on the notification: the shell opens the window as soon as it is free to (in the
     * shell, nothing else up, not in the player), and takes the request with [takeOpenRequest].
     */
    private val openRequest = MutableStateFlow(false)

    /**
     * Whether an intent naming the window (the notification's press, or the same extra from any
     * other app: the activity is exported) may open it. Only where the notification itself may
     * exist ([asking], [links] and [notify] all on, so never in the Play build), and never under
     * the kids lock or on a PIN protected profile, the shared rule's first line
     * ([SponsorPrompt.shouldAsk]). Audit L1, 2026-12-07.
     */
    fun mayOpenFromIntent(
        gates: SponsorGates = SponsorGates(),
        asking: Boolean = this.asking,
        links: Boolean = this.links,
        notify: Boolean = this.notify,
    ): Boolean = asking && links && notify && !gates.kidsLock && !gates.pinProfile

    val openRequested: StateFlow<Boolean> get() = openRequest

    fun requestOpen() {
        openRequest.value = true
    }

    fun takeOpenRequest(): Boolean {
        val wanted = openRequest.value
        openRequest.value = false
        return wanted
    }

    // ---- positive moments -----------------------------------------------------------------------

    /** True once the window has appeared in this run of the app. */
    @Volatile
    var sessionShown: Boolean = false

    /** Forgets that a window appeared, any pending moment and any open request, for tests. */
    fun resetSession() {
        sessionShown = false
        pending.value = 0L
        openRequest.value = false
    }

    /** One video watched to the end, as the player saw it. */
    data class Finished(val key: String, val at: Long)

    private val finishedEvents = MutableSharedFlow<Finished>(extraBufferCapacity = 16)

    /** Every video watched to the end, for the shell that counts them. */
    val finished: SharedFlow<Finished> get() = finishedEvents

    private val pending = MutableStateFlow(0L)

    /**
     * When the last positive moment happened, or 0. The shell's chat list and Downloads screen show
     * the window when this is set and consume it with [takeMoment].
     */
    val moment: StateFlow<Long> get() = pending

    /** A moment older than this is stale: the window would not feel like a thank you any more. */
    const val MOMENT_LIFETIME_MS = 30L * 60 * 1000

    /** The player saw [key] (see [SettingsStore.progressKey]) through to the end. */
    fun watchFinished(key: String, now: Long = System.currentTimeMillis()) {
        finishedEvents.tryEmit(Finished(key, now))
        pending.value = now
    }

    /** A download has landed in Downloads. */
    fun downloadFinished(now: Long = System.currentTimeMillis()) {
        pending.value = now
    }

    /** Takes the pending moment, true if it is still fresh. */
    fun takeMoment(now: Long): Boolean {
        val at = pending.value
        pending.value = 0L
        return at > 0L && now - at <= MOMENT_LIFETIME_MS
    }

    // ---- counting ----------------------------------------------------------------------------------

    /** A video seen recently: what stops a re-open within the hour from counting twice. */
    data class Recent(val key: String, val at: Long, val positionMs: Long, val completed: Boolean)

    private fun fresh(entry: Recent?, now: Long): Recent? =
        entry?.takeIf { now - it.at in 0 until HOUR_MS }

    /**
     * Watch time from one progress report: how far the position moved since the last report of the
     * same video, never more than the wall clock allows and never more than [MAX_STEP_MS]. A video
     * already finished within the hour adds nothing. Returns the new list and the milliseconds added.
     */
    fun stepTime(recent: List<Recent>, key: String, positionMs: Long, now: Long): Pair<List<Recent>, Long> {
        val before = fresh(recent.firstOrNull { it.key == key }, now)
        if (before?.completed == true) return recent to 0L
        val added = if (before != null && positionMs >= before.positionMs) {
            minOf(positionMs - before.positionMs, now - before.at, MAX_STEP_MS)
        } else {
            0L
        }
        return replace(recent, Recent(key, now, positionMs, completed = false)) to added
    }

    /**
     * A finished video. It counts once per hour: a re-open and a second finish within the hour of
     * the first adds nothing. Returns the new list and whether this one counts.
     */
    fun stepCompleted(recent: List<Recent>, key: String, now: Long): Pair<List<Recent>, Boolean> {
        val before = fresh(recent.firstOrNull { it.key == key }, now)
        if (before?.completed == true) return recent to false
        return replace(recent, Recent(key, now, before?.positionMs ?: 0L, completed = true)) to true
    }

    private fun replace(recent: List<Recent>, entry: Recent): List<Recent> =
        (listOf(entry) + recent.filter { it.key != entry.key }).take(RECENT_LIMIT)

    fun encodeRecent(recent: List<Recent>): String =
        recent.joinToString(";") { "${it.key}|${it.at}|${it.positionMs}|${if (it.completed) 1 else 0}" }

    fun decodeRecent(text: String?): List<Recent> =
        text.orEmpty().split(';').mapNotNull { part ->
            val f = part.split('|')
            if (f.size != 4) return@mapNotNull null
            Recent(
                f[0],
                f[1].toLongOrNull() ?: return@mapNotNull null,
                f[2].toLongOrNull() ?: return@mapNotNull null,
                f[3] == "1",
            )
        }

    /** The hours the window quotes, never below one. */
    fun hoursWatched(counters: Counters): Int =
        ((counters.watchTimeMs + HOUR_MS / 2) / HOUR_MS).toInt().coerceAtLeast(1)
}
