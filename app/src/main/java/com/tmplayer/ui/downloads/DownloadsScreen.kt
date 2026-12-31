package com.tmplayer.ui.downloads

import androidx.compose.foundation.lazy.itemsIndexed
import com.tmplayer.ui.components.GroupPlace
import com.tmplayer.ui.components.groupPlaces
import com.tmplayer.ui.components.groupedCard
import com.tmplayer.ui.components.groupedCardShape
import com.tmplayer.ui.theme.DOT_SEPARATOR
import com.tmplayer.data.WatchCache
import androidx.compose.material3.LocalContentColor
import com.tmplayer.data.logFailure
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.ui.components.PromptButtons
import com.tmplayer.ui.components.Micro
import com.tmplayer.ui.components.tvPressScale
import com.tmplayer.ui.components.pressScale
import com.tmplayer.ui.components.StepList
import com.tmplayer.ui.components.glideJumps
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import com.tmplayer.ui.components.MenuAction
import com.tmplayer.ui.components.TvMenu
import com.tmplayer.ui.components.OneTimeHint
import com.tmplayer.data.HintIds
import com.tmplayer.ui.components.Haptic
import com.tmplayer.ui.components.rememberHaptics
import com.tmplayer.ui.components.ToastKind
import com.tmplayer.ui.components.dropStaleArrowRepeats
import com.tmplayer.ui.components.keepTopInSight
import com.tmplayer.ui.components.Glide
import com.tmplayer.ui.components.arrive
import com.tmplayer.ui.components.softVerticalEdges
import com.tmplayer.ui.components.PageTiles
import com.tmplayer.ui.components.pageKeys
import com.tmplayer.ui.components.pageTile
import com.tmplayer.ui.components.rememberPageTiles
import androidx.compose.foundation.BorderStroke
import com.tmplayer.ui.theme.Danger
import androidx.tv.material3.Text as TvText
import androidx.tv.material3.MaterialTheme as TvTheme
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import com.tmplayer.ui.components.rowAfterRemoving
import androidx.compose.ui.draw.alpha
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.clickable
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.tmplayer.ui.browse.BarOverflow
import com.tmplayer.ui.browse.LocalTouchChrome
import com.tmplayer.ui.browse.TouchChipStrip
import com.tmplayer.ui.browse.TouchFilterChip
import com.tmplayer.ui.browse.TouchPage
import com.tmplayer.ui.browse.TouchPageSpec
import com.tmplayer.ui.browse.toTop
import com.tmplayer.ui.browse.VideoRowThumb
import com.tmplayer.ui.components.compactRowMeta
import com.tmplayer.ui.components.PageHeader
import com.tmplayer.ui.components.rememberMoved
import com.tmplayer.ui.components.FloatingBarIcon
import com.tmplayer.ui.components.FloatingChrome
import com.tmplayer.ui.components.LocalBottomChrome
import com.tmplayer.ui.components.StickyActionBar
import com.tmplayer.ui.components.rememberCompactChrome
import com.tmplayer.ui.components.usesFloatingChrome
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tmplayer.data.AndroidStorage
import com.tmplayer.data.ContentProtection
import com.tmplayer.data.DiskInfo
import com.tmplayer.data.DiskSpace
import com.tmplayer.data.LegacyDownloads
import com.tmplayer.data.LocalDownloads
import com.tmplayer.data.LocalFileAvailability
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.lastExitWasThePhone
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.ShareMedia
import com.tmplayer.data.FreeUpSpace
import com.tmplayer.data.FolderCopy
import com.tmplayer.data.FolderExport
import com.tmplayer.ui.components.FolderCopyConfirmDialog
import com.tmplayer.ui.components.FolderCopyProgressDialog
import com.tmplayer.ui.components.FolderCopyResultDialog
import com.tmplayer.data.StorageChart
import com.tmplayer.data.StorageSplit
import com.tmplayer.data.FreeUpReview
import com.tmplayer.ui.components.FreeUpReviewDialog
import com.tmplayer.ui.components.StorageUsage
import com.tmplayer.ui.components.TmCheckbox
import com.tmplayer.data.Td
import com.tmplayer.data.cancel
import com.tmplayer.data.pause
import com.tmplayer.data.pauseAll
import com.tmplayer.data.resume
import com.tmplayer.data.resumeAll
import com.tmplayer.data.start
import com.tmplayer.i18n.L
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.components.BigEmpty
import com.tmplayer.ui.components.ChoiceList
import com.tmplayer.ui.components.ScrollToTop
import com.tmplayer.ui.components.FastScroller
import com.tmplayer.ui.components.TvConfirm
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.components.rememberActionToast
import com.tmplayer.ui.components.rememberToast
import com.tmplayer.ui.components.PressTonalButton
import com.tmplayer.ui.components.PressOutlinedButton
import com.tmplayer.ui.components.PressIconButton
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.nav.BackHandler
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Focus
import com.tmplayer.ui.theme.GroupGap
import com.tmplayer.ui.theme.LocalDarkTheme
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tabular
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.Tv
import com.tmplayer.ui.theme.focusRing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * One video on this device, as the screen knows it: what names it, and what it holds on disk.
 *
 * [bytes] is what is actually on the disk rather than the size the message advertised, so a video
 * that stopped half way says how much room it is really taking and not how much it wanted.
 * [totalBytes] is what it wanted, kept beside it so a part-loaded row can say "710 MB of 1.4 GB"
 * instead of leaving the viewer to wonder why the figures on this screen do not add up.
 *
 * Downloads and cached videos are both rows, in different tabs, and [cached] says which: a
 * download is in the Downloads folder until the viewer deletes it, and a cached video is what
 * playing left behind, which the next play may take. [state] is where a download's file stands
 * against the index; [fileId] is the TDLib id resolved against this session, for the rows TDLib
 * still holds.
 */
internal data class DownloadRow(
    val key: String,
    val title: String,
    val bytes: Long,
    val totalBytes: Long,
    val complete: Boolean,
    val record: ResumeRecord,
    val chatTitle: String = "",
    val durationSec: Int = 0,
    val state: LocalDownloads.FileState = LocalDownloads.FileState.Present,
    val cached: Boolean = false,
    val fileId: Int = record.fileId,
) {
    /** Part loaded and not being fetched by anything: bytes sitting there for no one. */
    val partial: Boolean get() = !complete && bytes > 0

    /** Recorded as a download, with nothing left of it on the disk. */
    val missing: Boolean get() = !cached && state == LocalDownloads.FileState.Missing
}

/**
 * Everything this device has downloaded or is waiting for, what it costs, and the way to be rid
 * of it.
 *
 * Both form factors keep this list. The one-video-at-a-time arrangement on a television belongs
 * to the watch cache, which playing fills and the next play replaces; a download the viewer asked
 * for by name is kept on a TV exactly as it is on a phone, until it is deleted here. Keeping every
 * download until told otherwise is only a fair deal if the viewer can see them, so a phone reaches
 * this screen from the drawer and a television from the rail, and every control on it has to be
 * findable with a D-pad as well as a thumb.
 *
 * The page reads top to bottom (user, 2026-10-22): what TMPlayer uses and what is free, with the
 * one Free up space, whose review is the only place anything here is cleared in bulk; what is
 * coming down, while anything is; then the downloads with their order and Select. The settings
 * that used to sit among them (Remove after watching) are in Settings' Storage.
 *
 * Every row is a card: a card has an edge, so it is obvious where one video stops and the next
 * begins. On a phone a download's card plays on a tap and keeps the rest behind More; on a
 * television its buttons stay underneath it with their names written on them.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun DownloadsScreen(
    onPlay: (ResumeRecord) -> Unit,
    onBack: () -> Unit,
    /**
     * Opens with Free up space's review already up: for "Not enough space", and for Settings'
     * Storage, whose Free up space is this page's.
     */
    openFreeUp: Boolean = false,
    /**
     * Settings' Storage ticked these groups and pressed Clear: they are cleared whole, as the review
     * would with them ticked, as soon as the page has measured, then [onCleared] goes back.
     */
    clearGroups: Set<FreeUpReview.Group> = emptySet(),
    onCleared: (() -> Unit)? = null,
    /**
     * A video was refused for room ("Not enough space"), so the device counts as short and the
     * review leads with Low storage mode while it is off. False when Settings asked for the review.
     */
    askedForRoom: Boolean = openFreeUp,
    /**
     * Settings' Storage opened the review on this page: closing it without freeing anything goes
     * back there, not to a Downloads page nobody asked for. Null when the review is this page's own.
     */
    onFreeUpClosed: (() -> Unit)? = null,
    /** The way on from an empty page: the chats, where every video has its Download. */
    onBrowse: (() -> Unit)? = null,
    /** Beside it: Home, where a show's page has Download season. */
    onDownloadSeason: (() -> Unit)? = null,
    /** The television's storage line: the full storage page (Settings). Null opens Free up space here. */
    onOpenStorage: (() -> Unit)? = null,
    /** Where an auto-saved video's bytes are asked; a test answers it without Telegram. */
    tdFiles: com.tmplayer.data.TdFiles = com.tmplayer.data.TdFiles.Live,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = remember { SettingsStore(context) }
    val toast = rememberToast()
    val play = rememberHaptics()
    // The kids lock (CP57) leaves out the chats it does not allow here too: a download from one
    // of them would otherwise be a way round it.
    val allowedChats by com.tmplayer.data.ChatGate.allowed.collectAsStateWithLifecycle()
    val allHistory by settings.downloadHistory.collectAsStateWithLifecycle(initialValue = emptyList())
    // Under the kids lock nothing is sent to anyone else.
    val maySend = allowedChats == null
    val history = remember(allHistory, allowedChats) { com.tmplayer.data.KidsLock.records(allHistory, allowedChats) }
    // The page's order, remembered once for the page: newest, by name, or the largest first.
    val downloadsSort by settings.downloadsSort.collectAsStateWithLifecycle(initialValue = com.tmplayer.data.DownloadShelf.Sort.Newest)
    // What is arriving and what is behind it, which the finished-downloads record knows nothing
    // about until the file has landed. In the order the videos were asked for, which is the order
    // they will arrive in, so the list does not reshuffle itself as the figures move.
    // The bytes tick every second while something downloads. The page reads only what moves a row
    // or a heading ([steady]); the figures are read by the row that shows them ([LiveProgress]).
    val everyLive = OfflineDownloads.active.collectAsStateWithLifecycle()
    // Under the kids lock a download still arriving from a chat it leaves out is not named either.
    val live = remember(everyLive) {
        derivedStateOf {
            val allowed = allowedChats
            if (allowed == null) everyLive.value
            else everyLive.value.filterValues { com.tmplayer.data.KidsLock.allows(allowed, it.request.chatId) }
        }
    }
    val activeMap by remember(live) { derivedStateOf { live.value.mapValues { it.value.steady() } } }
    // Smart downloads (WP-84): what each show's last pass said, and whether one runs now.
    val keptReports by com.tmplayer.ui.browse.KeepNextDownloads.reports.collectAsStateWithLifecycle()
    val keptRunning by com.tmplayer.ui.browse.KeepNextDownloads.running.collectAsStateWithLifecycle()
    val keptShown = remember(keptReports, allowedChats) {
        keptReports.values.filter { allowedChats?.contains(it.show.chatId) != false }.sortedBy { it.title.lowercase() }
    }
    // Cards cancelled inside their Undo window ([cancelRow]) are already gone from the page.
    val cancelling = CancelWindow.shared
    val active = remember(activeMap, cancelling.pending) {
        activeMap.values.filter { it.fileId !in cancelling.pending }.sortedBy { it.order }
    }

    // Each waiting video's place in the queue, worked out once for the list rather than once for
    // every row in it. See where it is read, below.
    val queuePlaces = remember(active) {
        active.filter { it.stage == OfflineDownloads.Stage.Queued }
            .withIndex()
            .associate { (index, progress) -> progress.fileId to index }
    }

    // What watching left behind. None of it is a download and none of it was asked for, but every
    // byte of it is on the disk, and anything taking up room belongs where room is managed.
    val allCached by settings.cachedVideos.collectAsStateWithLifecycle(initialValue = emptyList())
    val cached = remember(allCached, allowedChats) { com.tmplayer.data.KidsLock.records(allCached, allowedChats) }

    var measuredRows by remember { mutableStateOf<List<DownloadRow>>(emptyList()) }
    var measuredCached by remember { mutableStateOf<List<DownloadRow>>(emptyList()) }
    // Screened as they are read, not as they are measured: a measurement is taken off the disk and
    // lands late, and the lock is asked of what is on screen.
    val rows by remember {
        derivedStateOf { com.tmplayer.data.KidsLock.filter(measuredRows, allowedChats) { it.record.chatId } }
    }
    val cachedRows by remember {
        derivedStateOf { com.tmplayer.data.KidsLock.filter(measuredCached, allowedChats) { it.record.chatId } }
    }
    // One list for what the viewer downloaded and what playing left behind (R2): the second wears an
    // "Auto-saved" tag and a Keep action, and is otherwise a row like any other.
    val everything = remember(rows, cachedRows) { rows + cachedRows }
    // Empty until the first measurement lands, never read during composition: reading the disk is
    // a blocking statvfs().
    var disk by remember { mutableStateOf(DiskInfo.EMPTY) }
    // The same measurement the Settings card draws, so the two panels cannot disagree about a
    // disk they are both looking at.
    var split by remember { mutableStateOf(StorageSplit.EMPTY) }
    // Which row the viewer pressed Delete on, and therefore what the dialog is about to remove.
    // The row rather than a bare boolean, because the dialog has to name the video: nothing here
    // may be deleted without being named first.
    var confirmingDelete by remember { mutableStateOf<DownloadRow?>(null) }
    // Which finished downloads are ticked, by the key their row is drawn with. Keys rather than
    // rows: the list behind them is rebuilt from TDLib whenever anything finishes, so a held row
    // would go stale the moment it mattered.
    var picked by remember { mutableStateOf<Set<String>>(emptySet()) }
    var picking by remember { mutableStateOf(false) }
    // Which tab is up. Opens on whichever has something in it: somebody who just queued three
    // videos wants the queue, and somebody opening this on a quiet phone wants what they have.
    var tab by rememberSaveable { mutableStateOf(COMPLETED) }
    var landedOnATab by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(active.isNotEmpty()) {
        if (landedOnATab) return@LaunchedEffect
        if (active.isNotEmpty()) tab = ONGOING
        landedOnATab = true
    }
    var confirmingDeleteMany by remember { mutableStateOf(false) }

    // A phone and a tablet draw one page: what is downloading (only while something is), then one
    // list of what is on this phone, grouped by show. The television keeps its two tabs (see
    // [TvDownloads]): a remote steps through one short list at a time better than down one long
    // page, and its tabs are the first thing it lands on.
    val onePage = isTouch()
    var freeingUp by remember { mutableStateOf(false) }
    // One-shot: the first close goes back to Settings; freeing something or a later open stays here.
    var closeReturns by remember { mutableStateOf(true) }
    // A Free up space run under way, and the line it left: what it freed, and what it had to leave.
    var freeUpBusy by remember { mutableStateOf(false) }
    var freeUpResult by remember { mutableStateOf<String?>(null) }
    // Turned on from the review: the line there then says it is on rather than vanishing.
    var lowStorageTurned by remember { mutableStateOf(false) }
    // Deletes so far, for the television's page to put the remote back on its tab after each.
    var deleted by remember { mutableStateOf(0) }
    // The row the remote goes to once the row it was on has left the list (deleted, cancelled):
    // the next one down, else the one above, and the tab only when none is left. Asked again with
    // each removal ([rowFocusAsked]), so the same row can be the answer twice running.
    var rowFocusKey by remember { mutableStateOf<String?>(null) }
    var rowFocusAsked by remember { mutableStateOf(0) }
    val rowFocus = remember { FocusRequester() }
    val remote = !isTouch()
    // The rows a Page or Channel key can land on (WP-12), by their lazy item key.
    val pageTiles = rememberPageTiles(settings)
    // The row the player was opened from: when the player closes the remote is on it again, not on
    // whatever the window picked (R2, "Back from the player returns focus to the opener").
    val opener = rememberOpenerMemory()
    RestoreOpenerOnResume(opener) { key ->
        if (remote) {
            rowFocusKey = key
            rowFocusAsked++
        }
    }
    // A row of the list, wearing the requester when it is the one the remote goes to next.
    val focusTarget: @Composable (String, @Composable () -> Unit) -> Unit = { key, card ->
        Box(Modifier.pageTile(pageTiles, key).then(if (remote && key == rowFocusKey) Modifier.focusRequester(rowFocus) else Modifier)) { card() }
    }

    /**
     * Once [gone] has been taken out (the list read again), the remote goes to the row after it
     * in [before], the order the list showed it in, or the one before it; to the tab when none
     * is left. A row that is still there (its file would not delete) keeps the remote itself.
     */
    fun landAfterRemoving(before: List<String>, gone: String, now: Set<String>) {
        if (!remote) return
        val next = rowAfterRemoving(before, gone, now)
        if (next == null) {
            deleted++
        } else {
            rowFocusKey = next
            rowFocusAsked++
        }
    }
    // The television's storage line says what Free up space did, for a notice's time.
    LaunchedEffect(freeUpResult) {
        val line = freeUpResult ?: return@LaunchedEffect
        if (!remote) return@LaunchedEffect
        kotlinx.coroutines.delay(com.tmplayer.ui.components.ToastTiming.durationMs(line, hasAction = false, remote = true))
        freeUpResult = null
    }
    LaunchedEffect(rowFocusAsked) {
        if (rowFocusAsked == 0 || rowFocusKey == null) return@LaunchedEffect
        // The row is composed a frame or two after the list changes; a request before then is lost.
        repeat(ROW_FOCUS_TRIES) {
            withFrameNanos { }
            if (runCatching { rowFocus.requestFocus() }.getOrDefault(false)) {
                rowFocusKey = null
                return@LaunchedEffect
            }
        }
        // Not on screen after all: the tab, as before.
        rowFocusKey = null
        deleted++
    }
    // Initially on, so the line that offers it does not flash in before the setting is read.
    val lowStorageOn by settings.lowStorageMode.collectAsStateWithLifecycle(initialValue = true)
    // Free up space opened by "Not enough space" opens once, when the figures are in.
    var freeUpOpened by rememberSaveable { mutableStateOf(false) }
    // BG-1: Android holding the app back in the background is the one thing proven to stop a
    // download, and only the viewer can lift it. Read again on every return from Settings.
    var backgroundRestricted by remember { mutableStateOf(backgroundRestricted(context)) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        backgroundRestricted = backgroundRestricted(context)
        onPauseOrDispose {}
    }
    // The other way a download stops: the phone closed the app while it ran (D6).
    var closedByThePhone by remember { mutableStateOf(false) }
    LaunchedEffect(active.isNotEmpty()) {
        closedByThePhone = active.isNotEmpty() && OfflineDownloads.cutOff &&
            withContext(Dispatchers.IO) { lastExitWasThePhone(context.applicationContext) }
    }
    val listState = rememberLazyListState()
    // The list's own height, which an empty section's message takes a share of as its least.
    val viewportPx by remember(listState) { derivedStateOf { listState.layoutInfo.viewportSize.height } }
    val viewport = with(androidx.compose.ui.platform.LocalDensity.current) { viewportPx.toDp() }

    fun leavePicking() {
        picking = false
        picked = emptySet()
    }

    // Save to folder. Its steps live in FolderExport, not here, so a rotation or the app going to
    // the background loses none of them: the question, the progress, the result. The screen only
    // draws them, and counts itself as watching so the end is not also said in the shade.
    val folder by FolderExport.state.collectAsStateWithLifecycle()
    androidx.compose.runtime.DisposableEffect(Unit) {
        FolderExport.watchers.incrementAndGet()
        onDispose { FolderExport.watchers.decrementAndGet() }
    }
    var removeAfterSaving by rememberSaveable { mutableStateOf(false) }
    // The folder the picker came back with, handled further down once the rows are counted.
    var pickedTree by remember { mutableStateOf<android.net.Uri?>(null) }
    // Offered where there is a folder picker that works: every phone and tablet. A television's
    // "picker" is a stub that answers Cancel at once (Android TV ships no DocumentsUI), so there
    // the button says why it cannot instead.
    val touch = isTouch()
    val canSaveToFolder = remember(touch) {
        touch && android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT_TREE)
            .resolveActivity(context.packageManager) != null
    }
    // Save to gallery: Movies/TMPlayer through MediaStore, Android 10 and later, on a phone or
    // tablet (a television has no gallery anyone looks at).
    val canSaveToGallery = touch && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q
    // Open folder (Raju pass 2, 7.5), as the desktop has it: only where the downloads are in a folder
    // the viewer picked, the one place a file manager may browse. In the app's own storage there is
    // nothing to open, and Keep's Save to folder and gallery are the way out of it.
    val downloadsFolder = remember(touch, AndroidStorage.currentRoot) {
        if (touch) com.tmplayer.data.OpenDownloadsFolder.target(context) else null
    }
    val openDownloadsFolder: (() -> Unit)? = downloadsFolder?.let { tree ->
        {
            if (!com.tmplayer.data.OpenDownloadsFolder.open(context, tree)) toast(L.downloadsOpenFolderFailed, ToastKind.Error, byPress = true)
        }
    }
    var explainingNoFolder by remember { mutableStateOf(false) }
    val folderPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree(),
    ) { tree ->
        if (tree == null) {
            FolderExport.pendingKeys = null
            FolderExport.dropPreparing()
        } else {
            pickedTree = tree
        }
    }

    // Only the rows that are still on the list. A selection that outlived its videos would offer
    // to delete or share things that are no longer there.
    val chosen = remember(picked, everything) { everything.filter { it.key in picked } }
    // The selection's running total, and a warning when it is more than the room left in the
    // folder saved to last (read off the main thread: it is a statfs()).
    val chosenBytes = remember(chosen) { chosen.sumOf { it.bytes } }
    var lastFolderFree by remember { mutableStateOf<Pair<String, Long>?>(null) }
    LaunchedEffect(picking, folder.outcome) {
        if (picking) lastFolderFree = withContext(Dispatchers.IO) { FolderExport.lastFolderFree() }
    }
    val chosenSize = if (chosen.isEmpty()) null else Translator.messages.formatter.bytes(chosenBytes)
    val chosenWarning = lastFolderFree?.takeIf { chosen.isNotEmpty() && chosenBytes > it.second }?.let { (name, free) ->
        L.downloadsSaveToFolderOverLast(free = Translator.messages.formatter.bytes(free), folder = name)
    }

    // Every row of the one list: a selection never reaches further than what the page shows.
    val shown = everything

    // A selection belongs to the tab it was made on. Carried across, its bar would sit under a
    // list of downloads it says nothing about.
    LaunchedEffect(tab) { if (!onePage && tab != COMPLETED) leavePicking() }

    BackHandler(enabled = picking) { leavePicking() }
    // Nothing is known until the first pass over TDLib has finished, and an empty list drawn in
    // the meantime reads as "you have downloaded nothing" rather than as "still counting".
    var counted by remember { mutableStateOf(false) }
    com.tmplayer.PerfReady("downloads", counted)

    /**
     * Measures a record against the disk, or drops it when there is nothing there any more.
     *
     * A row is kept as soon as it holds a byte, finished or not: half a video is still half a
     * gigabyte, and hiding it hides exactly the space the viewer came here looking for.
     */
    suspend fun measure(record: ResumeRecord): DownloadRow? {
        val row = DownloadRow(
            key = "kept_${record.chatId}_${record.messageId}",
            title = com.tmplayer.data.VideoCorrections.titleFor(record.chatId, record.messageId, record.title),
            bytes = 0,
            totalBytes = record.sizeBytes,
            complete = false,
            record = record,
            chatTitle = record.chatTitle,
            durationSec = record.durationSec,
        )
        // The index first: a download with a path is a file in the Downloads folder, measured on
        // the disk, and TDLib knows nothing about it any more.
        when (val state = LocalDownloads.stateOf(record)) {
            LocalDownloads.FileState.Present -> {
                val bytes = com.tmplayer.data.LocalVideo.of(null, record.localPath)?.length() ?: 0L
                return row.copy(bytes = bytes, complete = true, state = state)
            }
            LocalDownloads.FileState.Missing -> return row.copy(state = state)
            LocalDownloads.FileState.Legacy -> Unit
        }
        // From before downloads had a folder: still in TDLib's cache, asked of TDLib. Against the
        // proven file, since the saved number can name another video now; 0 answers nothing.
        val fileId = runCatchingCancellable {
            Td.provenFileId(record.chatId, record.messageId, record.fileId, record.sizeBytes)
        }.getOrNull() ?: 0
        val bytes = runCatchingCancellable { Td.localDownloadedBytes(fileId) }.getOrDefault(0L)
        val availability = runCatchingCancellable { Td.localFileAvailability(fileId) }
            .getOrDefault(LocalFileAvailability.Missing)
        // Nothing left of it: said, not hidden, so the viewer learns something took it.
        if (bytes <= 0 || availability == LocalFileAvailability.Missing) {
            return row.copy(state = LocalDownloads.FileState.Missing, fileId = fileId)
        }
        return row.copy(
            bytes = bytes,
            complete = availability == LocalFileAvailability.Complete,
            state = LocalDownloads.FileState.Legacy,
            fileId = fileId,
        )
    }

    /**
     * A video playing left behind, measured through TDLib, or null when nothing of it is left.
     * One that is also a download is the download's, and is listed there instead.
     */
    suspend fun measureCached(record: ResumeRecord, downloaded: Set<Pair<Long, Long>>): DownloadRow? {
        if ((record.chatId to record.messageId) in downloaded) return null
        val fileId = runCatchingCancellable {
            tdFiles.provenFileId(record.chatId, record.messageId, record.fileId, record.sizeBytes)
        }.getOrNull() ?: return null
        val bytes = runCatchingCancellable { tdFiles.localDownloadedBytes(fileId) }.getOrDefault(0L)
        if (bytes <= 0) return null
        val availability = runCatchingCancellable { Td.localFileAvailability(fileId) }
            .getOrDefault(LocalFileAvailability.Missing)
        return DownloadRow(
            key = "cached_${record.chatId}_${record.messageId}",
            title = com.tmplayer.data.VideoCorrections.titleFor(record.chatId, record.messageId, record.title),
            bytes = bytes,
            totalBytes = record.sizeBytes,
            complete = availability == LocalFileAvailability.Complete,
            record = record,
            chatTitle = record.chatTitle,
            durationSec = record.durationSec,
            cached = true,
            fileId = fileId,
        )
    }

    /**
     * Re-measures the disk and rebuilds every row.
     *
     * All of it on [Dispatchers.IO]. Callers are `LaunchedEffect`s, which resume on the Main
     * dispatcher, and one pass is a `statvfs()`, several TDLib round trips per record and a
     * `walkTopDown` of five media directories with a `length()` on every file in them: left on
     * Main that is a frozen screen on entry and again every time a download finishes.
     *
     * The state is written once, at the end, back on the caller's dispatcher.
     */
    suspend fun refresh(known: List<ResumeRecord>) {
        data class Measured(
            val rows: List<DownloadRow>,
            val cached: List<DownloadRow>,
            val split: StorageSplit,
            val disk: DiskInfo,
        )

        val measured = withContext(Dispatchers.IO) {
            val readDisk = DiskSpace.read(context)
            val measuredSplit = runCatchingCancellable { StorageSplit.measure(context) }
                .getOrDefault(StorageSplit.EMPTY)
            // Every record measured at once rather than one after another: they are independent
            // questions of TDLib, and fifty of them fifty waits deep reads as a hang.
            val keptRows = known
                .map { async { measure(it) } }
                .awaitAll()
                .filterNotNull()
            val downloadedMessages = known.map { it.chatId to it.messageId }.toSet()
            val cachedNow = runCatchingCancellable { settings.cachedVideosNow() }.getOrDefault(emptyList())
                .map { async { measureCached(it, downloadedMessages) } }
                .awaitAll()
                .filterNotNull()

            Measured(keptRows, cachedNow, measuredSplit, readDisk)
        }

        measuredRows = measured.rows
        measuredCached = measured.cached
        split = measured.split
        disk = measured.disk
        counted = true
    }

    // One trigger, not three. These keys all change together when a download finishes, and three
    // separate effects would interleave three passes of the audit above, each writing `rows` when
    // it finished, so the slowest could land last and put stale figures back on screen.
    LaunchedEffect(history, cached.map { it.fileId }, active.size) { refresh(history) }
    LaunchedEffect(counted) {
        if (!counted || !openFreeUp || freeUpOpened) return@LaunchedEffect
        freeUpOpened = true
        freeingUp = true
    }
    fun share(ticked: List<DownloadRow>) {
        scope.launch {
            // The records never knew whether their chat restricts saving content, and a channel can
            // turn it on after the fact, so Telegram is asked at the moment of handing them on.
            val these = ticked.filter { Td.maySave(it.record.chatId, it.record.messageId) }
            if (these.isEmpty()) {
                toast(ContentProtection.NOT_SAVABLE)
                return@launch
            }
            val files = these.mapNotNull { row ->
                val record = row.record
                // The download's own file when it has one; otherwise TDLib's, through the id this
                // session knows it by rather than the one saved with the row.
                val path = LocalDownloads.shareablePath(settings, record.chatId, record.messageId, row.fileId, record.sizeBytes)
                path?.let { it to record.title }
            }
            val intent = ShareMedia.intentFor(context, files)
            if (intent == null) {
                // All of them part downloaded or gone. Saying so beats an empty share sheet,
                // which reads as the button being broken.
                toast(L.downloadsNothingToShare)
                return@launch
            }
            runCatching { context.startActivity(intent) }
                .onFailure { toast(L.downloadsNoShareApp, ToastKind.Error, byPress = true) }
            leavePicking()
        }
    }

    /**
     * Removes one video, whichever of the three kinds it is.
     *
     * The record is only forgotten once the file has actually gone. Forgetting it regardless would
     * leave bytes on the disk with nothing on this screen pointing at them, which is the one state
     * this screen exists to prevent.
     *
     * @return whether it went, so a file that would not delete is said rather than left on the
     *   list without a word.
     */
    suspend fun removeOne(row: DownloadRow, owner: com.tmplayer.data.AccountStamp): Boolean =
        withContext(Dispatchers.IO + com.tmplayer.data.AccountOwner(owner)) {
            if (!com.tmplayer.data.OwnedSessions.mayAct(owner)) return@withContext false
            val record = row.record
            // A download is deleted through the index, in the folder or, from before it, in TDLib.
            if (!row.cached) return@withContext LocalDownloads.removeByUser(settings, record)
            // A saved id can name another video's file after a restart, so only the proven one is
            // deleted. Without proof nothing is deleted, the row stays and the failure is said.
            val fileId = runCatchingCancellable {
                Td.provenFileId(record.chatId, record.messageId, record.fileId, record.sizeBytes)
            }.getOrNull() ?: return@withContext false
            if (!com.tmplayer.data.OwnedSessions.mayAct(owner)) return@withContext false
            val _ = runCatchingCancellable { Td.deleteFile(fileId, "removed by the viewer") }.logFailure("DownloadsScreen", "deleteFile")
            val left = runCatchingCancellable { Td.localDownloadedBytes(fileId) }.getOrDefault(0L)
            if (left > 0) return@withContext false
            settings.forgetCachedVideo(record.chatId, record.messageId)
            true
        }

    /**
     * Puts a video into the download queue: a cached one, which moves into Downloads straight away,
     * or a part downloaded one, which finishes and then moves.
     */
    fun saveToDownloads(row: DownloadRow) {
        scope.launch {
            // Asked here for the same reason [share] asks: a cached video may come from a chat that
            // lets it be watched and nothing more, and the cache record cannot say so.
            if (!Td.maySave(row.record.chatId, row.record.messageId)) {
                toast(ContentProtection.NOT_SAVABLE)
                return@launch
            }
            OfflineDownloads.start(context, row.record.toMediaItem().copy(fileId = row.fileId), row.chatTitle)
            // Not said: the row moves to Downloading, or its bar starts moving again.
            if (row.cached) {
                tab = ONGOING
                // The page's Downloading section is at the top: show it arriving there.
                if (onePage) listState.animateScrollToItem(0)
            }
        }
    }

    /** Stops a download and deletes what it had fetched ([OfflineDownloads.deletePart]). */
    suspend fun dropUnfinished(fileId: Int) {
        val request = OfflineDownloads.active.value[fileId]?.request
        OfflineDownloads.cancel(context, fileId)
        if (request == null) return
        withContext(Dispatchers.IO) { val _ = runCatchingCancellable { OfflineDownloads.deletePart(settings, request) }.logFailure("DownloadsScreen", "OfflineDownloads.deletePart") }
    }

    // Free up space's review, from the same measurement the page draws: the groups in the order
    // the sheet lists them, each item keyed as its row is. A download still coming down, and a
    // file open in the player, are listed as kept rather than left out, so the figures add up.
    // Worked out when the sheet or a clear reads it: the downloads' bytes go on ticking.
    val reviewSections by remember(live) { derivedStateOf {
        // The downloads that stopped part way or are still arriving, with what each holds here:
        // the Unfinished group, where the ones still coming down are listed as kept.
        val unfinished = live.value.values
            .filter { it.fileId !in cancelling.pending && it.downloadedBytes > 0 }
            .sortedBy { it.order }
        val coming = unfinished.map { it.fileId }.toSet()
        fun playing(fileId: Int) = if (com.tmplayer.data.WatchCache.isPlaying(fileId)) FreeUpReview.Lock.Playing else null
        val recent = com.tmplayer.data.StorageLedger.oncePerFile(cachedRows.filter { it.fileId !in coming }, { it.fileId }, { it.bytes })
        val kept = rows.filter { !it.missing && it.bytes > 0 }.sortedByDescending { it.bytes }
        listOf(
            FreeUpReview.Section(
                FreeUpReview.Group.Unfinished,
                unfinished.sumOf { it.downloadedBytes },
                items = unfinished.map { p ->
                    val busy = p.stage == OfflineDownloads.Stage.Running || p.stage == OfflineDownloads.Stage.Moving
                    FreeUpReview.Item(
                        key = p.fileId.toString(),
                        title = com.tmplayer.data.VideoCorrections.titleFor(p.request.chatId, p.request.messageId, p.title),
                        bytes = p.downloadedBytes,
                        lock = if (busy) FreeUpReview.Lock.Downloading else null,
                    )
                },
            ),
            FreeUpReview.Section(
                FreeUpReview.Group.Recent,
                recent.sumOf { it.bytes },
                count = recent.size,
                items = recent.map { FreeUpReview.Item(it.key, it.title, it.bytes, playing(it.fileId)) },
            ),
            // A leftover file has no chat to ask the kids lock about, so under it none is named.
            FreeUpReview.Section(
                FreeUpReview.Group.Unmatched,
                if (allowedChats == null) split.strayBytes else 0L,
                items = if (allowedChats == null) split.strays.map { FreeUpReview.Item(it.path, it.title, it.bytes) } else emptyList(),
            ),
            FreeUpReview.Section(FreeUpReview.Group.Pictures, split.pictureBytes),
            FreeUpReview.Section(
                FreeUpReview.Group.Downloads,
                kept.sumOf { it.bytes },
                items = kept.map { FreeUpReview.Item(it.key, it.title, it.bytes, playing(it.fileId)) },
            ),
        )
    } }

    /**
     * Free up space: what the review has ticked, group by group, each through the one way this
     * page removes that kind of thing. A download that started again, or a file the player opened,
     * since the sheet was drawn is left and counted as left. Once started it runs to the end even
     * if the page goes, so a file is never half handled; the line it leaves says what it freed.
     */
    fun freeUp(picks: FreeUpReview.Picks, done: (String) -> Unit = {}) {
        if (freeUpBusy) return
        val owner = com.tmplayer.data.Accounts.stamp
        val sections = reviewSections
        val keptRows = rows
        val recentRows = cachedRows
        val strays = split.strays
        freeingUp = false
        closeReturns = false
        freeUpBusy = true
        freeUpResult = null
        scope.launch {
            val outcome = withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO + com.tmplayer.data.AccountOwner(owner)) {
                var freed = 0L
                var skipped = 0
                for (section in sections) {
                    if (!com.tmplayer.data.OwnedSessions.mayAct(owner)) break
                    when (section.group) {
                        FreeUpReview.Group.Unfinished -> FreeUpReview.picked(picks, section).forEach { item ->
                            if (!com.tmplayer.data.OwnedSessions.mayAct(owner)) return@forEach
                            val now = OfflineDownloads.active.value.values.firstOrNull { it.fileId.toString() == item.key }
                            when {
                                now == null -> Unit
                                now.stage == OfflineDownloads.Stage.Running || now.stage == OfflineDownloads.Stage.Moving -> skipped++
                                else -> {
                                    dropUnfinished(now.fileId)
                                    // Counted once its bytes are gone: a part file that is also the
                                    // recently played video is kept for that, and frees nothing.
                                    if (runCatchingCancellable { Td.localDownloadedBytes(now.fileId) }.getOrDefault(0L) > 0) skipped++ else freed += item.bytes
                                }
                            }
                        }
                        FreeUpReview.Group.Recent, FreeUpReview.Group.Downloads -> {
                            val pool = if (section.group == FreeUpReview.Group.Recent) recentRows else keptRows
                            FreeUpReview.picked(picks, section).forEach { item ->
                                if (!com.tmplayer.data.OwnedSessions.mayAct(owner)) return@forEach
                                val row = pool.firstOrNull { it.key == item.key } ?: return@forEach
                                when {
                                    com.tmplayer.data.WatchCache.isPlaying(row.fileId) -> skipped++
                                    runCatchingCancellable { removeOne(row, owner) }.getOrDefault(false) -> freed += item.bytes
                                    else -> skipped++
                                }
                            }
                        }
                        FreeUpReview.Group.Unmatched -> FreeUpReview.picked(picks, section).forEach { item ->
                            if (!com.tmplayer.data.OwnedSessions.mayAct(owner)) return@forEach
                            val stray = strays.firstOrNull { it.path == item.key } ?: return@forEach
                            if (runCatching { com.tmplayer.data.WatchCache.forget(context, stray) }.getOrDefault(false)) freed += item.bytes else skipped++
                        }
                        // What the clear really gave back, measured again after it (Q2).
                        FreeUpReview.Group.Pictures -> if (FreeUpReview.wholePicked(picks, section) && com.tmplayer.data.OwnedSessions.mayAct(owner)) {
                            freed += runCatchingCancellable { com.tmplayer.data.StorageLedger.clearPictures() }.getOrDefault(0L)
                        }
                    }
                }
                FreeUpReview.Outcome(freed, skipped)
            }
            // Whatever happens to the page now (the viewer left mid-clear), the line is kept and said.
            try {
                refresh(history)
            } finally {
                freeUpBusy = false
                freeUpResult = com.tmplayer.ui.components.freeUpResult(outcome)
                done(freeUpResult.orEmpty())
            }
            // The button the remote was on may be off now (nothing left to free): back to the tab.
            deleted++
        }
    }

    // Settings' Clear: the ticked groups through the run above, once, then the line it left and back.
    var clearedFromSettings by remember { mutableStateOf(false) }
    val leftPage = remember { booleanArrayOf(false) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { leftPage[0] = true } }
    LaunchedEffect(counted) {
        if (!counted || clearGroups.isEmpty() || clearedFromSettings) return@LaunchedEffect
        clearedFromSettings = true
        if (freeUpBusy) {
            // A clear is already running: say so and go back rather than sit on this page.
            toast(L.downloadsReviewFreeing)
            onCleared?.invoke()
            return@LaunchedEffect
        }
        val picks = FreeUpReview.Picks(reviewSections.filter { it.group in clearGroups }.flatMap { it.ids }.toSet())
        freeUp(picks) { line ->
            toast(line)
            // Not back to Settings when the viewer has already gone elsewhere.
            if (!leftPage[0]) onCleared?.invoke()
        }
    }

    fun delete(row: DownloadRow, done: () -> Unit = {}) {
        val owner = com.tmplayer.data.Accounts.stamp
        scope.launch {
            val removed = removeOne(row, owner)
            if (!removed) toast(L.downloadsDeleteFailed(file = row.title), ToastKind.Error, byPress = true)
            // `history` here is still the list from before: measured as it is, the deleted row came
            // back as "File missing" for a moment and the remote stayed on it, then fell to a tab.
            refresh(if (removed) history.filterNot { it.chatId == row.record.chatId && it.messageId == row.record.messageId } else history)
            done()
        }
    }

    /** A row whose file is gone: there is nothing to confirm deleting, only a record to drop. */
    /**
     * Download again on a row whose file went (HX21): the message as Telegram has it now, through
     * the same plan as any Download (room first, saving allowed). A message gone for good says so
     * and keeps the row for Remove; no answer says Telegram could not be reached. The row stays
     * until the new file lands, which writes the record again.
     */
    fun downloadAgain(row: DownloadRow) {
        scope.launch {
            when (val lookup = Td.lookupMedia(row.record.chatId, row.record.messageId)) {
                is com.tmplayer.data.MessageLookup.Found -> {
                    if (!lookup.item.canBeSaved) {
                        toast(ContentProtection.NOT_SAVABLE)
                        return@launch
                    }
                    com.tmplayer.ui.browse.queueDownloads(context, settings, listOf(lookup.item), byPress = true) { row.chatTitle }?.let(toast)
                }
                is com.tmplayer.data.MessageLookup.Gone -> toast(com.tmplayer.data.GoneVideos.openMessage(lookup.reason))
                com.tmplayer.data.MessageLookup.Unreachable -> toast(L.errorsOffline)
            }
        }
    }

    fun removeMissing(row: DownloadRow, done: () -> Unit = {}) {
        val owner = com.tmplayer.data.Accounts.stamp
        scope.launch {
            // A download from before the folder is still TDLib's, and reads as missing while its
            // file is not proven: its record goes only the way any removal does.
            if (row.record.localPath == null) {
                delete(row, done)
                return@launch
            }
            withContext(Dispatchers.IO) { settings.forgetDownload(row.record.chatId, row.record.messageId, owner = owner) }
            // The row leaving is the answer. Without it in `history`, as delete() measures, or it
            // stays a moment longer and takes the remote with it when it goes.
            refresh(history.filterNot { it.chatId == row.record.chatId && it.messageId == row.record.messageId })
            done()
        }
    }

    /**
     * Save to folder (one video or a selection): the system's folder picker, then the
     * confirmation with the sizes and the room there (FolderExport.prepare), then the copy with its
     * progress and Cancel, then a toast for a whole run or a dialog that names everything skipped,
     * failed or stopped. The downloads stay where they are unless the confirmation's "Remove from
     * TMPlayer's downloads after saving" was ticked.
     */
    fun saveToFolder(ticked: List<DownloadRow>) {
        if (ticked.isEmpty()) return
        if (!canSaveToFolder) {
            explainingNoFolder = true
            return
        }
        if (FolderExport.busy) {
            toast(L.downloadsSaveToFolderBusy)
            return
        }
        scope.launch {
            // One video from a chat that forbids saving is said at once, before any picker opens.
            if (ticked.size == 1 && !Td.maySave(ticked[0].record.chatId, ticked[0].record.messageId)) {
                toast(ContentProtection.NOT_SAVABLE)
                return@launch
            }
            FolderExport.pendingKeys = ticked.map { it.key }
            runCatching { folderPicker.launch(null) }.onFailure {
                FolderExport.pendingKeys = null
                explainingNoFolder = true
            }
        }
    }

    /**
     * Save to gallery (one video or a selection): as Save to folder without the picker, so the
     * confirmation with the sizes and the room left comes up at once, then the copy with its
     * progress here and in the notification, then the same toast or summary.
     */
    fun saveToGallery(ticked: List<DownloadRow>) {
        if (ticked.isEmpty() || !canSaveToGallery) return
        if (FolderExport.busy) {
            toast(L.downloadsSaveBusy)
            return
        }
        val candidates = ticked.map { row ->
            FolderExport.Candidate(row.key, row.record, row.fileId, row.title, whole = !row.cached && !row.missing && row.complete)
        }
        com.tmplayer.platform.Background.scope.launch {
            // One video from a chat that forbids saving is said at once, with no question first.
            if (ticked.size == 1 && !Td.maySave(ticked[0].record.chatId, ticked[0].record.messageId)) {
                withContext(Dispatchers.Main) { toast(ContentProtection.NOT_SAVABLE) }
                return@launch
            }
            FolderExport.prepare(context.applicationContext, null, candidates, settings)
        }
    }

    // The picker's answer, once the rows it was opened for are on the list again (after a
    // rotation they are measured afresh). A row deleted meanwhile is simply not in the plan.
    LaunchedEffect(pickedTree, counted) {
        val tree = pickedTree ?: return@LaunchedEffect
        if (!counted) return@LaunchedEffect
        pickedTree = null
        val keys = FolderExport.pendingKeys.orEmpty().toSet()
        FolderExport.pendingKeys = null
        val chosenNow = everything.filter { it.key in keys }
        if (chosenNow.isEmpty()) return@LaunchedEffect
        val candidates = chosenNow.map { row ->
            FolderExport.Candidate(row.key, row.record, row.fileId, row.title, whole = !row.cached && !row.missing && row.complete)
        }
        // Off the screen's own scope: the list is measured again on the way back from the picker,
        // which restarts this effect, and a preparation tied to it was cancelled half way and
        // reported as a lost folder (POCO M2 Pro, 2026-10-22). Its answer arrives through
        // FolderExport.state whatever the screen does meanwhile.
        com.tmplayer.platform.Background.scope.launch {
            FolderExport.prepare(context.applicationContext, tree, candidates, settings)
        }
    }

    // The end of a run: a toast when every video went, the dialog otherwise. The list is measured
    // again either way, since a removal after saving changes it.
    LaunchedEffect(folder.outcome) {
        val outcome = folder.outcome ?: return@LaunchedEffect
        if (outcome.copied > 0) leavePicking()
        if (outcome.moved > 0) refresh(history)
        if (outcome.clean) {
            toast(outcome.headline + (if (outcome.moved > 0) ". " + L.downloadsSaveToFolderMoved(count = outcome.moved) else ""))
            FolderExport.consume()
        }
    }

    fun deleteMany(these: List<DownloadRow>) {
        val owner = com.tmplayer.data.Accounts.stamp
        scope.launch {
            val stuck = these.filterNot { removeOne(it, owner) }
            stuck.firstOrNull()?.let { toast(L.downloadsDeleteFailed(file = it.title), ToastKind.Error, byPress = true) }
            leavePicking()
            refresh(history)
        }
    }

    // The downloads as both lists draw them (the phone's page, the television's Downloaded tab).
    // The episodes of one show sit together under its name, in watching order, and every other
    // video stands on its own, newest first. The rows
    // and every action on them are the tabs' own; only the order and the headings are new.
    val shelf = remember(everything, downloadsSort) {
        com.tmplayer.data.DownloadShelf.arrange(everything,{ it.record.toMediaItem() }, { it.key }, { it.record.updatedAt }, sort = downloadsSort)
    }
    // The downloads' rows in the order the list shows them, for where the remote goes after one.
    val keptOrder = remember(shelf) {
        shelf.flatMap { entry ->
            when (entry) {
                is com.tmplayer.data.DownloadShelf.Entry.Single -> listOf(entry.row.key)
                is com.tmplayer.data.DownloadShelf.Entry.Show -> entry.episodes.map { it.key }
            }
        }
    }
    // Read once the removal has run, when the list composed earlier is out of date.
    // The states themselves: `everything` as this composition saw it still holds the row that went.
    fun keptNow(): Set<String> = (rows + cachedRows).mapTo(HashSet()) { it.key }
    fun activeNow(): Set<String> = live.value.values.mapTo(HashSet()) { "active_${it.fileId}" }
    val activeOrder = remember(active) { active.map { "active_${it.fileId}" } }
    // Cancel on a touch screen is undoable (7.2): the card leaves at once and the download waits,
    // paused, with its part file, for [CANCEL_UNDO_MS]; Undo brings the card back and resumes it, and
    // only after the window is the part file deleted. Each cancel has a token, so an Undo and a
    // second Cancel never finish one another's window. The window outlives the page: rotating or
    // leaving inside it still ends with the part file deleted, as the card promised.
    val undoToast = rememberActionToast()
    // A remote cannot reach a toast, so there Cancel asks first when the download is running (a
    // running one has bytes to lose); on Yes the row goes with the remote on it, on to the next one down.
    val stopRow: (OfflineDownloads.Progress) -> Unit = { progress ->
        val before = activeOrder
        scope.launch {
            dropUnfinished(progress.fileId)
            // The download service takes it off the queue a moment after it is asked to.
            kotlinx.coroutines.withTimeoutOrNull(ROW_GONE_WAIT_MS) {
                OfflineDownloads.active.first { queue -> queue.values.none { it.fileId == progress.fileId } }
            }
            landAfterRemoving(before, "active_${progress.fileId}", activeNow())
        }
    }
    val askStop = com.tmplayer.ui.components.rememberStopDownload(stop = stopRow)
    val cancelRow: (OfflineDownloads.Progress) -> Unit = { progress ->
        // A failed card's word is Dismiss: nothing is running, so there is nothing to bring back.
        if (touch && progress.stage != OfflineDownloads.Stage.Failed) {
            val id = progress.fileId
            val wasPaused = progress.stage == OfflineDownloads.Stage.Paused
            OfflineDownloads.pause(context, id)
            val token = cancelling.begin(id)
            undoToast(L.downloadsCancelled, L.browseUndo, byPress = true) {
                if (cancelling.undo(id, token) && !wasPaused) OfflineDownloads.resume(context, id)
            }
            // Not the page's scope: that dies with the page or a rotation, and the window must end
            // either way with the part file gone.
            cancelling.schedule(com.tmplayer.platform.Background.scope, CANCEL_UNDO_MS, id, token, ::dropUnfinished)
        } else {
            askStop(progress)
        }
    }
    // Newest, Name and Largest over the downloads, once there are two to put in order.
    // Play random, beside them: one of the finished downloads, unwatched first, never the one that
    // just played (PlayRandom). Nothing for a list with no finished video.
    val watchedStore = remember(context) { com.tmplayer.data.WatchedStore(context) }
    val watchedNow by remember(watchedStore) { watchedStore.watched }.collectAsStateWithLifecycle(initialValue = emptyMap())
    val playRandom: (() -> Unit)? = everything.filter { it.complete && !it.missing && it.bytes > 0 }.takeIf { it.isNotEmpty() }?.let { playable ->
        {
            com.tmplayer.data.PlayRandom.next(
                scope = com.tmplayer.data.PlayRandom.DOWNLOADS_SCOPE,
                items = playable,
                id = { it.key },
                watched = { SettingsStore.progressKey(it.record.chatId, it.record.messageId) in watchedNow },
            )?.let { onPlay(it.record) }
        }
    }
    val sortChips: @Composable () -> Unit = {
        DownloadsSortChips(downloadsSort, playRandom) { picked -> scope.launch { settings.setDownloadsSort(picked) } }
    }
    val keptCard: @Composable (DownloadRow, GroupPlace?) -> Unit = { row, place -> focusTarget(row.key) {
        DownloadCard(
            row = row,
            place = place,
            picking = picking,
            checked = row.key in picked,
            // An auto-saved video plays as it is, part loaded or not: Keep is its own button.
            onPlay = {
                if (row.partial && !row.cached) {
                    saveToDownloads(row)
                } else {
                    opener.opened(row.key)
                    onPlay(row.record)
                }
            },
            onKeep = if (row.cached) ({ saveToDownloads(row) }) else null,
            onShare = if (maySend) ({ share(listOf(row)) }) else null,
            // Phones and tablets only: a television draws TvDownloadRow.
            onSaveToFolder = if (canSaveToFolder) ({ saveToFolder(listOf(row)) }) else null,
            onSaveToGallery = if (canSaveToGallery) ({ saveToGallery(listOf(row)) }) else null,
            onDownloadAgain = { downloadAgain(row) },
            onDelete = {
                if (row.missing) {
                    val before = keptOrder
                    removeMissing(row) { landAfterRemoving(before, row.key, keptNow()) }
                } else {
                    confirmingDelete = row
                }
            },
            onToggle = { picked = if (row.key in picked) picked - row.key else picked + row.key },
            onHold = {
                picking = true
                picked = picked + row.key
            },
        )
    } }
    // What "Auto-saved" means, once, over the list that has such a video in it.
    // Closable for good; a closed note takes no list item at all.
    val autoSavedState = com.tmplayer.ui.components.rememberNoteDismissal(com.tmplayer.data.CardIds.NOTE_AUTO_SAVED)
    // What the note promises is what the rule does here: several videos kept, or only the last one.
    var keepsOne by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(cachedRows) {
        val held = cachedRows.sumOf { it.bytes }
        keepsOne = withContext(Dispatchers.IO) { WatchCache.keepsOne(context, held) }
    }
    val autoSavedNote: @Composable () -> Unit = {
        com.tmplayer.ui.components.DismissibleNote(
            com.tmplayer.data.CardIds.NOTE_AUTO_SAVED,
            if (keepsOne == true) L.downloadsAutoSavedOneNote else L.downloadsAutoSavedNote,
            Modifier.padding(start = TEXT_EDGE, end = TEXT_EDGE, top = 4.dp, bottom = 4.dp),
            dismissal = autoSavedState,
        )
    }
    // The top of the page: what TMPlayer uses and what is free, and the one Free up space. Every
    // way to clear a part of it (the chart's legend, the cards' Delete on Recently played and the
    // unmatched files, Delete all) is in the review this opens.
    val storageCard: @Composable () -> Unit = {
        StorageSummary(
            figures = split.chart(disk),
            measured = counted && disk.totalBytes > 0,
            busy = freeUpBusy,
            result = freeUpResult,
            onFreeUp = { if (!freeUpBusy) freeingUp = true },
        )
    }
    // A list at its top stays on the first item it showed, which would leave a download that just
    // started out of sight above the storage line: stay at the top instead.
    val running = active.isNotEmpty()
    val wasRunning = remember { booleanArrayOf(running) }
    androidx.compose.runtime.SideEffect {
        if (running != wasRunning[0]) {
            wasRunning[0] = running
            if (running && listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0) {
                listState.requestScrollToItem(0)
            }
        }
    }
    val pageBody: LazyListScope.() -> Unit = {
        // With nothing on its way the storage line leads; what is running stands above it.
        if (active.isEmpty()) item(key = "storage") { storageCard() }
        if (touch && (backgroundRestricted || closedByThePhone) && active.isNotEmpty()) {
            item(key = "background-restricted") {
                BackgroundRestrictedNotice(if (backgroundRestricted) L.downloadsBackgroundRestricted else L.downloadsStoppedByPhone)
            }
        }
        // Only while something is on its way: a Downloading heading over nothing is a section to
        // read past on every visit.
        if (active.isNotEmpty()) {
            item(key = "h-active") {
                QueueHeading(
                    title = queueHeading(active),
                    bulk = if (active.size > 1) {
                        if (active.any { it.busy }) L.commonPauseAll else L.commonResumeAll
                    } else {
                        null
                    },
                    onBulk = {
                        play(Haptic.Tap)
                        if (active.any { it.busy }) OfflineDownloads.pauseAll(context) else OfflineDownloads.resumeAll(context)
                    },
                )
            }
            items(active, key = { "active_${it.fileId}" }) { steady ->
                LiveProgress(live, steady) { progress ->
                    ActiveDownloadCard(
                        progress = progress,
                        place = queuePlaces[progress.fileId] ?: -1,
                        onPause = { play(Haptic.Tap); OfflineDownloads.pause(context, progress.fileId) },
                        onResume = { play(Haptic.Tap); OfflineDownloads.resume(context, progress.fileId) },
                        // The row goes with the remote on it: on to the next one, as after a delete.
                        onCancel = { cancelRow(progress) },
                        onFreeUp = { freeingUp = true },
                    )
                }
            }
            item(key = "storage") { storageCard() }
        }
        item(key = "h-done") {
            SectionHeading(
                if (everything.isEmpty()) L.downloadsOnThisPhone else L.downloadsOnThisPhoneCount(count = everything.size),
                action = openDownloadsFolder?.let { L.downloadsOpenFolder to it },
            )
        }
        if (everything.size > 1) {
            item(key = "sort") { sortChips() }
        }
        shelf.forEach { entry ->
            when (entry) {
                is com.tmplayer.data.DownloadShelf.Entry.Single -> {
                    item(key = entry.key) { keptCard(entry.row, null) }
                }
                is com.tmplayer.data.DownloadShelf.Entry.Show -> {
                    item(key = entry.key) {
                        ShowHeading(
                            title = entry.title,
                            detail = listOf(
                                if (entry.pieces) L.gridPartsCount(entry.episodes.size) else L.seriesEpisodesCount(count = entry.episodes.size),
                                Translator.messages.formatter.bytes(entry.episodes.sumOf { it.bytes }),
                            ).joinToString(DOT),
                        )
                    }
                    // The episodes are one grouped card under their heading.
                    val places = groupPlaces(List(entry.episodes.size) { 0 })
                    itemsIndexed(entry.episodes, key = { _, it -> it.key }) { at, row -> keptCard(row, places[at]) }
                }
            }
        }
        // The notes come after the videos, so the videos start on the first screen.
        if (cachedRows.isNotEmpty() && keepsOne != null && autoSavedState.shown) item(key = "auto-note") { autoSavedNote() }
        if (everything.isNotEmpty() && onDownloadSeason != null) item(key = "season-link") { SeasonLink(onDownloadSeason) }
        // Kept for you (WP-84): one line a show with smart downloads on, saying what it keeps or why not.
        if (keptShown.isNotEmpty() || keptRunning) item(key = "kept-for-you") { KeptForYou(keptShown, keptRunning) }
        if (counted && everything.isEmpty()) {
            item(key = "e-done") {
                EmptyState(0.4f, viewport) {
                    BigEmpty(
                        L.downloadsEmptyDownloaded(folder = LegacyDownloads.FOLDER),
                        icon = TmIcons.Download,
                        actionLabel = onBrowse?.let { browseLabel() },
                        onAction = browseAction(onBrowse),
                        secondLabel = onDownloadSeason?.let { L.downloadsEmptySeason },
                        onSecondAction = onDownloadSeason,
                        linkLabel = openDownloadsFolder?.let { L.downloadsOpenFolder },
                        onLink = openDownloadsFolder,
                        scrollable = false,
                    )
                }
            }
            // The sponsor flow's quiet line under the empty page (place 7), a phone's and a tablet's only.
            item(key = "sponsor-quiet") { com.tmplayer.ui.sponsor.SponsorQuietRow(Modifier.padding(horizontal = 16.dp)) }
        }
    }
    // The television's list, one video per row. The storage line, the tabs and the sort pill
    // stand above the grid (see TvDownloads), so the first nine videos are on screen on opening.
    var menuKey by remember { mutableStateOf<String?>(null) }
    var detailsKey by remember { mutableStateOf<String?>(null) }
    val watchNow by settings.watchProgress.collectAsStateWithLifecycle(initialValue = emptyMap())
    val firstFocus = remember { FocusRequester() }
    // The television's two groups, each in the page's order with a show's episodes together.
    val tvArranged = remember(shelf) {
        shelf.flatMap { entry ->
            when (entry) {
                is com.tmplayer.data.DownloadShelf.Entry.Single -> listOf(entry.row)
                is com.tmplayer.data.DownloadShelf.Entry.Show -> entry.episodes
            }
        }
    }
    val tvKept = remember(tvArranged) { tvArranged.filter { !it.cached } }
    val tvAuto = remember(tvArranged) { tvArranged.filter { it.cached } }
    val tvKeys = remember(tvArranged) { (tvKept + tvAuto).map { it.key } }
    val firstKey = if (tab == ONGOING) activeOrder.firstOrNull() else tvKeys.firstOrNull().takeIf { counted }
    // A card can leave under the remote by itself (a running download finishes): the remote then
    // goes to the card beside it, or the tab. Read while composing, before the grid drops the card.
    val onCard = remember { arrayOfNulls<String>(1) }
    val tvOrder = if (tab == ONGOING) activeOrder else tvKeys
    val orderBefore = remember { arrayOf(emptyList<String>()) }
    val vanished = remember(tvOrder) {
        val before = orderBefore[0]
        orderBefore[0] = tvOrder
        onCard[0]?.takeIf { it in before && it !in tvOrder }?.let { before to it }
    }
    LaunchedEffect(vanished) {
        val (before, gone) = vanished ?: return@LaunchedEffect
        onCard[0] = null
        landAfterRemoving(before, gone, tvOrder.toSet())
    }
    // A row holds the remote's Left and Right; only Up and Down walk the list.
    fun held(key: String): Modifier = Modifier
        .focusProperties { left = FocusRequester.Cancel; right = FocusRequester.Cancel }
        .onFocusChanged { if (it.hasFocus) onCard[0] = key else if (onCard[0] == key) onCard[0] = null }
        .then(if (key == firstKey) Modifier.focusRequester(firstFocus) else Modifier)
    fun goTo(key: String?) {
        if (key == null) {
            deleted++
        } else {
            rowFocusKey = key
            rowFocusAsked++
        }
    }
    val tvRow: @Composable (DownloadRow) -> Unit = { row ->
        focusTarget(row.key) {
            Box(held(row.key)) {
                TvDownloadRow(
                    row = row,
                    watched = watchNow[SettingsStore.progressKey(row.record.chatId, row.record.messageId)],
                    picking = picking,
                    checked = row.key in picked,
                    onClick = {
                        when {
                            picking -> picked = if (row.key in picked) picked - row.key else picked + row.key
                            row.missing -> menuKey = row.key
                            // A download that stopped part way resumes, anything else plays.
                            row.partial && !row.cached -> saveToDownloads(row)
                            else -> {
                                opener.opened(row.key)
                                onPlay(row.record)
                            }
                        }
                    },
                    onHold = { if (!picking) menuKey = row.key },
                )
            }
        }
    }
    val tvBody: LazyListScope.() -> Unit = body@{
        if (tab == ONGOING) {
            if (active.isNotEmpty()) {
                // Above its rows, on their margins.
                if (active.size > 1) {
                    item(key = "queue-bulk") {
                        TvQueueHeading(
                            title = queueHeading(active),
                            bulk = if (active.any { it.busy }) L.commonPauseAll else L.commonResumeAll,
                            onBulk = {
                                play(Haptic.Tap)
                                if (active.any { it.busy }) OfflineDownloads.pauseAll(context) else OfflineDownloads.resumeAll(context)
                            },
                        )
                    }
                }
                items(active, key = { "active_${it.fileId}" }) { steady ->
                    val key = "active_${steady.fileId}"
                    focusTarget(key) {
                        Box(held(key)) {
                            LiveProgress(live, steady) { progress ->
                                TvActiveRow(
                                    progress = progress,
                                    place = queuePlaces[progress.fileId] ?: -1,
                                    // OK tries a failed one again; anything else opens what can be done.
                                    onClick = {
                                        if (progress.stage == OfflineDownloads.Stage.Failed &&
                                            progress.failure != ContentProtection.NOT_SAVABLE &&
                                            !com.tmplayer.data.isNoSpaceFailure(progress.failure)
                                        ) {
                                            OfflineDownloads.resume(context, progress.fileId)
                                        } else {
                                            menuKey = key
                                        }
                                    },
                                    onHold = { menuKey = key },
                                )
                            }
                        }
                    }
                }
            } else {
                item {
                    EmptyState(0.7f, viewport) {
                        BigEmpty(
                            L.downloadsEmptyDownloading,
                            icon = TmIcons.Download,
                            actionLabel = onBrowse?.let { browseLabel() },
                            onAction = browseAction(onBrowse),
                            secondLabel = onDownloadSeason?.let { L.downloadsEmptySeason },
                            onSecondAction = onDownloadSeason,
                            compact = true,
                            takeFocus = false,
                            scrollable = false,
                        )
                    }
                }
            }
            return@body
        }
        // Headings only where both kinds are there.
        val both = tvKept.isNotEmpty() && tvAuto.isNotEmpty()
        if (both) item(key = "h-kept") { TvGroupHeading(L.downloadsDownloaded) }
        items(tvKept, key = { it.key }) { tvRow(it) }
        if (both) item(key = "h-auto") { TvGroupHeading(L.downloadsAutoSaved) }
        items(tvAuto, key = { it.key }) { tvRow(it) }
        // What "Auto-saved" means, one short row; dismissed, the remote goes to the row above it.
        if (cachedRows.isNotEmpty() && autoSavedState.shown) {
            item(key = "auto-note") {
                com.tmplayer.ui.browse.TvHintRow(
                    text = L.downloadsCachedNote,
                    button = L.commonDismiss,
                    icon = TmIcons.Info,
                    modifier = Modifier.focusProperties { left = FocusRequester.Cancel; right = FocusRequester.Cancel },
                    onClick = {
                        goTo(tvKeys.lastOrNull())
                        autoSavedState.dismiss()
                    },
                )
            }
        }
        if (counted && shown.isEmpty()) {
            item {
                EmptyState(0.6f, viewport) {
                    BigEmpty(
                        L.downloadsEmptyDownloaded(folder = LegacyDownloads.FOLDER),
                        icon = TmIcons.Download,
                        actionLabel = onBrowse?.let { browseLabel() },
                        onAction = browseAction(onBrowse),
                        secondLabel = onDownloadSeason?.let { L.downloadsEmptySeason },
                        onSecondAction = onDownloadSeason,
                        compact = true,
                        takeFocus = false,
                        linkLabel = openDownloadsFolder?.let { L.downloadsOpenFolder },
                        onLink = openDownloadsFolder,
                        scrollable = false,
                    )
                }
            }
        }
    }
    val tabLabel = { which: Int ->
        when (which) {
            ONGOING -> if (active.isEmpty()) L.downloadsTabDownloading else L.downloadsTabDownloadingCount(count = active.size)
            else -> if (everything.isEmpty()) L.downloadsOnThisDevice else L.downloadsOnThisDeviceCount(count = everything.size)
        }
    }

    if (usesFloatingChrome()) {
        PhoneDownloads(
            title = L.downloadsTitle,
            tab = tab,
            tabLabel = tabLabel,
            onTab = { tab = it },
            picking = picking,
            chosenCount = chosen.size,
            canSelect = everything.isNotEmpty(),
            allChosen = chosen.size >= shown.size,
            onBack = onBack,
            onSelect = { picking = true },
            onLeavePicking = { leavePicking() },
            onSelectAll = { picked = shown.map { it.key }.toSet() },
            onShareChosen = if (maySend) ({ share(chosen) }) else null,
            onSaveChosen = { saveToFolder(chosen) },
            onSaveChosenToGallery = if (canSaveToGallery) ({ saveToGallery(chosen) }) else null,
            chosenSize = chosenSize,
            chosenWarning = chosenWarning,
            onDeleteChosen = { confirmingDeleteMany = true },
            listState = listState,
            pageTiles = pageTiles,
            body = pageBody,
        )
    } else if (!isTouch()) {
        TvDownloads(
            tab = tab,
            tabLabel = tabLabel,
            onTab = { tab = it },
            picking = picking,
            chosenCount = chosen.size,
            canSelect = everything.isNotEmpty() && tab == COMPLETED,
            allChosen = chosen.size >= shown.size,
            onSelect = {
                picking = true
                goTo(tvKeys.firstOrNull())
            },
            // The pills go with the selection: the remote goes back to the list.
            onLeavePicking = {
                val back = picked.firstOrNull() ?: tvKeys.firstOrNull()
                leavePicking()
                goTo(back)
            },
            onSelectAll = { picked = shown.map { it.key }.toSet() },
            onShareChosen = if (maySend) ({ share(chosen) }) else null,
            onSaveChosen = { saveToFolder(chosen) },
            chosenSize = chosenSize,
            chosenWarning = chosenWarning,
            onDeleteChosen = { confirmingDeleteMany = true },
            listState = listState,
            pageTiles = pageTiles,
            refocus = deleted,
            settings = settings,
            figures = split.chart(disk),
            measured = counted && disk.totalBytes > 0,
            onOpenStorage = onOpenStorage ?: { if (!freeUpBusy) freeingUp = true },
            freeUpBusy = freeUpBusy,
            freeUpResult = freeUpResult,
            firstKey = firstKey,
            firstFocus = firstFocus,
            sort = downloadsSort,
            onSort = if (tab == COMPLETED && everything.size > 1) ({ picked -> scope.launch { settings.setDownloadsSort(picked) } }) else null,
            onPlayRandom = if (tab == COMPLETED) playRandom else null,
            onDownloadSeason = if (tab == COMPLETED && everything.isNotEmpty()) onDownloadSeason else null,
            body = tvBody,
        )

        // Holding OK on a card (OK on a running one): what can be done to it, the app's menu.
        menuKey?.let { key ->
            val row = everything.firstOrNull { it.key == key }
            val running = active.firstOrNull { "active_${it.fileId}" == key }
            if (row == null && running == null) {
                LaunchedEffect(key) { menuKey = null }
                return@let
            }
            val strings = LocalStrings.current
            val actions = if (row != null) {
                buildList {
                    if (!row.missing) {
                        add(
                            MenuAction(if (row.partial) strings.commonResume else strings.navWatch, TmIcons.Play) {
                                menuKey = null
                                if (row.partial && !row.cached) {
                                    saveToDownloads(row)
                                } else {
                                    opener.opened(row.key)
                                    onPlay(row.record)
                                }
                            },
                        )
                    } else {
                        add(MenuAction(strings.downloadsDownloadAgain, TmIcons.Download) { menuKey = null; downloadAgain(row) })
                    }
                    add(MenuAction(strings.detailHeading, TmIcons.Info) { menuKey = null; detailsKey = row.key })
                    add(
                        MenuAction(strings.downloadsSelect, TmIcons.Checklist) {
                            menuKey = null
                            picking = true
                            picked = setOf(row.key)
                            goTo(row.key)
                        },
                    )
                    if (!row.missing) {
                        if (row.cached) add(MenuAction(strings.downloadsKeep, TmIcons.Download) { menuKey = null; saveToDownloads(row) })
                        if (maySend) add(MenuAction(strings.commonShare, TmIcons.Share) { menuKey = null; share(listOf(row)) })
                        add(MenuAction(strings.downloadsSaveToFolder, TmIcons.Folder) { menuKey = null; if (canSaveToFolder) saveToFolder(listOf(row)) else explainingNoFolder = true })
                    }
                    add(
                        MenuAction(if (row.missing) strings.commonRemove else strings.commonDelete, TmIcons.Delete, destructive = true) {
                            menuKey = null
                            if (row.missing) {
                                val before = keptOrder
                                removeMissing(row) { landAfterRemoving(before, row.key, keptNow()) }
                            } else {
                                confirmingDelete = row
                            }
                        },
                    )
                }
            } else {
                val progress = running!!
                val failed = progress.stage == OfflineDownloads.Stage.Failed
                buildList {
                    when (progress.stage) {
                        OfflineDownloads.Stage.Running, OfflineDownloads.Stage.Offline, OfflineDownloads.Stage.NoWifi, OfflineDownloads.Stage.Yielding ->
                            add(MenuAction(strings.commonPause, TmIcons.Pause) { menuKey = null; OfflineDownloads.pause(context, progress.fileId) })
                        OfflineDownloads.Stage.Paused ->
                            add(MenuAction(strings.commonResume, TmIcons.Play) { menuKey = null; OfflineDownloads.resume(context, progress.fileId) })
                        OfflineDownloads.Stage.Failed -> {
                            if (com.tmplayer.data.isNoSpaceFailure(progress.failure)) {
                                add(MenuAction(strings.downloadsFreeUpSpace, TmIcons.Delete) { menuKey = null; freeingUp = true })
                            }
                            if (progress.failure != ContentProtection.NOT_SAVABLE) {
                                add(MenuAction(strings.commonTryAgain, TmIcons.Refresh) { menuKey = null; OfflineDownloads.resume(context, progress.fileId) })
                            }
                        }
                        OfflineDownloads.Stage.Queued, OfflineDownloads.Stage.Moving -> Unit
                    }
                    add(MenuAction(strings.detailHeading, TmIcons.Info) { menuKey = null; detailsKey = key })
                    add(MenuAction(if (failed) strings.commonDismiss else strings.commonCancel, TmIcons.Close, destructive = true) { menuKey = null; cancelRow(progress) })
                }
            }
            val item = remember(key) { row?.record?.toMediaItem() ?: running!!.request.item() }
            val menu: @Composable (String?) -> Unit = { subtitle ->
                TvMenu(
                    title = com.tmplayer.ui.browse.rememberVideoName(item),
                    subtitle = subtitle,
                    actions = actions,
                    onDismiss = { menuKey = null },
                )
            }
            if (running != null) {
                LiveProgress(live, running) { menu(tvActiveLine(it, queuePlaces[it.fileId] ?: -1)) }
            } else {
                menu(row?.chatTitle?.ifBlank { null })
            }
        }
        // Details: the whole name and what the card had no room for.
        detailsKey?.let { key ->
            val row = everything.firstOrNull { it.key == key }
            val running = active.firstOrNull { "active_${it.fileId}" == key }
            val item = remember(key) { row?.record?.toMediaItem() ?: running?.request?.item() } ?: return@let
            val f = LocalStrings.current.formatter
            val name = com.tmplayer.ui.browse.rememberVideoName(item)
            com.tmplayer.ui.components.ChoiceSheet(
                title = name,
                onDismiss = { detailsKey = null },
                onClose = { detailsKey = null },
                note = listOfNotNull(
                    // Only where the file is named differently from the heading.
                    item.title.takeIf { it != name },
                    // The card and the menu cut it to a line: here it is whole.
                    running?.takeIf { it.stage == OfflineDownloads.Stage.Failed }?.failure,
                    item.durationSec.takeIf { it > 0 }?.let { f.duration(it.toLong()) },
                    (row?.bytes ?: running?.totalBytes ?: 0L).takeIf { it > 0 }?.let { f.bytes(it) },
                    (row?.chatTitle ?: running?.request?.chatTitle).orEmpty().ifBlank { null },
                ).joinToString("\n"),
            ) {}
        }
    } else {
        Scaffold(
            containerColor = Tone.background,
            // A television crops its outer few percent, and this screen is stock Material laid out to
            // the panel's edge, so on a TV the whole of it moves inside the overscan margin.
            modifier = if (isTouch()) {
                Modifier
            } else {
                Modifier.background(Tone.background).padding(horizontal = Tv.SafeH, vertical = Tv.SafeV)
            },
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            if (picking) {
                                if (chosen.isEmpty()) L.downloadsSelectVideos else listOfNotNull(L.downloadsSelected(count = chosen.size), chosenSize).joinToString(DOT)
                            } else {
                                L.downloadsTitle
                            },
                        )
                    },
                    navigationIcon = {
                        // While picking, the arrow leaves the selection rather than the screen: that
                        // is what Back does here, and the two must not disagree.
                        val backFocus = remember { MutableInteractionSource() }
                        com.tmplayer.ui.components.IconTip(
                            if (picking) L.downloadsLeaveSelection else L.commonBack,
                            side = com.tmplayer.ui.components.TipSide.Below,
                        ) {
                            PressIconButton(
                                onClick = { if (picking) leavePicking() else onBack() },
                                interactionSource = backFocus,
                                modifier = Modifier.tvFocusRing(backFocus, CircleShape),
                            ) {
                                Icon(
                                    if (picking) TmIcons.Close else TmIcons.ArrowBack,
                                    contentDescription = if (picking) L.downloadsLeaveSelection else L.commonBack,
                                )
                            }
                        }
                    },
                    actions = {
                        if (picking) {
                            // Everything the list is showing, and never more than that.
                            TextAction(L.downloadsSelectAll, enabled = chosen.size < shown.size) {
                                picked = shown.map { it.key }.toSet()
                            }
                            return@TopAppBar
                        }
                        // Select, for Share, Save to folder and Delete on several at once. Delete all
                        // went: Select all and Delete, or Free up space's review, say the same.
                        if (everything.isNotEmpty()) {
                            TextAction(L.downloadsSelect) { picking = true }
                        }
                    },
                )
            },
            bottomBar = {
                // Only while picking, and only with something picked: a bar of disabled buttons is a
                // bar that has to be read before it can be ignored.
                if (!picking || chosen.isEmpty()) return@Scaffold
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 3.dp) {
                    PickingActions(
                        onShare = if (maySend) ({ share(chosen) }) else null,
                        onSaveToFolder = if (canSaveToFolder) ({ saveToFolder(chosen) }) else null,
                        onSaveToGallery = if (canSaveToGallery) ({ saveToGallery(chosen) }) else null,
                        onDelete = { confirmingDeleteMany = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            },
        ) { padding ->
            // A tablet: the phone's one page, under Material's bar.
            Column(Modifier.fillMaxSize().padding(padding)) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    // The cards stand in a centred column on a tablet or an open foldable (U17).
                    val gutter = com.tmplayer.ui.components.largePaneGutter(maxWidth)
                    StepList(listState) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize().glideJumps(horizontal = false).dropStaleArrowRepeats().pageKeys(listState, pageTiles),
                            contentPadding = PaddingValues(start = gutter, end = gutter, bottom = 24.dp + LocalBottomChrome.current),
                            content = pageBody,
                        )
                    }
                    ScrollToTop(listState)
                    FastScroller(listState)
                }
            }
        }
    }

    // The app's one confirmation (TvConfirm): Material's dialog on a phone, the remote's panel
    // with Cancel focused on a television, where a stock dialog drew in a look of its own.
    // Save to folder's dialogs, drawn from FolderExport's state so they come back after a rotation.
    folder.offer?.let { offer ->
        FolderCopyConfirmDialog(
            plan = offer.plan,
            remove = removeAfterSaving,
            onRemove = { removeAfterSaving = it },
            onSave = { items ->
                if (!FolderExport.start(context, offer, items, removeAfterSaving)) toast(L.downloadsSaveToFolderBusy)
                removeAfterSaving = false
            },
            onCancel = {
                FolderExport.dismissOffer(context)
                removeAfterSaving = false
            },
        )
    }
    if (folder.preparing) com.tmplayer.ui.components.FolderCopyPreparingDialog(gallery = folder.gallery)
    folder.progress?.let { progress -> FolderCopyProgressDialog(progress, onCancel = { FolderExport.cancel() }, gallery = folder.gallery) }
    folder.outcome?.takeIf { !it.clean }?.let { outcome -> FolderCopyResultDialog(outcome, onClose = { FolderExport.consume() }) }
    if (explainingNoFolder) {
        TvConfirm(
            title = L.downloadsSaveToFolder,
            message = L.downloadsSaveToFolderTvUnavailable,
            confirmLabel = L.commonClose,
            onConfirm = {
                explainingNoFolder = false
                // The remote goes back to the tab rather than nowhere, as after a delete.
                deleted++
            },
            onDismiss = {
                explainingNoFolder = false
                deleted++
            },
            destructive = false,
        )
    }

    confirmingDelete?.let { row ->
        // Named as its card names it.
        val name = com.tmplayer.ui.browse.rememberVideoName(remember(row.record) { row.record.toMediaItem() })
        TvConfirm(
            title = if (row.cached) L.downloadsDeleteCachedTitle else L.downloadsDeleteOneTitle,
            message = if (row.cached) {
                L.downloadsDeleteCachedBody(title = name, size = Translator.messages.formatter.bytes(row.bytes))
            } else {
                L.downloadsDeleteOneBody(title = name, size = Translator.messages.formatter.bytes(row.bytes))
            },
            confirmLabel = L.commonDelete,
            cancelLabel = L.downloadsKeepIt,
            onConfirm = {
                // The remote goes on to the next row once this one has left the list (the one
                // above after the last, the tab after the only one), not back to the tab.
                val before = keptOrder
                delete(row) { landAfterRemoving(before, row.key, keptNow()) }
                confirmingDelete = null
            },
            onDismiss = { confirmingDelete = null },
        )
    }

    if (confirmingDeleteMany) {
        // One chosen reads as one: its name, "it" and "Keep it", not "them".
        val only = chosen.singleOrNull()
        val onlyName = only?.let { com.tmplayer.ui.browse.rememberVideoName(remember(it.record) { it.record.toMediaItem() }) }
        TvConfirm(
            title = L.downloadsDeleteManyTitle(count = chosen.size),
            message = if (only != null) {
                L.downloadsDeleteOneBody(title = onlyName ?: only.title, size = Translator.messages.formatter.bytes(only.bytes))
            } else {
                L.downloadsDeleteManyBody(size = Translator.messages.formatter.bytes(chosen.sumOf { it.bytes }))
            },
            confirmLabel = L.commonDelete,
            cancelLabel = if (only != null) L.downloadsKeepIt else L.downloadsKeepThem,
            onConfirm = {
                confirmingDeleteMany = false
                deleteMany(chosen)
                deleted++
            },
            onDismiss = { confirmingDeleteMany = false },
        )
    }

    // Free up space's review: every group with what it holds, caches ticked, downloads not, one
    // Free up press, and a question first only when a download is ticked. Low storage mode leads
    // it on a device short of room while it is off, as the one answer that deletes nothing.
    if (freeingUp) {
        val short = com.tmplayer.data.FreeUpSpace.isShort(disk.freeBytes, disk.totalBytes, askedForRoom = askedForRoom)
        FreeUpReviewDialog(
            sections = reviewSections,
            // A phone's chart lives here; the television's is on Settings' Storage.
            chart = if (touch) ({ com.tmplayer.ui.components.StorageChartHeader(split.chart(disk), counted && disk.totalBytes > 0) }) else null,
            onFree = { picks -> freeUp(picks) },
            onDismiss = {
                freeingUp = false
                if (closeReturns) {
                    closeReturns = false
                    onFreeUpClosed?.invoke()
                }
            },
            lowStorage = if (short && (!lowStorageOn || lowStorageTurned)) {
                com.tmplayer.ui.components.LowStorageOffer(
                    windowBytes = com.tmplayer.player.LowStorageWindow.WINDOW_BYTES,
                    on = lowStorageTurned,
                ) {
                    lowStorageTurned = true
                    scope.launch { val _ = runCatchingCancellable { settings.setLowStorageMode(true) }.logFailure("DownloadsScreen", "settings.setLowStorageMode") }
                }
            } else {
                null
            },
        )
    }
}

/**
 * The ring that says where the remote is standing, on the stock Material widgets this screen is
 * built from.
 *
 * The app's own television controls answer focus with a filled row plus [focusRing]; the Material
 * buttons, tabs and icon buttons here own their fill and answer it with a state layer a few
 * percent of alpha deep, which from a sofa is no answer at all. So on a television this draws the
 * theme's accent ring around whichever widget holds focus, in that widget's own shape, and on a
 * phone it is a no-op: there is no roving focus to mark, and the screen must not change.
 *
 * [focusRing] on its own is not enough, because it deliberately draws nothing in the dark theme:
 * its callers swap their fill to the focus colour, which in the dark is a bright block that would
 * swallow a same-colour ring. Nothing here changes fill, so the dark theme gets the same 2.dp
 * accent ring drawn by hand.
 *
 * [interactions] must also be handed to the widget itself, through its interactionSource
 * parameter, so the state collected here is the widget's own focus rather than a parallel guess.
 */
@Composable
private fun Modifier.tvFocusRing(
    interactions: MutableInteractionSource,
    shape: Shape,
): Modifier {
    if (isTouch()) return this
    val focused by interactions.collectIsFocusedAsState()
    return this
        // The accent in both themes (the dark theme's ring colour is the ink on a fill, which this
        // row does not have).
        .focusRing(focused, shape, Tone.accent)
}

/**
 * [TextButton], with the ring a remote needs.
 *
 * Every plain text action on this screen goes through here: the top bar, the queue heading and
 * the dialog buttons, so none of them can be the one control focus disappears on. The dialogs
 * matter most: a viewer who cannot see whether Delete or Keep holds focus is one press away from
 * deleting the wrong thing. On a phone this is exactly the stock button.
 */
@Composable
private fun TextAction(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    if (!isTouch()) {
        TvPill(label, icon = null, enabled = enabled, onClick = onClick)
        return
    }
    val interactions = remember { MutableInteractionSource() }
    TextButton(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactions,
        modifier = Modifier.tvFocusRing(interactions, CircleShape),
    ) {
        Text(label)
    }
}

/** A download without the figures that tick, so the page hears only of what moves a row. */
private fun OfflineDownloads.Progress.steady() = copy(
    // Whether there is anything on the disk still counts: it says what a row offers.
    downloadedBytes = downloadedBytes.coerceAtMost(1),
    bytesPerSecond = 0,
    sampledAtMs = 0,
    rateSpanMs = 0,
    movedBytes = 0,
)

/** [content] with [steady]'s figures as they stand now: the one part a byte step composes again. */
@Composable
private fun LiveProgress(
    live: State<Map<Int, OfflineDownloads.Progress>>,
    steady: OfflineDownloads.Progress,
    content: @Composable (OfflineDownloads.Progress) -> Unit,
) {
    // Kept for the frame in which a row has left the queue and is still on screen.
    val last = remember(steady) { arrayOf(steady) }
    val now by remember(live, steady) {
        derivedStateOf { live.value[steady.fileId]?.also { last[0] = it } ?: last[0] }
    }
    content(now)
}

/** What the top section is called, which depends on whether anything is actually moving. */
private fun queueHeading(active: List<OfflineDownloads.Progress>): String {
    val waiting = active.count { it.stage == OfflineDownloads.Stage.Queued }
    return when {
        active.any { it.stage == OfflineDownloads.Stage.Running } && waiting > 0 ->
            L.downloadsHeadingRunningWaiting(count = waiting)
        active.any { it.stage == OfflineDownloads.Stage.Running } -> L.downloadsHeadingRunning
        active.all { it.stage == OfflineDownloads.Stage.NoWifi } -> L.downloadsWaitingWifi
        active.all { it.stage == OfflineDownloads.Stage.Yielding } -> L.downloadsWaitingPlayback
        active.all { it.stage == OfflineDownloads.Stage.Offline } -> L.downloadsWaitingConnection
        active.all { it.stage == OfflineDownloads.Stage.Paused } -> L.downloadsPaused
        else -> L.downloadsHeadingQueued
    }
}

/** A section heading with the one control that acts on the whole of the section beside it. */
@Composable
private fun QueueHeading(title: String, bulk: String?, onBulk: () -> Unit) {
    Row(
        // The button's own 12 dp of padding leaves its word on the cards' inner edge too.
        modifier = Modifier.fillMaxWidth().padding(start = TEXT_EDGE, end = TEXT_EDGE - 12.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (bulk != null) {
            TextAction(bulk, onClick = onBulk)
        }
    }
}

/** "Download a season" kept under the storage card once there are downloads, same action as the empty page's button. */
@Composable
private fun SeasonLink(onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(end = TEXT_EDGE - 12.dp), horizontalArrangement = Arrangement.End) {
        TextAction(L.downloadsEmptySeason, onClick = onClick)
    }
}

/**
 * What this device holds and the one way to give some of it back, on one line: the shared
 * [StorageLine] on the page's own card. The chart and every way to clear a part of it are in the
 * review Free up space opens.
 */
@Composable
internal fun StorageSummary(
    figures: StorageChart.Figures,
    measured: Boolean,
    onFreeUp: () -> Unit,
    busy: Boolean = false,
    result: String? = null,
) {
    Card(
        Modifier.fillMaxWidth().padding(CARD_EDGE).testTag(STORAGE_CARD_TAG),
        shape = if (isTouch()) MaterialTheme.shapes.large else RoundedCornerShape(Corner.Large),
        colors = CardDefaults.cardColors(containerColor = Tone.surface),
    ) {
        com.tmplayer.ui.components.StorageLine(figures, measured, onFreeUp, busy = busy, result = result)
    }
}

/**
 * The Downloads page's order as a row of chips, the look History's and Chats' chips have on each
 * device: Newest, Name, and Largest, which is the one for making room.
 */
@Composable
private fun DownloadsSortChips(
    current: com.tmplayer.data.DownloadShelf.Sort,
    onPlayRandom: (() -> Unit)?,
    onPick: (com.tmplayer.data.DownloadShelf.Sort) -> Unit,
) {
    val s = LocalStrings.current
    com.tmplayer.ui.browse.OrderChips(
        com.tmplayer.data.DownloadShelf.Sort.entries.map { sort ->
            com.tmplayer.ui.browse.OrderChip(
                key = sort.name,
                label = when (sort) {
                    com.tmplayer.data.DownloadShelf.Sort.Newest -> s.downloadsSortNewest
                    com.tmplayer.data.DownloadShelf.Sort.Name -> s.downloadsSortName
                    com.tmplayer.data.DownloadShelf.Sort.Largest -> s.downloadsSortLargest
                },
                icon = when (sort) {
                    com.tmplayer.data.DownloadShelf.Sort.Newest -> TmIcons.Clock
                    com.tmplayer.data.DownloadShelf.Sort.Name -> TmIcons.TextSize
                    com.tmplayer.data.DownloadShelf.Sort.Largest -> TmIcons.Download
                },
                selected = sort == current,
                onClick = { onPick(sort) },
            )
        } + listOfNotNull(
            // Not an order: a press plays one video, so it is never the chip in force.
            onPlayRandom?.let { play -> com.tmplayer.ui.browse.OrderChip("random", s.gridPlayRandom, TmIcons.Shuffle, false, play) },
        ),
        description = s.downloadsSortLabel,
        modifier = Modifier.padding(start = TEXT_EDGE, end = TEXT_EDGE, top = 8.dp, bottom = 4.dp),
    )
}

/** A section's name on the one page: Downloaded, over the downloads. */
@Composable
private fun SectionHeading(title: String, action: Pair<String, () -> Unit>? = null) {
    val heading: @Composable (Modifier) -> Unit = { modifier ->
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier,
        )
    }
    if (action == null) {
        heading(Modifier.padding(start = TEXT_EDGE, end = TEXT_EDGE, top = 16.dp, bottom = 4.dp))
        return
    }
    // The heading's own line, with Open folder at its end as a text link at least 48 dp tall.
    Row(
        Modifier.fillMaxWidth().padding(start = TEXT_EDGE, end = 8.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        heading(Modifier.weight(1f))
        androidx.compose.material3.TextButton(onClick = action.second, modifier = Modifier.heightIn(min = 48.dp)) { Text(action.first) }
    }
}

private fun backgroundRestricted(context: android.content.Context): Boolean =
    android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P &&
        context.getSystemService(android.app.ActivityManager::class.java)?.isBackgroundRestricted == true

/** BG-1: what stops the downloads and the one way to lift it, the app's own page in the system's settings. */
@Composable
private fun BackgroundRestrictedNotice(text: String) {
    val context = LocalContext.current
    Card(Modifier.fillMaxWidth().padding(horizontal = CARD_EDGE, vertical = 4.dp)) {
        Column(Modifier.padding(start = CARD_PAD, end = CARD_PAD, top = CARD_PAD, bottom = 4.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            TextButton(
                onClick = {
                    val page = android.content.Intent(
                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:${context.packageName}"),
                    )
                    val _ = runCatching { context.startActivity(page) }
                        .logFailure("DownloadsScreen", "startActivity app details")
                },
                modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp),
            ) { Text(L.notifyOpenSettings) }
        }
    }
}

/** A show's name over its downloaded episodes, with how many there are and what they take. */
@Composable
private fun ShowHeading(title: String, detail: String) {
    Column(Modifier.fillMaxWidth().padding(start = TEXT_EDGE, end = TEXT_EDGE, top = 12.dp, bottom = 2.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/**
 * Smart downloads on this page (WP-84): the status line while a pass runs ([WorkStatusLine],
 * quiet otherwise), then "Kept for {show}" for each show with the switch on, with why nothing more
 * is kept (waiting for Wi-Fi, the room the next one needs and what is free) or that the next
 * episodes are here or coming. Plain text, no focus stops: turning it off is on the show's page.
 */
@Composable
internal fun KeptForYou(reports: List<com.tmplayer.data.KeepNextRunner.Report>, running: Boolean) {
    Column(
        Modifier.fillMaxWidth().padding(start = TEXT_EDGE, end = TEXT_EDGE, top = 8.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        com.tmplayer.ui.components.WorkStatusLine(
            if (running) com.tmplayer.data.WorkStatus.Syncing(L.downloadsKeepNextChecking) else com.tmplayer.data.WorkStatus.Idle,
        )
        reports.forEach { report ->
            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
                Text(
                    L.downloadsKeptForYou(show = report.title),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    com.tmplayer.data.KeepNextRunner.detail(report) { Translator.messages.formatter.bytes(it) },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * The shell every row on this screen is drawn in: a filled card with an edge and its own space.
 *
 * Both kinds of row use it, so a video arriving and a video that has arrived are plainly the same
 * sort of thing at different stages, and neither can be confused with the storage panel above them.
 */
@Composable
private fun RowCard(
    accent: Color? = null,
    onClick: (() -> Unit)? = null,
    onHold: (() -> Unit)? = null,
    /** Ticked on a phone: a soft accent tone behind the whole card. */
    picked: Boolean = false,
    /** Its place among a show's episodes, which are one grouped card. Null is a card on its own. */
    place: GroupPlace? = null,
    content: @Composable () -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    // A clickable card is a focusable card, and on a television that is a trap: directional
    // search will not step from a focused parent onto the buttons drawn inside it, so a card
    // that takes D-pad focus in browse mode swallows the remote one row above Watch, with no
    // ring to say where it went. So the card only takes D-pad focus while a press on it means
    // something a remote wants, toggling its tick in a selection, and it wears the ring then;
    // the rest of the time the remote lands straight on the buttons, and the hold-to-select
    // shortcut stays what it always was, a touch gesture, with the Select button covering it.
    val dpadFocusable = onClick != null || isTouch()
    val phone = usesFloatingChrome()
    // A ticked row is round all round, and keeps the gap it had so no row moves.
    val ticked = picked || accent != null
    val corners = place?.let { if (ticked) GroupPlace.Alone else it }
    val fill = if (picked) Tone.accent.copy(alpha = 0.14f).compositeOver(Tone.surface) else Tone.surface
    val gap = if (isTouch()) GroupGap.Between else GroupGap.Tv
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = CARD_EDGE)
            .padding(
                top = when {
                    place == null || place.first -> 6.dp
                    ticked -> gap
                    else -> 0.dp
                },
                bottom = if (place == null || place.last) 6.dp else 0.dp,
            )
            .then(if (corners != null) Modifier.groupedCard(corners, color = fill) else Modifier)
            .tvFocusRing(interactions, RoundedCornerShape(Corner.Large))
            .then(
                if (onClick == null && onHold == null) {
                    Modifier
                } else {
                    Modifier
                        .focusProperties { canFocus = dpadFocusable }
                        .tvPressScale(interactions)
                        .combinedClickable(
                            interactionSource = interactions,
                            indication = LocalIndication.current,
                            onClick = { onClick?.invoke() ?: onHold?.invoke() },
                            onLongClickLabel = onHold?.let { L.commonMoreOptions },
                            onLongClick = onHold,
                        )
                },
            ),
        // A phone's card is History's: its large shape, its fill, no edge but a chosen one.
        shape = when {
            corners != null -> groupedCardShape(corners)
            phone -> MaterialTheme.shapes.large
            else -> RoundedCornerShape(Corner.Large)
        },
        // The same fill the Continue watching cards use, not the scheme's surfaceVariant: that
        // one sits a shade above the window on a dark theme, so a screenful reads as pale panels
        // floating on the background rather than as the app's own cards.
        // A grouped row's fill is [groupedCard]'s, drawn under this card.
        colors = if (corners == null) {
            CardDefaults.cardColors(containerColor = fill)
        } else {
            CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface)
        },
        border = when {
            accent != null -> BorderStroke(2.dp, accent)
            phone || corners != null -> null
            else -> BorderStroke(1.dp, Tone.outline)
        },
    ) {
        // [CARD_PAD] on every device, the storage card's and the switch row's own figure, so the
        // words of every card, the note over the list and the queue's heading start on one line.
        Column(Modifier.padding(CARD_PAD)) { content() }
    }
}

/** Narrower sides than a lone button's, so two words stay side by side on a 320 dp phone. */
private val ActionPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)

/**
 * The buttons under a card: side by side, equal, full width, and each with its name on it.
 *
 * A single button still fills the row rather than sitting at one end, because a target the width
 * of the card is one a thumb finds without looking.
 */
@Composable
private fun CardActions(content: @Composable () -> Unit) {
    Spacer(Modifier.height(14.dp))
    // A button whose longest word no longer fits its share gets a line of its own.
    PromptButtons(Modifier.fillMaxWidth(), spacing = 10.dp, equal = true, content = content)
}

@Composable
private fun PrimaryAction(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!isTouch()) {
        TvPill(label, icon, modifier = modifier, onClick = onClick)
        return
    }
    val interactions = remember { MutableInteractionSource() }
    PressTonalButton(
        onClick = onClick,
        interactionSource = interactions,
        modifier = modifier.tvFocusRing(interactions, CircleShape),
        contentPadding = ActionPadding,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * The bar under a selection on a phone or tablet: Share, with its word, takes the width; Save to
 * folder, Save to gallery and Delete are 48 dp icons named for a screen reader. Four labelled
 * buttons shared 330 dp, so every word was cut to "Sa..." before any font scaling.
 */
@Composable
internal fun PickingActions(
    onShare: (() -> Unit)?,
    onSaveToFolder: (() -> Unit)?,
    onSaveToGallery: (() -> Unit)?,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (onShare != null) PrimaryAction(L.commonShare, TmIcons.Share, onShare, Modifier.weight(1f))
        if (onSaveToFolder != null) IconOnlyAction(L.downloadsSaveToFolder, TmIcons.Folder, onSaveToFolder)
        if (onSaveToGallery != null) IconOnlyAction(L.downloadsSaveToGallery, TmIcons.Image, onSaveToGallery)
        IconOnlyAction(L.commonDelete, TmIcons.Delete, onDelete, danger = true)
    }
}

@Composable
private fun SecondaryAction(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    danger: Boolean = false,
) {
    if (!isTouch()) {
        TvPill(label, icon, danger = danger, onClick = onClick)
        return
    }
    val colour = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    val interactions = remember { MutableInteractionSource() }
    PressOutlinedButton(
        onClick = onClick,
        interactionSource = interactions,
        modifier = Modifier.tvFocusRing(interactions, CircleShape),
        border = BorderStroke(1.dp, colour.copy(alpha = 0.5f)),
        contentPadding = ActionPadding,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = colour)
        Spacer(Modifier.width(8.dp))
        Text(label, color = colour, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * An action with no word on it, sized as a square rather than sharing the row's width.
 *
 * For Delete, which reads well enough as a bin and should not carry the same visual weight as
 * Watch. The square also leaves Watch and Share the width their labels need, so neither of them
 * ellipsises on a narrow phone.
 */
@Composable
private fun IconOnlyAction(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    danger: Boolean = false,
) {
    if (!isTouch()) {
        TvPill(label, icon, danger = danger, showLabel = false, onClick = onClick)
        return
    }
    val colour = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    val interactions = remember { MutableInteractionSource() }
    PressOutlinedButton(
        onClick = onClick,
        interactionSource = interactions,
        modifier = Modifier.size(48.dp).tvFocusRing(interactions, CircleShape),
        border = BorderStroke(1.dp, colour.copy(alpha = 0.5f)),
        contentPadding = PaddingValues(0.dp),
    ) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(18.dp), tint = colour)
    }
}

/**
 * A finished video as a space-saving row: a small 16:9 thumbnail with its length on the foot, the
 * name on up to two lines, one line of facts (the chat and the size, or what is wrong with the
 * file) and the one More button at its end. Every action the card once carried as buttons
 * (Watch or Resume, Keep, Share, Save to folder, Save to gallery, Download again, Delete) is in
 * that menu, which a hold on the row and a remote's OK on More also open.
 *
 * A tap plays a whole download; a part loaded or missing one opens the menu, where Resume or
 * Download again are first. While a selection is on, the row is one target that ticks and unticks.
 * The row's picture and words are one focus stop on a television and More the next (Right), so
 * the remote never has to step from a focused parent onto a button inside it.
 */
@Composable
internal fun DownloadCard(
    row: DownloadRow,
    picking: Boolean,
    checked: Boolean,
    onPlay: () -> Unit,
    /** Share; null where a file is not shared (the demo's samples). */
    onShare: (() -> Unit)?,
    /** Delete; null for a recently played video, which Free up space's review clears. */
    onDelete: (() -> Unit)?,
    onToggle: () -> Unit,
    onHold: (() -> Unit)?,
    /** Save to folder, for a finished download; null where there is no folder picker. */
    onSaveToFolder: (() -> Unit)? = null,
    /** Save to gallery, for a finished download; null where there is no gallery. */
    onSaveToGallery: (() -> Unit)? = null,
    /** A download whose file went: fetched from Telegram again (HX21); null where not offered. */
    onDownloadAgain: (() -> Unit)? = null,
    /** Keep, for an auto-saved video: turns it into a download. Null for a download. */
    onKeep: (() -> Unit)? = null,
    /** Its place among a show's episodes; null for a video on its own. */
    place: GroupPlace? = null,
) {
    var menuOpen by remember { mutableStateOf(false) }
    // Focus never falls to nothing: a dismissed menu hands it back to More, and a delete first moves
    // it to the next row (the previous one at the end) before the row goes.
    val moreFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    var pendingDelete by remember { mutableStateOf<(() -> Unit)?>(null) }
    androidx.compose.runtime.LaunchedEffect(pendingDelete) {
        val delete = pendingDelete ?: return@LaunchedEffect
        pendingDelete = null
        runCatching { moreFocus.requestFocus() }
        if (!focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)) focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Up)
        delete()
    }
    val s = LocalStrings.current
    val playsOnTap = !row.missing && !row.partial
    val facts = compactRowMeta(
        // A video playing left behind says so, in the one word the page's note explains (R2), first so a
        // large font that cuts the line short cuts the chat's name and not the tag.
        if (row.cached) s.downloadsAutoSaved else null,
        // A download that stopped part way says so, and what it holds here (user, 2026-10-18).
        if (row.partial) (if (row.cached) s.downloadsPartCached else s.downloadsUnfinishedOnDevice(size = s.formatter.bytes(row.bytes))) else null,
        if (row.missing) s.downloadsFileMissing else null,
        // A part-loaded video says both figures: what is on the disk and what would finish it.
        if (row.partial && row.totalBytes > row.bytes) {
            s.commonOfTotal(done = s.formatter.bytes(row.bytes), total = s.formatter.bytes(row.totalBytes))
        } else if (!row.partial) {
            s.formatter.bytes(row.bytes).takeIf { row.bytes > 0 }
        } else {
            null
        },
        row.chatTitle,
    )

    // The clean name the rest of the app uses for it; the file's own name is not a line of its own.
    val item = remember(row.record) { row.record.toMediaItem() }
    val name = com.tmplayer.ui.browse.rememberVideoName(item)

    val menu = buildList {
        if (!playsOnTap && !row.missing) add(RowMenuEntry(if (row.partial) s.commonResume else s.navWatch, TmIcons.Play, onPlay))
        if (row.missing && onDownloadAgain != null) add(RowMenuEntry(s.downloadsDownloadAgain, TmIcons.Download, onDownloadAgain))
        if (!row.missing) {
            if (onKeep != null) add(RowMenuEntry(s.downloadsKeep, TmIcons.Download, onKeep))
            if (onShare != null) add(RowMenuEntry(s.commonShare, TmIcons.Share, onShare))
            if (onSaveToFolder != null) add(RowMenuEntry(s.downloadsSaveToFolder, TmIcons.Folder, onSaveToFolder))
            if (onSaveToGallery != null) add(RowMenuEntry(s.downloadsSaveToGallery, TmIcons.Image, onSaveToGallery))
        }
        if (onDelete != null) add(RowMenuEntry(if (row.missing) s.commonRemove else s.commonDelete, TmIcons.Delete, onDelete, danger = true))
    }

    val pickTick = com.tmplayer.ui.components.rememberToggleTick()
    val interactions = remember { MutableInteractionSource() }
    val onRow: () -> Unit = when {
        picking -> ({ pickTick(!checked); onToggle() })
        playsOnTap -> onPlay
        else -> ({ menuOpen = true })
    }
    val touch = isTouch()
    // A phone marks the thumbnail and tones the row; a remote keeps its checkbox and the edge.
    RowCard(
        accent = if (checked && !touch) MaterialTheme.colorScheme.primary else null,
        picked = picking && touch && checked,
        place = place,
    ) {
        Row(
            if (picking && touch) Modifier.semantics { selected = checked } else Modifier,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (picking && !touch) {
                TmCheckbox(checked = checked, onCheckedChange = { pickTick(!checked); onToggle() })
                Spacer(Modifier.width(8.dp))
            }
            Row(
                Modifier
                    .weight(1f)
                    .tvFocusRing(interactions, RoundedCornerShape(Corner.Medium))
                    .pressScale(interactions, Micro.PillPressScale)
                    .clip(RoundedCornerShape(Corner.Medium))
                    .combinedClickable(
                        interactionSource = interactions,
                        indication = LocalIndication.current,
                        onClick = onRow,
                        onLongClickLabel = L.commonMoreOptions,
                        onLongClick = onHold,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.runtime.CompositionLocalProvider(
                    com.tmplayer.ui.browse.LocalTicked provides checked.takeIf { picking && touch },
                ) {
                    VideoRowThumb(
                        item = item,
                        fraction = if (row.partial && row.totalBytes > 0) (row.bytes.toFloat() / row.totalBytes).coerceIn(0f, 1f) else 0f,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (facts.isNotEmpty()) {
                        Text(
                            facts,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            // Two: one line cut a part loaded video's state to "Partly loade..." on a phone.
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            // Hidden while picking: a menu inside something the viewer is tapping to select is a mistake waiting to be made.
            if (!picking && menu.isNotEmpty()) {
                Box {
                    com.tmplayer.ui.components.RowMoreButton(onClick = { menuOpen = true }, modifier = Modifier.focusRequester(moreFocus))
                    com.tmplayer.ui.components.TmDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false; runCatching { moreFocus.requestFocus() } }) {
                        menu.forEach { entry ->
                            val tint = if (entry.danger) MaterialTheme.colorScheme.error else Color.Unspecified
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text(entry.label, color = tint) },
                                leadingIcon = { RowMenuIcon(entry.icon, entry.danger) },
                                onClick = {
                                    menuOpen = false
                                    if (entry.danger) pendingDelete = entry.action else entry.action()
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * A row menu entry's icon, in the menu's own colour, or the error one for a delete. Never
 * [Color.Unspecified]: that is the default colour to a Text, and the drawing's own black to an Icon.
 */
@Composable
internal fun RowMenuIcon(icon: ImageVector, danger: Boolean) {
    Icon(icon, contentDescription = null, tint = if (danger) MaterialTheme.colorScheme.error else LocalContentColor.current)
}

/** One line of a row's More menu. */
private class RowMenuEntry(val label: String, val icon: ImageVector, val action: () -> Unit, val danger: Boolean = false)

/**
 * A video still coming down, or waiting to, at the top of the list where the viewer went looking.
 *
 * Every stage a video can be in has a card, a line saying which stage that is, and the buttons
 * that move it to another one. Nothing here comes from the finished-downloads record, which the
 * service only writes on completion.
 */
@Composable
internal fun ActiveDownloadCard(
    progress: OfflineDownloads.Progress,
    place: Int,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    /** Free up space, for a row that failed because the drive was full. */
    onFreeUp: (() -> Unit)? = null,
) {
    val s = LocalStrings.current
    val stage = progress.stage
    val failed = stage == OfflineDownloads.Stage.Failed
    val fraction = progress.copiedFraction ?: progress.fraction
    val size = if (progress.totalBytes > 0) {
        s.commonOfTotal(done = s.formatter.bytes(progress.downloadedBytes), total = s.formatter.bytes(progress.totalBytes))
    } else {
        s.formatter.bytes(progress.downloadedBytes)
    }
    val line = when (stage) {
        OfflineDownloads.Stage.Failed -> progress.failure.orEmpty()
        OfflineDownloads.Stage.Queued -> listOfNotNull(
            if (place <= 0) s.downloadsNextInQueue else s.downloadsPlaceInQueue(place = place + 1),
            s.formatter.bytes(progress.totalBytes).takeIf { progress.totalBytes > 0 },
            // Only worth saying when an earlier attempt left something behind, since a queued
            // video normally has nothing on disk and "0 B so far" is not news.
            s.downloadsAlreadyHere(percent = s.formatter.percent((fraction ?: 0f).toDouble()))
                .takeIf { progress.downloadedBytes > 0 },
        ).joinToString(DOT)
        OfflineDownloads.Stage.Paused -> listOfNotNull(
            if (progress.interrupted) s.downloadsContinuesByItself else s.downloadsPaused,
            fraction?.let { s.formatter.percent(it.toDouble()) },
            size,
        ).joinToString(DOT)
        OfflineDownloads.Stage.NoWifi -> listOfNotNull(
            s.downloadsWaitingWifi,
            fraction?.let { s.formatter.percent(it.toDouble()) },
            size,
        ).joinToString(DOT)
        OfflineDownloads.Stage.Offline -> listOfNotNull(
            s.downloadsWaitingConnection,
            fraction?.let { s.formatter.percent(it.toDouble()) },
            size,
        ).joinToString(DOT)
        // Why it is not moving, in the same place the other waits say it, so a viewer who sees a
        // stalled queue while watching something knows the stream has the line.
        OfflineDownloads.Stage.Yielding -> listOfNotNull(
            s.downloadsWaitingPlayback,
            fraction?.let { s.formatter.percent(it.toDouble()) },
            size,
        ).joinToString(DOT)
        OfflineDownloads.Stage.Moving ->
            if (progress.heldByPlayer) {
                s.downloadsFinishesAfterPlayback
            } else {
                listOfNotNull(
                    s.downloadsMovingIntoDownloads,
                    progress.copiedFraction?.let { s.formatter.percent(it.toDouble()) },
                ).joinToString(DOT)
            }
        OfflineDownloads.Stage.Running -> listOfNotNull(
            fraction?.let { s.formatter.percent(it.toDouble()) },
            size,
            s.formatter.speed(progress.bytesPerSecond)
                .takeIf { progress.bytesPerSecond >= 1024 },
            s.formatter.eta(progress.remainingSeconds).ifBlank { null },
        ).joinToString(DOT)
    }

    // Stopped, waiting or failed with part of the file here: said plainly, with what it holds,
    // since that is space a viewer looking for room can get back (user, 2026-10-18).
    val held = stage != OfflineDownloads.Stage.Running && stage != OfflineDownloads.Stage.Moving &&
        progress.downloadedBytes > 0
    val item = remember(progress.request) { progress.request.item() }
    val name = com.tmplayer.ui.browse.rememberVideoName(item)
    RowCard(accent = if (failed) MaterialTheme.colorScheme.error.copy(alpha = 0.5f) else null) {
        // The finished row's picture and words, so a video arriving is a row of the same list.
        Row(verticalAlignment = Alignment.CenterVertically) {
            VideoRowThumb(item = item, fraction = 0f, queueBadge = false)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (held) {
                    Text(
                        s.downloadsUnfinishedOnDevice(size = s.formatter.bytes(progress.downloadedBytes)),
                        style = MaterialTheme.typography.bodySmall,
                        color = Tone.caution,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    line,
                    style = MaterialTheme.typography.bodySmall.merge(Tabular),
                    color = if (failed) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!failed) {
            Spacer(Modifier.height(10.dp))
            // A bar for every stage, so the cards are one shape and the list does not jump as
            // each takes its turn. Indeterminate only while something is moving with no figure
            // to show for it yet.
            if (fraction == null && stage == OfflineDownloads.Stage.Running) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Corner.Small)),
                )
            } else {
                val even by com.tmplayer.ui.theme.rememberEvenProgress(fraction ?: 0f)
                LinearProgressIndicator(
                    progress = { even },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Corner.Small)),
                )
            }
        }
        CardActions {
            when (stage) {
                OfflineDownloads.Stage.Running ->
                    PrimaryAction(s.commonPause, TmIcons.Pause, onPause)
                OfflineDownloads.Stage.Paused ->
                    PrimaryAction(s.commonResume, TmIcons.Play, onResume)
                // Refused because the chat forbids keeping a copy: trying again is refused the
                // same way, so the only offer left is Dismiss below.
                // Refused for room: Try again would find the same full drive, so the first
                // offer is the one that makes room, and Try again stays beside it for after.
                OfflineDownloads.Stage.Failed ->
                    if (com.tmplayer.data.isNoSpaceFailure(progress.failure) && onFreeUp != null) {
                        PrimaryAction(s.downloadsFreeUpSpace, TmIcons.Delete, onFreeUp)
                        PrimaryAction(s.commonTryAgain, TmIcons.Refresh, onResume)
                    } else if (progress.failure != ContentProtection.NOT_SAVABLE) {
                        PrimaryAction(s.commonTryAgain, TmIcons.Refresh, onResume)
                    }
                // It will start itself the moment the signal is back, so the useful offer is the
                // other one: hold it, and do not.
                OfflineDownloads.Stage.Offline, OfflineDownloads.Stage.NoWifi, OfflineDownloads.Stage.Yielding ->
                    PrimaryAction(s.commonPause, TmIcons.Pause, onPause)
                // Nothing to pause that has not started. Cancel below fills the row on its own.
                OfflineDownloads.Stage.Queued -> Unit
                // Fetched already; the move is short, and stopping it half way gains nothing.
                OfflineDownloads.Stage.Moving -> Unit
            }
            SecondaryAction(
                label = if (failed) s.commonDismiss else s.commonCancel,
                icon = TmIcons.Close,
                onClick = onCancel,
                danger = true,
            )
        }
    }
}

/**
 * The room an empty section's message is given. A phone's share of the screen centres it in the
 * space under the storage card, and grows with the message where the share is too short for it. A television's would not fit: the card and the switch already take
 * most of a 540 dp screen, so a share of the whole list put the message's last line under the
 * bottom edge, and with nothing focusable down there the remote could never scroll to it. There
 * the message takes only the room it needs, straight under the switch.
 */
@Composable
private fun EmptyState(fraction: Float, viewport: androidx.compose.ui.unit.Dp, content: @Composable () -> Unit) {
    // At least the share, never at most: a phone on its side has a short list, and a fixed share
    // of it (fillParentMaxHeight) cut the message off after a line or two and let the Recently
    // played heading under it draw over the rest (2026-10-22). The message's own height wins.
    Box(
        if (isTouch()) Modifier.fillMaxWidth().heightIn(min = viewport * fraction) else Modifier.padding(top = 8.dp),
        contentAlignment = Alignment.Center,
        // BigEmpty fills what it is given: handed the least height, it centres in at least that.
        propagateMinConstraints = true,
    ) { content() }
}

/**
 * Downloads on a phone, drawn like the pages behind the picture it is reached from (History is the
 * model): its name along the top beside the round Back, one page of sections rather than tabs,
 * cards shaped like History's, and the floating bar along the foot with the picture ringed. Select and
 * Delete all ride in the small pill over the bar, so nothing to press is at the top.
 *
 * A selection takes the bar's place with one of its own: the count, Select all, Share and Delete,
 * with Close where Back was. Outside the app's bar (the screenshot fixture) the pill's buttons sit
 * in a sticky bar of their own.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhoneDownloads(
    title: String,
    tab: Int,
    tabLabel: (Int) -> String,
    onTab: (Int) -> Unit,
    picking: Boolean,
    chosenCount: Int,
    canSelect: Boolean,
    allChosen: Boolean,
    onBack: () -> Unit,
    onSelect: () -> Unit,
    onLeavePicking: () -> Unit,
    onSelectAll: () -> Unit,
    onShareChosen: (() -> Unit)?,
    onSaveChosen: () -> Unit,
    /** Save to gallery for the selection; null where there is no gallery to save to. */
    onSaveChosenToGallery: (() -> Unit)?,
    /** The selection's total size, and the line when it is more than the last folder has room for. */
    chosenSize: String?,
    chosenWarning: String?,
    onDeleteChosen: () -> Unit,
    listState: androidx.compose.foundation.lazy.LazyListState,
    pageTiles: PageTiles,
    body: LazyListScope.() -> Unit,
) {
    val s = LocalStrings.current
    val hosted = LocalTouchChrome.current != null
    val actions: (@Composable RowScope.() -> Unit)? = if (canSelect && !picking) {
        {
            // Select, and nothing else up here: Delete all went (Select all and Delete, or Free up
            // space's review, say the same), so the pill is one plain button.
            FloatingBarIcon(TmIcons.Checklist, s.downloadsSelect, onSelect)
        }
    } else {
        null
    }
    TouchPage(TouchPageSpec(current = com.tmplayer.ui.browse.TouchDestination.Downloads, hidden = picking, actions = actions))
    // The Downloads button pressed again on its own page takes the list back to its top, as a tab bar does.
    com.tmplayer.ui.browse.ScrollToTopOnReselect(com.tmplayer.ui.browse.TouchDestination.Downloads) { animate -> listState.toTop(animate) }

    val compact = rememberCompactChrome()
    val navigationBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // The list's end clears whatever floats over it: the selection's bar, the app's bar, or the
    // sticky bar standing in for it.
    // The app's bar and the pill of this page's buttons are counted here too, not only read from
    // LocalBottomChrome, so the last card's Delete and an active card's Pause and Cancel come out
    // from under them at the list's end even on a frame where the host has not yet heard this
    // page's buttons (portrait: the bar with the pill over it; a rail: the pill alone).
    val shell = if (hosted) {
        navigationBar + com.tmplayer.ui.browse.touchShellClearance(
            withActions = actions != null,
            rail = com.tmplayer.ui.browse.LocalTouchRail.current,
        )
    } else {
        0.dp
    }
    val bottom = when {
        picking || (!hosted && actions != null) -> navigationBar + FloatingChrome.clearance(compact)
        else -> maxOf(LocalBottomChrome.current, shell, navigationBar) + 16.dp
    }
    val moved = listState.rememberMoved()
    // Beside a rail the pill of this page's buttons has no bar under it and stands over the list's
    // end corner, so the cards end short of it.
    val pillRoom = if (hosted && actions != null && com.tmplayer.ui.browse.LocalTouchRail.current) {
        com.tmplayer.ui.browse.railActionsRoom()
    } else {
        0.dp
    }

    Box(Modifier.fillMaxSize().background(Tone.background)) {
        Scaffold(
            containerColor = Tone.background,
            topBar = {
                // A fixed header with Back in it, so the list never runs under a floating button.
                PageHeader(
                    { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    backIcon = if (picking) TmIcons.Close else TmIcons.ArrowBack,
                    // While picking, the button leaves the selection rather than the screen: that
                    // is what Back does here, and the two must not disagree.
                    backLabel = if (picking) s.downloadsLeaveSelection else s.commonBack,
                    onBack = if (picking) onLeavePicking else onBack,
                    scrolled = moved,
                )
            },
            // The list runs to the foot of the window, under the bars that float over it.
            contentWindowInsets = WindowInsets.statusBars,
        ) { padding ->
            // One page, no tabs: the sections follow one another down the list.
            Column(Modifier.fillMaxSize().padding(padding)) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    // The cards stand in a centred column on a tablet or an open foldable (U17).
                    val gutter = com.tmplayer.ui.components.largePaneGutter(maxWidth)
                    StepList(listState) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize().glideJumps(horizontal = false).dropStaleArrowRepeats().pageKeys(listState, pageTiles),
                            contentPadding = PaddingValues(start = gutter, end = maxOf(gutter, pillRoom), bottom = bottom),
                            content = body,
                        )
                    }
                    ScrollToTop(listState)
                    FastScroller(listState)
                }
            }
        }

        if (picking) {
            val counted = if (chosenCount == 0) s.downloadsSelectVideos else s.downloadsSelected(count = chosenCount)
            com.tmplayer.ui.browse.PickBarFrame(
                label = counted,
                number = s.formatter.number(chosenCount),
                buttons = 3 + (if (onShareChosen != null) 1 else 0) + (if (onSaveChosenToGallery != null) 1 else 0),
                modifier = Modifier.align(Alignment.BottomCenter),
                // The running total, or in red when the last folder saved to has less room.
                detail = chosenWarning ?: chosenSize,
                detailColor = if (chosenWarning != null) MaterialTheme.colorScheme.error else Tone.muted,
            ) {
                // Everything the list is showing, and never more than that.
                FloatingBarIcon(TmIcons.Checklist, s.downloadsSelectAll, onSelectAll, enabled = !allChosen)
                onShareChosen?.let { FloatingBarIcon(TmIcons.Share, s.commonShare, it, enabled = chosenCount > 0) }
                FloatingBarIcon(TmIcons.Folder, s.downloadsSaveToFolder, onSaveChosen, enabled = chosenCount > 0)
                onSaveChosenToGallery?.let { FloatingBarIcon(TmIcons.Image, s.downloadsSaveToGallery, it, enabled = chosenCount > 0) }
                FloatingBarIcon(TmIcons.Delete, s.commonDelete, onDeleteChosen, tint = MaterialTheme.colorScheme.error, enabled = chosenCount > 0)
            }
        } else if (!hosted && actions != null) {
            StickyActionBar(Modifier.align(Alignment.BottomCenter), compact = compact, content = actions)
        }
    }
}

/** The television's Downloads page, for a test to find it. */
internal const val TV_DOWNLOADS_PAGE_TAG = "tv_downloads_page"

/**
 * Downloads on a television, laid out like the app's other full pages there (Settings, a chat's
 * videos): the name in the large heading on the left with the round Back before it, the three
 * tabs as the History page's chips with room between them, and the actions as the same pills the
 * rest of the television uses, filled with the focus colour rather than ringed.
 *
 * Stock Material's app bar and tab row used to draw this page: a small title, every tab in the
 * accent, nothing focused on arrival, and a square ring around a focused tab that butted against
 * the selected tab's line.
 */
@Composable
private fun TvDownloads(
    tab: Int,
    tabLabel: (Int) -> String,
    onTab: (Int) -> Unit,
    picking: Boolean,
    chosenCount: Int,
    canSelect: Boolean,
    allChosen: Boolean,
    onSelect: () -> Unit,
    onLeavePicking: () -> Unit,
    onSelectAll: () -> Unit,
    onShareChosen: (() -> Unit)?,
    /** Save to folder; on a television without a folder picker it explains why it cannot. */
    onSaveChosen: () -> Unit,
    chosenSize: String?,
    chosenWarning: String?,
    onDeleteChosen: () -> Unit,
    listState: androidx.compose.foundation.lazy.LazyListState,
    pageTiles: PageTiles,
    /**
     * Bumped when a delete left no row to go on to (or took several at once): focus goes back to
     * the tab.
     */
    refocus: Int = 0,
    settings: SettingsStore,
    figures: StorageChart.Figures,
    measured: Boolean,
    onOpenStorage: () -> Unit,
    freeUpBusy: Boolean,
    freeUpResult: String?,
    /** The first card of the open tab, where the remote starts; null when there is none yet. */
    firstKey: String?,
    firstFocus: FocusRequester,
    sort: com.tmplayer.data.DownloadShelf.Sort,
    /** Null when there is nothing to put in order. */
    onSort: ((com.tmplayer.data.DownloadShelf.Sort) -> Unit)?,
    onPlayRandom: (() -> Unit)?,
    onDownloadSeason: (() -> Unit)?,
    body: LazyListScope.() -> Unit,
) {
    val s = LocalStrings.current
    val tabFocus = remember { List(2) { FocusRequester() } }
    // The remote on the title row, the tabs or anything else above the list brings the list back to its first item, so the
    // storage card and the first row stand whole under the tabs (it stayed cut after Up, Mi TV, 2026-11-25).
    val topScope = androidx.compose.runtime.rememberCoroutineScope()
    val listToTop: (androidx.compose.ui.focus.FocusState) -> Unit = { state ->
        if (state.hasFocus && (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0)) {
            topScope.launch { listState.scrollToItem(0) }
        }
    }
    LaunchedEffect(refocus) {
        if (refocus == 0) return@LaunchedEffect
        withFrameNanos { }
        val _ = runCatching { tabFocus[tab].requestFocus() }
    }
    // The remote lands on the tab at once, as the rail lands on the page being shown (before this
    // nothing held focus until the first press), and goes on to the first card when the list is in,
    // unless a key was pressed meanwhile.
    var pressed by remember { mutableStateOf(false) }
    var landed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        repeat(3) {
            withFrameNanos { }
            if (runCatching { tabFocus[tab].requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        }
    }
    LaunchedEffect(firstKey != null) {
        if (firstKey == null || pressed || landed) return@LaunchedEffect
        repeat(ROW_FOCUS_TRIES) {
            withFrameNanos { }
            if (pressed) return@LaunchedEffect
            if (runCatching { firstFocus.requestFocus() }.getOrDefault(false)) {
                landed = true
                return@LaunchedEffect
            }
        }
    }
    var sorting by remember { mutableStateOf(false) }
    // The line above the grid: Up from the first row lands on it, not on whichever tab is nearest.
    val lineFocus = remember { FocusRequester() }
    Column(
        Modifier
            .fillMaxSize()
            // Arrives as Home and Chats do (1.29.12): under the bar, from the end.
            .arrive(Unit, dx = 48.dp, ms = Glide.PageMs, first = true)
            .testTag(TV_DOWNLOADS_PAGE_TAG)
            .background(Tone.background)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) pressed = true
                false
            }
            // The rows below keep 16dp of their own each side, so the page owes that much less to
            // the overscan margin and the heading, tabs and rows all start on one line.
            // The page starts right below the top bar.
            .padding(start = Tv.SafeH - 16.dp, end = Tv.SafeH - 16.dp, top = 4.dp),
    ) {
        // Under the top bar, whose Back goes up to the bar, the page has no title and no back
        // button: the tabs take its line, then the sort pill and Select.
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).onFocusChanged(listToTop),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).focusRestorer(tabFocus[tab]),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TvPill(tabLabel(ONGOING), TmIcons.Download, selected = tab == ONGOING, modifier = Modifier.focusRequester(tabFocus[ONGOING])) { onTab(ONGOING) }
                TvPill(tabLabel(COMPLETED), TmIcons.CheckCircle, selected = tab == COMPLETED, modifier = Modifier.focusRequester(tabFocus[COMPLETED])) { onTab(COMPLETED) }
            }
            if (!picking) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (onSort != null || onPlayRandom != null || onDownloadSeason != null) {
                        TvPill(
                            when (sort) {
                                com.tmplayer.data.DownloadShelf.Sort.Newest -> s.downloadsSortNewest
                                com.tmplayer.data.DownloadShelf.Sort.Name -> s.downloadsSortName
                                com.tmplayer.data.DownloadShelf.Sort.Largest -> s.downloadsSortLargest
                            },
                            TmIcons.Sort,
                            onClick = { sorting = true },
                        )
                    }
                    if (canSelect) TvPill(s.downloadsSelect, TmIcons.Checklist, onClick = onSelect)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (picking) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(min = 40.dp).onFocusChanged(listToTop),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TvText(
                    if (chosenCount == 0) s.downloadsSelectVideos else listOfNotNull(s.downloadsSelected(count = chosenCount), chosenSize).joinToString(DOT),
                    style = TvTheme.typography.titleSmall,
                    color = Tone.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TvPill(s.downloadsSelectAll, TmIcons.Checklist, enabled = !allChosen, onClick = onSelectAll)
                if (chosenCount > 0) {
                    onShareChosen?.let { TvPill(s.commonShare, TmIcons.Share, showLabel = false, onClick = it) }
                    TvPill(s.downloadsSaveToFolder, TmIcons.Folder, showLabel = false, onClick = onSaveChosen)
                    TvPill(s.commonDelete, TmIcons.Delete, danger = true, onClick = onDeleteChosen)
                }
                TvPill(s.downloadsLeaveSelection, TmIcons.Close, showLabel = false, onClick = onLeavePicking)
            }
            if (chosenWarning != null) {
                TvText(chosenWarning, style = TvTheme.typography.bodySmall, color = Tone.caution, modifier = Modifier.padding(horizontal = 16.dp))
            }
        } else {
            TvStorageLine(
                figures = figures,
                measured = measured,
                onOpen = onOpenStorage,
                busy = freeUpBusy,
                result = freeUpResult,
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .onFocusChanged(listToTop)
                    .focusRequester(lineFocus)
                    .focusProperties {
                        up = tabFocus[tab]
                        if (firstKey != null && listState.firstVisibleItemIndex == 0) down = firstFocus
                    },
                hint = {
                    OneTimeHint(settings, HintIds.DOWNLOADS_HOLD, s.browseHoldHint, visible = firstKey != null) { label ->
                        TvText(label, style = TvTheme.typography.bodySmall, maxLines = 1)
                    }
                },
            )
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxSize()) {
            StepList(listState) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        // The first and last 24 dp melt into the page where there is more that way: no half cut line.
                        .softVerticalEdges(Tone.background, atTop = { listState.canScrollBackward }, atBottom = { listState.canScrollForward })
                        .glideJumps(horizontal = false)
                        .keepTopInSight(listState).dropStaleArrowRepeats().pageKeys(listState, pageTiles)
                        .focusProperties {
                            onExit = {
                                // Redirected, never cancelled: the top bar's own Up reads a cancelled
                                // move as "nothing above" and would take the remote over the line.
                                if (requestedFocusDirection == FocusDirection.Up && !picking) { val _ = runCatching { lineFocus.requestFocus() } }
                            }
                        }
                        .focusGroup(),
                    // The same edges as the storage line.
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = Tv.SafeV),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    content = body,
                )
            }
            ScrollToTop(listState)
        }
    }
    if (sorting) {
        TvMenu(
            title = s.downloadsSortLabel,
            actions = buildList {
                if (onSort != null) {
                    com.tmplayer.data.DownloadShelf.Sort.entries.forEach { order ->
                        val label = when (order) {
                            com.tmplayer.data.DownloadShelf.Sort.Newest -> s.downloadsSortNewest
                            com.tmplayer.data.DownloadShelf.Sort.Name -> s.downloadsSortName
                            com.tmplayer.data.DownloadShelf.Sort.Largest -> s.downloadsSortLargest
                        }
                        add(MenuAction(label, if (order == sort) TmIcons.CheckCircle else TmIcons.Sort) { sorting = false; onSort(order) })
                    }
                }
                if (onPlayRandom != null) add(MenuAction(s.gridPlayRandom, TmIcons.Shuffle) { sorting = false; onPlayRandom() })
                if (onDownloadSeason != null) add(MenuAction(s.downloadsEmptySeason, TmIcons.Download) { sorting = false; onDownloadSeason() })
            },
            onDismiss = { sorting = false },
        )
    }
}

/** Frames the row the remote goes to after a removal is asked for the focus over. */
private const val ROW_FOCUS_TRIES = 10

/** How long Undo stays on a cancelled download before its part file goes (a touch screen). */
internal const val CANCEL_UNDO_MS = 5_000L

/** How long a cancelled download is waited for to leave the queue before the remote moves on. */
private const val ROW_GONE_WAIT_MS = 3_000L

/** The queue's heading with the control that acts on all of it, over the running rows. */
@Composable
private fun TvQueueHeading(title: String, bulk: String, onBulk: () -> Unit) {
    // On the rows' margins: the words where a group heading's are, the pill flush with the rows' end.
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { TvGroupHeading(title) }
        TvPill(bulk, null, onClick = onBulk)
    }
}

/** "Downloaded" and "Auto-saved" over the television's two groups. */
@Composable
private fun TvGroupHeading(title: String) {
    TvText(title, style = TvTheme.typography.titleSmall, color = Tone.muted, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
}

/**
 * A pill on the television's Downloads page: a tab, an action on a card or in the heading.
 *
 * Drawn as the browse pages draw theirs (BrowseScreen's chips and pills): the step above the page
 * at rest, a tint when it is the chosen tab, the focus colour under the remote, and the accent
 * ring in daylight where that fill alone is too pale. [danger] fills red under the remote.
 */
@Composable
internal fun TvPill(
    label: String,
    icon: ImageVector?,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true,
    /** False draws the icon alone; the label is still what a screen reader says. */
    showLabel: Boolean = true,
    onClick: () -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val background by animateColorAsState(
        targetValue = when {
            focused && danger -> Danger
            focused -> Tone.focusFill
            selected -> Tone.accent.copy(alpha = 0.16f)
            else -> Tone.surfaceHigh
        },
        animationSpec = Motion.enter(Motion.Role.Fade, com.tmplayer.ui.theme.rememberMotion()),
        label = "downloadsPill",
    )
    val foreground = when {
        focused && danger -> Color.White
        focused -> Tone.onFocusFill
        danger -> Danger
        selected -> Tone.accent
        else -> Tone.text
    }
    // A wordless pill says its name in a tip under it while the remote is on it (WP-14), as the
    // browse headers' icons do; the row below carries the name for a screen reader.
    val pill: @Composable (Modifier) -> Unit = { own ->
        Row(
            own
                .height(Tv.CompactPill)
                .pressScale(interactions, Micro.PillPressScale)
                .clip(CircleShape)
                .background(background)
                .focusRing(focused && !danger, CircleShape)
                .semantics {
                    if (selected) this.selected = true
                    // A pill with no word on it is still named, for a screen reader and for the tip.
                    if (!showLabel) contentDescription = label
                }
                .clickable(interactionSource = interactions, indication = null, role = Role.Button) { if (enabled) onClick() }
                .alpha(if (enabled) 1f else 0.5f)
                // An icon on its own gets even padding, so the pill comes out round rather than wide.
                .padding(horizontal = if (showLabel) 14.dp else 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = foreground, modifier = Modifier.size(18.dp))
            }
            if (showLabel) {
                // The width is the heavier weight's at all times, so focus and choice never move the pills beside it.
                Box(contentAlignment = Alignment.Center) {
                    TvText(
                        label,
                        modifier = Modifier.alpha(0f).clearAndSetSemantics {},
                        style = TvTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TvText(
                        label,
                        style = TvTheme.typography.labelLarge,
                        fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Normal,
                        color = foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
    if (showLabel) {
        pill(modifier)
    } else {
        Box(modifier) {
            com.tmplayer.ui.components.FocusTip(focused, label)
            pill(Modifier)
        }
    }
}

/** The storage card's test tag. */
internal const val STORAGE_CARD_TAG = "downloads-storage"

/**
 * Whether the television's storage line may open Settings' Storage: only where Settings would ask
 * for no PIN. Otherwise (and while the lock is not read yet) it opens Free up space on the page.
 */
internal fun storageLineOpensSettings(pinSet: Boolean?, unlocked: Boolean): Boolean = pinSet == false || (pinSet == true && unlocked)

/** The two tabs, as indices: what is coming down, and what is on this device (downloaded and auto-saved together). */
private const val ONGOING = 0
private const val COMPLETED = 1

/** The separator these rows join their figures with, spaced as the rest of the app spaces it. */
internal const val DOT = DOT_SEPARATOR

/** How far a card on this screen sits in from the sides of the list. */
private val CARD_EDGE = 16.dp

/** How far a card's words sit in from the card's own edge. */
private val CARD_PAD = 16.dp

/** Where words outside a card start, on the line the words inside the cards start on. */
private val TEXT_EDGE = CARD_EDGE + CARD_PAD

/** The empty page's way on: the chats, or Choose chats while the Chats tab is hidden. */
@Composable
private fun browseLabel(): String =
    if (com.tmplayer.ui.browse.LocalChatsAccess.current.inBar) L.browseGoToChats else L.pickerChooseChats

@Composable
private fun browseAction(onBrowse: (() -> Unit)?): (() -> Unit)? =
    if (com.tmplayer.ui.browse.LocalChatsAccess.current.inBar) onBrowse else onBrowse?.let { { com.tmplayer.ui.browse.AddChatsRequest.ask() } }
