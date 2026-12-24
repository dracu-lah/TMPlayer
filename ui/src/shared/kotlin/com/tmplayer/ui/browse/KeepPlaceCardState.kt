package com.tmplayer.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.tmplayer.data.Accounts
import com.tmplayer.data.ResumeSync
import com.tmplayer.data.SyncChats
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.logFailure
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.platform.Background
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long after Home is first up the one look for another device's sync file waits. */
internal const val KEEP_PLACE_LOOK_AFTER_MS = 30_000L

/** The accounts whose visit was counted by this run of the app: one visit, however often Home is redrawn. */
private val countedThisRun = mutableSetOf<String>()

/** A new run of the app, for a test. */
fun forgetKeepPlaceVisits() = countedThisRun.clear()

/**
 * Whether Home draws [KeepPlaceCard] now, what it says and what its buttons do. Kept above the list,
 * so the card stays for as long as this Home is on screen even after the visit was counted (and a
 * row scrolling it out of the list does not take it away). A visit counts once the card has been on
 * screen for a second; after [com.tmplayer.data.KEEP_PLACE_MAX_VISITS] of them, or either answer,
 * it is left to Settings. Sync that is already on never shows it.
 *
 * The work goes on the process's own scope: leaving Home with a press on "Yes" does not cancel it.
 */
@Stable
class KeepPlaceCardState(private val settings: SettingsStore, private val say: (String) -> Unit) {
    internal var keep by mutableStateOf(false)
    private var encoded by mutableStateOf<String?>(null)
    internal var allChats by mutableStateOf(false)

    val visible: Boolean get() = keep

    /** Another device already syncs: the card asks whether to use it here. */
    val found: Boolean get() = encoded != null

    /** The chats that device chose, offered on the same card; null when there is nothing to change. */
    val offer: SyncChats? get() = encoded?.let { ResumeSync.SyncPeek.chatsOf(it) }?.takeUnless { it.all && allChats }

    internal fun take(found: String?) {
        encoded = found
    }

    /** The card has been on screen long enough to have been seen. */
    fun shown() {
        if (!countedThisRun.add(Accounts.stamp.folder.orEmpty())) return
        run("countKeepPlaceVisit") { settings.countKeepPlaceVisit() }
    }

    fun yes() {
        keep = false
        run("turnSyncOn") { turnSyncOn() }
        say(com.tmplayer.i18n.L.syncplaceStarted)
    }

    /** The other device's chats, and sync on with the same press (EG2-2). */
    fun useOffer() {
        val chats = offer ?: return
        keep = false
        run("takeChats") {
            val took = ResumeSync.takeChats(settings, chats)
            turnSyncOn()
            say(if (took) com.tmplayer.i18n.L.syncplaceOfferDone else com.tmplayer.i18n.L.syncplaceStarted)
        }
    }

    fun notNow() {
        keep = false
        run("setKeepPlaceCardSeen") { settings.setKeepPlaceCardSeen() }
    }

    private suspend fun turnSyncOn() {
        settings.setKeepPlaceCardSeen()
        settings.setResumeSync(true)
        ResumeSync.syncSoon(settings, afterMs = 0)
    }

    private fun run(what: String, block: suspend () -> Unit) {
        Background.scope.launch { val _ = runCatchingCancellable { block() }.logFailure("KeepPlaceCardState", what) }
    }
}

/**
 * The one look for another device's sync file (UX-C): once per device and account, never on mobile
 * data or under the kids lock, and only reading. No answer (offline) leaves it for a later visit.
 */
suspend fun lookForSync(
    settings: SettingsStore,
    metered: () -> Boolean = ResumeSync::onMeteredLine,
    peek: suspend () -> ResumeSync.SyncPeek? = ResumeSync::peek,
) {
    if (settings.keepPlaceLookedNow() || settings.kidsLockedNow() || metered()) return
    val answer = peek() ?: return
    settings.setKeepPlaceLooked(answer.encoded())
}

/**
 * [KeepPlaceCardState] for this Home. [eligible] is false until Home has something to show, so the
 * question never comes over a first-run or empty page.
 */
@Composable
fun rememberKeepPlaceCardState(settings: SettingsStore, eligible: Boolean, say: (String) -> Unit): KeepPlaceCardState {
    val state = remember(settings) { KeepPlaceCardState(settings, say) }
    val pending by settings.keepPlaceCardPending.collectAsState(initial = false)
    val found by remember(settings) { settings.keepPlaceFound }.collectAsState(initial = null)
    val chosen by remember(settings) { settings.addedChats }.collectAsState(initial = null)
    // Once asked to stay for this visit it stays, though the stored flag turns false at once.
    LaunchedEffect(pending, eligible) { if (pending && eligible) state.keep = true }
    LaunchedEffect(found) { state.take(found) }
    LaunchedEffect(chosen) { state.allChats = chosen?.ids == null }
    LaunchedEffect(settings, pending && eligible) {
        if (!pending || !eligible) return@LaunchedEffect
        delay(KEEP_PLACE_LOOK_AFTER_MS)
        val _ = runCatchingCancellable { lookForSync(settings) }.logFailure("KeepPlaceCardState", "lookForSync")
    }
    return state
}
