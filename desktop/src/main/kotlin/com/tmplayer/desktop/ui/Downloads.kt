package com.tmplayer.desktop.ui

import androidx.compose.foundation.lazy.itemsIndexed
import com.tmplayer.data.logFailure
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.ui.components.ButtonGlyph
import com.tmplayer.ui.components.GroupPlace
import com.tmplayer.ui.components.ToastKind
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Surface
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed as pointerMeta
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.unit.Dp
import com.tmplayer.data.MediaItem
import com.tmplayer.ui.components.groupPlaces
import com.tmplayer.ui.components.groupedCard
import com.tmplayer.ui.components.groupedCardShape
import com.tmplayer.ui.components.rememberCover
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Focus
import com.tmplayer.ui.theme.GroupGap
import com.tmplayer.ui.theme.Tabular
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tmplayer.data.ContentProtection
import com.tmplayer.data.LocalFileAvailability
import com.tmplayer.data.MediaMapper
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.Td
import com.tmplayer.desktop.DesktopPaths
import com.tmplayer.desktop.DesktopSettings
import com.tmplayer.desktop.DesktopFolderExport
import com.tmplayer.desktop.DownloadIndex
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import com.tmplayer.desktop.os.OpenExternal
import com.tmplayer.i18n.L
import com.tmplayer.player.StreamStats
import com.tmplayer.ui.components.ScrollToTop
import com.tmplayer.ui.components.FastScroller
import com.tmplayer.ui.components.rememberToast
import com.tmplayer.ui.components.PressOutlinedButton
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.nav.BackHandler
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.launch
import java.io.File

/**
 * Downloads, as one page (B6), read top to bottom (user, 2026-10-22): what TMPlayer uses and what
 * is free, with the one Free up space, whose review is the only place anything here is cleared in
 * bulk; what is coming down (the shared [OfflineDownloads] queue, shown only while there is one);
 * what is kept in the Downloads folder (the index, a show's episodes grouped under it), with its
 * order; the files found in the folder that the index does not name, to keep or delete; and,
 * folded away at the foot, what playing left in the cache, each with a Save to Downloads.
 *
 * A row plays on a click; its other actions are behind its More button and a right click, the
 * same list. Kept rows can be picked with the tick on their poster for Save to folder or Delete on
 * several; once one is picked a click picks rather than plays. Remove after watching is a setting,
 * in Settings' Storage.
 */
/** The "Remove after watching" switch's words, which Settings' Storage shows. */
internal val REMOVE_AFTER_WATCHING: String get() = L.downloadsRemoveAfterWatching
internal val REMOVE_AFTER_WATCHING_DETAIL: String get() = L.downloadsRemoveAfterWatchingDetail

@Composable
fun DownloadsPage(state: ShellState, downloadsDir: File = DesktopPaths.profileDownloadsDir) {
    val s = LocalStrings.current
    val everyActive by OfflineDownloads.active.collectAsState()
    // Under the kids lock: nothing still arriving from a chat it leaves out, and no unlisted file,
    // which has no chat to ask about.
    val kids by com.tmplayer.data.ChatGate.allowed.collectAsState()
    val active = remember(everyActive, kids) { everyActive.filterValues { com.tmplayer.data.KidsLock.allows(kids, it.request.chatId) } }
    val sources = rememberDownloadSources(state)
    val history = sources.history
    val cached = sources.cached
    val autoSavedNote = com.tmplayer.ui.components.rememberNoteDismissal(com.tmplayer.data.CardIds.NOTE_AUTO_SAVED)
    val legacy = sources.legacy
    val cachedBytes = sources.cachedBytes
    val everyUnlisted by DownloadIndex.unlisted.collectAsState()
    val unlisted = if (kids == null) everyUnlisted else emptyList()
    val desktop by state.extras.prefs.state.collectAsState()
    val scope = rememberCoroutineScope()
    val toast = rememberToast()
    val queue = active.values.sortedBy { it.order }

    // The kept rows as the page lists them, for the selection's indices (set where the shelf is).
    val rowOrderRef = remember { arrayOf(emptyList<String>()) }
    // The same selection the grids use: Ctrl+click, Shift+click's range, Ctrl+A, Esc.
    val selection = remember { GridSelection { rowOrderRef[0].getOrNull(it) } }
    // A deleted row hands the keyboard to the one after it, else the one before.
    val rowHandoff = remember { RowFocusHandoff() }
    val picked = selection.ids
    var confirm by remember { mutableStateOf<List<ResumeRecord>?>(null) }
    // The other prompts on this page: a stray file to delete.
    var confirmUnlisted by remember { mutableStateOf<File?>(null) }
    // The storage card's figures, and Free up space: its review, a run under way, the line it left.
    var figures by remember { mutableStateOf<StorageFigures?>(null) }
    var refresh by remember { mutableStateOf(0) }
    LaunchedEffect(refresh, history.size, cached.size) { figures = runCatchingCancellable { measureStorage(state) }.getOrNull() }
    // Up at once when the player sent the viewer here for room ("Not enough space").
    var freeingUp by remember { mutableStateOf(state.downloadsFreeUp) }
    // Asked for room: the device counts as short, so Low storage mode is offered while it is off.
    val askedForRoom = remember { state.downloadsFreeUp }
    LaunchedEffect(Unit) { state.downloadsFreeUp = false }
    var freeUpBusy by remember { mutableStateOf(false) }
    // The downloads that stopped part way or are still arriving, with what each holds here.
    val unfinished = queue.filter { it.downloadedBytes > 0 }
    // One list (R2): the downloads and what playing left behind ("Auto-saved"), together.
    val everything = remember(history, cached) { history + cached }
    val cachedKeys = remember(cached) { cached.mapTo(HashSet()) { it.key } }
    BackHandler(enabled = picked.isNotEmpty()) { selection.clear() }

    // Save to folder: the question, the progress and the result live in DesktopFolderExport, so
    // a batch keeps going while the viewer is on another page and is drawn again on return.
    val folder by DesktopFolderExport.state.collectAsState()
    var removeAfterSaving by remember { mutableStateOf(false) }
    val pickedRecords = remember(picked, history) { history.filter { it.key in picked } }
    val pickedBytes = pickedRecords.sumOf { it.sizeBytes }
    var lastFolderFree by remember { mutableStateOf<Pair<String, Long>?>(null) }
    LaunchedEffect(picked.isNotEmpty(), folder.outcome) {
        if (picked.isNotEmpty()) {
            lastFolderFree = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { DesktopFolderExport.lastFolderFree() }
        }
    }
    val selectAll = { selection.selectAll(history.map { it.key }) }
    // A download that went (deleted, moved, its record gone) leaves the selection at once.
    LaunchedEffect(history) { selection.keepOnly(history.mapTo(HashSet()) { it.key }) }

    val reviewSections = freeUpSections(sources, unfinished, figures?.picturesBytes ?: 0L)

    /** Free up space on what the review ticked ([runFreeUp]); once started it runs to the end even if the page goes. */
    fun freeUp(picks: com.tmplayer.data.FreeUpReview.Picks) {
        if (freeUpBusy) return
        val sections = reviewSections
        val records = history
        val recents = cached
        freeingUp = false
        freeUpBusy = true
        scope.launch {
            val outcome = runFreeUp(state, picks, sections, records, recents)
            // A download that went leaves the selection too.
            selection.remove(com.tmplayer.data.FreeUpReview.downloadsPicked(picks, sections).map { it.key }.toSet())
            refresh++
            freeUpBusy = false
            // A toast, not a line inside the card.
            toast(com.tmplayer.ui.components.freeUpResult(outcome))
        }
    }

    /**
     * Save to folder for one download or the selection: the OS's folder dialog, then the
     * confirmation with the sizes and the room there, the copy with its progress, and the result.
     */
    fun saveToFolder(records: List<ResumeRecord>) {
        if (records.isEmpty()) return
        if (DesktopFolderExport.busy) {
            toast(s.downloadsSaveToFolderBusy)
            return
        }
        scope.launch {
            if (records.size == 1 && !Td.maySave(records[0].chatId, records[0].messageId)) {
                toast(ContentProtection.NOT_SAVABLE)
                return@launch
            }
            val start = DesktopFolderExport.lastDir ?: downloadsDir.parentFile
            val dir = com.tmplayer.desktop.os.FolderPicker.pick(s.downloadsSaveToFolderPick, start) ?: return@launch
            // Asked again now: the list can have changed while the dialog was up.
            val now = state.settings.downloadsNow().map { it.chatId to it.messageId }.toSet()
            val candidates = records.filter { (it.chatId to it.messageId) in now }.map { record ->
                val file = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    when (DownloadIndex.state(record)) {
                        DownloadIndex.FileState.Present -> record.localPath?.let(::File)
                        DownloadIndex.FileState.Missing -> null
                        DownloadIndex.FileState.Legacy ->
                            if (DownloadIndex.legacyAvailability(record) == LocalFileAvailability.Complete) {
                                runCatchingCancellable { Td.localFilePath(DownloadIndex.provenOrNone(record)) }
                                    .getOrNull()?.let(::File)
                            } else {
                                null
                            }
                    }
                }
                DesktopFolderExport.Candidate(record, com.tmplayer.data.VideoCorrections.titleFor(record.chatId, record.messageId, record.title), file)
            }
            if (candidates.isEmpty()) return@launch
            DesktopFolderExport.prepare(dir, candidates)
        }
    }
    // The episodes of one show together in watching order, other videos newest first.
    // The page's order, remembered once: newest, by name, or the largest first, to make room.
    val downloadsSort by state.settings.downloadsSort.collectAsState(initial = com.tmplayer.data.DownloadShelf.Sort.Newest)
    val shelf = remember(everything, downloadsSort) {
        com.tmplayer.data.DownloadShelf.arrange(everything, { it.toMediaItem() }, { it.key }, { it.updatedAt }, sort = downloadsSort)
    }
    val list = rememberLazyListState()

    Column(
        Modifier.fillMaxSize()
            .selectAllChord(enabled = history.isNotEmpty(), onSelectAll = selectAll)
            // Delete takes the ticked rows through the same question as the button (WP-51); with
            // nothing ticked, or the question already up, the key is left alone.
            .deleteKey(enabled = picked.isNotEmpty() && confirm == null) { confirm = history.filter { it.key in picked } },
    ) {
        PageHeader(
            s.navDownloads,
            if (picked.isEmpty()) {
                s.downloadsKeptIn(com.tmplayer.desktop.os.LongPaths.shown(downloadsDir))
            } else {
                // The running total, and a warning when the folder saved to last has less room.
                val warning = lastFolderFree?.takeIf { pickedBytes > it.second }?.let { (name, free) ->
                    s.downloadsSaveToFolderOverLast(free = MediaMapper.formatSize(free), folder = name)
                }
                listOfNotNull(s.downloadsSelected(count = picked.size), MediaMapper.formatSize(pickedBytes), warning).joinToString("  ·  ")
            },
            actions = {
                if (picked.isNotEmpty()) {
                    TextButton(onClick = { selection.clear() }) { Text(s.commonClearSelection) }
                    TextButton(onClick = selectAll, enabled = picked.size < history.size) { Text(s.downloadsSelectAll) }
                    PressOutlinedButton(onClick = { saveToFolder(pickedRecords) }) {
                        Icon(TmIcons.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(s.downloadsSaveToFolder)
                    }
                    PressOutlinedButton(onClick = { confirm = history.filter { it.key in picked } }) {
                        ButtonGlyph(TmIcons.Delete, tint = Tone.danger)
                        Text(s.downloadsDeleteSelected(picked.size), color = Tone.danger)
                    }
                }
                // Open folder and Select all sit on the Downloaded heading instead, on the list's
                // own edge: up here they stood at the window's edge, far past a capped list.
            },
        )
        // Download again on a row whose file went (HX21): the message as it is now, so a gone one
        // says so and an unanswered one says Telegram could not be reached, rather than queueing a
        // fetch of a stale id that fails a minute later. The row stays until the new file lands.
        suspend fun downloadAgain(record: ResumeRecord) {
            when (val lookup = Td.lookupMedia(record.chatId, record.messageId)) {
                is com.tmplayer.data.MessageLookup.Found ->
                    if (!lookup.item.canBeSaved) {
                        toast(ContentProtection.NOT_SAVABLE)
                    } else {
                        OfflineDownloads.start(state.downloads, lookup.item, record.chatTitle)
                    }
                is com.tmplayer.data.MessageLookup.Gone -> toast(com.tmplayer.data.GoneVideos.openMessage(lookup.reason))
                com.tmplayer.data.MessageLookup.Unreachable -> toast(s.errorsOffline)
            }
        }
        val watchedNow by state.watched.watched.collectAsState(initial = emptyMap())
        val playRandom: (() -> Unit)? = history.filter { DownloadIndex.state(it) != DownloadIndex.FileState.Missing }
            .takeIf { it.isNotEmpty() }?.let { playable ->
                {
                    com.tmplayer.data.PlayRandom.next(
                        scope = com.tmplayer.data.PlayRandom.DOWNLOADS_SCOPE,
                        items = playable,
                        id = { it.key },
                        watched = { com.tmplayer.data.SettingsStore.progressKey(it.chatId, it.messageId) in watchedNow },
                    )?.let { record ->
                        state.noteChatTitle(record.chatId, record.chatTitle)
                        state.openPlayer(record.toMediaItem(), startFromBeginning = false)
                    }
                }
            }
        val rowOrder = shelf.flatMap { entry ->
            when (entry) {
                is com.tmplayer.data.DownloadShelf.Entry.Single -> listOf(entry.row.key)
                is com.tmplayer.data.DownloadShelf.Entry.Show -> entry.episodes.map { it.key }
            }
        }
        rowOrderRef[0] = rowOrder
        LaunchedEffect(rowOrder) { rowHandoff.rowsChanged(rowOrder) }
        val keptRow: @Composable (ResumeRecord, GroupPlace?) -> Unit = { record, place ->
            KeptRow(
                record = record,
                place = place,
                fileState = DownloadIndex.state(record),
                legacy = legacy[record.key],
                picked = record.key in picked,
                picking = picked.isNotEmpty(),
                onPick = { on -> selection.pick(rowOrder.indexOf(record.key), on) },
                onPickRange = { selection.extend(rowOrder.indexOf(record.key)) },
                rowModifier = Modifier.handoffRow(rowHandoff, record.key),
                onPlay = {
                    state.noteChatTitle(record.chatId, record.chatTitle)
                    state.openPlayer(record.toMediaItem(), startFromBeginning = false)
                },
                onShowInFolder = {
                    scope.launch {
                        val file = record.localPath?.let(::File)
                            ?: runCatchingCancellable { Td.localFilePath(DownloadIndex.provenOrNone(record)) }
                                .getOrNull()?.let(::File)
                        if (file == null || !file.exists()) toast(s.downloadsFileGone) else OpenExternal.reveal(file)
                    }
                },
                onOpenElsewhere = { state.external.openWith(record.toMediaItem(), record.chatTitle) },
                onResume = {
                    scope.launch {
                        // Unproven, the stored id goes in: the queue asks again and moves nothing
                        // it cannot prove.
                        val id = DownloadIndex.provenOrNone(record).takeIf { it != 0 } ?: record.fileId
                        val item = record.toMediaItem().copy(fileId = id)
                        OfflineDownloads.start(state.downloads, item, record.chatTitle)
                    }
                },
                onRemove = { confirm = listOf(record) },
                onSaveToFolder = { saveToFolder(listOf(record)) },
                onDownloadAgain = { scope.launch { downloadAgain(record) } },
                folderGone = remember(record) { DownloadIndex.folderGone(record) },
            )
        }
        // Whatever the shelf lists: a download's row, or an auto-saved video's with Keep.
        val listRow: @Composable (ResumeRecord, GroupPlace?) -> Unit = { record, place ->
            if (record.key in cachedKeys) {
                CachedRow(
                    record = record,
                    place = place,
                    bytes = cachedBytes[record.key],
                    queued = active.values.any { it.request.chatId == record.chatId && it.request.messageId == record.messageId },
                    onPlay = {
                        state.noteChatTitle(record.chatId, record.chatTitle)
                        state.openPlayer(record.toMediaItem(), startFromBeginning = false)
                    },
                    onKeep = {
                        scope.launch {
                            // A cached record does not say whether its chat allows keeping a
                            // copy, so Telegram is asked before the file leaves the cache.
                            if (!Td.maySave(record.chatId, record.messageId)) {
                                toast(ContentProtection.NOT_SAVABLE)
                                return@launch
                            }
                            val id = DownloadIndex.provenOrNone(record).takeIf { it != 0 } ?: record.fileId
                            // Not said: the row moves up to Downloading.
                            OfflineDownloads.start(state.downloads, record.toMediaItem().copy(fileId = id), record.chatTitle)
                        }
                    },
                )
            } else {
                keptRow(record, place)
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val margin = pageMargin()
            val bottom = com.tmplayer.ui.components.LocalBottomChrome.current
            Box(Modifier.fillMaxSize().padding(start = margin - ROW_INSET)) {
                // Every item's words start [ROW_INSET] into the list, so the list itself starts
                // that much short of the page margin: the words line up under the heading, and
                // a row's hover fill reaches out past them as the settings rows' does.
                LazyColumn(
                    state = list,
                    contentPadding = PaddingValues(top = 8.dp, bottom = 8.dp + bottom),
                    modifier = Modifier
                        .padding(end = (margin - ROW_INSET).coerceAtLeast(0.dp))
                        // In the Settings and Downloads panel the list spans the panel, with the
                        // same margin on both sides: capped there it stopped short of the panel's
                        // right edge and left a wide empty strip by the scrollbar.
                        .widthIn(max = if (state.modalOpen) Dp.Unspecified else LIST_MAX + ROW_INSET * 2)
                        .fillMaxHeight()
                        .homeEndScrolls(list)
                        .remembersRemoteItem(),
                ) {
                    // What TMPlayer uses, what is free, and the one Free up space: first, so the
                    // page answers "where did my space go" before it lists anything.
                    item(key = "storage") {
                        Box(Modifier.padding(horizontal = ROW_INSET).widthIn(max = OVERVIEW_MAX)) {
                            StorageCard(
                                figures,
                                busy = freeUpBusy,
                            ) { if (!freeUpBusy) freeingUp = true }
                        }
                    }
                    // Only while something is on its way, with the one control for all of it.
                    if (queue.isNotEmpty()) {
                        item(key = "h-active") {
                            Section(queueHeading(queue)) {
                                if (queue.size > 1) {
                                    if (queue.any { it.busy && it.stage != OfflineDownloads.Stage.Moving }) {
                                        TextButton(onClick = { OfflineDownloads.pauseAll(state.downloads) }) { Text(s.downloadsPauseAll) }
                                    } else if (queue.any { !it.busy }) {
                                        TextButton(onClick = { OfflineDownloads.resumeAll(state.downloads) }) { Text(s.downloadsResumeAll) }
                                    }
                                }
                            }
                        }
                        items(queue, key = { "a${it.fileId}" }) { row -> ActiveRow(state, row, onFreeUp = { freeingUp = true }) }
                    }

                    item(key = "h-done") {
                        Section(if (everything.isEmpty()) s.downloadsOnThisComputer else s.downloadsOnThisComputerCount(everything.size)) {
                            if (picked.isEmpty()) {
                                TextButton(onClick = { OpenExternal.open(downloadsDir.apply { mkdirs() }) }) { Text(s.downloadsOpenFolder) }
                                // Starts a selection with everything in it, for Save to folder or
                                // Delete. Delete all went: this and Delete, or the review, say it.
                                if (history.isNotEmpty()) TextButton(onClick = selectAll) { Text(s.downloadsSelectAll) }
                                // One of the finished downloads, unwatched first, never the one that just played.
                                if (playRandom != null) TextButton(onClick = playRandom) { Text(s.gridPlayRandom) }
                            }
                        }
                    }
                    if (everything.size > 1) {
                        item(key = "t-sort") {
                            Box(Modifier.padding(vertical = 4.dp)) {
                                ChoiceChips(
                                    com.tmplayer.data.DownloadShelf.Sort.entries.map { sort ->
                                        Choice(
                                            sort.name,
                                            when (sort) {
                                                com.tmplayer.data.DownloadShelf.Sort.Newest -> s.downloadsSortNewest
                                                com.tmplayer.data.DownloadShelf.Sort.Name -> s.downloadsSortName
                                                com.tmplayer.data.DownloadShelf.Sort.Largest -> s.downloadsSortLargest
                                            },
                                            when (sort) {
                                                com.tmplayer.data.DownloadShelf.Sort.Newest -> TmIcons.Clock
                                                com.tmplayer.data.DownloadShelf.Sort.Name -> TmIcons.TextSize
                                                com.tmplayer.data.DownloadShelf.Sort.Largest -> TmIcons.Download
                                            },
                                            selected = sort == downloadsSort,
                                        ) { scope.launch { state.settings.setDownloadsSort(sort) } }
                                    },
                                    // The list already stands in from the page's edge: the
                                    // chips start where the headings' words do.
                                    inset = ROW_INSET,
                                )
                            }
                        }
                    }
                    if (everything.isEmpty()) {
                        item(key = "e-done") {
                            Empty(
                                s.downloadsEmptyDone(downloadsDir.path),
                                state.goToChatsLabel,
                                onAction = {
                                    state.goToChats()
                                },
                                // Download season is on a show's page, which Home opens.
                                secondLabel = s.downloadsEmptySeason,
                                onSecondAction = { state.go(Destination.Home) },
                            )
                        }
                    }
                    shelf.forEach { entry ->
                        when (entry) {
                            is com.tmplayer.data.DownloadShelf.Entry.Single -> {
                                item(key = "d${entry.key}") { listRow(entry.row, null) }
                            }
                            is com.tmplayer.data.DownloadShelf.Entry.Show -> {
                                item(key = "s${entry.key}") {
                                    ShowHeading(
                                        entry.title,
                                        listOf(
                                            if (entry.pieces) s.gridPartsCount(entry.episodes.size) else s.seriesEpisodesCount(entry.episodes.size),
                                            MediaMapper.formatSize(entry.episodes.sumOf { it.sizeBytes }),
                                        ).joinToString("  ·  "),
                                    )
                                }
                                // The episodes are one grouped card under their heading.
                                val places = groupPlaces(List(entry.episodes.size) { 0 })
                                itemsIndexed(entry.episodes, key = { _, it -> "d${it.key}" }) { at, record -> listRow(record, places[at]) }
                            }
                        }
                    }

                    // What "Auto-saved" means, once, under a list that has such a video in it: after the
                    // videos, so they start at the top.
                    if (cached.isNotEmpty() && autoSavedNote.shown) {
                        item(key = "t-auto-note") {
                            com.tmplayer.ui.components.DismissibleNote(
                                com.tmplayer.data.CardIds.NOTE_AUTO_SAVED,
                                s.downloadsAutoSavedNote,
                                Modifier.padding(horizontal = ROW_INSET, vertical = 4.dp),
                                dismissal = autoSavedNote,
                            )
                        }
                    }
                    // Download season is on a show's page, which Home opens: kept once there are downloads too.
                    if (everything.isNotEmpty()) {
                        item(key = "t-season-link") {
                            androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().padding(horizontal = ROW_INSET), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End) {
                                TextButton(onClick = { state.go(Destination.Home) }) { Text(s.downloadsEmptySeason) }
                            }
                        }
                    }
                    if (unlisted.isNotEmpty()) {
                        item(key = "h-unlisted") { Section(s.downloadsUnlisted) }
                        items(unlisted, key = { "u${it.path}" }) { file ->
                            UnlistedRow(
                                file = file,
                                onKeep = { scope.launch { DownloadIndex.keep(state.settings, file) } },
                                onDelete = { confirmUnlisted = file },
                            )
                        }
                    }
                }
                ScrollToTop(list)
                // The hold to scroll handle on a long list, the scrollbar on a short one.
                FastScroller(list) {
                    VerticalScrollbar(rememberScrollbarAdapter(list), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
            }
        }
    }

    // Opened from the low storage notification or Settings' Free up space: the review, already up.
    LaunchedEffect(state.downloadsOpenFreeUp) {
        if (!state.downloadsOpenFreeUp) return@LaunchedEffect
        state.downloadsOpenFreeUp = false
        freeingUp = true
    }

    if (freeingUp) {
        FreeUpReviewHost(
            state,
            sections = reviewSections,
            figures = figures,
            askedForRoom = askedForRoom,
            onFree = { picks -> freeUp(picks) },
            onDismiss = { freeingUp = false },
            withChart = true,
        )
    }

    confirmUnlisted?.let { file ->
        ConfirmDialog(
            title = s.confirmUnlistedTitle,
            message = s.confirmUnlistedMessage(file.name),
            detail = MediaMapper.formatSize(file.length()),
            confirmLabel = s.commonDelete,
            onDismiss = { confirmUnlisted = null },
            onConfirm = {
                confirmUnlisted = null
                scope.launch {
                    if (!DownloadIndex.discard(file)) toast(s.downloadsDeleteFailed(file.name), ToastKind.Error)
                }
            },
        )
    }

    folder.offer?.let { offer ->
        com.tmplayer.ui.components.FolderCopyConfirmDialog(
            plan = offer.plan,
            remove = removeAfterSaving,
            onRemove = { removeAfterSaving = it },
            onSave = { items ->
                if (!DesktopFolderExport.start(state.settings, offer, items, removeAfterSaving)) toast(s.downloadsSaveToFolderBusy)
                removeAfterSaving = false
            },
            onCancel = {
                DesktopFolderExport.dismissOffer()
                removeAfterSaving = false
            },
        )
    }
    if (folder.preparing) com.tmplayer.ui.components.FolderCopyPreparingDialog()
    folder.progress?.let { com.tmplayer.ui.components.FolderCopyProgressDialog(it, onCancel = { DesktopFolderExport.cancel() }) }
    folder.outcome?.takeIf { !it.clean }?.let {
        com.tmplayer.ui.components.FolderCopyResultDialog(it, onClose = { DesktopFolderExport.consume() })
    }
    // A whole run is a toast; the selection is left once anything was saved.
    LaunchedEffect(folder.outcome) {
        val outcome = folder.outcome ?: return@LaunchedEffect
        if (outcome.copied > 0) selection.clear()
        if (outcome.clean) {
            toast(outcome.headline + (if (outcome.moved > 0) ". " + s.downloadsSaveToFolderMoved(count = outcome.moved) else ""))
            DesktopFolderExport.consume()
        }
    }

    confirm?.let { doomed ->
        val one = doomed.size == 1
        val oneName = if (one) com.tmplayer.ui.browse.rememberVideoName(remember(doomed) { doomed.first().toMediaItem() }) else null
        ConfirmDialog(
            title = s.downloadsDeleteTitle(doomed.size),
            message = if (one) s.downloadsDeleteOneMessage(oneName ?: doomed.first().title) else s.downloadsDeleteManyMessage,
            detail = s.downloadsDeleteDetail,
            confirmLabel = s.commonDelete,
            onDismiss = { confirm = null },
            onConfirm = {
                confirm = null
                selection.remove(doomed.map { it.key }.toSet())
                scope.launch {
                    val locked = doomed.count { !DownloadIndex.delete(state.settings, it, byUser = true) }
                    if (locked > 0) toast(s.downloadsLocked(locked))
                }
            },
        )
    }
}
private val ResumeRecord.key: String get() = "$chatId:$messageId"

/**
 * What the Downloads page and Settings' Storage read to list and clear: the kept downloads and
 * the recently played videos the kids lock allows, with what TDLib says about each as it answers.
 */
internal class DownloadSources(
    val history: List<ResumeRecord>,
    /** Recently played, less the ones the index already names as downloads. */
    val cached: List<ResumeRecord>,
    /** A legacy download's file, as TDLib has it, by record key. */
    val legacy: Map<String, LocalFileAvailability>,
    /** What a recently played video holds on the disk, by record key. */
    val cachedBytes: Map<String, Long>,
    /** What a download holds on the disk, by record key ([DownloadIndex.bytesHeld]). */
    val keptBytes: Map<String, Long> = emptyMap(),
)

@Composable
internal fun rememberDownloadSources(state: ShellState): DownloadSources {
    // The kids lock (CP57) leaves out the chats it does not allow here too: a download from one
    // of them would otherwise be a way round it.
    val allowedChats by com.tmplayer.data.ChatGate.allowed.collectAsState()
    val allHistory by state.settings.downloadHistory.collectAsState(initial = emptyList())
    val allCached by state.settings.cachedVideos.collectAsState(initial = emptyList())
    val history = remember(allHistory, allowedChats) { com.tmplayer.data.KidsLock.records(allHistory, allowedChats) }
    val cachedRecords = remember(allCached, allowedChats) { com.tmplayer.data.KidsLock.records(allCached, allowedChats) }
    // The cached videos the index already names are downloads, whatever the cache's records say.
    val kept = remember(history) { history.map { it.chatId to it.messageId }.toSet() }
    val cached = remember(cachedRecords, kept) { cachedRecords.filter { (it.chatId to it.messageId) !in kept } }

    // Legacy rows ask TDLib where their file is; the answers arrive as they come.
    val legacy = remember { mutableStateMapOf<String, LocalFileAvailability>() }
    LaunchedEffect(history) {
        history.filter { it.localPath == null }.forEach { record ->
            legacy[record.key] = runCatchingCancellable { DownloadIndex.legacyAvailability(record) }.getOrDefault(LocalFileAvailability.Missing)
        }
    }
    val cachedBytes = remember { mutableStateMapOf<String, Long>() }
    LaunchedEffect(cached) {
        cached.forEach { record ->
            val id = DownloadIndex.provenOrNone(record)
            cachedBytes[record.key] = runCatchingCancellable { Td.localDownloadedBytes(id) }.getOrDefault(0L)
        }
    }
    val keptBytes = remember { mutableStateMapOf<String, Long>() }
    LaunchedEffect(history) {
        history.forEach { record -> keptBytes[record.key] = runCatchingCancellable { DownloadIndex.bytesHeld(record) }.getOrDefault(0L) }
    }
    return DownloadSources(history, cached, legacy, cachedBytes, keptBytes)
}

/**
 * Free up space's review, from what has been measured: the groups in the order the sheet lists
 * them. A download still coming down is listed as kept, so the figures add up. The desktop's
 * unlisted files stay in their own section of the Downloads page, where Keep is the other answer.
 * Composable for the titles, which follow the viewer's renames.
 */
@Composable
internal fun freeUpSections(
    sources: DownloadSources,
    unfinished: List<OfflineDownloads.Progress>,
    picturesBytes: Long,
): List<com.tmplayer.data.FreeUpReview.Section> {
    val cachedBytes = sources.cachedBytes
    val coming = unfinished.map { it.fileId }.toSet()
    val recent = com.tmplayer.data.StorageLedger.oncePerFile(sources.cached.filter { it.fileId !in coming }, { it.fileId }, { cachedBytes[it.key] ?: 0L })
    // What each holds on the disk, not the size Telegram gives: a part file or a file gone is not
    // that size, and the review promised and claimed to free the whole of it (Q2).
    val keptBytes = sources.keptBytes
    val keptNow = sources.history
        .filter { DownloadIndex.state(it) != DownloadIndex.FileState.Missing && sources.legacy[it.key] != LocalFileAvailability.Missing }
        .filter { (keptBytes[it.key] ?: 0L) > 0 }
        .sortedByDescending { keptBytes[it.key] ?: 0L }
    return listOf(
        com.tmplayer.data.FreeUpReview.Section(
            com.tmplayer.data.FreeUpReview.Group.Unfinished,
            unfinished.sumOf { it.downloadedBytes },
            items = unfinished.map { p ->
                val busy = p.stage == OfflineDownloads.Stage.Running || p.stage == OfflineDownloads.Stage.Moving
                com.tmplayer.data.FreeUpReview.Item(
                    p.fileId.toString(),
                    correctedTitle(p.request.chatId, p.request.messageId, p.title),
                    p.downloadedBytes,
                    if (busy) com.tmplayer.data.FreeUpReview.Lock.Downloading else null,
                )
            },
        ),
        com.tmplayer.data.FreeUpReview.Section(
            com.tmplayer.data.FreeUpReview.Group.Recent,
            recent.sumOf { cachedBytes[it.key] ?: 0L },
            count = recent.size,
            items = recent.map {
                com.tmplayer.data.FreeUpReview.Item(it.key, correctedTitle(it.chatId, it.messageId, it.title), cachedBytes[it.key] ?: 0L)
            },
        ),
        com.tmplayer.data.FreeUpReview.Section(com.tmplayer.data.FreeUpReview.Group.Pictures, picturesBytes),
        com.tmplayer.data.FreeUpReview.Section(
            com.tmplayer.data.FreeUpReview.Group.Downloads,
            keptNow.sumOf { keptBytes[it.key] ?: 0L },
            items = keptNow.map { com.tmplayer.data.FreeUpReview.Item(it.key, correctedTitle(it.chatId, it.messageId, it.title), keptBytes[it.key] ?: 0L) },
        ),
    )
}

/**
 * Free up space: what the review ticked, each through the one way the app removes that kind of
 * thing. A download that started again since the sheet was drawn, or a file the player holds, is
 * left and counted as left. Runs to the end even if the caller's scope goes.
 */
internal suspend fun runFreeUp(
    state: ShellState,
    picks: com.tmplayer.data.FreeUpReview.Picks,
    sections: List<com.tmplayer.data.FreeUpReview.Section>,
    records: List<ResumeRecord>,
    recents: List<ResumeRecord>,
): com.tmplayer.data.FreeUpReview.Outcome =
    kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable + kotlinx.coroutines.Dispatchers.IO) {
        var freed = 0L
        var skipped = 0
        for (section in sections) {
            val ticked = com.tmplayer.data.FreeUpReview.picked(picks, section)
            when (section.group) {
                com.tmplayer.data.FreeUpReview.Group.Unfinished -> ticked.forEach { item ->
                    val now = OfflineDownloads.active.value.values.firstOrNull { it.fileId.toString() == item.key }
                    when {
                        now == null -> Unit
                        now.stage == OfflineDownloads.Stage.Running || now.stage == OfflineDownloads.Stage.Moving -> skipped++
                        else -> {
                            // Counted once its bytes are gone: a part file that is also the
                            // recently played video is kept for that, and frees nothing.
                            if (dropUnfinished(state, now.fileId)) freed += item.bytes else skipped++
                        }
                    }
                }
                com.tmplayer.data.FreeUpReview.Group.Recent -> ticked.forEach { item ->
                    val record = recents.firstOrNull { it.key == item.key } ?: return@forEach
                    // Only the proven file is deleted; without proof nothing is, and the record stays.
                    val id = DownloadIndex.provenOrNone(record)
                    if (id != 0) { val _ = runCatchingCancellable { Td.deleteFile(id, "removed by the viewer") }.logFailure("Downloads", "deleteFile") }
                    // Only forgotten once the bytes have gone: TDLib keeps a file a player has open.
                    if (id == 0 || runCatchingCancellable { Td.localDownloadedBytes(id) }.getOrDefault(0L) > 0) {
                        skipped++
                    } else {
                        val _ = runCatchingCancellable { state.settings.forgetCachedVideo(record.chatId, record.messageId) }.logFailure("Downloads", "forgetCachedVideo")
                        freed += item.bytes
                    }
                }
                com.tmplayer.data.FreeUpReview.Group.Downloads -> ticked.forEach { item ->
                    val record = records.firstOrNull { it.key == item.key } ?: return@forEach
                    if (runCatching { DownloadIndex.delete(state.settings, record, byUser = true) }.getOrDefault(false)) freed += item.bytes else skipped++
                }
                // What the clear really gave back, measured again after it (Q2).
                com.tmplayer.data.FreeUpReview.Group.Pictures -> if (com.tmplayer.data.FreeUpReview.wholePicked(picks, section)) {
                    freed += runCatchingCancellable { com.tmplayer.data.StorageLedger.clearPictures() }.getOrDefault(0L)
                }
                com.tmplayer.data.FreeUpReview.Group.Unmatched -> Unit
            }
        }
        com.tmplayer.data.FreeUpReview.Outcome(freed, skipped)
    }

/**
 * Free up space's review over whichever page asked for it, with Low storage mode offered first on
 * a device short of room while the mode is off ([askedForRoom]: the player was refused for room).
 */
@Composable
internal fun FreeUpReviewHost(
    state: ShellState,
    sections: List<com.tmplayer.data.FreeUpReview.Section>,
    figures: StorageFigures?,
    askedForRoom: Boolean,
    onFree: (com.tmplayer.data.FreeUpReview.Picks) -> Unit,
    onDismiss: () -> Unit,
    /** The chart at the head of the review, for a page that shows only the storage line. */
    withChart: Boolean = false,
) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    var lowStorageTurned by remember { mutableStateOf(false) }
    val lowStorageOn by state.settings.lowStorageMode.collectAsState(initial = true)
    val short = com.tmplayer.data.FreeUpSpace.isShort(figures?.diskFreeBytes ?: -1, figures?.diskTotalBytes ?: 0, askedForRoom = askedForRoom)
    com.tmplayer.ui.components.FreeUpReviewDialog(
        sections = sections,
        onFree = onFree,
        onDismiss = onDismiss,
        chart = if (withChart) ({ com.tmplayer.ui.components.StorageChartHeader(figures?.chart() ?: com.tmplayer.data.StorageChart.Figures(0, 0, 0, 0, 0, 0, 0), figures != null) }) else null,
        lowStorage = if (short && (!lowStorageOn || lowStorageTurned)) {
            com.tmplayer.ui.components.LowStorageOffer(
                windowBytes = com.tmplayer.player.LowStorageWindow.WINDOW_BYTES,
                on = lowStorageTurned,
            ) {
                lowStorageTurned = true
                scope.launch { val _ = runCatchingCancellable { state.settings.setLowStorageMode(true) }.logFailure("Downloads", "setLowStorageMode") }
            }
        } else {
            null
        },
    )
}

/** A waiting or stopped download's line, with what it holds here when it holds anything. */
private fun unfinishedAlso(line: String, row: OfflineDownloads.Progress): String =
    if (row.downloadedBytes > 0) line + "  ·  " + L.downloadsUnfinishedOnDevice(MediaMapper.formatSize(row.downloadedBytes)) else line

/** Stops a download and deletes the part it had fetched ([OfflineDownloads.deletePart]). */
private suspend fun dropUnfinished(state: ShellState, fileId: Int): Boolean {
    val request = OfflineDownloads.active.value[fileId]?.request
    OfflineDownloads.cancel(state.downloads, fileId)
    return request != null && runCatchingCancellable { OfflineDownloads.deletePart(state.settings, request) }.getOrDefault(false)
}

/** How many downloads are coming down right now, for the badge on the side bar and the rail. */
@Composable
internal fun rememberDownloadsInFlight(): Int {
    // The count only: the map changes with every download's progress, and reading it here
    // recomposed the whole bar each time, where the count changes as a download starts or ends.
    val active = OfflineDownloads.active.collectAsState()
    val inFlight by remember(active) { androidx.compose.runtime.derivedStateOf { OfflineDownloads.runningCount(active.value) } }
    return inFlight
}

/**
 * A toast in the window for every download that lands in the Downloads folder (B7): the one
 * signal that is never lost, whatever the OS shows or does not.
 */
@Composable
internal fun DownloadToasts(state: ShellState) {
    val s = LocalStrings.current
    val toast = rememberToast()
    val runner = state.downloads as? com.tmplayer.desktop.DesktopDownloadRunner ?: return
    LaunchedEffect(runner) {
        runner.finished.collect { toast(s.downloadsFinished(it.title), ToastKind.Success) }
    }
}

/** The Downloading heading, the phone's words: what the queue is doing as a whole. */
private fun queueHeading(queue: List<OfflineDownloads.Progress>): String {
    val waiting = queue.count { it.stage == OfflineDownloads.Stage.Queued }
    val running = queue.any { it.stage == OfflineDownloads.Stage.Running }
    return when {
        running && waiting > 0 -> L.downloadsHeadingRunningWaiting(waiting)
        running -> L.downloadsHeadingRunning
        queue.all { it.stage == OfflineDownloads.Stage.Offline } -> L.downloadsWaitingConnection
        queue.all { it.stage == OfflineDownloads.Stage.Yielding } -> L.downloadsWaitingPlayback
        queue.all { it.stage == OfflineDownloads.Stage.Paused } -> L.downloadsPaused
        else -> L.downloadsDownloading
    }
}

@Composable
private fun Section(title: String, first: Boolean = false, actions: @Composable () -> Unit = {}) {
    Row(
        // The button's own 12 dp of padding leaves its word on the rows' icons' outer edge.
        Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(start = ROW_INSET, end = ROW_INSET - 12.dp, top = if (first) 0.dp else 20.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = Tone.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        actions()
    }
}

/** A show's name over its downloaded episodes, with how many there are and what they take. */
@Composable
private fun ShowHeading(title: String, detail: String) {
    Column(Modifier.fillMaxWidth().padding(start = ROW_INSET, end = ROW_INSET, top = 16.dp, bottom = 4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
        Text(detail, style = MaterialTheme.typography.bodySmall, color = Tone.muted)
    }
}

/** An empty section: the phone's download mark and its words, on the card's fill. */
@Composable
private fun Empty(
    text: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    secondLabel: String? = null,
    onSecondAction: (() -> Unit)? = null,
) {
    Surface(
        shape = RoundedCornerShape(Corner.Large),
        color = Tone.surface,
        modifier = Modifier.fillMaxWidth().padding(horizontal = ROW_INSET, vertical = 4.dp),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            com.tmplayer.ui.components.SettingIconChip(TmIcons.Download)
            Spacer(Modifier.width(16.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = Tone.muted, modifier = Modifier.weight(1f))
            // The way on from an empty list: the chats, where every video has its Download.
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.width(16.dp))
                PressOutlinedButton(onClick = onAction) { Text(actionLabel) }
                if (secondLabel != null && onSecondAction != null) {
                    Spacer(Modifier.width(8.dp))
                    PressOutlinedButton(onClick = onSecondAction) { Text(secondLabel) }
                }
            }
        }
    }
}

/** One entry of a row's right-click menu. */
private class RowMenuEntry(val label: String, val icon: ImageVector, val danger: Boolean = false, val action: () -> Unit)

/**
 * The frame every video on the page is drawn in: no card at rest, the step above the page under
 * the pointer and the keyboard (the Chats rows' look), a click on it plays when [onClick] is given,
 * and a right click (or Ctrl+click on a Mac) opens [menu], the row's buttons with their names.
 * With [more] the same menu also hangs off a More button at the row's end, for whoever does not
 * think to right click, in place of a row of icon buttons (user, 2026-10-22).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun VideoRow(
    onClick: (() -> Unit)?,
    menu: List<RowMenuEntry>,
    start: Dp = ROW_INSET,
    more: Boolean = false,
    /** Ctrl+click, Cmd+click on a Mac, and Ctrl+Space: this row in or out of the selection. */
    onToggle: (() -> Unit)? = null,
    /** Shift+click: the rows from the last one picked to this one. */
    onRange: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    /** Its place among a show's episodes, which are one grouped card. Null has no card at rest. */
    place: GroupPlace? = null,
    ticked: Boolean = false,
    content: @Composable RowScope.(lit: Boolean) -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val ring = keyboardFocused(interactions)
    var open by remember { mutableStateOf(false) }
    // Set by a Shift or Ctrl press just before the click it belongs to: that click picks, not plays.
    var chorded by remember { mutableStateOf(false) }
    // A ticked row is round all round, and keeps the gap it had so no row moves.
    val corners = place?.let { if (ticked) GroupPlace.Alone else it }
    val shape = corners?.let { groupedCardShape(it) } ?: MaterialTheme.shapes.medium
    Box(
        Modifier.padding(
            top = if (ticked && place?.first == false) GroupGap.Between else 0.dp,
            bottom = if (place?.last == true) 4.dp else 0.dp,
        ),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (corners != null) Modifier.groupedCard(corners, color = Tone.surface) else Modifier)
                .clip(shape)
                .background(
                    when {
                        !hovered && !ring -> Color.Transparent
                        corners != null -> Tone.surfaceHigh
                        else -> Tone.surface
                    },
                )
                .then(if (ring) Modifier.border(Focus.Edge, Tone.accent, shape) else Modifier)
                .hoverable(interactions)
                .onPointerEvent(PointerEventType.Press) { event ->
                    val macContext = ON_MAC && event.keyboardModifiers.isCtrlPressed && event.buttons.isPrimaryPressed
                    if (menu.isNotEmpty() && (event.buttons.isSecondaryPressed || macContext)) open = true
                }
                .onPointerEvent(PointerEventType.Press, androidx.compose.ui.input.pointer.PointerEventPass.Initial) { event ->
                    chorded = false
                    if (!event.buttons.isPrimaryPressed) return@onPointerEvent
                    val mods = event.keyboardModifiers
                    val toggle = if (ON_MAC) mods.pointerMeta else mods.isCtrlPressed
                    when {
                        mods.isShiftPressed && onRange != null -> {
                            chorded = true
                            onRange()
                        }
                        toggle && onToggle != null -> {
                            chorded = true
                            onToggle()
                        }
                    }
                }
                .onPreviewKeyEvent { event ->
                    if (onToggle != null && isToggleChord(event)) {
                        onToggle()
                        true
                    } else {
                        false
                    }
                }
                .then(modifier)
                .then(
                    if (onClick != null) {
                        // no-press: desktop row: hover and ripple are the recipe
                        Modifier.clickable(interactionSource = interactions, indication = null, role = Role.Button) {
                            if (chorded) chorded = false else onClick()
                        }
                    } else {
                        Modifier
                    },
                )
                // The icon buttons at the end carry 12 dp of room round their icons.
                .padding(start = start, end = ROW_INSET - 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            content(hovered || ring)
            if (more && menu.isNotEmpty()) TipIconButton(TmIcons.MoreVert, LocalStrings.current.commonMoreOptions, { open = true })
        }
        com.tmplayer.ui.components.TmDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            menu.forEach { entry ->
                DropdownMenuItem(
                    text = { Text(entry.label, color = if (entry.danger) Tone.danger else Color.Unspecified) },
                    leadingIcon = { Icon(entry.icon, contentDescription = null, tint = if (entry.danger) Tone.danger else Tone.muted) },
                    onClick = {
                        open = false
                        entry.action()
                    },
                )
            }
        }
    }
}

/**
 * A video's small 16:9 thumbnail with its length on the foot, the one History's and a list's rows
 * wear: the provider's art where the title is matched, else its picture, or the generated cover
 * with no name on it, since the title is beside it.
 */
@Composable
private fun Thumb(item: MediaItem, pick: Pick? = null) {
    val cover = rememberCover(item)
    val shown = remember(cover) { cover.copy(title = "") }
    val shape = RoundedCornerShape(Corner.Small)
    Box(
        Modifier
            .width(THUMB_WIDTH)
            .aspectRatio(16f / 9f)
            .clip(shape)
            .then(if (pick?.picked == true) Modifier.border(2.dp, Tone.accent, shape) else Modifier),
    ) {
        com.tmplayer.ui.browse.VideoThumbArt(item, shown, Modifier.fillMaxSize())
        com.tmplayer.ui.components.DurationBadge(
            if (item.durationSec > 0) MediaMapper.formatDuration(item.durationSec) else "",
            Modifier.align(Alignment.BottomEnd).padding(4.dp),
        )
        if (pick != null && pick.shown) {
            val s = LocalStrings.current
            // The tick, on the poster as a photo grid has it: there under the pointer and once
            // anything is picked, so the column of boxes is not on every row at rest.
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(3.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(if (pick.picked) Tone.accent else Color.Black.copy(alpha = 0.45f))
                    .border(1.5.dp, if (pick.picked) Tone.accent else Color.White, CircleShape)
                    // no-press: a tick box on a picture
                    .toggleable(value = pick.picked, role = Role.Checkbox, onValueChange = pick.onPick)
                    .semantics { contentDescription = s.downloadsSelect },
                contentAlignment = Alignment.Center,
            ) {
                if (pick.picked) Icon(TmIcons.Check, contentDescription = null, tint = Tone.onAccent, modifier = Modifier.size(14.dp))
            }
        }
    }
}

/** A poster's tick: whether the row is picked, whether the tick shows, and what a press on it does. */
private class Pick(val picked: Boolean, val shown: Boolean, val onPick: (Boolean) -> Unit)

/** A row's words: the title over its details. */
@Composable
private fun RowScope.Words(
    title: String,
    detail: String,
    detailColor: Color = Tone.muted,
    /** The detail line runs: a percentage or a speed, whose figures must not shift sideways. */
    running: Boolean = false,
    extra: @Composable () -> Unit = {},
) {
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = Tone.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val style = MaterialTheme.typography.bodySmall
        Text(detail, style = if (running) style.merge(Tabular) else style, color = detailColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        extra()
    }
}

@Composable
private fun ActiveRow(state: ShellState, row: OfflineDownloads.Progress, onFreeUp: (() -> Unit)? = null) {
    val s = LocalStrings.current
    val status = when (row.stage) {
        OfflineDownloads.Stage.Running -> buildString {
            append(s.downloadsProgress(StreamStats.formatBytes(row.downloadedBytes), StreamStats.formatBytes(row.totalBytes)))
            if (row.bytesPerSecond > 0) append("  ·  ").append(StreamStats.formatSpeed(row.bytesPerSecond))
            row.remainingSeconds?.let { append("  ·  ").append(StreamStats.formatEta(it)) }
        }
        OfflineDownloads.Stage.Queued -> unfinishedAlso(s.downloadsQueued, row)
        OfflineDownloads.Stage.Paused -> unfinishedAlso(s.downloadsPaused, row)
        OfflineDownloads.Stage.Offline -> unfinishedAlso(s.downloadsWaitingConnection, row)
        OfflineDownloads.Stage.NoWifi -> unfinishedAlso(s.downloadsWaitingWifi, row)
        OfflineDownloads.Stage.Yielding -> unfinishedAlso(s.downloadsWaitingPlayback, row)
        OfflineDownloads.Stage.Moving ->
            if (row.heldByPlayer) s.downloadsFinishesWhenStopped else s.downloadsMovingIn
        OfflineDownloads.Stage.Failed -> row.failure ?: s.downloadsStopped
    }
    val failed = row.stage == OfflineDownloads.Stage.Failed
    val fraction = if (row.stage == OfflineDownloads.Stage.Moving) row.moveFraction ?: 0f else row.fraction ?: 0f
    val pause = { OfflineDownloads.pause(state.downloads, row.fileId) }
    val resume = { OfflineDownloads.resume(state.downloads, row.fileId) }
    val scope = rememberCoroutineScope()
    // Cancel deletes what it had fetched too: a part file left behind is space nothing names.
    val stopDownload = rememberStopDownload { scope.launch { dropUnfinished(state, it.fileId) } }
    val cancel: () -> Unit = { stopDownload(row) }
    // Refused for room: Free up space first, since Try again finds the same full drive. Refused
    // because the chat forbids keeping a copy: no Try again at all, as on the phone.
    val noSpace = failed && onFreeUp != null && com.tmplayer.data.isNoSpaceFailure(row.failure)
    val savable = row.failure != com.tmplayer.data.ContentProtection.NOT_SAVABLE
    val menu = buildList {
        when {
            row.stage == OfflineDownloads.Stage.Moving -> Unit
            row.busy -> add(RowMenuEntry(s.playerPause, TmIcons.Pause, action = pause))
            failed -> {
                if (noSpace && onFreeUp != null) add(RowMenuEntry(s.downloadsFreeUpSpace, TmIcons.Delete, action = onFreeUp))
                if (savable) add(RowMenuEntry(s.commonTryAgain, TmIcons.Refresh, action = resume))
            }
            else -> add(RowMenuEntry(s.downloadsResume, TmIcons.Play, action = resume))
        }
        add(RowMenuEntry(s.commonCancel, TmIcons.Close, danger = true, action = cancel))
    }
    val name = com.tmplayer.ui.browse.rememberVideoName(remember(row.request) { row.request.item() })
    VideoRow(onClick = null, menu = menu) {
        Thumb(row.request.item().copy(title = correctedTitle(row.request.chatId, row.request.messageId, row.title)))
        Words(
            name,
            status,
            detailColor = if (failed) Tone.danger else Tone.muted,
            running = true,
        ) {
            if (!failed) {
                val even by com.tmplayer.ui.theme.rememberEvenProgress(fraction)
                LinearProgressIndicator(
                    progress = { even },
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                    trackColor = Tone.surfaceHigh,
                    modifier = Modifier.padding(top = 6.dp).fillMaxWidth().height(4.dp).clip(CircleShape),
                )
            }
        }
        when {
            row.stage == OfflineDownloads.Stage.Moving -> Unit
            row.busy -> TipIconButton(TmIcons.Pause, s.playerPause, pause)
            failed -> {
                if (noSpace && onFreeUp != null) TipIconButton(TmIcons.Delete, s.downloadsFreeUpSpace, onFreeUp)
                if (savable) TipIconButton(TmIcons.Refresh, s.commonTryAgain, resume)
            }
            else -> TipIconButton(TmIcons.Play, s.downloadsResume, resume)
        }
        TipIconButton(TmIcons.Close, if (failed) s.commonDismiss else s.commonCancel, cancel)
    }
}

/**
 * One download. Whole in the folder: plays, shows in its folder, opens in another app. Named by
 * the index but gone: "File missing" and Remove. From before downloads had a folder: plays from the
 * cache, and offers Resume when only part of it is there.
 */
@Composable
private fun KeptRow(
    record: ResumeRecord,
    fileState: DownloadIndex.FileState,
    legacy: LocalFileAvailability?,
    picked: Boolean,
    /** Something on the page is picked: a click then picks rather than plays, and every tick shows. */
    picking: Boolean,
    onPick: (Boolean) -> Unit,
    /** Shift+click: everything from the last row picked to this one. */
    onPickRange: () -> Unit,
    /** What the page needs on the row's focusable (the focus handoff after a delete). */
    rowModifier: Modifier = Modifier,
    onPlay: () -> Unit,
    onShowInFolder: () -> Unit,
    onOpenElsewhere: () -> Unit,
    onResume: () -> Unit,
    onRemove: () -> Unit,
    onSaveToFolder: () -> Unit,
    /** Gone from the folder: fetched from Telegram again into the Downloads folder (HX21). */
    onDownloadAgain: () -> Unit = {},
    /** The folder is gone as well, as an unplugged drive looks ([DownloadIndex.folderGone]). */
    folderGone: Boolean = false,
    place: GroupPlace? = null,
) {
    val s = LocalStrings.current
    val missing = fileState == DownloadIndex.FileState.Missing ||
        (fileState == DownloadIndex.FileState.Legacy && legacy == LocalFileAvailability.Missing)
    val partial = fileState == DownloadIndex.FileState.Legacy && legacy == LocalFileAvailability.Partial
    val playable = !missing && !partial
    val detail = buildString {
        append(MediaMapper.formatSize(record.sizeBytes))
        if (record.chatTitle.isNotBlank()) append("  ·  ").append(record.chatTitle)
        when {
            missing -> append("  ·  ").append(if (folderGone) s.downloadsFolderGone else s.downloadsFileMissing)
            partial -> append("  ·  ").append(s.downloadsPartDownloaded)
            fileState == DownloadIndex.FileState.Legacy && legacy == LocalFileAvailability.Complete -> append("  ·  ").append(s.downloadsMovingSoon)
        }
    }
    val present = fileState == DownloadIndex.FileState.Present
    val menu = buildList {
        if (!picked) add(RowMenuEntry(s.downloadsSelect, TmIcons.Checklist) { onPick(true) })
        when {
            missing -> {
                add(RowMenuEntry(s.downloadsDownloadAgain, TmIcons.Download, action = onDownloadAgain))
                add(RowMenuEntry(s.commonRemove, TmIcons.Delete, danger = true, action = onRemove))
            }
            partial -> add(RowMenuEntry(s.downloadsResume, TmIcons.Download, action = onResume))
            else -> {
                add(RowMenuEntry(s.navWatch, TmIcons.Play, action = onPlay))
                if (present) add(RowMenuEntry(s.commonOpenElsewhere, TmIcons.OpenExternal, action = onOpenElsewhere))
                add(RowMenuEntry(s.downloadsShowInFolder, TmIcons.Folder, action = onShowInFolder))
                add(RowMenuEntry(s.downloadsSaveToFolder, TmIcons.FolderOpen, action = onSaveToFolder))
                add(RowMenuEntry(s.downloadsDeleteDownload, TmIcons.Delete, danger = true, action = onRemove))
            }
        }
    }
    val click = when {
        picking -> ({ onPick(!picked) })
        playable -> onPlay
        else -> null
    }
    val item = remember(record) { record.toMediaItem() }
    val name = com.tmplayer.ui.browse.rememberVideoName(item)
    // A download plays on a click and keeps every other action behind More (and a right click): no
    // row carries buttons, a row gone from the folder or part downloaded has Download again,
    // Resume and Remove there.
    VideoRow(
        onClick = click,
        menu = menu,
        more = true,
        onToggle = { onPick(!picked) },
        onRange = onPickRange,
        modifier = rowModifier,
        place = place,
        ticked = picked,
    ) { lit ->
        Thumb(
            item.copy(title = correctedTitle(record.chatId, record.messageId, record.title)),
            Pick(picked, shown = lit || picking, onPick = onPick),
        )
        Words(
            name,
            detail,
            detailColor = if (missing) Tone.danger else Tone.muted,
        )
    }
}

@Composable
private fun UnlistedRow(file: File, onKeep: () -> Unit, onDelete: () -> Unit) {
    val s = LocalStrings.current
    val menu = listOf(
        RowMenuEntry(s.downloadsKeep, TmIcons.Check, action = onKeep),
        RowMenuEntry(s.commonDelete, TmIcons.Delete, danger = true, action = onDelete),
    )
    VideoRow(onClick = null, menu = menu, more = true) {
        Words(file.name, s.downloadsUnlistedDetail(MediaMapper.formatSize(file.length())))
    }
}

@Composable
private fun CachedRow(
    record: ResumeRecord,
    bytes: Long?,
    queued: Boolean,
    onPlay: () -> Unit,
    onKeep: () -> Unit,
    place: GroupPlace? = null,
) {
    val s = LocalStrings.current
    val size = bytes?.takeIf { it > 0 }?.let(MediaMapper::formatSize) ?: MediaMapper.formatSize(record.sizeBytes)
    // Watch and Keep, the two things only an auto-saved video has. Clearing one is Free up space's
    // review, with the rest of what playing left behind.
    val menu = buildList {
        add(RowMenuEntry(s.navWatch, TmIcons.Play, action = onPlay))
        if (!queued) add(RowMenuEntry(s.downloadsKeep, TmIcons.Download, action = onKeep))
    }
    val item = remember(record) { record.toMediaItem() }
    val name = com.tmplayer.ui.browse.rememberVideoName(item)
    VideoRow(onClick = onPlay, menu = menu, more = true, place = place) {
        Thumb(item.copy(title = correctedTitle(record.chatId, record.messageId, record.title)))
        Words(
            name,
            // The one word the list's note explains: an auto-saved video, kept for a faster start.
            listOf(s.downloadsAutoSaved, size, record.chatTitle).filter { it.isNotBlank() }.joinToString("  ·  "),
        )
        if (queued) Text(s.downloadsSaving, style = MaterialTheme.typography.bodySmall, color = Tone.muted, modifier = Modifier.padding(end = 12.dp))
    }
}

/**
 * Where every row's words start inside the list, the settings rows' own figure, so the remove after
 * watching switch, the section names and the rows under them all begin on one line.
 */
private val ROW_INSET = SETTING_INSET

/** A row's thumbnail: the 16:9 width every compact video row has on a phone. */
private val THUMB_WIDTH = 112.dp

/** The widest the list grows: past it a title and its buttons drift too far apart to read as one row. */
private val LIST_MAX = 920.dp

/**
 * The widest the storage line at the top grows: its words and its button read as one thing only
 * while they stay together, not spread across a 920 dp list.
 */
private val OVERVIEW_MAX = 560.dp

private val ON_MAC = System.getProperty("os.name").orEmpty().lowercase().contains("mac")

/** Delete (Cmd+Backspace on a Mac) over the page asks to remove what is ticked; [enabled] false leaves the key alone. */
internal fun Modifier.deleteKey(enabled: Boolean, onDelete: () -> Unit): Modifier = onPreviewKeyEvent { event ->
    if (enabled && isDeleteKey(event)) {
        onDelete()
        true
    } else {
        false
    }
}

/**
 * Ctrl+A (Cmd+A on a Mac) picks everything on the page, with or without a selection already on:
 * the page has no text field to leave the key to (rule 8). Left alone while [enabled] is false.
 */
internal fun Modifier.selectAllChord(enabled: Boolean, onSelectAll: () -> Unit): Modifier = onPreviewKeyEvent { event ->
    if (enabled && (event.isCtrlPressed || event.isMetaPressed) && event.key == Key.A && event.type == KeyEventType.KeyDown) {
        onSelectAll()
        true
    } else {
        false
    }
}
