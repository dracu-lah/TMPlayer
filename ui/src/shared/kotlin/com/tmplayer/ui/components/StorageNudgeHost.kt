package com.tmplayer.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.StorageChart
import com.tmplayer.data.StorageNudge
import com.tmplayer.data.runCatchingCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * What decides which storage popup comes, and what each answer writes (SM3). Pure of any window,
 * so a test drives it with a store and a stand-in measurement. The rules are [StorageNudge].
 */
object StorageNudgeFlow {

    sealed interface Popup {
        /** "Stream videos to save space?" for an install that never chose. */
        data class Migration(val laterOffered: Boolean) : Popup

        /** "Make room on this device?" once the copies pass the limit. */
        data class Size(val cacheBytes: Long, val freeBytes: Long, val switchOffered: Boolean) : Popup
    }

    /**
     * The popup due at [now], or null. The migration popup comes first; the size rule measures only
     * when its ladder could ask at all (a snoozed, used up or refused ladder costs no measuring),
     * starts the ladder over once the copies are back under the limit, and counts the ask when it
     * returns the popup. A measurement that is missing, or a device whose total is unknown, asks nothing.
     */
    suspend fun next(settings: SettingsStore, now: Long, measure: suspend () -> StorageChart.Figures?): Popup? {
        val state = settings.storageNudgeNow()
        if (StorageNudge.migrationDue(settings.lowStorageModeUnset(), state, now)) {
            return Popup.Migration(StorageNudge.laterOffered(state))
        }
        if (!StorageNudge.sizeMayAsk(state, now)) return null
        val figures = measure() ?: return null
        if (figures.deviceTotal <= 0L) return null
        val limit = StorageNudge.limitBytes(figures.deviceTotal)
        val cache = StorageNudge.cacheBytes(figures)
        settings.updateStorageNudge { StorageNudge.sizeMeasured(it, cache, limit) }
        if (!StorageNudge.sizeDue(cache, limit, settings.storageNudgeNow(), now)) return null
        settings.updateStorageNudge { StorageNudge.sizeAsked(it, now) }
        return Popup.Size(cache, figures.deviceFree, switchOffered = !settings.lowStorageModeNow())
    }

    /**
     * Stream, from either popup: the setting is written, the migration is done, and the answer
     * says whether the review is worth opening (not when the copies measure as nothing).
     */
    suspend fun saveSpace(settings: SettingsStore, measure: suspend () -> StorageChart.Figures?): Boolean {
        settings.setLowStorageMode(true)
        settings.updateStorageNudge { StorageNudge.migrationAnswered(it) }
        val figures = runCatching { measure() }.getOrNull() ?: return true
        return StorageNudge.cacheBytes(figures) > 0L
    }

    /** Download while playing: written as a stored answer, so it is never asked about again. */
    suspend fun keepVideo(settings: SettingsStore) {
        settings.setLowStorageMode(false)
        settings.updateStorageNudge { StorageNudge.migrationAnswered(it) }
    }

    /** Ask me later, Back or a tap outside on the migration popup. Never changes the setting. */
    suspend fun later(settings: SettingsStore, now: Long) {
        settings.updateStorageNudge { StorageNudge.migrationLater(it, now) }
    }

    /** Don't ask again on the size popup. */
    suspend fun never(settings: SettingsStore) {
        settings.updateStorageNudge { StorageNudge.sizeNever(it) }
    }
}

/** What lasts for one run of the app: a storage popup comes at most once, whatever else changes. */
object StorageNudgeSession {
    @Volatile
    var shown: Boolean = false

    /** True while a storage popup is on screen, for the other windows that wait for it. */
    var up by mutableStateOf(false)
}

/**
 * Draws the storage popups where the platform says they may come ([quiet]: nothing else is up, no
 * player, lock or first use question; see [StorageNudge.mayAsk]). It decides once the app has settled,
 * on start and again when [refresh] changes (a download finished), and shows at most one popup per
 * run. A popup that is up while [quiet] turns false goes away without an answer and the next
 * start asks again. [onOpenReview] opens the Free up space review, already ticked as the review
 * ticks it (copies yes, kept downloads never).
 */
@Composable
fun StorageNudgeHost(
    settings: SettingsStore,
    quiet: Boolean,
    refresh: Any?,
    now: () -> Long,
    measure: suspend () -> StorageChart.Figures?,
    onOpenReview: () -> Unit,
) {
    var popup by remember { mutableStateOf<StorageNudgeFlow.Popup?>(null) }
    val scope = rememberCoroutineScope()
    val clock by rememberUpdatedState(now)
    val measuring by rememberUpdatedState(measure)
    val review by rememberUpdatedState(onOpenReview)
    val quietNow by rememberUpdatedState(quiet)
    val visible = popup != null && quiet
    LaunchedEffect(visible) { StorageNudgeSession.up = visible }
    LaunchedEffect(quiet, refresh) {
        if (!quiet || popup != null || StorageNudgeSession.shown) return@LaunchedEffect
        delay(SETTLE_MS)
        val next = runCatchingCancellable { StorageNudgeFlow.next(settings, clock(), measuring) }.getOrNull() ?: return@LaunchedEffect
        StorageNudgeSession.shown = true
        // Up at once, not a frame later: another window deciding in this very moment must see it.
        StorageNudgeSession.up = quietNow
        popup = next
    }
    if (!quiet) return
    fun answer(work: suspend () -> Unit) {
        popup = null
        scope.launch { runCatching { work() } }
    }
    when (val shown = popup) {
        null -> Unit
        is StorageNudgeFlow.Popup.Migration -> StorageModePopup(
            laterOffered = shown.laterOffered,
            onSaveSpace = { answer { if (StorageNudgeFlow.saveSpace(settings, measuring)) review() } },
            onKeepVideo = { answer { StorageNudgeFlow.keepVideo(settings) } },
            onLater = { answer { StorageNudgeFlow.later(settings, clock()) } },
        )
        is StorageNudgeFlow.Popup.Size -> StorageSizePopup(
            cacheBytes = shown.cacheBytes,
            freeBytes = shown.freeBytes,
            switchOffered = shown.switchOffered,
            onCleanUp = { answer { review() } },
            onSwitch = { answer { settings.setLowStorageMode(true); review() } },
            onNotNow = { popup = null },
            onNever = { answer { StorageNudgeFlow.never(settings) } },
        )
    }
}

/** How long the app is quiet before a popup is decided: after the first paint and the other windows' own delays. */
private const val SETTLE_MS = 6_000L
