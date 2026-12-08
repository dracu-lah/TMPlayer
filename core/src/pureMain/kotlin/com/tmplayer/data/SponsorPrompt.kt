package com.tmplayer.data

/**
 * Every place that may ask for a sponsorship, on one shared clock.
 *
 * Pure rules, no clock of their own (`now` and the local hour come in as parameters, so the web
 * app shares them): [SponsorPrompt.shouldAsk] answers "may this place ask right now", the other
 * functions give the state after a place was shown, after "Maybe later" and after "Don't ask
 * again", with the previous state to hand back for a 10 second Undo.
 */
enum class SponsorPlace {
    /** The first run's setup step. Shown once, never spends the shared clock. */
    Setup,

    /** The slim card under Continue watching. */
    Home,

    /** The Settings and About row: always reachable. */
    Settings,

    /** The chat list after a video was watched to the end. */
    FinishedVideo,

    /** The player's end of video cards, or while the viewer has it paused. */
    PlayerEnd,

    /** The line on a finished download. */
    Download,

    /** The quiet row on an empty Downloads or Chats list. */
    Empty,

    /** The sheet after an update. */
    Update,

    /** The local notification, the star rung included. */
    Notification,

    /** The thank you page: always reachable. */
    Thanks,

    /** The web app's card. */
    Web,
}

/** The snooze ladder: "Remind me in 7 days", then 14, then 30, then only the Settings row. */
object SponsorSnooze {
    /** The days each "Remind me" names, by the step it is pressed at (0, 1 and 2). */
    val DAYS: List<Int> = listOf(7, 14, 30)

    /** The last step: the three reminders were used, only the Settings row remains. */
    const val MAX_STEP: Int = 3

    /** A step made safe: 0 to [MAX_STEP]. */
    fun clamp(step: Int): Int = step.coerceIn(0, MAX_STEP)

    /** The days the button at [step] names, or null once the ladder is done. */
    fun days(step: Int): Int? = DAYS.getOrNull(clamp(step))

    /** The step after one more "Remind me" (or a Back, a close or a swipe, which count as one). */
    fun next(step: Int): Int = clamp(clamp(step) + 1)
}

/** How often a place was shown, opened the sheet and was put off. Local only, never sent. */
data class SponsorPlaceCount(val shown: Int = 0, val tapped: Int = 0, val reminded: Int = 0)

/** What the rules decide from. Built from the store's counters. */
data class SponsorState(
    /** The first launch with the card, or 0. */
    val firstSeenAt: Long = 0L,
    /** Videos watched to the end. */
    val watches: Int = 0,
    /** Downloads that finished. */
    val downloads: Int = 0,
    /** No place but Settings and Thanks may ask before this. */
    val snoozedUntil: Long = 0L,
    /** How many "Remind me" were used, 0 to [SponsorSnooze.MAX_STEP]. */
    val step: Int = 0,
    /** "Don't ask again", also the old "Don't show again". */
    val never: Boolean = false,
    /** Chipped in (the badge): only the thank you, never an ask. */
    val supporter: Boolean = false,
    /** The old three card ladder ran to its end: "we will not ask again". */
    val ladderDone: Boolean = false,
    /** Set at the end of a fresh sign in's first run: no other place asks before this (day 3 of use). */
    val armedAt: Long = 0L,
    /** When the badge was earned, or 0. */
    val supporterSince: Long = 0L,
    val places: Map<SponsorPlace, SponsorPlaceCount> = emptyMap(),
) {
    /** Nothing may ask any more (the Settings row and the thank you stay). */
    val silent: Boolean get() = never || supporter || ladderDone || step >= SponsorSnooze.MAX_STEP

    fun count(place: SponsorPlace): SponsorPlaceCount = places[place] ?: SponsorPlaceCount()
}

/** What the screen knows right now and the state cannot. */
data class SponsorGates(
    /** The kids lock is in force. */
    val kidsLock: Boolean = false,
    /** The profile is PIN protected. */
    val pinProfile: Boolean = false,
    /** A video is playing. */
    val playingVideo: Boolean = false,
    /** A video is buffering, stalled or failing. */
    val bufferingOrStalled: Boolean = false,
    /** The first minutes of the first run, and the sign in. */
    val firstMinutesOfFirstRun: Boolean = false,
    /** The local hour, 0 to 23 (the notification's quiet hours). Out of range counts as night. */
    val localHour: Int = 12,
    /** A place already asked in this run of the app. */
    val sessionAsked: Boolean = false,
)

/** The decline's result: the new state, the days named (null: none left) and the state before. */
data class SponsorDecline(val state: SponsorState, val days: Int?, val undo: SponsorState)

object SponsorPrompt {

    const val MIN_WATCHES = 5
    const val MIN_DAYS = 3
    const val MIN_DOWNLOADS = 3

    /** Between two asks, whatever the place and whatever the answer. */
    const val SHOWN_GAP_DAYS = 7

    /** A fresh sign in moves the first ask to this day of use (it was the setup page's job, now the first run's end). */
    const val SETUP_FIRST_ASK_DAY = 3

    /** The first ask of a fresh sign in comes no earlier than this, [SETUP_FIRST_ASK_DAY] days after [now]. */
    fun firstAskAt(now: Long): Long = plus(now, SETUP_FIRST_ASK_DAY * DAY_MS)

    /** How long "Undo" is offered after a decline. */
    const val UNDO_MS = 10_000L

    /** The slider's notches in rupees. The first is "Maybe later". */
    val NOTCHES: List<Int> = listOf(0, 49, 99, 199, 499)
    const val DEFAULT_NOTCH: Int = 99

    private const val DAY_MS = 24L * 60 * 60 * 1000
    private const val COUNT_CAP = 1_000_000

    /** The notification's quiet hours are every hour outside 08:00 to 21:59. */
    fun quietHour(localHour: Int): Boolean = localHour !in 8..21

    private fun plus(a: Long, b: Long): Long = if (a > Long.MAX_VALUE - b) Long.MAX_VALUE else a + b

    /** Past the first day, and either [MIN_WATCHES] finished videos or [MIN_DAYS] days with one. */
    fun realUse(state: SponsorState, now: Long): Boolean {
        if (state.firstSeenAt <= 0L || now < state.firstSeenAt) return false
        val age = now - state.firstSeenAt
        if (age < DAY_MS) return false
        return state.watches >= MIN_WATCHES || (age >= MIN_DAYS * DAY_MS && state.watches >= 1)
    }

    private fun daysOfUse(state: SponsorState, now: Long, days: Int): Boolean =
        state.firstSeenAt > 0L && now >= state.firstSeenAt && now - state.firstSeenAt >= days * DAY_MS

    /** Has this place seen enough use to ask. */
    private fun ready(place: SponsorPlace, now: Long, state: SponsorState): Boolean = when (place) {
        SponsorPlace.Home, SponsorPlace.Empty, SponsorPlace.Update, SponsorPlace.Web -> daysOfUse(state, now, MIN_DAYS)
        SponsorPlace.FinishedVideo, SponsorPlace.PlayerEnd, SponsorPlace.Notification -> realUse(state, now)
        SponsorPlace.Download -> daysOfUse(state, now, 1) && state.downloads >= MIN_DOWNLOADS
        SponsorPlace.Setup, SponsorPlace.Settings, SponsorPlace.Thanks -> true
    }

    /**
     * Whether [place] may ask at [now]. Total: any input gives an answer.
     *
     * - The kids lock and a PIN protected profile mean no payment screen anywhere, the Settings row
     *   and the thank you included.
     * - Settings and Thanks are otherwise always allowed.
     * - Never, supporter, the old ladder's end and the last snooze step silence the rest.
     * - Nothing asks over a playing, buffering or stalled video.
     * - Setup is shown once and never looks at the clock.
     * - The others wait for the first minutes of the first run, the setup's day 3, the shared
     *   snooze, their own use threshold and one ask per run of the app (the notification is sent
     *   from the background, so it is not counted per run, but it keeps to 08:00 to 21:59).
     */
    fun shouldAsk(place: SponsorPlace, now: Long, state: SponsorState, gates: SponsorGates = SponsorGates()): Boolean {
        if (gates.kidsLock || gates.pinProfile) return false
        if (place == SponsorPlace.Settings || place == SponsorPlace.Thanks) return true
        if (state.silent) return false
        if (gates.playingVideo || gates.bufferingOrStalled) return false
        if (place == SponsorPlace.Setup) return state.count(SponsorPlace.Setup).shown == 0
        if (gates.firstMinutesOfFirstRun) return false
        if (place == SponsorPlace.Notification) {
            if (quietHour(gates.localHour)) return false
        } else if (gates.sessionAsked) {
            return false
        }
        if (now < state.snoozedUntil || now < state.armedAt) return false
        return ready(place, now, state)
    }

    private fun bump(state: SponsorState, place: SponsorPlace, change: (SponsorPlaceCount) -> SponsorPlaceCount): Map<SponsorPlace, SponsorPlaceCount> =
        state.places + (place to change(state.count(place)).let {
            SponsorPlaceCount(it.shown.coerceIn(0, COUNT_CAP), it.tapped.coerceIn(0, COUNT_CAP), it.reminded.coerceIn(0, COUNT_CAP))
        })

    /**
     * The state after [place] was shown at [now]. Setup only moves the first ask to day
     * [SETUP_FIRST_ASK_DAY]; Settings and Thanks leave the clock alone; every other place starts
     * the [SHOWN_GAP_DAYS] day gap for all places, whatever the viewer does next.
     */
    fun shown(state: SponsorState, place: SponsorPlace, now: Long): SponsorState {
        val counted = state.copy(places = bump(state, place) { it.copy(shown = it.shown + 1) })
        return when (place) {
            SponsorPlace.Setup -> counted.copy(armedAt = maxOf(counted.armedAt, firstAskAt(now)))
            SponsorPlace.Settings, SponsorPlace.Thanks -> counted
            else -> counted.copy(snoozedUntil = maxOf(counted.snoozedUntil, plus(now, SHOWN_GAP_DAYS * DAY_MS)))
        }
    }

    /** The sheet was opened from [place] (the Sponsor button or a tap on its card). */
    fun tapped(state: SponsorState, place: SponsorPlace): SponsorState =
        state.copy(places = bump(state, place) { it.copy(tapped = it.tapped + 1) })

    /**
     * "Remind me in N days", and also Back, a close, a swipe and the Home card's X: moves to the
     * next step and snoozes every place for the days that step names. Past the last step no days
     * are left and only the Settings row stays.
     */
    fun remindLater(state: SponsorState, now: Long, place: SponsorPlace? = null): SponsorDecline {
        val days = SponsorSnooze.days(state.step)
        var next = state.copy(step = SponsorSnooze.next(state.step))
        if (days != null) next = next.copy(snoozedUntil = plus(now, days * DAY_MS))
        if (place != null) next = next.copy(places = bump(next, place) { it.copy(reminded = it.reminded + 1) })
        return SponsorDecline(next, days, state)
    }

    /** "Don't ask again": every place, the notification too. Only Settings and Thanks stay. */
    fun dontAskAgain(state: SponsorState): SponsorDecline = SponsorDecline(state.copy(never = true), null, state)

    // ---- the slider and the UPI link ---------------------------------------------------------

    /** A slider value made safe: one of the [NOTCHES], else the default. */
    fun notchOrDefault(notch: Int): Int = if (notch in NOTCHES) notch else DEFAULT_NOTCH

    /** The rupee amount for UPI's `am=` ("99.00"), or null for "Maybe later" and any other value. */
    fun upiAmount(notch: Int): String? = if (notch > 0 && notch in NOTCHES) "$notch.00" else null

    /**
     * [base] (a `upi://pay?...` link such as About.UPI_LINK) with the amount for [notch] filled in:
     * any `am=` and `cu=` it had are replaced by `am=<amount>` and `cu=INR`. Unchanged for
     * "Maybe later" and any value that is not a notch. A phone app that fills the amount in
     * answers with the payment screen; the payer can still change it.
     */
    fun upiLink(base: String, notch: Int): String {
        val amount = upiAmount(notch) ?: return base
        val cut = base.indexOf('?')
        val head = if (cut < 0) base else base.substring(0, cut)
        val kept = if (cut < 0) emptyList() else base.substring(cut + 1).split('&')
            .filter { it.isNotEmpty() && !it.startsWith("am=") && !it.startsWith("cu=") }
        return head + "?" + (kept + "am=$amount" + "cu=INR").joinToString("&")
    }

    // ---- the per place counters, stored as one string ----------------------------------------

    /** "Home=2,1,0;Setup=1,0,0". Places never shown are left out. */
    fun encodePlaces(places: Map<SponsorPlace, SponsorPlaceCount>): String =
        places.entries.filter { it.value != SponsorPlaceCount() }
            .joinToString(";") { "${it.key.name}=${it.value.shown},${it.value.tapped},${it.value.reminded}" }

    /** The reverse. Unknown places, wrong shapes and non numbers are skipped; counts stay in range. */
    fun decodePlaces(text: String?): Map<SponsorPlace, SponsorPlaceCount> {
        if (text.isNullOrEmpty() || text.length > 2_000) return emptyMap()
        val out = LinkedHashMap<SponsorPlace, SponsorPlaceCount>()
        for (part in text.split(';')) {
            val eq = part.split('=')
            if (eq.size != 2) continue
            val place = SponsorPlace.entries.firstOrNull { it.name == eq[0] } ?: continue
            val n = eq[1].split(',')
            if (n.size != 3) continue
            val a = n[0].toIntOrNull() ?: continue
            val b = n[1].toIntOrNull() ?: continue
            val c = n[2].toIntOrNull() ?: continue
            out[place] = SponsorPlaceCount(a.coerceIn(0, COUNT_CAP), b.coerceIn(0, COUNT_CAP), c.coerceIn(0, COUNT_CAP))
        }
        return out
    }
}
