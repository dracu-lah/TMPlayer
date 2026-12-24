package com.tmplayer.desktop.ui

import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.ui.components.ToastKind
import com.tmplayer.ui.settings.seekable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Corner
import com.tmplayer.i18n.L
import com.tmplayer.ui.components.TmAlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.tmplayer.data.FreeUpReview
import com.tmplayer.data.StorageChart
import com.tmplayer.ui.components.StorageForm
import com.tmplayer.ui.components.StorageUsage
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DiskInfo
import com.tmplayer.data.MediaMapper
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.StorageLedger
import com.tmplayer.data.StorageRelocationPlan
import com.tmplayer.data.Td
import com.tmplayer.desktop.DesktopPaths
import com.tmplayer.desktop.DesktopSettings
import com.tmplayer.desktop.DesktopStorage
import com.tmplayer.desktop.DownloadIndex
import com.tmplayer.desktop.StorageRelocation
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.tmplayer.desktop.os.FolderPicker
import com.tmplayer.ui.components.jumpTarget
import com.tmplayer.ui.components.rememberToast
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files

/** What the Storage card says, measured off the disk and TDLib. */
internal data class StorageFigures(
    val downloadsBytes: Long,
    val downloadCount: Int,
    val cachedBytes: Long,
    val cachedCount: Int,
    /** TDLib's thumbnails and previews with the online posters: what Clear pictures and posters frees. */
    val picturesBytes: Long,
    /** One line per drive involved: "120 GB free of 500 GB on /home". */
    val drives: List<String>,
    /** What the downloads that have not finished hold, and how many there are. */
    val unfinishedBytes: Long = 0,
    val unfinishedCount: Int = 0,
    /** The drive the Downloads folder is on, which the storage ring is a picture of. */
    val diskTotalBytes: Long = 0,
    val diskFreeBytes: Long = 0,
) {
    /** Nothing at all Free up space could take: its button is off, with a line saying so. */
    val nothingToFree: Boolean
        get() = downloadsBytes + cachedBytes + picturesBytes + unfinishedBytes <= 0

    /** The storage ring's figures. The desktop has no unmatched files of its own to list. */
    fun chart(): com.tmplayer.data.StorageChart.Figures = com.tmplayer.data.StorageChart.Figures(
        downloads = downloadsBytes,
        unfinished = unfinishedBytes,
        recent = cachedBytes,
        unmatched = 0,
        pictures = picturesBytes,
        deviceTotal = diskTotalBytes,
        deviceFree = diskFreeBytes,
    )
}

/**
 * The Storage group of Settings (B6, D1), settings only (user, 2026-10-22): what TMPlayer uses with
 * the one Free up space, whose review opens over Settings and leaves the viewer here; where the
 * files live and the button that moves them; the cache's limit; Remove after watching; Low storage
 * mode; and the folder scan. The rows that cleared one part each (the cached videos, the cache,
 * the pictures, everything but downloads) are groups in Free up space's review.
 */
@Composable
internal fun StorageGroup(state: ShellState, jumps: Map<com.tmplayer.ui.onboarding.SetupStep, com.tmplayer.ui.components.JumpTarget>) {
    val s = LocalStrings.current
    val settings = state.settings
    val scope = rememberCoroutineScope()
    val toast = rememberToast()
    val desktop by state.extras.prefs.state.collectAsState()
    val moving by DesktopStorage.relocationProgress.collectAsState()
    val removeAfterWatching by settings.removeAfterWatching.collectAsState(initial = false)
    val lowStorage by settings.lowStorageMode.collectAsState(initial = false)
    val downloadFirst by settings.downloadBeforePlaying.collectAsState(initial = false)
    var refresh by remember { mutableIntStateOf(0) }
    var figures by remember { mutableStateOf<StorageFigures?>(null) }
    var dialog by remember { mutableStateOf<StorageDialog?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(refresh) { figures = measureStorage(state) }

    // Free up space's review opens here, over Settings, and the run ends here with its toast: it
    // used to open over the Downloads panel, so the panel was what was left once it was done.
    var freeUpBusy by remember { mutableStateOf(false) }
    val sources = rememberDownloadSources(state)

    // The page's own heading names it, so Storage use comes first, as on the phone's Storage page.
    var freeUpLine by remember { mutableStateOf<String?>(null) }
    StorageUsageBlock(
        state, figures, sources, busy = freeUpBusy, result = freeUpLine, onRetry = { refresh++ },
    ) { picks, sections ->
        freeUpBusy = true
        freeUpLine = null
        scope.launch {
            val outcome = runFreeUp(state, picks, sections, sources.history, sources.cached)
            freeUpBusy = false
            refresh++
            freeUpLine = com.tmplayer.ui.components.freeUpResult(outcome)
            toast(freeUpLine.orEmpty())
        }
    }
    figures?.drives?.takeIf { it.size > 1 }?.forEach {
        Text(it, style = MaterialTheme.typography.bodySmall, color = Tone.muted, modifier = Modifier.padding(horizontal = 32.dp))
    }

    // What looks after itself: the recent videos' room (a slider over the stepper's stops), the
    // pictures' fixed rule and Remove after watching, here rather than among the downloads it acts on.
    Group(s.storageTidyTitle)
    val limitGb = desktop.cacheLimitBytes / GB
    Setting(
        s.storageCacheLimit,
        s.storageCacheLimitDetail(s.formatSizeGb(s.messages.formatter.number(limitGb))),
        icon = TmIcons.Archive,
    ) {
        CacheLimitSlider(desktop.cacheLimitBytes, s.storageCacheLimit) { setLimit(state, it) }
    }
    Setting(s.storageTidyPictures, s.storageTidyPicturesValue, icon = TmIcons.Image) {}
    // On is asked first, since from then on files go without a press; off deletes nothing.
    Toggle(REMOVE_AFTER_WATCHING, REMOVE_AFTER_WATCHING_DETAIL, removeAfterWatching, icon = TmIcons.Delete) { on ->
        if (on) dialog = StorageDialog.RemoveAfterWatching else scope.launch { settings.setRemoveAfterWatching(false) }
    }

    val root = desktop.storageRoot.takeIf { it.isNotBlank() }?.let(::File)
    val idle = busy == null && moving == null
    // What is left to do: downloads outside the Downloads folder (a stop, a cancel, a move made
    // without them), and a move that waits for a drive that is not there.
    var outside by remember { mutableStateOf(0 to 0L) }
    var waitingFor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(refresh, desktop.storageRoot, moving == null) {
        outside = runCatchingCancellable { DesktopStorage.relocation.outside() }.getOrDefault(0 to 0L)
        waitingFor = DesktopStorage.relocation.pending()?.root?.takeIf { it.isNotBlank() }?.let(::File)
            ?.takeIf { DesktopPaths.unusableRoot?.path == it.path }?.let { StorageRelocationPlan.appFolder(it).path }
    }
    StorageLocationRow(
        StorageLocationState(
            detail = when {
                moving != null -> moving?.let { s.storageMovingProgress(StorageRelocationPlan.size(it.doneBytes), StorageRelocationPlan.size(it.totalBytes)) }.orEmpty()
                busy != null -> busy.orEmpty()
                waitingFor != null -> s.storageAndroidWaiting(waitingFor.orEmpty())
                root != null && DesktopPaths.unusableRoot?.path == root.path -> s.storageLocationUnavailable(StorageRelocationPlan.appFolder(root).path)
                root != null -> StorageRelocationPlan.appFolder(root).path
                else -> s.storageDefaultFolders(DesktopPaths.layout(null).downloadsDir.path)
            },
            progress = moving?.let { m -> if (m.totalBytes > 0) (m.doneBytes.toFloat() / m.totalBytes).coerceIn(0f, 1f) else 0f },
            canChange = idle,
            canReset = idle && root != null,
            moving = moving != null,
            waiting = waitingFor != null && idle,
            leftoverDetail = outside.takeIf { it.first > 0 && idle && waitingFor == null }
                ?.let { s.storageMoveLeftover(it.first, StorageRelocationPlan.size(it.second)) },
        ),
        onChange = {
            scope.launch {
                val picked = FolderPicker.pick(s.storagePickTitle, root ?: DesktopPaths.profileDownloadsDir.parentFile)
                    ?: return@launch
                dialog = check(state, picked)
            }
        },
        onReset = { scope.launch { dialog = check(state, null) } },
        onCancel = { DesktopStorage.relocation.cancel() },
        onForget = { dialog = StorageDialog.Forget(waitingFor.orEmpty()) },
        onMoveRest = { scope.launch { dialog = checkRest(state) } },
    )

    // Download the whole video first (moved from Playback by U20): with the other rows that decide
    // whether a video streams or comes down first.
    Toggle(s.settingsDownloadFirst, if (downloadFirst) s.settingsDownloadFirstOn else s.settingsDownloadFirstOff, downloadFirst, icon = TmIcons.Download) {
        scope.launch { settings.setDownloadBeforePlaying(it) }
    }
    // "Playing videos": Download while playing, or Stream, a rolling window of the video on disk for a
    // drive with less room than the video. The line under the title says the cost of the chosen
    // tab; a download kept on purpose is never windowed.
    Setting(
        s.settingsStreamTitle,
        if (lowStorage) s.settingsStreamSaveDetail else s.settingsStreamKeepDetail,
        modifier = Modifier.jumpTarget(jumps[com.tmplayer.ui.onboarding.SetupStep.Storage]),
        icon = TmIcons.Archive,
    ) {
        Segments(listOf(false, true), lowStorage, { if (it) s.settingsStreamSave else s.settingsStreamKeep }) { on ->
            scope.launch { settings.setLowStorageMode(on) }
        }
    }
    Action(s.storageScan, s.storageScanDetail(DesktopPaths.profileDownloadsDir.path), TmIcons.Search, end = RowEnd.None) {
        scope.launch {
            val found = DownloadIndex.scan(settings)
            if (found.isEmpty()) {
                toast(s.storageScanClean, ToastKind.Success)
            } else {
                toast(s.storageScanFound(found.size))
                state.go(Destination.Downloads)
            }
        }
    }

    when (val d = dialog) {
        null -> Unit
        is StorageDialog.Refused -> TmAlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(s.storageChooseAnother) },
            text = { Text(d.reason) },
            confirmButton = { TextButton(onClick = { dialog = null }) { Text(s.commonOk) } },
        )
        is StorageDialog.Confirm -> MoveConfirm(d, onDismiss = { dialog = null }) { alsoMove ->
            dialog = null
            busy = s.storageRestarting
            scope.launch {
                val outcome = runCatching { DesktopStorage.relocation.move(d.root, alsoMove) }
                busy = null
                refresh++
                outcome.onSuccess { announce(it, toast) { report -> dialog = StorageDialog.Report(report) } }
                    .onFailure { dialog = StorageDialog.Refused(s.storageMoveStopped(it.message.orEmpty())) }
                if (d.adopt && outcome.isSuccess) {
                    val found = DownloadIndex.scan(settings)
                    if (found.isNotEmpty()) {
                        toast(s.storageAdoptFound(found.size))
                    }
                }
            }
        }
        is StorageDialog.MoveRest -> ConfirmDialog(
            title = s.storageMoveRestTitle(d.folder),
            message = s.storageMoveDownloads(d.count, StorageRelocationPlan.size(d.bytes), d.folder),
            detail = s.storageMoveBody,
            confirmLabel = s.storageMove,
            destructive = false,
            onDismiss = { dialog = null },
            onConfirm = {
                dialog = null
                scope.launch {
                    val outcome = runCatchingCancellable { DesktopStorage.relocation.moveRemaining() }
                    refresh++
                    outcome.onSuccess { announce(it, toast) { report -> dialog = StorageDialog.Report(report) } }
                        .onFailure { dialog = StorageDialog.Refused(s.storageMoveStopped(it.message.orEmpty())) }
                }
            },
        )
        is StorageDialog.Forget -> ConfirmDialog(
            title = s.storageAndroidForgetTitle(d.folder),
            message = s.storageAndroidForgetBody(d.folder),
            confirmLabel = s.storageAndroidForget,
            destructive = false,
            onDismiss = { dialog = null },
            onConfirm = {
                dialog = null
                scope.launch {
                    DesktopStorage.relocation.forgetPending()
                    refresh++
                }
            },
        )
        is StorageDialog.Report -> TmAlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(s.storageReportTitle) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    d.lines.forEach { Text(it) }
                }
            },
            confirmButton = { TextButton(onClick = { dialog = null }) { Text(s.commonOk) } },
        )
        StorageDialog.RemoveAfterWatching -> ConfirmDialog(
            title = s.confirmRemoveAfterWatchingTitle,
            message = s.confirmRemoveAfterWatchingMessage,
            detail = s.confirmRemoveAfterWatchingDetail,
            confirmLabel = s.confirmTurnOn,
            onDismiss = { dialog = null },
            onConfirm = {
                dialog = null
                scope.launch { settings.setRemoveAfterWatching(true) }
            },
        )
    }
}

/**
 * The figures and the one Free up space, as the Downloads page and Settings' Storage both show
 * them: the shared [com.tmplayer.ui.components.StorageUsage] in its summary form (the donut, the parts, one
 * button to the review), then each drive's free space.
 */
@Composable
internal fun StorageCard(
    figures: StorageFigures?,
    nothingToFree: Boolean,
    sections: List<com.tmplayer.data.FreeUpReview.Section>,
    busy: Boolean = false,
    result: String? = null,
    onFreeUp: () -> Unit,
) {
    // Found by the search as Free up space, its button.
    val freeUp = LocalStrings.current.downloadsFreeUpSpace
    Surface(shape = RoundedCornerShape(Corner.Large), color = Tone.surface, modifier = Modifier.seekable(freeUp).fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            com.tmplayer.ui.components.StorageUsage(
                figures = figures?.chart() ?: com.tmplayer.data.StorageChart.Figures(0, 0, 0, 0, 0, 0, 0),
                measured = figures != null,
                sections = sections,
                picks = com.tmplayer.data.FreeUpReview.Picks(emptySet()),
                onPicks = {},
                onClear = {},
                onChoose = { if (!nothingToFree) onFreeUp() },
                summary = true,
                form = com.tmplayer.ui.components.StorageForm.Desktop,
                busy = busy,
                result = result,
            )
            // Each drive TMPlayer writes to, when there are two.
            figures?.drives?.takeIf { it.size > 1 }?.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = Tone.muted) }
        }
    }
}

/**
 * Storage use for Settings' Storage (UI refresh, UR-08): the shared [StorageUsage] over the
 * desktop's figures, with the ticks kept here. Its own composable so the download queue's progress,
 * read here, recomposes only this and not the whole group. Clear frees what is ticked; a ticked
 * download is asked about first (the same words as the review's confirm); Choose videos opens the
 * existing review for item by item picks. [onFree] runs the clear.
 */
@Composable
private fun StorageUsageBlock(
    state: ShellState,
    figures: StorageFigures?,
    sources: DownloadSources,
    busy: Boolean,
    result: String?,
    onRetry: () -> Unit,
    onFree: (FreeUpReview.Picks, List<FreeUpReview.Section>) -> Unit,
) {
    val s = LocalStrings.current
    val active by OfflineDownloads.active.collectAsState()
    val unfinished = active.values.sortedBy { it.order }.filter { it.downloadedBytes > 0 }
    val sections = freeUpSections(sources, unfinished, figures?.picturesBytes ?: 0L)
    var picks by remember { mutableStateOf(FreeUpReview.initial(sections)) }
    // A new measurement (a download finishing, a refresh after a clear): the ticks carry over, gone
    // items drop out and nothing new is ticked behind the viewer's back that is a download.
    var before by remember { mutableStateOf(sections) }
    if (before != sections) {
        picks = FreeUpReview.carry(picks, before, sections)
        before = sections
    }
    var reviewing by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    // Found by the search as Free up space, its button.
    StorageUsage(
        figures = figures?.chart() ?: StorageChart.Figures(0, 0, 0, 0, 0, 0, 0),
        measured = figures != null,
        sections = sections,
        picks = picks,
        onPicks = { picks = it },
        onClear = { if (FreeUpReview.asksFirst(picks, sections)) confirming = true else onFree(picks, sections) },
        onChoose = { reviewing = true },
        modifier = Modifier.seekable(s.downloadsFreeUpSpace).padding(vertical = 4.dp),
        form = StorageForm.Desktop,
        busy = busy,
        result = result,
        onRetry = onRetry,
    )
    if (confirming) {
        val doomed = FreeUpReview.downloadsPicked(picks, sections)
        val total = FreeUpReview.bytes(picks, sections)
        val f = s.formatter
        ConfirmDialog(
            title = s.downloadsReviewConfirmTitle(count = doomed.size),
            message = s.downloadsReviewConfirmBody(count = doomed.size, downloads = f.bytes(doomed.sumOf { it.bytes }), size = f.bytes(total)),
            confirmLabel = s.downloadsReviewConfirm(size = f.bytes(total)),
            cancelLabel = s.downloadsKeepThem,
            onDismiss = { confirming = false },
            onConfirm = {
                confirming = false
                onFree(picks, sections)
            },
        )
    }
    if (reviewing) {
        FreeUpReviewHost(
            state,
            sections = sections,
            figures = figures,
            askedForRoom = false,
            onFree = { chosen ->
                reviewing = false
                onFree(chosen, sections)
            },
            onDismiss = { reviewing = false },
        )
    }
}

/**
 * Space for recently played as a slider over [DesktopSettings.stepCacheLimit]'s stops. A move is
 * applied when it comes to rest (a drag passing 5 GB on the way to 20 must not evict down to 5), and
 * a keyboard step lands the same way a moment later. Reset returns to the default.
 */
@Composable
internal fun CacheLimitSlider(limitBytes: Long, title: String, onLimit: (Long) -> Unit) {
    val s = LocalStrings.current
    val stops = remember { cacheLimitStops() }
    val shown = remember(limitBytes) { stops.indexOfLast { it <= limitBytes }.coerceAtLeast(0) }
    var held by remember(shown) { mutableIntStateOf(shown) }
    val latest by rememberUpdatedState(onLimit)
    val heldNow by rememberUpdatedState(held)
    val shownNow by rememberUpdatedState(shown)
    // Leaving the page within the rest time must not lose the move: the pending stop is saved on the way out.
    DisposableEffect(Unit) {
        onDispose { if (heldNow != shownNow) latest(stops[heldNow]) }
    }
    // Commit when the thumb has rested for a moment: covers a drag, arrow keys and an accessibility step.
    LaunchedEffect(held) {
        if (held != shown) {
            delay(SLIDER_REST_MS)
            latest(stops[held])
        }
    }
    val figure = s.formatSizeGb(s.messages.formatter.number(stops[held] / GB))
    val interactions = remember { MutableInteractionSource() }
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        if (limitBytes != DesktopSettings.DEFAULT_CACHE_LIMIT_BYTES) {
            RowButton(s.commonReset) { latest(DesktopSettings.DEFAULT_CACHE_LIMIT_BYTES) }
            Spacer(Modifier.width(8.dp))
        }
        Slider(
            value = held.toFloat(),
            onValueChange = { held = it.roundToInt().coerceIn(0, stops.lastIndex) },
            valueRange = 0f..stops.lastIndex.toFloat(),
            steps = (stops.size - 2).coerceAtLeast(0),
            onValueChangeFinished = { if (held != shown) latest(stops[held]) },
            interactionSource = interactions,
            // The stops are for the keys and the snap; a mark for each of 25 of them would be noise.
            colors = SliderDefaults.colors(activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent),
            modifier = Modifier
                .width(220.dp)
                .keyboardRing(interactions, RoundedCornerShape(Corner.Medium))
                .semantics {
                    contentDescription = title
                    stateDescription = figure
                }
                .testTag("cache-limit-slider"),
        )
        Text(figure, style = MaterialTheme.typography.bodyMedium, color = Tone.text, maxLines = 1, modifier = Modifier.widthIn(min = 56.dp).padding(start = 8.dp))
    }
}

/** Every limit the stepper offers, smallest first: the slider's stops. */
internal fun cacheLimitStops(): List<Long> {
    val stops = mutableListOf(DesktopSettings.MIN_CACHE_LIMIT_GB * GB)
    while (stops.last() < DesktopSettings.MAX_CACHE_LIMIT_GB * GB) {
        val next = DesktopSettings.stepCacheLimit(stops.last(), 1)
        if (next <= stops.last()) break
        stops += next
    }
    return stops
}

private const val SLIDER_REST_MS = 400L

/** The dialogs the Storage group can raise. */
internal sealed interface StorageDialog {
    data class Refused(val reason: String) : StorageDialog

    /**
     * The question before a move. The words of the body follow the tick ([alsoMove] in
     * [MoveConfirm]), so the inputs to them are kept, not the sentence.
     *
     * @param canAlsoMove whether the downloads fit on the new drive with a gigabyte to spare.
     * @param freeLine the new drive's free space, as the viewer reads it.
     */
    data class Confirm(
        val root: File?,
        val where: String,
        val newDownloads: String,
        val newCache: String,
        val downloadCount: Int,
        val downloadsBytes: Long,
        val cacheBytes: Long,
        val warning: String?,
        val adopt: Boolean,
        val canAlsoMove: Boolean,
        val freeLine: String,
    ) : StorageDialog

    /** Move the downloads that sit outside the Downloads folder now. */
    data class MoveRest(val count: Int, val bytes: Long, val folder: String) : StorageDialog

    /** Stop waiting for a move whose drive is not there. */
    data class Forget(val folder: String) : StorageDialog

    /** What a move did, when the toast would say too little. */
    data class Report(val lines: List<String>) : StorageDialog

    data object RemoveAfterWatching : StorageDialog
}

/** The Storage location row as it reads and what it offers. */
internal data class StorageLocationState(
    val detail: String,
    /** The move's progress, 0 to 1, or null when none runs. */
    val progress: Float?,
    val canChange: Boolean,
    val canReset: Boolean,
    val moving: Boolean,
    /** A move waits for a drive that is not connected. */
    val waiting: Boolean,
    /** Downloads outside the Downloads folder, said once, or null when there are none. */
    val leftoverDetail: String?,
)

/**
 * The Storage location row, the move's progress with its Cancel, the row that waits for a drive
 * with Forget the move, and the row for downloads left behind with Move. Stateless, so a test or a
 * screenshot can set it to any state.
 */
@Composable
internal fun StorageLocationRow(
    state: StorageLocationState,
    onChange: () -> Unit,
    onReset: () -> Unit,
    onCancel: () -> Unit,
    onForget: () -> Unit,
    onMoveRest: () -> Unit,
) {
    val s = LocalStrings.current
    Setting(s.storageLocation, state.detail, icon = TmIcons.Folder) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.moving) {
                RowButton(s.commonCancel, onClick = onCancel)
            } else {
                RowButton(s.commonChange, enabled = state.canChange, onClick = onChange)
                if (state.canReset) RowButton(s.commonReset, onClick = onReset)
                if (state.waiting) RowButton(s.storageAndroidForget, onClick = onForget)
            }
        }
    }
    state.progress?.let { p ->
        LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
    }
    state.leftoverDetail?.let { detail ->
        Setting(s.storageMoveLeftoverTitle, detail, icon = TmIcons.Download) {
            RowButton(s.storageMove, onClick = onMoveRest)
        }
    }
}

/**
 * The question before a move, with the tick that decides whether the downloads go too. Off, so a
 * large copy that deletes the originals is never a default; not offered when they do not fit.
 */
@Composable
internal fun MoveConfirm(d: StorageDialog.Confirm, onDismiss: () -> Unit, onConfirm: (alsoMove: Boolean) -> Unit) {
    val s = LocalStrings.current
    var also by remember { mutableStateOf(false) }
    val (title, body) = StorageRelocationPlan.confirmText(
        where = d.where,
        newDownloads = d.newDownloads,
        newCache = d.newCache,
        downloadCount = d.downloadCount,
        downloadsBytes = d.downloadsBytes,
        cacheBytes = d.cacheBytes,
        adopt = d.adopt,
        moveDownloads = also && d.canAlsoMove,
    )
    ConfirmDialog(
        title = title,
        message = body,
        detail = d.warning,
        confirmLabel = if (d.adopt) s.storageAdopt else s.storageMove,
        destructive = false,
        onDismiss = onDismiss,
        onConfirm = { onConfirm(also && d.canAlsoMove) },
        extra = {
            if (d.downloadCount > 0) {
                if (d.canAlsoMove) {
                    CheckRow(also, { also = it }, s.storageAndroidMoveLabel(d.downloadCount, StorageRelocationPlan.size(d.downloadsBytes)))
                } else {
                    Text(
                        s.storageAndroidMoveTooSmall(d.downloadCount, StorageRelocationPlan.size(d.downloadsBytes)),
                        color = Tone.muted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Text(d.freeLine, color = Tone.muted, style = MaterialTheme.typography.bodySmall)
        },
    )
}

/** The toast for a clean move, the report for one that stopped or left something. */
private fun announce(outcome: StorageRelocation.Outcome, toast: (String) -> Unit, report: (List<String>) -> Unit) {
    if (outcome.needsReport) report(outcome.report()) else toast(outcome.message)
}

private fun setLimit(state: ShellState, bytes: Long) {
    val before = state.extras.prefs.now.cacheLimitBytes
    state.extras.prefs.update { it.copy(cacheLimitBytes = bytes) }
    // A lower limit applies now, not at the next video played.
    if (bytes < before) {
        state.extras.watchCache?.let { cache -> com.tmplayer.platform.Background.scope.launch { val _ = runCatchingCancellable { cache.evictOverCap(bytes) } } }
    }
}


/**
 * Checks a picked folder (null: back to the default folders) and words the answer: a refusal, or
 * the confirm dialog for the move. The folder has to fit and be usable; whether the downloads fit
 * too only decides if the tick that carries them is offered.
 */
private suspend fun check(state: ShellState, picked: File?): StorageDialog = withContext(Dispatchers.IO) {
    val settings = state.settings
    val currentRoot = DesktopStorage.relocation.currentRoot()
    // The open profile's folders (HX88): a move carries its cache and downloads only.
    val current = DesktopPaths.layoutFor(currentRoot, com.tmplayer.data.Accounts.active.folder)
    val records = runCatchingCancellable { settings.downloadsNow() }.getOrDefault(emptyList())
    val target = DesktopPaths.layoutFor(picked, com.tmplayer.data.Accounts.active.folder)
    val moving = StorageRelocationPlan.toMove(records, target.downloadsDir)
    val downloadsBytes = moving.sumOf { File(it.localPath.orEmpty()).length() }
    val crossingBytes = bytesAcrossDrives(moving, target.downloadsDir)
    val cacheBytes = runCatchingCancellable { Td.storageUsedBytes() }.getOrDefault(0L)
    val free = DiskInfo.of(picked ?: target.downloadsDir)

    var adopt = false
    var warning: String? = null
    if (picked != null) {
        val verdict = StorageRelocationPlan.validate(
            candidate = inspect(picked),
            currentFolders = listOf(current.cacheDir, current.downloadsDir),
            currentRoot = currentRoot,
            downloadsBytes = 0,
            pathLimit = if (isWindows) WINDOWS_PATH_LIMIT else 0,
        )
        when (verdict) {
            is StorageRelocationPlan.Verdict.Refused -> return@withContext StorageDialog.Refused(verdict.reason)
            is StorageRelocationPlan.Verdict.Allowed -> {
                adopt = verdict.adopt
                warning = verdict.warning
            }
        }
    } else if (free.freeBytes in 1 until StorageRelocationPlan.SPARE_BYTES) {
        return@withContext StorageDialog.Refused(
            L.storageDefaultDriveTooSmall(
                StorageRelocationPlan.size(free.freeBytes),
                StorageRelocationPlan.size(StorageRelocationPlan.SPARE_BYTES),
            ),
        )
    }
    StorageDialog.Confirm(
        root = picked,
        where = picked?.path ?: L.storageTheDefaultFolders,
        newDownloads = target.downloadsDir.path,
        newCache = target.cacheDir.path,
        downloadCount = moving.size,
        downloadsBytes = downloadsBytes,
        cacheBytes = cacheBytes,
        warning = warning,
        adopt = adopt,
        canAlsoMove = StorageRelocationPlan.fits(crossingBytes, free.freeBytes),
        freeLine = L.storageDriveFree(
            StorageRelocationPlan.size(free.freeBytes),
            StorageRelocationPlan.size(free.totalBytes),
            picked?.path ?: target.downloadsDir.path,
        ),
    )
}

/** The question for moving the downloads that sit outside the Downloads folder, or why it cannot be asked. */
private suspend fun checkRest(state: ShellState): StorageDialog = withContext(Dispatchers.IO) {
    val target = DesktopPaths.layoutFor(DesktopStorage.relocation.currentRoot(), com.tmplayer.data.Accounts.active.folder)
    val records = runCatchingCancellable { state.settings.downloadsNow() }.getOrDefault(emptyList())
    val moving = StorageRelocationPlan.toMove(records, target.downloadsDir)
    if (moving.isEmpty()) return@withContext StorageDialog.Report(listOf(L.storageMoveNoDownloads(target.downloadsDir.path)))
    val bytes = moving.sumOf { File(it.localPath.orEmpty()).length() }
    val crossing = bytesAcrossDrives(moving, target.downloadsDir)
    val free = DiskInfo.of(target.downloadsDir).freeBytes
    if (!StorageRelocationPlan.fits(crossing, free)) {
        return@withContext StorageDialog.Refused(
            L.storageDriveTooSmall(StorageRelocationPlan.size(free), StorageRelocationPlan.size(crossing + StorageRelocationPlan.SPARE_BYTES)),
        )
    }
    StorageDialog.MoveRest(moving.size, bytes, target.downloadsDir.path)
}

/**
 * What of [moving] has to be copied to [downloadsDir] rather than renamed: the files on another
 * drive. Asked once per folder, not per file, so a long list stays quick.
 */
private fun bytesAcrossDrives(moving: List<com.tmplayer.data.ResumeRecord>, downloadsDir: File): Long {
    val sameStore = HashMap<File?, Boolean>()
    return moving.sumOf { record ->
        val file = File(record.localPath.orEmpty())
        val same = sameStore.getOrPut(file.absoluteFile.parentFile) { com.tmplayer.data.DownloadFiles.sameStore(file, downloadsDir) }
        if (same) 0L else file.length()
    }
}

private val isWindows = System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)

/** Windows keeps a path to 259 characters unless its long path option is on, which TMPlayer cannot count on. */
private const val WINDOWS_PATH_LIMIT = 259


/** What the disk says about a picked folder, without leaving anything behind in it. */
private fun inspect(root: File): StorageRelocationPlan.Candidate {
    val base = StorageRelocationPlan.appFolder(root)
    val existed = base.exists()
    val writable = runCatching {
        if (!base.isDirectory && !base.mkdirs()) return@runCatching false
        val probe = File.createTempFile(".tmplayer-", ".probe", base)
        probe.delete()
        true
    }.getOrDefault(false)
    if (!existed) { val _ = runCatching { base.delete() } }
    return StorageRelocationPlan.Candidate(
        root = root,
        writable = writable,
        usableBytes = DiskInfo.of(root).freeBytes,
        storeType = runCatching { Files.getFileStore(root.toPath()).type() }.getOrDefault(""),
        markerExists = File(base, StorageRelocationPlan.MARKER).exists(),
    )
}

/** The card's figures. TDLib's total less the cached videos is pictures, previews and the rest. */
internal suspend fun measureStorage(state: ShellState): StorageFigures = withContext(Dispatchers.IO) {
    val settings = state.settings
    val records = runCatchingCancellable { settings.downloadsNow() }.getOrDefault(emptyList())
    // The files in the folder the index does not name are listed on the page beside the
    // downloads, so they are counted with them rather than left in nobody's part. A download from
    // before the folder is still in TDLib's cache and asked of TDLib: it used to count as nothing
    // here and turn up under Pictures instead (Q2).
    val legacy = StorageLedger.oncePerFile(
        records.filter { it.localPath == null }.map { r ->
            val id = DownloadIndex.provenOrNone(r)
            id to runCatchingCancellable { Td.localDownloadedBytes(id) }.getOrDefault(0L)
        },
        { it.first },
        { it.second },
    )
    val downloads = DownloadIndex.bytesOnDisk(records) + DownloadIndex.unlisted.value.sumOf { it.length() } + legacy.sumOf { it.second }
    // The downloads that have not finished: their part files are TDLib's until they land.
    val unfinished = OfflineDownloads.active.value.values
        .filter { it.stage != OfflineDownloads.Stage.Moving && it.downloadedBytes > 0 }
    val unfinishedIds = unfinished.map { it.fileId }.toSet()
    // The recently played videos as the review lists them: not one that is a download too, one
    // file once however many records name it, and only those still holding something.
    val kept = records.map { it.chatId to it.messageId }.toSet()
    val cached = StorageLedger.oncePerFile(
        runCatchingCancellable { settings.cachedVideosNow() }.getOrDefault(emptyList())
            .filter { (it.chatId to it.messageId) !in kept }
            .map { r -> DownloadIndex.provenOrNone(r) }
            .filter { it !in unfinishedIds }
            .map { id -> id to runCatchingCancellable { Td.localDownloadedBytes(id) }.getOrDefault(0L) },
        { it.first },
        { it.second },
    )
    val cachedBytes = cached.sumOf { it.second }
    val unfinishedBytes = unfinished.sumOf { it.downloadedBytes }
    val home = DiskInfo.of(DesktopPaths.profileDownloadsDir.let { dir -> generateSequence(dir) { it.parentFile }.firstOrNull { it.exists() } ?: dir })
    val dirs = listOf(DesktopPaths.profileDownloadsDir, DesktopPaths.layoutFor(DesktopPaths.storageRoot, com.tmplayer.data.Accounts.active.folder).cacheDir)
    val drives = dirs.map { volumeOf(it) }.distinct().map { (label, dir) ->
        val disk = DiskInfo.of(dir)
        L.storageDriveFree(StorageRelocationPlan.size(disk.freeBytes), StorageRelocationPlan.size(disk.totalBytes), label)
    }
    StorageFigures(
        downloadsBytes = downloads,
        downloadCount = records.size,
        cachedBytes = cachedBytes,
        cachedCount = cached.size,
        // Measured in the picture folders, not what is left of TDLib's quick estimate once the
        // videos are out: that remainder held strays, old downloads and the estimate's drift.
        picturesBytes = StorageLedger.pictures(),
        drives = drives,
        unfinishedBytes = unfinishedBytes,
        unfinishedCount = unfinished.size,
        diskTotalBytes = home.totalBytes,
        diskFreeBytes = home.freeBytes,
    )
}

/**
 * The drive [dir] is on, named as its owner would: `E:\` on Windows, the mount point elsewhere,
 * found by walking up while the file store stays the same.
 */
private fun volumeOf(dir: File): Pair<String, File> {
    var probe: File = dir.absoluteFile
    while (!probe.exists()) probe = probe.parentFile ?: break
    val store = runCatching { Files.getFileStore(probe.toPath()) }.getOrNull() ?: return probe.path to probe
    var top = probe
    while (true) {
        val parent = top.parentFile ?: break
        if (runCatching { Files.getFileStore(parent.toPath()) }.getOrNull() != store) break
        top = parent
    }
    return top.path to top
}

private const val GB = 1024L * 1024 * 1024
