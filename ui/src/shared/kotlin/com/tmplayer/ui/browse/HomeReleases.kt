package com.tmplayer.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import com.tmplayer.data.AddedChats
import com.tmplayer.data.ChatGate
import com.tmplayer.data.DeviceMemory
import com.tmplayer.data.HintIds
import com.tmplayer.data.HomeRow
import com.tmplayer.data.LibraryIndex
import com.tmplayer.data.ProgressKeys
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.ResumeSync
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.VideoCorrections
import com.tmplayer.data.WatchedRecord
import com.tmplayer.online.EpisodeDates
import com.tmplayer.online.HomeInput
import com.tmplayer.online.HomeRest
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.platform.monotonicMillis
import com.tmplayer.platform.nowMillis
import com.tmplayer.ui.theme.Motion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val DAY_MS = 86_400_000L

/**
 * Set by Home while the remote, a finger or a scroll is on New releases or Recently added: their
 * cards are not swapped under it, the answer waits for the next visit ([HomeViewModel.offerReleases]).
 */
object HomeReleasesHold {
    @Volatile var held = false
}

/**
 * The New releases row's cards from the library on the device, or null while it has not answered.
 * Nothing is read while the row is off, nor in Home's first three seconds, so the row takes no part
 * in the start. Read again after watching, a new upload, a lock or a change of chats.
 */
@Composable
internal fun rememberReleases(
    model: HomeViewModel,
    on: Boolean,
    continueWatching: List<ResumeRecord>,
    watched: Collection<WatchedRecord>,
): List<ShelfEntry>? {
    val allowed by ChatGate.allowed.collectAsState()
    val added by AddedChats.ids.collectAsState()
    val removals by LibraryIndex.removals.collectAsState()
    val corrections by VideoCorrections.state.collectAsState()
    val built by model.builtRows.collectAsState()
    val recent by model.recent.collectAsState()
    val loaded by model.loaded.collectAsState()
    val items by model.releases.collectAsState()
    // The chats Recently added reads, as the rows on screen say them.
    val chatIds = remember(built) {
        built.firstNotNullOfOrNull { (it as? HomeRow.Recent)?.chatIds?.ifEmpty { null } }
            ?: built.firstNotNullOfOrNull { (it as? HomeRow.Releases)?.chatIds }.orEmpty()
    }
    val done = remember(continueWatching, watched) {
        continueWatching.mapTo(HashSet()) { ProgressKeys.of(it.chatId, it.messageId) }
            .also { keys -> watched.forEach { keys.add(ProgressKeys.of(it.chatId, it.messageId)) } }
    }
    // Counted up when episode dates were learnt, so the cards are read again.
    var learnt by remember(model) { mutableStateOf(0) }
    AskEpisodeDates(model, on, chatIds, recent?.firstOrNull()?.date) { learnt++ }
    var due by remember(model) { mutableStateOf(model.releasesKey != null) }
    LaunchedEffect(model, on) {
        if (!on || due) return@LaunchedEffect
        delay(UNWATCHED_AFTER_MS)
        due = true
    }
    val key: List<Any?> = listOf(
        chatIds, done, allowed, added, removals, corrections, nowMillis() / DAY_MS,
        recent?.firstOrNull()?.date, loaded.size, learnt,
    )
    LaunchedEffect(model, on, due, key, model.rowsSettled) {
        if (!on || !due || model.releasesKey == key) return@LaunchedEffect
        if (chatIds.isEmpty()) {
            // No chat to read, once Home knows: that is its answer.
            if (model.rowsSettled) model.noteReleasesRead()
            return@LaunchedEffect
        }
        val cards = LibraryIndex.releases(chatIds.toSet(), done, model.currentMinBytes, model.currentMaxBytes).map { it.entry }
        model.releasesKey = key
        model.offerReleases(cards)
    }
    // A Home that is built again on every visit (the desktop) takes what waited as it is left.
    androidx.compose.runtime.DisposableEffect(model) { onDispose { model.takeReleases() } }
    return items
}

/**
 * While Home rests with the row on, learns when the new uploads' episodes aired, one request at a
 * time ([OnlineMetadata.askEpisodeDates], which holds the day's limit). Never while something plays,
 * on a metered line or with Posters and details off; nothing where no platform watches the keys.
 */
@Composable
private fun AskEpisodeDates(model: HomeViewModel, on: Boolean, chatIds: List<Long>, newest: Int?, onLearnt: () -> Unit) {
    val online = OnlineMetadata.current ?: return
    val enabled = online.settings.collectAsState().value.enabled
    val learnt by rememberUpdatedState(onLearnt)
    LaunchedEffect(model, on, enabled, chatIds, newest) {
        if (!on || !enabled || chatIds.isEmpty() || !HomeInput.watched) return@LaunchedEffect
        val rest = HomeRest(monotonicMillis())
        fun due() = rest.due(monotonicMillis(), model.shown, HomeInput.playing(), ResumeSync.onMeteredLine(), HomeInput.lastMs)
        while (true) {
            delay(EpisodeDates.TICK_MS)
            if (!due()) continue
            val weak = Motion.television && (Motion.lowEnd || DeviceMemory.lowEnd)
            val outcome = runCatchingCancellable {
                withContext(Dispatchers.IO) {
                    val shows = LibraryIndex.recentShows(chatIds.toSet(), EpisodeDates.RECENT_DAYS)
                    online.askEpisodeDates(shows, weak, mayAsk = ::due)
                }
            }.getOrDefault(EpisodeDates.Outcome.Nothing)
            rest.restart(monotonicMillis())
            when (outcome) {
                EpisodeDates.Outcome.Learnt -> learnt()
                // A key or a video got in the way: the next rest asks again.
                EpisodeDates.Outcome.Later -> Unit
                EpisodeDates.Outcome.Nothing, EpisodeDates.Outcome.Spent -> return@LaunchedEffect
            }
        }
    }
}

/** Whether this start shows the "New row" line; null until it has been asked. One start counts once. */
object ReleasesNote {
    var thisStart: Boolean? = null
}

/**
 * Whether New releases' heading says the row is new: to a viewer who never arranged Home nor said
 * anything about the row, on the first [HintIds.RELEASES_ROW_STARTS] starts that show it.
 */
@Composable
fun rememberReleasesNote(settings: SettingsStore, rowShown: Boolean): Boolean {
    val layout by remember(settings) { settings.homeLayout }.collectAsState(initial = null)
    val due = rowShown && layout?.let { it.releases == null && it.order.isEmpty() && !it.unread } == true
    var show by remember { mutableStateOf(ReleasesNote.thisStart == true) }
    LaunchedEffect(settings, due) {
        if (!due) return@LaunchedEffect
        show = ReleasesNote.thisStart ?: (settings.hintCount(HintIds.RELEASES_ROW) < HintIds.RELEASES_ROW_STARTS).also {
            ReleasesNote.thisStart = it
            if (it) settings.bumpHint(HintIds.RELEASES_ROW)
        }
    }
    return due && show
}
