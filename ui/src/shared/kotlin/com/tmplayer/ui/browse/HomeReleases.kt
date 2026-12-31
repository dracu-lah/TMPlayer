package com.tmplayer.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.tmplayer.data.AddedChats
import com.tmplayer.data.ChatGate
import com.tmplayer.data.HintIds
import com.tmplayer.data.HomeRow
import com.tmplayer.data.LibraryIndex
import com.tmplayer.data.ProgressKeys
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.VideoCorrections
import com.tmplayer.data.WatchedRecord
import com.tmplayer.platform.nowMillis
import kotlinx.coroutines.delay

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
    var due by remember(model) { mutableStateOf(model.releasesKey != null) }
    LaunchedEffect(model, on) {
        if (!on || due) return@LaunchedEffect
        delay(UNWATCHED_AFTER_MS)
        due = true
    }
    val key: List<Any?> = listOf(
        chatIds, done, allowed, added, removals, corrections, nowMillis() / DAY_MS,
        recent?.firstOrNull()?.date, loaded.size,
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
