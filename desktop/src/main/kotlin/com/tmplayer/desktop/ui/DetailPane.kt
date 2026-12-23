package com.tmplayer.desktop.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import com.tmplayer.ui.components.ToastKind
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import com.tmplayer.ui.browse.LocalImmediateFirstPaint
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.browse.tookFocus
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.key
import com.tmplayer.data.BookmarkJump
import com.tmplayer.data.ContentProtection
import com.tmplayer.data.DetailAction
import com.tmplayer.data.DetailActions
import com.tmplayer.data.DetailContext
import com.tmplayer.data.DiskInfo
import com.tmplayer.data.MediaItem
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.Td
import com.tmplayer.data.valueOrNull
import com.tmplayer.platform.Background
import com.tmplayer.desktop.DesktopPaths
import com.tmplayer.desktop.DownloadIndex
import com.tmplayer.desktop.os.OpenExternal
import com.tmplayer.desktop.setWatchLater
import com.tmplayer.desktop.setWatched
import com.tmplayer.ui.browse.downloadStatusLine
import com.tmplayer.ui.browse.DetailRow
import com.tmplayer.ui.browse.WideDetailPanel
import com.tmplayer.ui.browse.detailRow
import com.tmplayer.ui.components.rememberToast
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.nav.BackHandler
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.FloatingTone
import com.tmplayer.ui.theme.floatingBorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File

/**
 * The detail sheet (R5) over whatever page is showing, when [ShellState.detail] asks for one: the
 * large title page ([WideDetailPanel]) filling the window over the page. The page under it never moves or resizes. Esc, Back or the page's Back button
 * closes it, and focus goes back to the poster it came from. Focus stays inside the
 * sheet while it is open, so Tab walks the sheet's buttons rather than the page hidden under it.
 *
 * The sheet slides a little way in from the end edge as it fades in, and back out as it closes;
 * with less motion asked for it only fades.
 */
internal const val DETAIL_PANE_SHEET_TAG = "detail-pane-sheet"
internal val DetailPaneSlideOffsetPxKey = SemanticsPropertyKey<Float>("DetailPaneSlideOffsetPx")

private const val PANEL_FRAME_NANOS = 16_000_000L
private val VectorizedPanelEnter = tween<Float>(
    com.tmplayer.ui.theme.Motion.Normal,
    easing = com.tmplayer.ui.theme.Motion.Decelerate,
).vectorize(Float.VectorConverter)
private val PanelEnterFirstFrameValue: Float = VectorizedPanelEnter.getValueFromNanos(
    playTimeNanos = PANEL_FRAME_NANOS,
    initialValue = AnimationVector1D(0f),
    targetValue = AnimationVector1D(1f),
    initialVelocity = AnimationVector1D(0f),
).value
private val PanelEnterFirstFrameVelocity: Float = VectorizedPanelEnter.getVelocityFromNanos(
    playTimeNanos = PANEL_FRAME_NANOS,
    initialValue = AnimationVector1D(0f),
    targetValue = AnimationVector1D(1f),
    initialVelocity = AnimationVector1D(0f),
).value

@Composable
fun BoxScope.DetailPaneHost(state: ShellState) {
    val request = state.detail
    // The last request shown, so the sheet keeps its content while it leaves.
    val last = remember { arrayOfNulls<DetailRequest>(1) }
    if (request != null) last[0] = request
    val shown = request ?: last[0]
    val open = request != null
    BackHandler(enabled = open) { state.closeDetail() }
    val still = com.tmplayer.ui.components.rememberLessMotion()
    val wasOpen = remember { booleanArrayOf(open) }
    val progress = remember { Animatable(if (open) 1f else 0f) }
    val enteringFirstFrame = open && !wasOpen[0] && progress.value == 0f
    val effectiveProgress = when {
        still -> if (open) 1f else 0f
        enteringFirstFrame -> PanelEnterFirstFrameValue
        else -> progress.value
    }
    LaunchedEffect(open, still) {
        wasOpen[0] = open
        if (open) {
            if (still) {
                progress.snapTo(1f)
            } else {
                val from = if (progress.value <= PanelEnterFirstFrameValue) {
                    progress.snapTo(PanelEnterFirstFrameValue)
                    PanelEnterFirstFrameValue
                } else {
                    progress.value
                }
                val remainingMs = ((1f - from) * com.tmplayer.ui.theme.Motion.Normal).roundToInt().coerceAtLeast(1)
                progress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(remainingMs, easing = com.tmplayer.ui.theme.Motion.Decelerate),
                    initialVelocity = if (from == PanelEnterFirstFrameValue) PanelEnterFirstFrameVelocity else 0f,
                )
            }
        } else {
            if (still) {
                progress.snapTo(0f)
            } else if (progress.value > 0f) {
                val remainingMs = (progress.value * com.tmplayer.ui.theme.Motion.Normal).roundToInt().coerceAtLeast(1)
                progress.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(remainingMs, easing = com.tmplayer.ui.theme.Motion.Standard),
                )
            }
            last[0] = null
        }
    }
    val visible = shown != null && (open || effectiveProgress > 0f)
    if (!visible) return

    Box(
        Modifier
            .matchParentSize()
            .graphicsLayer { alpha = effectiveProgress }
            .background(FloatingTone.scrim)
            .then(
                if (open) {
                    // no-press: the scrim behind the pane
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { state.closeAllDetails() }
                } else {
                    Modifier
                },
            ),
    )
    BoxWithConstraints(Modifier.matchParentSize()) {
        val width = sheetWidth(maxWidth)
        val density = LocalDensity.current
        val slideSpanPx = with(density) { (width / 10f).toPx() }
        val slideOffsetPx = if (still) 0f else (1f - effectiveProgress) * slideSpanPx
        CompositionLocalProvider(LocalImmediateFirstPaint provides true) {
            shown?.let { active ->
                PaneSheet(
                    state = state,
                    request = active,
                    open = open,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .width(width)
                        .testTag(DETAIL_PANE_SHEET_TAG)
                        .semantics { set(DetailPaneSlideOffsetPxKey, slideOffsetPx) }
                        .offset { IntOffset(slideOffsetPx.roundToInt(), 0) }
                        .graphicsLayer { alpha = effectiveProgress },
                )
            }
        }
    }
}

/**
 * The detail page fills the whole window (user, 2026-10-27), like a page of its own with a Back
 * button, so nobody takes it for a card to dismiss. The page under it stays where it was.
 */
internal fun sheetWidth(available: Dp): Dp = available

/** Frames to wait for Play to be placed before giving its focus up. */
private const val FOCUS_TRIES = 10

@Composable
private fun PaneSheet(state: ShellState, request: DetailRequest, open: Boolean, modifier: Modifier) {
    // The pane runs the window's height at its right end, over the page header's buttons.
    CoverWindowControls()
    val shape = RoundedCornerShape(0.dp)
    Surface(
        shape = shape,
        // The page's own colour, so the backdrop's fade runs into it; the border and the scrim
        // set it apart from the page under it.
        color = Tone.background,
        border = null,
        modifier = modifier
            .fillMaxHeight()
                        // Focus that would leave the open sheet stays in it; once it is closing, it may go.
            .focusProperties { onExit = { if (open && state.detail != null) cancelFocusChange() } }
            .focusGroup()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                    state.closeDetail()
                    true
                } else {
                    false
                }
            },
    ) {
        // A new video is a new sheet: nothing of the last one's state carries over.
        key(request.item.id) { DetailPane(state, request) }
    }
}

@Composable
private fun DetailPane(state: ShellState, request: DetailRequest) {
    val s = LocalStrings.current
    val item = request.item
    val scope = rememberCoroutineScope()
    val toast = rememberToast()
    val undoToast = com.tmplayer.ui.components.rememberActionToast()
    val progress by state.settings.watchProgress.collectAsState(initial = emptyMap())
    val watchedList by state.watched.watched.collectAsState(initial = emptyMap())
    val laterKeys by state.watched.watchLater.keys.collectAsState(initial = emptySet())
    val history by state.settings.downloadHistory.collectAsState(initial = emptyList())
    val downloads by OfflineDownloads.active.collectAsState()
    val key = SettingsStore.progressKey(item.chatId, item.messageId)
    val point = progress[key]
    val finished = key in watchedList
    val record = history.firstOrNull { it.chatId == item.chatId && it.messageId == item.messageId }
    // Another copy of the same film kept, or coming down, counts as well: the film is here (or
    // on its way), and a second size of it is not what anybody asked for.
    val otherCopies = item.versions.filter { it.id != item.id }
    val copyKept = record == null && otherCopies.any { copy -> history.any { it.chatId == copy.chatId && it.messageId == copy.messageId } }
    val coming = downloads[item.fileId]?.takeIf { it.busy }
        ?: otherCopies.firstNotNullOfOrNull { copy -> downloads[copy.fileId]?.takeIf { it.busy } }
    val queued = coming != null
    val title = request.chatTitle.ifBlank { state.chatTitleOf(item.chatId) }
    val chat = state.chatOf(item.chatId)
    val free by produceState(0L, item.id) {
        value = withContext(Dispatchers.IO) { DiskInfo.of(DesktopPaths.profileDownloadsDir).freeBytes }
    }
    val first = remember(item.id) { FocusRequester() }
    val back = state.detailReturn
    val bookmarks by remember(item.chatId, item.messageId) {
        state.bookmarks?.bookmarks(item.chatId, item.messageId) ?: kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    // The viewer's corrections to this file, and whether a provider's match is showing for it.
    val corrections by com.tmplayer.data.VideoCorrections.state.collectAsState()
    val correction = corrections[item.id]
    val shownMatch = com.tmplayer.ui.online.rememberMatched(item)?.info
    val matched = shownMatch != null
    // The comments under a channel post (CP81).
    val comments = com.tmplayer.ui.browse.rememberCommentCount(item)
    // The named lists' picker (HX43), held by the window so it outlives the pane.
    val pickList = com.tmplayer.ui.browse.LocalListPicker.current

    val actions = DetailActions.of(
        DetailContext(
            canBeSaved = item.canBeSaved,
            resumeMs = point?.positionMs ?: 0L,
            finished = finished,
            watchLater = key in laterKeys,
            lists = pickList != null,
            inDownloads = record != null,
            copyInDownloads = copyKept,
            cached = item.onDevice,
            downloading = queued,
            canSelect = request.selectThis != null,
            // Another app is the desktop's one hand off: there is no share sheet, so Share is dropped below.
            canHandOff = true,
            hasClipboard = true,
            outsideChat = request.outsideChat && chat != null,
            canCorrect = true,
            canReportTitle = com.tmplayer.data.TitleReports.canReport(item),
            grouped = item.versions.size > 1,
            joinable = com.tmplayer.data.HandMerge.offered(item),
            separated = correction?.separate == true,
            unmerged = correction?.unmerged == true,
            matched = matched,
            wrongMatch = correction?.wrongMatch == true,
            comments = comments,
            // A copy of the finished download in a folder the viewer picks (CP82).
            canExport = true,
            canRemoveFromHistory = true,
            inContinue = (listOf(item) + item.versions).any { com.tmplayer.data.SettingsStore.progressKey(it.chatId, it.messageId) in com.tmplayer.data.UpNext.shown },
        ),
    ).filterNot { it == DetailAction.Share }

    fun close() = state.closeDetail()
    // The lines that close the pane before their work is done run on the process's scope: the
    // pane's own is cancelled as it leaves, which dropped the copied link and the hand off.
    val outlives = Background.scope
    // "Remove from Downloads?" is asked over the pane, which stays open until it is answered.
    var confirmingRemove by remember(item.id) { mutableStateOf(false) }
    // "Fix this video" is asked over the pane, which stays open under it (the keyboard is back on
    // its button when it closes).
    var fixing by remember(item.id) { mutableStateOf(false) }
    var joining by remember(item.id) { mutableStateOf(false) }
    // The comments' videos open over the pane, which stays until they close.
    var commentsOpen by remember(item.id) { mutableStateOf(false) }

    // Cancel on a download that is coming down asks first, over the pane, which stays open.
    val stopDownload = rememberStopDownload { OfflineDownloads.cancel(state.downloads, it.fileId) }

    fun run(action: DetailAction) {
        if (action == DetailAction.RemoveDownload) {
            confirmingRemove = record != null
            return
        }
        if (action == DetailAction.FixVideo) {
            fixing = true
            return
        }
        if (action == DetailAction.SameVideoAs) {
            joining = true
            return
        }
        if (action == DetailAction.CommentVideos) {
            commentsOpen = true
            return
        }
        // The pane stays open for these: the button turns into the download's state (the ring,
        // then Downloaded) where the viewer is looking, and the keyboard's focus stays on it.
        // Closing it here sent the viewer back to the page behind for no reason.
        when (action) {
            DetailAction.Download, DetailAction.SaveToDownloads -> {
                // The queue ignores a second press on a file already coming down.
                OfflineDownloads.start(state.downloads, item, title)
                return
            }
            DetailAction.CancelDownload -> {
                val live = coming
                if (live != null) stopDownload(live) else OfflineDownloads.cancel(state.downloads, item.fileId)
                return
            }
            // The player puts the pane away and brings it back when it closes (see
            // ShellState.openPlayer), so leaving the video lands here, not on the page behind.
            DetailAction.Resume, DetailAction.Play, DetailAction.PlayInTmPlayer, DetailAction.StartOver -> {
                state.openPlayer(item, startFromBeginning = action == DetailAction.StartOver)
                return
            }
            // These turn over in place: closing the pane for them sent the viewer back to the page
            // for a change they could have seen right here.
            DetailAction.MarkWatched, DetailAction.MarkUnwatched -> {
                val mark = action == DetailAction.MarkWatched
                if (mark) {
                    // Marking forgets the place, so it is said with Undo, which puts the place back.
                    outlives.launch {
                        val undo = runCatching { com.tmplayer.data.HistoryEdits.markWatched(state.settings, state.watched, item, title) }.getOrNull()
                        if (undo != null && !undo.isEmpty) {
                            val name = com.tmplayer.ui.browse.continueCardTitle(item, s.messages).ifBlank { item.title }
                            undoToast(s.mainMarkedWatched(name), s.browseUndo) {
                                outlives.launch { val _ = runCatching { com.tmplayer.data.HistoryEdits.undo(state.settings, state.watched, undo) } }
                            }
                        }
                    }
                } else {
                    // Not said: the button and the tick on the card show it.
                    outlives.launch { val _ = runCatching { setWatched(state.watched, state.settings, item, title, false) } }
                }
                return
            }
            // The pane stays: Resume turns into Play, and the line under the title says Undo.
            DetailAction.RemoveFromHistory -> {
                outlives.launch {
                    val undo = runCatching { com.tmplayer.data.HistoryEdits.removeVideo(state.settings, state.watched, item) }.getOrNull()
                    if (undo != null && !undo.isEmpty) {
                        undoToast(s.browseRemovedFromHistory(1), s.browseUndo) {
                            outlives.launch { val _ = runCatching { com.tmplayer.data.HistoryEdits.undo(state.settings, state.watched, undo) } }
                        }
                    }
                }
                return
            }
            DetailAction.AddWatchLater, DetailAction.RemoveWatchLater -> {
                val add = action == DetailAction.AddWatchLater
                outlives.launch {
                    val _ = runCatching { setWatchLater(state.watched, item, title, add) }
                    toast(if (add) s.detailWatchLaterAdded(item.title) else s.detailWatchLaterRemoved(item.title))
                }
                return
            }
            else -> Unit
        }
        // The link, the hand off and the copy say how they went in a toast over the pane, which
        // stays; the rest are done with it, or take the viewer somewhere else.
        val staysOpen = action == DetailAction.OpenElsewhere || action == DetailAction.CopyLink || action == DetailAction.ExportCopy
        if (!staysOpen) close()
        when (action) {
            // Handled above, with the pane left open.
            DetailAction.Resume, DetailAction.Play, DetailAction.PlayInTmPlayer, DetailAction.StartOver -> Unit
            DetailAction.MarkWatched, DetailAction.MarkUnwatched -> Unit
            DetailAction.AddWatchLater, DetailAction.RemoveWatchLater, DetailAction.RemoveFromHistory -> Unit
            // The pane closes and the picker opens over the page, held by the window ([ListPickerHost]).
            DetailAction.AddToList -> pickList?.invoke(com.tmplayer.data.WatchLaterRecord.of(item, title, System.currentTimeMillis()))
            DetailAction.Download, DetailAction.SaveToDownloads, DetailAction.ResumeDownload, DetailAction.CancelDownload -> Unit
            DetailAction.InDownloads -> state.go(Destination.Downloads)
            DetailAction.RemoveDownload -> Unit
            DetailAction.SelectVideos -> request.selectThis?.invoke()
            DetailAction.Share -> Unit
            DetailAction.OpenElsewhere -> outlives.launch {
                if (record == null && !Td.maySave(item.chatId, item.messageId)) {
                    toast(ContentProtection.NOT_SAVABLE)
                    return@launch
                }
                val file = record?.localPath?.let(::File)?.takeIf { it.isFile }
                    ?: runCatching {
                        Td.provenFileId(item.chatId, item.messageId, item.fileId, item.sizeBytes)?.let { Td.localFilePath(it) }
                    }
                        .getOrNull()?.let(::File)
                if (file == null) toast(s.downloadsFileGone) else OpenExternal.open(file)
            }
            DetailAction.CopyLink -> outlives.launch {
                val link = runCatching {
                    Td.client.getMessageLink(item.chatId, item.messageId, 0, 0, "", false, false).valueOrNull?.link
                }.getOrNull()
                if (link.isNullOrBlank()) {
                    toast(s.commonNoLinks)
                } else {
                    Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(link), null)
                    toast(s.commonLinkCopied, ToastKind.Success)
                }
            }
            DetailAction.OpenChat -> chat?.let(state::openChat)
            DetailAction.SplitCopy -> outlives.launch {
                val _ = runCatching { com.tmplayer.data.HandMerge.split(item, state.settings::correct) }
            }
            DetailAction.JoinCopies -> outlives.launch {
                val _ = runCatching { com.tmplayer.data.HandMerge.rejoin(item, state.settings::correct) }
            }
            DetailAction.SameVideoAs -> Unit
            // The desktop never sets canReport: reporting is the Android app's (CP35 DM14).
            DetailAction.FixVideo, DetailAction.CommentVideos, DetailAction.Report -> Unit
            DetailAction.ExportCopy -> outlives.launch {
                val file = record?.localPath?.let(::File)?.takeIf { it.isFile }
                if (file == null) {
                    toast(s.downloadsFileGone)
                    return@launch
                }
                // Asked again at the copy: the chat may have restricted saving since.
                if (!Td.maySave(item.chatId, item.messageId)) {
                    toast(ContentProtection.NOT_SAVABLE)
                    return@launch
                }
                val folder = com.tmplayer.desktop.os.FolderPicker.pick(s.keepExportFolder, DesktopPaths.profileDownloadsDir.parentFile) ?: return@launch
                toast(s.keepExporting(item.title))
                val said = withContext(Dispatchers.IO) {
                    runCatching {
                        val target = com.tmplayer.desktop.DesktopExport.freeName(folder, file.name)
                        java.nio.file.Files.copy(file.toPath(), target.toPath())
                        s.keepExportedFolder(folder.path)
                    }.getOrElse { s.keepExportFailed(com.tmplayer.data.Failures.humanise(it)) }
                }
                toast(said)
            }
        }
    }

    val freeLabel = DiskInfo.freeLabel(free)
    val rows: List<DetailRow> = actions.map { action ->
        val row = detailRow(action, s, point, chat?.title ?: title, onSelect = { run(action) }, free = freeLabel)
            // The desktop's own copy goes to a folder, not a gallery.
            .let { if (it.action == DetailAction.ExportCopy) it.copy(label = s.keepExportFolder, detail = s.keepExportFolderDetail, icon = TmIcons.Folder) else it }
        // The desktop's own words where it has them: the queue lives on the Downloads page.
        // and the ring round the button fills as the download comes down.
        if (action == DetailAction.CancelDownload) {
            row.copy(
                label = s.downloadsCancel,
                progress = coming?.fraction ?: 0f,
                status = coming?.let { downloadStatusLine(it, s) },
            )
        } else {
            row
        }
    }

    Box(Modifier.fillMaxSize()) {
        // A film posted more than once opens on the copy that would play, and a copy chosen from
        // its list is remembered for the video before the pane turns to it.
        fun turnTo(copy: MediaItem) = state.turnDetail(
            DetailRequest(copy, state.chatTitleOf(copy.chatId).ifBlank { request.chatTitle }, request.outsideChat, request.selectThis, request.onClosed),
        )
        LaunchedEffect(item.id) {
            if (item.versions.size > 1) {
                val pick = runCatching { state.settings.copyToPlay(item) }.getOrNull()
                if (pick != null && pick.id != item.id) {
                    turnTo(pick)
                    return@LaunchedEffect
                }
            }
            state.warmStream(item)
        }
        // Keyed by the video, so "More like this" opening another starts it at the top, and the
        // one Back comes down to starts afresh, its focus on the poster it was left by.
        androidx.compose.runtime.key(item.id) {
            androidx.compose.runtime.CompositionLocalProvider(com.tmplayer.ui.browse.LocalDetailReturn provides back) {
            WideDetailPanel(
                item = item,
                chatTitle = title,
                watched = point,
                finished = finished,
                rows = rows,
                onClose = { close() },
                firstAction = first,
                // Over this pane, so Esc or Back comes back to it.
                onOpenItem = { other ->
                    state.pushDetail(DetailRequest(other, state.chatTitleOf(other.chatId), outsideChat = true, onClosed = request.onClosed))
                },
                bookmarks = bookmarks,
                // The player takes the position on opening this video, in place of its resume point.
                onOpenBookmark = { mark ->
                    // The pane comes back when the player closes, as it does for Play.
                    BookmarkJump.request(item.chatId, item.messageId, mark.positionMs)
                    state.openPlayer(item, startFromBeginning = false)
                },
                onPickCopy = { copy ->
                    scope.launch {
                        val _ = runCatching { state.settings.setCopyPick(copy) }
                        turnTo(copy)
                    }
                },
                copyStarted = { SettingsStore.progressKey(it.chatId, it.messageId) in progress },
                margin = titlePageMargin(),
            )
            }
        }
    }
    // Play takes focus once it is placed: the sheet lays its page out to its own size, so Play
    // is composed a frame after this effect starts, and a request before then is lost. Back from
    // a video opened by "More like this" leaves it to the poster that opened it.
    LaunchedEffect(item.id) {
        if (back.tookFocus()) return@LaunchedEffect
        repeat(FOCUS_TRIES) {
            androidx.compose.runtime.withFrameNanos { }
            if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect
        }
    }

    if (commentsOpen) {
        val commentScope = rememberCoroutineScope()
        val list = remember(item.id) { com.tmplayer.ui.browse.PagedVideos.comments(commentScope, item.chatId, item.messageId) }
        MoreVideosDialog(
            title = s.detailCommentsVideos,
            note = s.detailCommentsCount(comments),
            list = list,
            empty = s.detailCommentsNone,
            round = false,
            // The pane stays open until the player takes it away, so it comes back when the video
            // closes (or stays, should the video be refused).
            onPlay = { video -> com.tmplayer.ui.browse.LinkRequests.play(video) },
            onDismiss = { commentsOpen = false },
        )
    }

    if (joining) {
        SameVideoDialog(
            item,
            onPick = { card ->
                joining = false
                outlives.launch { val _ = runCatching { com.tmplayer.data.HandMerge.join(item, card, state.settings::correct) } }
                close()
            },
            onDismiss = { joining = false },
        )
    }

    if (fixing) {
        val fixState = com.tmplayer.ui.browse.rememberFixVideoState(
            item, correction, shownMatch, canReportTitle = com.tmplayer.data.TitleReports.canReport(item),
        )
        FixVideoDialog(
            state = fixState,
            onSave = {
                fixing = false
                // On the process's scope: the dialog goes now. The review the viewer ticked lives in
                // the window, not in this pane.
                outlives.launch {
                    val fault = runCatching { com.tmplayer.ui.browse.saveFix(state.settings, fixState, title.ifBlank { null }) }.getOrNull()
                    // Everything else was saved; only the picture could not be kept: say why.
                    if (fault != null) toast(s.fixOwnSavedNot(com.tmplayer.ui.browse.ownPosterMessage(fault, s)), ToastKind.Error)
                }
            },
            onDismiss = { fixing = false },
        )
    }

    if (confirmingRemove) {
        ConfirmDialog(
            title = s.gridRemoveDownloadTitle,
            message = com.tmplayer.ui.browse.removeDownloadMessage(item, s),
            confirmLabel = s.commonRemove,
            onDismiss = { confirmingRemove = false },
            onConfirm = {
                confirmingRemove = false
                val kept = record
                scope.launch {
                    if (kept != null) {
                        val removed = DownloadIndex.delete(state.settings, kept, byUser = true)
                        toast(if (removed) s.downloadsRemoved(item.title) else s.downloadsInUse, if (removed) ToastKind.Success else ToastKind.Error)
                    }
                    close()
                }
            },
        )
    }
}

/**
 * The desktop's [com.tmplayer.ui.components.SheetHost]: what a phone shows in its bottom sheet (a
 * video's copies, with the picture over the list) as a card in the middle of the window, over the
 * window's dim, as wide as a reading column and no taller than its content or most of the window.
 * Esc or a click outside closes it.
 */
val DesktopSheetHost = com.tmplayer.ui.components.SheetHost { onDismiss, _, content ->
    // The phone sheet has Close at the end of its handle row; this card has it at the same corner.
    val close = !com.tmplayer.ui.components.LocalSheetOwnsClose.current
    DesktopSheet(onDismiss) {
        if (close) {
            com.tmplayer.ui.components.CloseButton(onDismiss, Modifier.align(Alignment.End).padding(top = 4.dp, end = 8.dp))
        }
        content()
    }
}

@Composable
internal fun DesktopSheet(onDismiss: () -> Unit, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        // A tap outside the card closes it, as Esc does (the dialog's own).
        androidx.compose.foundation.layout.BoxWithConstraints(
            Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onDismiss() } },
            contentAlignment = Alignment.Center,
        ) {
            val tall = maxHeight * 0.85f
            Column(
                Modifier
                    .pointerInput(Unit) { detectTapGestures { } }
                    .widthIn(max = SHEET_WIDTH)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .heightIn(max = tall)
                    .clip(com.tmplayer.ui.theme.Floating.DialogShape)
                    .background(FloatingTone.sheet)
                    .border(floatingBorder(), com.tmplayer.ui.theme.Floating.DialogShape),
                content = content,
            )
        }
    }
}

private val SHEET_WIDTH = 600.dp
