package com.tmplayer.ui.sponsor

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.tmplayer.data.FirstUseAsks
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.SponsorDecline
import com.tmplayer.data.SponsorGates
import com.tmplayer.data.SponsorPlace
import com.tmplayer.data.SponsorPrompt
import com.tmplayer.data.SupportReminder
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.ui.about.SponsorStep
import com.tmplayer.ui.about.SponsorThanksStep
import com.tmplayer.ui.about.SponsorWay
import com.tmplayer.ui.components.StorageNudgeSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The sponsor flow of the shell (S3a phone and tablet, S4c television, S4a desktop): which ask is up,
 * the cards that were let in, the thank-you, and the answers written through the shared rule
 * ([SponsorPrompt], one 7 day clock for every place). Null wherever the shell is not drawn.
 */
val LocalSponsor = staticCompositionLocalOf<SponsorHost?> { null }

/**
 * Whether [this] ask comes up by itself as a full screen page (owner, 2026-12-08): the first run's card
 * and the reminder ladder's own asks, the notification's and the one after an update. Not the Settings
 * and About rows, not a card or a quiet row the person pressed, and not the small prompt after a
 * finished video, which keep the sheet.
 */
val SponsorPlace.fullScreen: Boolean
    get() = this == SponsorPlace.Setup || this == SponsorPlace.Notification || this == SponsorPlace.Update

/**
 * The sheet that is up: where it came from, whether it is an ask (its quiet answer is Maybe later,
 * which counts as Remind me) or the Settings row's (Close), and which [step] it shows.
 *
 * An ask from a [fullScreen] place is the [page]: it starts at [SponsorStep.Amount], has no close and
 * no Maybe later (Continue at 0, and every Back, are its exit), and keeps the slider's [index] here so
 * a code to scan, a rotation and a step back all return to the amount that was picked
 * ([UNPICKED] until the person moves the slider: the gentle second notch).
 */
data class SponsorAsk(
    val place: SponsorPlace,
    val asking: Boolean,
    val step: SponsorStep = if (asking && place.fullScreen) SponsorStep.Amount else SponsorStep.Intro,
    val index: Int = UNPICKED,
    /** The one honest support note stands in the sheet's words: Settings always, an ask until it was seen once. */
    val note: Boolean = false,
) {
    /** The full screen page: no close button, no Maybe later link. */
    val page: Boolean get() = asking && place.fullScreen

    companion object {
        /** The slider was not moved yet. */
        const val UNPICKED = -1
    }
}

/**
 * The code a television or a computer shows in place of a payment app (it has none): the [link] it
 * encodes (the UPI link with the amount filled in, or Buy Me a Coffee's or GitHub Sponsors' page),
 * the amount's [label] for the title (null for a page, which takes any amount) and the [place] it
 * was asked from. [github] names the page in the title ("Scan for GitHub Sponsors").
 */
data class SponsorScan(val link: String, val label: String?, val place: SponsorPlace, val github: Boolean = false)

/**
 * The state behind every sponsor surface of the shell. One instance per open profile, made by the
 * app's `SponsorRoot` (phone, tablet, television) or the desktop's shell; the screens reach it
 * through [LocalSponsor].
 *
 * - **Asks** ([prompt]) and **cards** ([claimCard]) go through `SupportReminder.claim`, one store edit
 *   that checks the rules again, so two places can never both pass. A card or quiet row counts as the
 *   ask once it is let in; pressing it opens the sheet without asking the clock again ([open]).
 * - **Settings and About** ([openFromSettings]) open the sheet with one Close and never touch the clock.
 * - **Declines** ([remindLater], [never]): the ladder of 7, 14 and 30 days, then silence, or Don't
 *   ask again; the warm line with Undo is posted by [onDeclined] for [SponsorPrompt.UNDO_MS].
 *   Maybe later, a swipe and a card's X count as Remind me; Back first walks the sheet one step
 *   back ([back]) and counts as Remind me only from its first step ([backOrPutOff]).
 * - **Safety:** the kids lock or a PIN on the profile ([kidsLock], [pinProfile]) mean no payment
 *   screen anywhere, Settings included. Both start as true, so nothing shows before they are read.
 * - **Payment return:** after a UPI app or the Buy Me a Coffee page opened ([linkedOut]) the next
 *   return to the app shows "Did it go through?" ([resumed]).
 */
/**
 * Whether the kids lock counts as on: it is on, or not read yet (fails closed, so no sponsor or
 * payment surface shows on a kids profile before the stored lock has been read).
 */
fun kidsLockReading(allowed: Set<Long>?, loaded: Boolean): Boolean = allowed != null || !loaded

@Stable
class SponsorHost(
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    /** The sheet that is up, or null. */
    var ask by mutableStateOf<SponsorAsk?>(null)
        private set

    /** The thank-you page that is up, or null. */
    var thanks by mutableStateOf<SponsorThanksStep?>(null)
        private set

    /** No UPI app answered: the old support window, with its code and the UPI ID to copy. */
    var noUpiApp by mutableStateOf(false)

    /** The code to scan from a phone, on a television and a computer ([showScan]), or null. */
    var scan by mutableStateOf<SponsorScan?>(null)
        private set

    // The sheet the code stood in for, so Back on the code comes back to it.
    private var beforeScan: SponsorAsk? = null

    /** The cards and quiet rows let in this run and not yet answered, drawn while listed. */
    val cards = mutableStateListOf<SponsorPlace>()

    /** How this build pays here, or null when nothing can be offered (Play before prices). Set by the host's wiring (`WireSponsor`, the desktop's `DesktopSponsor`). */
    var way by mutableStateOf<SponsorWay?>(null)

    /** The kids lock is in force. Set by the host's wiring (`WireSponsor`, the desktop's `DesktopSponsor`); true until read. */
    var kidsLock by mutableStateOf(true)

    /** The open profile has a PIN. Set by the host's wiring (`WireSponsor`, the desktop's `DesktopSponsor`); true until read. */
    var pinProfile by mutableStateOf(true)

    /** Whether [kidsLock] and [pinProfile] were read yet; the first run's page waits for it. */
    var gatesRead by mutableStateOf(false)

    /** Posts the warm line with Undo after a decline. Set by the host's wiring (`WireSponsor`, the desktop's `DesktopSponsor`). */
    var onDeclined: (SponsorDecline) -> Unit = {}

    private var returning = false

    // Whether the support note was seen on this device; null until read, which counts as seen (fails closed).
    private var noteSeen: Boolean? = null

    init {
        scope.launch {
            try {
                noteSeen = settings.supportNoteSeenNow()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
            }
        }
    }

    private fun noteDue(): Boolean = noteSeen == false

    /** The ask that is up showed the note: it was seen, so it is never shown by itself again. */
    private fun noteWasSeen() {
        if (ask?.note == true && ask?.asking == true) {
            noteSeen = true
            write { settings.markSupportNoteSeen() }
        }
    }

    /** Whether a payment screen may be shown at all: asking is on, nothing blocks it, and there is a way to pay. */
    val available: Boolean
        get() = SupportReminder.asking && !kidsLock && !pinProfile && way != null

    /** Any of the flow's windows is up: the sheet, the code, the thank-you or the old support window. */
    val up: Boolean
        get() = ask != null || scan != null || thanks != null || noUpiApp

    /** What the screen knows that the stored state cannot. */
    fun gates(): SponsorGates = SponsorGates(kidsLock = kidsLock, pinProfile = pinProfile)

    /** The Settings row and About: the sheet with one Close, no clock. */
    fun openFromSettings() {
        if (!available) return
        ask = SponsorAsk(SponsorPlace.Settings, asking = false, note = true)
    }

    /** A card or a quiet row was pressed: the sheet with both exits. Counted as tapped, not as a second ask. */
    fun open(place: SponsorPlace) {
        if (!available) return
        cards.remove(place)
        write { settings.noteSponsorTapped(place) }
        ask = SponsorAsk(place, asking = true, note = noteDue())
    }

    /**
     * The sheet asks by itself at [place] (a finished video, an update), if the shared rule lets it:
     * claimed in one store edit, so it counts as asked even if the app closes under it.
     */
    suspend fun prompt(place: SponsorPlace): Boolean {
        if (!available || up) return false
        // A storage popup that is up keeps its place: asking now would count an ask nobody saw.
        if (StorageNudgeSession.up) return false
        if (!claim(place)) return false
        noteSeen = runCatchingCancellable { settings.supportNoteSeenNow() }.getOrDefault(true)
        ask = SponsorAsk(place, asking = true, note = noteDue())
        return true
    }

    /** Lets in [place]'s card or quiet row if the shared rule allows it; true while it may show. */
    suspend fun claimCard(place: SponsorPlace): Boolean {
        if (!available) return false
        if (place in cards) return true
        if (!claim(place)) return false
        cards.add(place)
        return true
    }

    /** A one line ask (the download's toast, place 6) if the shared rule allows it; claimed like the sheet. */
    suspend fun claimLine(place: SponsorPlace): Boolean = available && claim(place)

    /**
     * The first run's card (place 1): never the shared clock, it only moves the first ask to day 3
     * of use. True when the card may show.
     */
    suspend fun claimSetup(): Boolean = available && claim(SponsorPlace.Setup)

    /**
     * The first run's card (owner, 2026-12-08): the sponsor intro as a page of its own, once. Claimed
     * like every ask, so a second run, a replay and a sign in on a device that showed it never get it
     * again. True when it is up now; false when this device may not show one (the kids lock, a PIN, no
     * way to pay, asking off, a window already up) and nothing was counted.
     */
    suspend fun showFirstRun(): Boolean {
        if (!available || up) return false
        if (!claimSetup()) return false
        noteSeen = runCatchingCancellable { settings.supportNoteSeenNow() }.getOrDefault(true)
        ask = SponsorAsk(SponsorPlace.Setup, asking = true, note = noteDue())
        return true
    }

    /**
     * What the first run's card waits for before it asks: the kids lock and the PIN have been read
     * and, unless one of them blocks it, the build has a way to pay. A build with asking off (the
     * Play build, -PtmSupport=off) has none and never will, so nothing waits for it.
     */
    val firstRunReady: Boolean
        get() = gatesRead && (kidsLock || pinProfile || way != null || !SupportReminder.asking)

    /**
     * The first run's card owns the screen: its sheet, or the code that stands in for it, while the
     * flow can still be shown. False once it is answered, closed or left for a payment page.
     */
    val firstRunOpen: Boolean
        get() = available && (ask?.place == SponsorPlace.Setup || scan?.place == SponsorPlace.Setup)

    private suspend fun claim(place: SponsorPlace): Boolean = try {
        // One prompt per moment: a first use question (the notification permission, the TV home screen)
        // that is on screen goes first, and nothing is claimed, so nothing is counted as asked unseen.
        if (!FirstUseAsks.sponsorMayShow(askUp = FirstUseAsks.up, askTookMoment = false)) {
            false
        } else {
            SupportReminder.claim(settings, now(), place, gates())
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Throwable) {
        false
    }

    /** Remind me (or Back, a swipe, the card's X): the next step of the 7, 14, 30 day ladder for every place. */
    fun remindLater(place: SponsorPlace) {
        noteWasSeen()
        close(place)
        write { onDeclined(settings.sponsorRemindLater(now(), place)) }
    }

    /** Don't ask again: no place asks any more; the Settings row and About stay. */
    fun never(place: SponsorPlace) {
        noteWasSeen()
        close(place)
        write { onDeclined(settings.sponsorDontAskAgain()) }
    }

    /** Undo on the warm line: the state before the decline, keeping a badge earned meanwhile. */
    fun undo(decline: SponsorDecline) {
        write { settings.undoSponsorDecline(decline) }
    }

    /** Sponsor or Buy Me a Coffee was pressed at [place]. */
    fun tapped(place: SponsorPlace) {
        if (place != SponsorPlace.Settings) write { settings.noteSponsorTapped(place) }
    }

    /**
     * Sponsor or Buy Me a Coffee on a screen with no payment app (a television, a computer): the sheet
     * makes way for [code], to scan with a phone. Counted as a press of Sponsor at its place.
     */
    fun showScan(code: SponsorScan) {
        tapped(code.place)
        noteWasSeen()
        beforeScan = ask
        ask = null
        scan = code
    }

    /** Done under the code: the viewer says whether it went through ("Did it go through?"). */
    fun scanDone() {
        scan = null
        beforeScan = null
        if (!kidsLock && !pinProfile) thanks = SponsorThanksStep.Return
    }

    /** Back, Esc or a press outside the code: the sheet it stood in for comes back (nothing, from the setup page). */
    fun scanBack() {
        scan = null
        ask = beforeScan?.takeIf { available }
        beforeScan = null
    }

    /** The sheet moves to [step] (Sponsor to the list of ways, a way to its amount). */
    fun go(step: SponsorStep) {
        noteWasSeen()
        ask = ask?.copy(step = step)
    }

    /** The slider of the full screen page moved to notch [index]; kept so the page comes back at it. */
    fun pick(index: Int) {
        ask = ask?.copy(index = index)
    }

    /** Back inside the sheet: one step towards the first. False at the first step, where nothing moved. */
    fun back(): Boolean {
        val current = ask ?: return false
        val previous = current.step.back(current.page) ?: return false
        ask = current.copy(step = previous)
        return true
    }

    /**
     * Maybe later (an ask: Remind me), Esc, a swipe, or Close on the Settings sheet: the whole sheet
     * goes. On the full screen page this is Continue at 0, Back from its first step and Esc: the same
     * Remind me, so the ladder (day 3, 7, 14, 30) goes on and nobody is ever held on the page.
     */
    fun putOff() {
        val current = ask ?: return
        if (current.asking) remindLater(current.place) else dismiss()
    }

    /** The remote's Back and a press outside: one step back, and from the first step Maybe later. */
    fun backOrPutOff() {
        if (!back()) putOff()
    }

    /** Close on the Settings sheet, or any sheet once its work is done. */
    fun dismiss() {
        ask = null
    }

    private fun close(place: SponsorPlace) {
        if (ask?.place == place) ask = null
        cards.remove(place)
    }

    /** A UPI app or the Buy Me a Coffee page opened: the sheet goes, and the return asks how it went. */
    fun linkedOut() {
        noteWasSeen()
        ask = null
        returning = true
    }

    /** The app came back to the front. */
    fun resumed() {
        if (!returning) return
        returning = false
        if (!kidsLock && !pinProfile) thanks = SponsorThanksStep.Return
    }

    /** "Yes, I supported": the honour badge, kept on this device with its date. */
    fun supported() {
        write { settings.markSupporter(now()) }
    }

    /** Done, Back or Not this time's Done on the thank-you. */
    fun thanksDone() {
        thanks = null
    }

    private fun write(block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // A store that cannot be written keeps the last state: at worst the ask comes back.
            }
        }
    }
}
