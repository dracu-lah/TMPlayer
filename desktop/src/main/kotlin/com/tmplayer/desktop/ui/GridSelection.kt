package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Accounts
import com.tmplayer.data.CacheShelf
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.MediaItem
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.OwnedSessions
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.Series
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.Td
import com.tmplayer.data.heldIds
import com.tmplayer.data.logFailure
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.desktop.DesktopPaths
import com.tmplayer.i18n.L
import com.tmplayer.ui.components.rememberToast
import com.tmplayer.ui.components.PressButton
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * The selection every list on the desktop shares (a chat's grid, History, Downloads): Ctrl+click (Cmd+click on macOS)
 * adds or takes away one, Shift+click takes in everything from the last one picked.
 *
 * Indices are the grid's, ids are [MediaItem.id]; the ids are what is kept, so a page loading
 * underneath does not change what was picked.
 */
@Stable
class GridSelection(
    /**
     * History's: every card can be ticked (a chat's grid leaves out a video its chat will not let
     * anyone keep), each tile shows its tick box on hover, and the mode can be on with none ticked.
     */
    val history: Boolean = false,
    /** The copies folded into the card at an index: a tick on one of them is a tick on the card. */
    private val copiesAt: (Int) -> List<String> = { emptyList() },
    private val idAt: (Int) -> String?,
) {
    var ids by mutableStateOf<Set<String>>(emptySet())
        private set
    private var anchor: Int? = null

    /** Select mode started from History's Select button, before anything is ticked. */
    private var started by mutableStateOf(false)

    val active: Boolean get() = ids.isNotEmpty() || started

    /** History's Select: the mode on, nothing ticked yet; a click then ticks rather than opens. */
    fun start() {
        started = true
    }

    fun isSelected(id: String) = id in ids

    /** Whether [card] holds a ticked file, itself or a copy folded into it. */
    fun isTicked(card: MediaItem) = card.heldIds().any { it in ids }

    /** The ticked files on the card at [index]. */
    private fun heldAt(index: Int, id: String): Set<String> = (copiesAt(index) + id).filterTo(HashSet()) { it in ids }

    /** Ctrl+click: one poster in or out. */
    fun toggle(index: Int) {
        val id = idAt(index) ?: return
        val held = heldAt(index, id)
        ids = if (held.isEmpty()) ids + id else ids - held
        anchor = index
    }

    /** Shift+click: everything between the last poster picked and this one, added. */
    fun extend(index: Int) {
        if (index < 0) return
        val from = anchor ?: return toggle(index)
        val range = if (from <= index) from..index else index..from
        ids = ids + range.mapNotNull(idAt)
        anchor = index
    }

    /** This row in or out, by its index (the page's own checkbox, a menu's Select). */
    fun pick(index: Int, on: Boolean) {
        if (index < 0) return
        val id = idAt(index) ?: return
        val held = heldAt(index, id)
        ids = if (!on) ids - held else if (held.isEmpty()) ids + id else ids
        anchor = index
    }

    /** Takes [gone] out of the selection: rows deleted or moved while work ran. */
    fun remove(gone: Set<String>) {
        if (ids.any { it in gone }) ids = ids - gone
    }

    fun selectAll(all: List<String>) {
        ids = all.toSet()
    }

    fun clear() {
        ids = emptySet()
        anchor = null
        started = false
    }

    /** Takes away ticks whose cards have left the page, so the count says what Remove would take. */
    fun keepOnly(present: Set<String>) {
        if (ids.any { it !in present }) ids = ids.filterTo(HashSet()) { it in present }
    }
}

/**
 * The ticked files among [cards] and [shows], each as itself, never another copy of it; a ticked
 * piece gives the split video that now holds it. Marking watched then marks all of a file's versions,
 * as on one card, and a download takes the file given here.
 */
internal fun tickedItems(cards: List<MediaItem>, ids: Set<String>, shows: Collection<Series> = emptyList()): List<MediaItem> {
    val inShows = shows.asSequence().flatMap { show ->
        show.episodes.asSequence().flatMap { sequenceOf(it.item) + it.copies } + show.packs.asSequence().map { it.item }
    }
    return (cards.asSequence() + inShows)
        .flatMap { sequenceOf(it) + it.versions }
        .flatMap { sequenceOf(it) + it.parts }
        .filter { file -> file.id in ids || file.pieces.any { it.id in ids } }
        .distinctBy { it.id }
        .toList()
}

/** Ctrl+A, or Cmd+A on a Mac: the chord every list answers with "pick everything". */
internal fun isSelectAllChord(event: KeyEvent): Boolean =
    event.type == KeyEventType.KeyDown && event.key == Key.A && !event.isAltPressed && !event.isShiftPressed &&
        (event.isCtrlPressed || event.isMetaPressed)

/** Delete, or Cmd+Backspace on a Mac (where the key marked Delete is Backspace): remove what is picked. */
internal fun isDeleteKey(event: KeyEvent): Boolean =
    event.type == KeyEventType.KeyDown && !event.isAltPressed && !event.isShiftPressed && !event.isCtrlPressed &&
        (event.key == Key.Delete && !event.isMetaPressed || event.key == Key.Backspace && event.isMetaPressed)

/**
 * Ctrl+Space (Cmd+Space is the system's, so Ctrl there too): one row in or out, the keyboard's way
 * of the Ctrl+click, as a list box does it (WAI-ARIA).
 */
internal fun isToggleChord(event: KeyEvent): Boolean =
    event.type == KeyEventType.KeyDown && event.key == Key.Spacebar && event.isCtrlPressed && !event.isAltPressed &&
        !event.isShiftPressed && !event.isMetaPressed

/**
 * Ctrl+A over a grid or list: [onSelectAll] is told, and the key is taken only when [hasRows] says
 * there is something to pick, so on an empty page it is left to whatever has focus. Read on the
 * way down, before a text field inside could take it.
 */
internal fun Modifier.selectAllKey(hasRows: () -> Boolean, onSelectAll: () -> Unit): Modifier =
    onPreviewKeyEvent { event ->
        if (!isSelectAllChord(event) || !hasRows()) return@onPreviewKeyEvent false
        onSelectAll()
        true
    }

/** The grid's selection, for the posters inside it; null where nothing can be picked. */
internal val LocalGridSelection = compositionLocalOf<GridSelection?> { null }

/**
 * The downloads index by [MediaItem.id], read once per grid rather than once per poster, so every
 * badge and menu says "Downloaded" from the same answer.
 */
internal val LocalDownloadIndex = staticCompositionLocalOf<Map<String, ResumeRecord>> { emptyMap() }

/** The bar over the grid while posters are picked: how many, Select all, Download selected, Clear. */
@Composable
internal fun SelectionBar(
    state: ShellState,
    selection: GridSelection,
    items: List<MediaItem>,
    chatTitle: String,
    index: Map<String, ResumeRecord>,
    modifier: Modifier = Modifier,
    /** The chat's archives, which cannot be picked: said with the cut videos that are picked whole. */
    archives: List<com.tmplayer.data.ArchiveFile> = emptyList(),
    /** The shows behind the cards, where a ticked episode may have gone ([tickedItems]). */
    shows: Collection<Series> = emptyList(),
) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    val toast = rememberToast()
    val undoToast = com.tmplayer.ui.components.rememberActionToast()
    // Mark as watched (true) or unwatched (false) for the ticked posters, waiting for its one confirm (GitHub 59).
    var markAsk by remember { mutableStateOf<Boolean?>(null) }
    val mixNote = remember(items, archives) { com.tmplayer.data.SelectionMix.of(items, archives).note }
    markAsk?.let { watched ->
        val chosen = tickedItems(items, selection.ids, shows)
        if (chosen.isEmpty()) markAsk = null else ConfirmDialog(
            title = if (watched) s.gridMarkManyWatchedTitle(chosen.size) else s.gridMarkManyUnwatchedTitle(chosen.size),
            message = if (watched) s.gridMarkManyWatchedMessage else s.gridMarkManyUnwatchedMessage,
            confirmLabel = if (watched) s.gridMarkWatched else s.gridMarkUnwatched,
            destructive = false,
            onConfirm = {
                markAsk = null
                selection.clear()
                val title = chatTitle.ifBlank { chosen.firstOrNull()?.let { state.chatTitleOf(it.chatId) }.orEmpty() }
                if (watched) {
                    runHistoryEdit(scope, state, undoToast, toast, { n -> s.mainMarkedManyWatched(n) }, s.browseUndo) { st, w ->
                        com.tmplayer.data.HistoryEdits.markManyWatched(st, w, chosen, title)
                    }
                } else {
                    com.tmplayer.platform.Background.scope.launch {
                        runCatchingCancellable { com.tmplayer.data.HistoryEdits.markManyUnwatched(state.watched, chosen) }
                            .onFailure { toast(com.tmplayer.data.Failures.humanise(it)) }
                    }
                }
            },
            onDismiss = { markAsk = null },
        )
    }
    Surface(shape = MaterialTheme.shapes.large, color = Tone.surfaceHigh, tonalElevation = 6.dp, modifier = modifier) {
      Column(Modifier.widthIn(max = 640.dp)) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val count = tickedItems(items, selection.ids, shows).size
            Text(s.browseSelectedCount(count), style = MaterialTheme.typography.titleSmall)
            TextButton(onClick = { selection.selectAll(items.filter { it.canBeSaved }.map { it.id }) }) { Text(s.browseSelectAll) }
            TextButton(onClick = { selection.clear() }) { Text(s.commonClear) }
            TextButton(onClick = { markAsk = true }, enabled = count > 0) { Text(s.gridMarkWatched) }
            TextButton(onClick = { markAsk = false }, enabled = count > 0) { Text(s.gridMarkUnwatched) }
            PressButton(onClick = {
                val chosen = tickedItems(items, selection.ids, shows)
                selection.clear()
                scope.launch {
                    val title = chatTitle.ifBlank { chosen.firstOrNull()?.let { state.chatTitleOf(it.chatId) }.orEmpty() }
                    downloadSelected(state.downloads, state.settings, chosen, title, index)?.let { toast(it) }
                }
            }) { Text(s.browseDownloadSelected) }
        }
        if (mixNote != null) {
            com.tmplayer.ui.components.DismissibleNote(
                com.tmplayer.data.CardIds.NOTE_SELECTION_MIX,
                mixNote,
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            )
        }
      }
    }
}

/**
 * A download refused for room still needs room for all of it, whatever the mode. When Low storage
 * mode is off and the first refused video would stream in it, the viewer is asked whether to switch
 * and watch it instead; every time, beside the refusal toast.
 */
private suspend fun offerLowStorage(
    settings: SettingsStore,
    wanted: List<MediaItem>,
    candidates: List<CacheShelf.Candidate>,
    batch: CacheShelf.Batch,
) {
    if (runCatchingCancellable { settings.lowStorageModeNow() }.getOrDefault(true)) return
    val refused = candidates.indices.firstOrNull { it !in batch.fits && it !in batch.alreadyHere } ?: return
    val candidate = candidates[refused]
    val plan = CacheShelf.plan(
        targetFileId = candidate.fileId,
        targetSizeBytes = candidate.sizeBytes,
        targetPartialBytes = candidate.partialBytes,
        alreadyCached = false,
        cached = emptyList(),
        freeBytes = DesktopPaths.disk().freeBytes,
        streaming = true,
    )
    if ((plan as? CacheShelf.Plan.NotEnoughSpace)?.fitsInLowStorage == true) LowStorageQuestion.offer(wanted[refused])
}

/**
 * Queues every picked video that will fit, over [CacheShelf.planBatch]: one already downloaded or
 * coming down is skipped, one whole in the cache is moved rather than fetched and costs nothing,
 * and the rest are planned against the cache drive's free space with the cached videos nobody
 * picked offered as room. Returns the sentence for the toast, or null when the profile that asked
 * is gone.
 */
internal suspend fun downloadSelected(
    runner: DownloadRunner,
    settings: SettingsStore,
    chosen: List<MediaItem>,
    chatTitle: String,
    index: Map<String, ResumeRecord>,
): String? {
    val owner = Accounts.stamp
    val active = OfflineDownloads.active.value
    val wanted = chosen.filter { item -> item.canBeSaved && item.id !in index && active[item.fileId]?.busy != true }
    if (wanted.isEmpty()) return L.browseAlreadyDownloaded
    val candidates = wanted.map { item ->
        CacheShelf.Candidate(
            fileId = item.fileId,
            sizeBytes = item.sizeBytes,
            partialBytes = runCatchingCancellable { Td.localDownloadedBytes(item.fileId) }.getOrDefault(0L),
            alreadyHere = item.onDevice,
        )
    }
    val records = runCatchingCancellable { settings.cachedVideosNow() }.getOrDefault(emptyList())
    // The plan deletes by these ids, so only proven ones are offered to it.
    // All asked at once: offline each question runs to its time limit, and one after another adds them up.
    val owners = coroutineScope {
        records.map { record ->
            async {
                runCatchingCancellable { Td.provenFileId(record.chatId, record.messageId, record.fileId, record.sizeBytes) }
                    .getOrNull()?.let { it to record }
            }
        }.awaitAll().filterNotNull().toMap()
    }
    // The wait can outlast the profile: its videos are neither deleted nor queued for another.
    if (!OwnedSessions.mayAct(owner)) return null
    val held = owners.map { (id, record) ->
        CacheShelf.Held(id, runCatchingCancellable { Td.localDownloadedBytes(id) }.getOrDefault(0L), record.updatedAt)
    }
    val batch = CacheShelf.planBatch(candidates, held, DesktopPaths.disk().freeBytes)
    for (id in batch.reclaimFileIds) {
        val _ = runCatchingCancellable { Td.deleteFile(id, "removed by the viewer") }.logFailure("GridSelection", "deleteFile")
        val _ = owners[id]?.let { runCatchingCancellable { settings.forgetCachedVideo(it.chatId, it.messageId) }.logFailure("GridSelection", "settings.forgetCachedVideo") }
    }
    val starting = (batch.alreadyHere + batch.fits).sorted().map { wanted[it] }
    starting.forEach { OfflineDownloads.start(runner, it, chatTitle) }
    if (batch.outOfSpace) offerLowStorage(settings, wanted, candidates, batch)
    val left = wanted.size - starting.size
    val queued = L.browseDownloadingVideos(starting.size)
    return when {
        starting.isEmpty() -> L.browseNoSpaceForAny
        left > 0 -> L.browseSomeDidNotFit(queued, left)
        else -> queued
    }
}
