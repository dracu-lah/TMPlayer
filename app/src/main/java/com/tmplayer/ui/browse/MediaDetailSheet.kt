package com.tmplayer.ui.browse

import androidx.compose.runtime.key
import com.tmplayer.ui.theme.DOT_SEPARATOR
import com.tmplayer.data.logFailure
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.ui.components.ToastKind
import com.tmplayer.ui.components.TopMessageHost
import android.widget.Toast
import com.tmplayer.App
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tmplayer.data.AndroidPaths
import com.tmplayer.data.Bookmark
import com.tmplayer.data.BookmarkJump
import com.tmplayer.data.BookmarkStore
import com.tmplayer.data.DetailAction
import com.tmplayer.data.DetailActions
import com.tmplayer.data.DetailContext
import com.tmplayer.data.DiskInfo
import com.tmplayer.data.DiskSpace
import com.tmplayer.data.LocalDownloads
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MessageLink
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.Td
import com.tmplayer.data.WatchLaterRecord
import com.tmplayer.data.WatchLaterStore
import com.tmplayer.data.WatchPoint
import com.tmplayer.data.cancel
import com.tmplayer.data.resume
import com.tmplayer.i18n.Messages
import com.tmplayer.data.MediaFacts
import com.tmplayer.ui.components.MenuAction
import com.tmplayer.ui.components.TvConfirm
import com.tmplayer.ui.components.TvMenu
import com.tmplayer.ui.components.ignoreStrayRelease
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.components.rememberFromDownloads
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Tv
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A video's actions on Android, wherever its tile is: a chat's grid, Home's rows, the all-chats
 * search. Two ways to show them, kept apart:
 *
 * - the detail page ([DetailScreen]), opened by a tap or OK when Settings asks for the page first;
 * - the hold menu ([asMenu]), opened by a long press, a held OK or the remote's info key: a quick
 *   list of every action with Details at its head, a bottom sheet on a phone and a [TvMenu] window
 *   on a television.
 *
 * Both are windows of their own, so Back closes them and the tile behind keeps its focus. Focus
 * starts on the first action, which is safe because the window ignores the release of the OK that
 * opened it.
 *
 * @param asMenu the hold menu rather than the page.
 * @param onOpenDetails the menu's Details line; null leaves it out.
 * @param onSelectVideos non-null in a chat's grid, where picking several videos is possible.
 * @param onOpenChat non-null outside the video's own chat (Home, search).
 * @param onDownload queues the video; see [queueDownloads]. Run by the caller so it outlives this.
 *   The page stays open for it (the button turns into the download's own state where it is);
 *   only the hold menu closes, as it does for every line.
 * @param onRemoved a download was removed from here, so a tile's badge is out of date.
 * @param onOpenItem opens another video's page over this one, for "More like this" and a show's
 *   episodes; the host stacks it ([DetailBackStack]) so Back comes back here.
 * @param onTurnTo turns this page to another copy of the same film, in place.
 * @param onBack set while a page lies under this one: Back, Close and the lines that used to close
 *   the page go back down to it. Null closes the page, as [onDismiss] does.
 * @param returnTo the tile on this page the remote's focus goes back to, after Back from a video
 *   opened by it.
 */
@Composable
internal fun MediaDetailOpened(
    item: MediaItem,
    chatTitle: String,
    watched: WatchPoint?,
    finished: Boolean,
    onPlay: () -> Unit,
    onSetWatched: (Boolean) -> Unit,
    onDownload: () -> Unit,
    onDismiss: () -> Unit,
    onSelectVideos: (() -> Unit)? = null,
    onOpenChat: (() -> Unit)? = null,
    onRemoved: () -> Unit = {},
    onOpenItem: ((MediaItem) -> Unit)? = null,
    asMenu: Boolean = false,
    onOpenDetails: (() -> Unit)? = null,
    onTurnTo: ((MediaItem) -> Unit)? = onOpenItem,
    onBack: (() -> Unit)? = null,
    returnTo: DetailReturn? = null,
    /** The lines of the page the held menu was opened on (History, a list), in place of the video's own. */
    pageLines: PageLines? = null,
    /** Told when a line of the held menu has run (not More, not Close): a selection ends on it. */
    onActed: () -> Unit = {},
) {
    // Done with this page: back to the one under it, or closed when there is none.
    val leave: () -> Unit = onBack ?: onDismiss
    val s = LocalStrings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val touch = isTouch()
    val downloads = OfflineDownloads.active.collectAsStateWithLifecycle()
    // The demo's own downloader (CP35): its clips are not on the app's queue or in its index.
    val demoDownloads = LocalDemoDownloads.current
    val demoState = demoDownloads?.state?.invoke(item)
    // Another copy of the same film on the queue counts too: the film is coming down, and a second
    // size of it is not what anybody asked for. Its Cancel then acts on that copy.
    // Its own entry only: the queue changes every second, whichever video is coming down.
    val downloading = rememberFromDownloads(downloads, item) { active ->
        active[item.fileId]
            ?: item.versions.firstNotNullOfOrNull { copy -> active[copy.fileId]?.takeIf { copy.id != item.id } }
    }.value
    // Pressed, and still being planned against the disk: the button shows it took the press and
    // a second press does not plan it twice. See [QueueingDownloads].
    val planning by QueueingDownloads.fileIds.collectAsStateWithLifecycle()
    val asking = item.fileId in planning
    val settings = remember(context) { SettingsStore(context) }
    // Watch later is this device's own list, read and written here so every place that opens a
    // video's actions offers it without passing it down.
    val laterStore = remember(context) { WatchLaterStore(context) }
    val laterKeys by remember(laterStore) { laterStore.keys }.collectAsStateWithLifecycle(initialValue = emptySet())
    val later = SettingsStore.progressKey(item.chatId, item.messageId) in laterKeys

    // Asked once the panel is up: which kind of copy is here decides half the actions. The
    // download index first, since TDLib let go of a download's file when it moved. Read again
    // whenever the index changes, so a download that finishes, or one deleted from Downloads
    // while this is open, shows here at once: keyed on the queue alone, the queue let go of a
    // finished file a moment before its record was written, and the page offered Download again.
    val history by remember(settings) { settings.downloadHistory }.collectAsStateWithLifecycle(initialValue = null)
    val kept by produceState(initialValue = Kept(item.locality == MediaItem.Locality.Downloaded, null), item.id, history) {
        val records = history ?: return@produceState
        value = withContext(Dispatchers.IO) {
            fun present(copy: MediaItem) = LocalDownloads.presentVideo(
                records.firstOrNull { it.chatId == copy.chatId && it.messageId == copy.messageId },
            ) != null
            val own = present(item)
            Kept(own, if (own) null else item.versions.firstOrNull { it.id != item.id && present(it) })
        }
    }
    val inDownloads = kept.here || demoState is DemoDetailDownloads.State.Saved
    val cachedHere by produceState(initialValue = false, item.fileId, downloading) {
        value = runCatchingCancellable { Td.isFileCached(item.fileId) }.getOrDefault(false)
    }
    // Offline (R4): a video that is neither downloaded nor whole in the watch cache cannot start,
    // so its Play says why in place of a press that would fail.
    val offlineHome = LocalOfflineHome.current
    val offlineNoPlay by produceState(
        initialValue = offlineHome.offline && !inDownloads && item.locality == MediaItem.Locality.Remote && !offlineHome.plays(item.chatId, item.messageId),
        offlineHome.offline, item.fileId, inDownloads,
    ) {
        value = offlineHome.offline && !inDownloads && item.locality == MediaItem.Locality.Remote &&
            !offlineHome.plays(item.chatId, item.messageId) &&
            !com.tmplayer.data.runCatchingCancellable { Td.wholeOnDevice(item) }.getOrDefault(false)
    }
    // Room on the volume downloads go to, measured off the UI thread (a statvfs), for the
    // "x GB free" on the download line.
    val freeBytes by produceState(initialValue = 0L) {
        value = withContext(Dispatchers.IO) {
            DiskSpace.read(context, java.io.File(context.filesDir, AndroidPaths.DOWNLOADS)).freeBytes
        }
    }
    // A film posted more than once opens on the copy that would play (see SettingsStore.copyToPlay),
    // so the page, its facts and Play all speak of the same file. Settled by the time it has run
    // once: the copy it turns to picks itself again.
    androidx.compose.runtime.LaunchedEffect(item.id) {
        if (item.versions.size <= 1 || onTurnTo == null) return@LaunchedEffect
        val pick = runCatchingCancellable { settings.copyToPlay(item) }.getOrNull() ?: return@LaunchedEffect
        if (pick.id != item.id) onTurnTo(pick)
    }
    // Cancel on a download that is coming down asks first (the hold menu stays up until it is answered).
    val stopDownload = com.tmplayer.ui.components.rememberStopDownload(onKeep = { if (asMenu) onDismiss() }) { row ->
        OfflineDownloads.cancel(context, row.fileId)
        if (asMenu) onDismiss()
    }
    var confirmingRemove by remember { mutableStateOf(false) }
    // The prompt stays up until the file has gone, and a second press on Remove meanwhile deleted
    // nothing more but said "could not be removed" after "Removed".
    var removing by remember { mutableStateOf(false) }
    if (confirmingRemove) {
        TvConfirm(
            title = s.gridRemoveDownloadTitle,
            message = com.tmplayer.ui.browse.removeDownloadMessage(item, s),
            confirmLabel = s.commonRemove,
            onConfirm = {
                if (removing) return@TvConfirm
                removing = true
                scope.launch {
                    val record = settings.downloadRecord(item.chatId, item.messageId)
                    val removed = record != null && LocalDownloads.removeByUser(settings, record)
                    com.tmplayer.ui.components.showMessage(context, if (removed) s.gridRemovedDownload else s.gridRemoveDownloadFailed, if (removed) ToastKind.Success else ToastKind.Error, byPress = true)
                    onRemoved()
                    // The hold menu is gone already; the page goes, back to the one under it.
                    if (asMenu) onDismiss() else leave()
                }
            },
            // Keep it is a change of mind, not a way out: the page comes back, where it was
            // opened from. Only the hold menu, which is gone by now, closes with it.
            onDismiss = { if (asMenu) onDismiss() else confirmingRemove = false },
        )
        return
    }

    // Remove from history: at once with Undo on a touch screen, asked first under a remote,
    // which cannot reach the Undo line.
    val historyRemoval = rememberHistoryRemoval()
    var confirmingHistory by remember { mutableStateOf(false) }
    val removeFromHistory: () -> Unit = {
        historyRemoval.run({ s.browseRemovedFromHistory(it) }) { st, w -> com.tmplayer.data.HistoryEdits.removeVideo(st, w, item) }
    }
    if (confirmingHistory) {
        TvConfirm(
            title = s.browseRemoveFromHistoryTitle,
            message = s.browseRemoveFromHistoryMessage(rememberVideoName(item)),
            detail = s.browseRemoveSelectedDetail,
            confirmLabel = s.commonRemove,
// Undone by watching again, so a second OK does it rather than cancelling unseen.
focusConfirm = true,
            onConfirm = {
                confirmingHistory = false
                removeFromHistory()
                if (asMenu) onDismiss()
            },
            onDismiss = { if (asMenu) onDismiss() else confirmingHistory = false },
        )
        return
    }

    // The viewer's corrections to this file, and whether a provider's match is showing for it.
    val corrections by com.tmplayer.data.VideoCorrections.state.collectAsStateWithLifecycle()
    val correction = corrections[item.id]
    val shownMatch = com.tmplayer.ui.online.rememberMatched(item)?.info
    val matched = shownMatch != null
    // "Fix this video" is a window over the page (or the hold menu), so the focus the row had is
    // where the remote is back to when it closes, and the page stays where it was under it.
    var joining by remember { mutableStateOf(false) }
    if (joining) {
        SameVideoMenu(
            item,
            settings,
            // The card changes under the page, so it goes with the menu.
            onJoined = { joining = false; if (asMenu) onDismiss() else leave() },
            onDismiss = { joining = false; if (asMenu) onDismiss() },
        )
        // The hold menu gives way to this one; a page stays under it.
        if (asMenu) return
    }
    var fixing by remember { mutableStateOf(false) }
    if (fixing) {
        val fixState = com.tmplayer.ui.browse.rememberFixVideoState(
            item, correction, shownMatch, canReportTitle = com.tmplayer.data.TitleReports.canReport(item),
        )
        val closeFix: () -> Unit = { fixing = false; if (asMenu) onDismiss() }
        FixVideoSheet(
            state = fixState,
            onSave = {
                // On the app's scope: the sheet (and a hold menu) closes at once and takes its own with it.
                // The review the viewer ticked outlives this page, as the rename's question did.
                val app = context.applicationContext
                App.backgroundScope.launch {
                    val fault = runCatchingCancellable { com.tmplayer.ui.browse.saveFix(settings, fixState, chatTitle.ifBlank { null }) }.getOrNull()
                    // Everything else was saved; only the picture could not be kept: say why, in a toast that outlives the sheet.
                    if (fault != null) {
                        withContext(Dispatchers.Main) {
                            com.tmplayer.ui.components.showMessage(app, s.fixOwnSavedNot(com.tmplayer.ui.browse.ownPosterMessage(fault, s)))
                        }
                    }
                }
                closeFix()
            },
            onDismiss = closeFix,
        )
    }

    // Report to Telegram (CP35 DM14): a window over the page or the hold menu, as Fix this video is.
    var reporting by remember { mutableStateOf<ReportTarget?>(null) }
    reporting?.let { target ->
        ReportFlow(target) {
            reporting = null
            if (asMenu) onDismiss()
        }
    }

    // The comments under a channel post (CP81).
    val comments = rememberCommentCount(item)
    var commentsOpen by remember { mutableStateOf(false) }
    if (commentsOpen) {
        val list = remember(item.id) { PagedVideos.comments(scope, item.chatId, item.messageId) }
        MoreVideosSheet(
            title = s.detailCommentsVideos,
            note = s.detailCommentsCount(comments),
            list = list,
            empty = s.detailCommentsNone,
            round = false,
            // The comments live in the discussion group, whose name the window looks up. The list
            // stays under the player, so Back from a comment's video comes back to it, and from
            // there to the page; only the hold menu goes.
            onPlay = { video -> if (asMenu) onDismiss(); LinkRequests.play(video) },
            onDismiss = { commentsOpen = false },
        )
        return
    }

    val defaultPlayer by settings.defaultPlayer.collectAsStateWithLifecycle(initialValue = com.tmplayer.player.PlayerChoice.TmPlayer)
    // The named lists' picker (HX43), held by the browse screen so it outlives this window.
    val pickList = LocalListPicker.current
    val kidsLocked = com.tmplayer.data.ChatGate.allowed.collectAsStateWithLifecycle().value != null
    val actions = DetailActions.of(
        DetailContext(
            canBeSaved = item.canBeSaved,
            resumeMs = watched?.positionMs ?: 0L,
            finished = finished,
            watchLater = later,
            lists = pickList != null,
            inDownloads = inDownloads,
            copyInDownloads = kept.copy != null,
            cached = cachedHere,
            downloading = downloading != null || demoState is DemoDetailDownloads.State.Coming,
            downloadHeld = downloading?.busy == false,
            // Picking several starts from a held menu only, never from the video's page.
            canSelect = asMenu && onSelectVideos != null,
            // A television has no other app to hand a file to and no clipboard worth a link.
            // Under the kids lock nothing is sent to anyone else.
            canHandOff = touch && !kidsLocked,
            hasClipboard = touch,
            outsideChat = onOpenChat != null,
            canCorrect = true,
            canReportTitle = com.tmplayer.data.TitleReports.canReport(item),
            canReport = item.chatId != 0L && item.messageId > 0,
            // The demo's ids are made up: nothing that needs a Telegram message is offered (CP35).
            demo = com.tmplayer.data.DataSandbox.active,
            grouped = item.versions.size > 1,
            joinable = com.tmplayer.data.HandMerge.offered(item),
            separated = correction?.separate == true,
            unmerged = correction?.unmerged == true,
            matched = matched,
            wrongMatch = correction?.wrongMatch == true,
            comments = comments,
            // The phone's gallery: Android 10 and later, where MediaStore needs no permission. A
            // television has no gallery anyone looks at.
            canExport = touch && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q,
            canRemoveFromHistory = true,
            inContinue = (listOf(item) + item.versions).any { com.tmplayer.data.SettingsStore.progressKey(it.chatId, it.messageId) in com.tmplayer.data.UpNext.shown },
            externalDefault = defaultPlayer != com.tmplayer.player.PlayerChoice.TmPlayer,
            canStreamElsewhere = touch,
        ),
    )
    val free = DiskInfo.freeLabel(freeBytes)
    // A Save to gallery under way, for this video's ring, keyed as the Downloads screen keys its
    // rows so a copy started there rings here too.
    val exporting by com.tmplayer.data.FolderExport.state.collectAsStateWithLifecycle()
    val exportKey = "kept_${item.chatId}_${item.messageId}"
    val rows = actions.map { action ->
        val run: () -> Unit = when (action) {
            // The page stays under the player, so Back from the video (or from a video that would
            // not play) comes back to it, as a streaming app's title page does; it closed before,
            // and the viewer landed on the list they had opened it from. The hold menu still goes.
            DetailAction.Resume, DetailAction.Play -> { { if (asMenu) onDismiss(); onPlay() } }
            // The saved position goes first, so the player opening a moment later finds nothing
            // to resume from.
            DetailAction.StartOver -> pageLines?.onStartOver?.let { restart -> { onDismiss(); restart() } } ?: {
                demoDownloads?.startOver?.invoke(item)
                scope.launch {
                    val _ = runCatchingCancellable { settings.clearResumePosition(item.chatId, item.messageId, item) }.logFailure("MediaDetailSheet", "settings.clearResumePosition")
                    if (asMenu) onDismiss()
                    onPlay()
                }
            }
            // On the page these turn over in place, as the download button does: closing it sent
            // the viewer back to the list for a tick they could have seen right here.
            DetailAction.MarkWatched -> { { if (asMenu) onDismiss(); onSetWatched(true) } }
            DetailAction.MarkUnwatched -> { { if (asMenu) onDismiss(); onSetWatched(false) } }
            // The page stays on a touch screen: Resume turns into Play, and the line says Undo.
            DetailAction.RemoveFromHistory -> { {
                if (touch) {
                    removeFromHistory()
                    if (asMenu) onDismiss()
                } else {
                    confirmingHistory = true
                }
            } }
            DetailAction.AddWatchLater, DetailAction.RemoveWatchLater -> { {
                val add = action == DetailAction.AddWatchLater
                // On the app's scope: the hold menu closes at once and takes its own scope with it.
                App.backgroundScope.launch {
                    val _ = runCatchingCancellable {
                        if (add) {
                            laterStore.add(WatchLaterRecord.of(item, chatTitle, System.currentTimeMillis()))
                        } else {
                            laterStore.remove(item.chatId, item.messageId)
                        }
                    }.logFailure("MediaDetailSheet", if (add) "laterStore.add" else "laterStore.remove")
                }
                com.tmplayer.ui.components.showMessage(context, if (add) s.detailWatchLaterAdded(item.title) else s.detailWatchLaterRemoved(item.title))
                if (asMenu) onDismiss()
            } }
            DetailAction.AddToList -> { {
                if (asMenu) onDismiss()
                pickList?.invoke(WatchLaterRecord.of(item, chatTitle, System.currentTimeMillis()))
            } }
            // The button says why by itself, and nothing is ever fetched.
            DetailAction.DownloadNotAllowed -> { {} }
            // The page stays where it is: the button turns into the download's state (the ring,
            // then Downloaded), the message says what happened, and a remote keeps its focus on
            // the button. Closing it here sent the viewer back to Home for no reason. A press
            // while the first is still being planned is the same press again, so it is let go.
            DetailAction.Download, DetailAction.SaveToDownloads -> { {
                if (!asking) onDownload()
                if (asMenu) onDismiss()
            } }
            // On the page it only says how things stand; the copy that is kept opens from it.
            DetailAction.InDownloads -> when {
                asMenu -> onDismiss
                kept.copy != null && onTurnTo != null -> { {
                    val copy = kept.copy
                    if (copy != null) scope.launch { val _ = runCatchingCancellable { settings.setCopyPick(copy) }.logFailure("MediaDetailSheet", "settings.setCopyPick"); onTurnTo(copy) }
                } }
                else -> { {} }
            }
            DetailAction.RemoveDownload -> { { confirmingRemove = true } }
            // The page stays: Resume turns into the ring, with Cancel in its place.
            DetailAction.ResumeDownload -> { {
                downloading?.let { OfflineDownloads.resume(context, it.fileId) }
                if (asMenu) onDismiss()
            } }
            // The file on the queue, which is another copy's when that is the one coming down.
            DetailAction.CancelDownload -> { {
                val coming = downloading
                if (coming != null) {
                    stopDownload(coming)
                } else {
                    if (demoDownloads != null) demoDownloads.cancel(item) else OfflineDownloads.cancel(context, item.fileId)
                    if (asMenu) onDismiss()
                }
            } }
            DetailAction.SelectVideos -> { { onDismiss(); onSelectVideos?.invoke() } }
            // Back from the other app, or after the copy, the page is still there.
            DetailAction.Share -> { { scope.launch { shareVideo(context, item, send = true); if (asMenu) onDismiss() } } }
            // Our own chooser (PR4): the apps found on the device, Always or Just once, a video still
            // coming down streamed to the app. The window opens over this page.
            DetailAction.OpenElsewhere -> { { scope.launch { com.tmplayer.player.ExternalPlayRouter.take(context, settings, item, "", forceAsk = true); if (asMenu) onDismiss() } } }
            // The way back from a default player (PR4): this once, TMPlayer's own player.
            DetailAction.PlayInTmPlayer -> { { if (asMenu) onDismiss(); com.tmplayer.player.ExternalPlayRouter.bypassNext(item); onPlay() } }
            DetailAction.CopyLink -> { { scope.launch { MessageLink.copy(context, item.chatId, item.messageId); if (asMenu) onDismiss() } } }
            DetailAction.OpenChat -> { { onDismiss(); onOpenChat?.invoke() } }
            DetailAction.SplitCopy -> { {
                App.backgroundScope.launch { val _ = runCatching { com.tmplayer.data.HandMerge.split(item, settings::correct) } }
                leave()
            } }
            DetailAction.JoinCopies -> { {
                App.backgroundScope.launch { val _ = runCatchingCancellable { com.tmplayer.data.HandMerge.rejoin(item, settings::correct) } }
                leave()
            } }
            DetailAction.SameVideoAs -> { { joining = true } }
            DetailAction.FixVideo -> { { fixing = true } }
            DetailAction.CommentVideos -> { { commentsOpen = true } }
            DetailAction.Report -> { { reporting = ReportTarget(item.chatId, longArrayOf(item.messageId)) } }
            DetailAction.ExportCopy -> { {
                // A second press while this video is copying is the same press again.
                if (exportKey !in exporting.keys) {
                    com.tmplayer.ui.components.showMessage(context, s.keepExporting(item.title))
                    // Through FolderExport's run, as the Downloads screen's Save to gallery: a
                    // foreground service with the progress and Cancel in its notification, so the
                    // copy goes on with the page (or the app) gone, and the end is said in a toast
                    // and the shade. Off the main thread, with the application's context: the file
                    // is looked up on the disk and the chat is asked whether it allows saving.
                    val app = context.applicationContext
                    App.backgroundScope.launch(Dispatchers.IO) {
                        val record = runCatchingCancellable { settings.downloadRecord(item.chatId, item.messageId) }.getOrNull()
                        val said = if (record == null || LocalDownloads.presentVideo(record) == null) {
                            s.downloadsFileGone
                        } else {
                            com.tmplayer.data.FolderExport.saveToGalleryNow(
                                app,
                                com.tmplayer.data.FolderExport.Candidate(exportKey, record, item.fileId, item.title, whole = true),
                                settings,
                            )
                        }
                        if (said != null) withContext(Dispatchers.Main) { com.tmplayer.ui.components.showMessage(app, said) }
                    }
                }
                if (asMenu) onDismiss()
            } }
        }
        when {
            // Offline and not on this phone: no Play, the one line that says what to do (R4).
            (action == DetailAction.Resume || action == DetailAction.Play) && offlineNoPlay ->
                detailRow(action, s, watched, chatTitle, run).copy(
                    label = s.detailConnectOrDownload,
                    icon = com.tmplayer.ui.icons.TmIcons.WifiOff,
                    enabled = false,
                    // The page's big button ignores `enabled`: a press must not start what cannot start.
                    onSelect = {},
                )
            // The demo's clip coming down: the ring and its share, Stop to cancel.
            action == DetailAction.CancelDownload && demoState is DemoDetailDownloads.State.Coming ->
                detailRow(action, s, null, "", run).copy(
                    label = s.gridCancelRunning,
                    detail = s.gridProgressKept(s.formatter.percent(demoState.fraction.toDouble())),
                    progress = demoState.fraction,
                )
            action == DetailAction.CancelDownload && downloading != null -> cancelRow(s, downloading, run)
            // Being copied to the gallery: the button's ring fills as it goes.
            action == DetailAction.ExportCopy && exportKey in exporting.keys && exporting.progress != null ->
                detailRow(action, s, watched, chatTitle, run).copy(progress = exporting.progress?.overall ?: 0f)
            // Taken, and on its way to the queue: an empty ring at once, so the press shows.
            asking && (action == DetailAction.Download || action == DetailAction.SaveToDownloads) ->
                detailRow(action, s, watched, chatTitle, run, free = free).copy(progress = 0f)
            // Kept already: said, dimmed, and pressing it does nothing (it stays reachable, so the
            // remote's focus stays on it once Download has turned into it). Another copy that is
            // kept is the exception, being a way to that copy.
            action == DetailAction.InDownloads && !asMenu && !(kept.copy != null && onTurnTo != null) ->
                detailRow(action, s, watched, chatTitle, run).copy(label = s.downloadsDownloaded, enabled = false)
            else -> detailRow(action, s, watched, chatTitle, run, free = free)
        }
    }

    if (asMenu) {
        HoldMenu(item, chatTitle, watched, rows, onDismiss, onOpenDetails, pageLines, free, onActed)
    } else {
        val bookmarkStore = remember(context) { BookmarkStore(context) }
        val bookmarks by remember(item.chatId, item.messageId) { bookmarkStore.bookmarks(item.chatId, item.messageId) }
            .collectAsStateWithLifecycle(initialValue = emptyList())
        val progress by remember(settings) { settings.watchProgress }.collectAsStateWithLifecycle(initialValue = emptyMap())
        // Remembered for the video before the page turns, or the turn would pick the old copy again.
        val onPickCopy: ((MediaItem) -> Unit)? = onTurnTo?.let { open ->
            { copy: MediaItem -> scope.launch { val _ = runCatchingCancellable { settings.setCopyPick(copy) }.logFailure("MediaDetailSheet", "settings.setCopyPick"); open(copy) }; Unit }
        }
        val started: (MediaItem) -> Boolean = { SettingsStore.progressKey(it.chatId, it.messageId) in progress }
        DetailScreen(item, chatTitle, watched, finished, rows, onDismiss, onBack, returnTo, onOpenItem, bookmarks, onPickCopy, started) { mark ->
            // The player takes the position on opening this video, in place of its resume point.
            BookmarkJump.request(item.chatId, item.messageId, mark.positionMs)
            // The page stays under the player, as it does for Play.
            onPlay()
        }
    }
}

/** What a page adds to a video's held menu (UX-B): its own Remove line, in place of those in [drop]. */
internal class PageLines(
    val remove: MenuAction,
    val drop: Set<DetailAction> = emptySet(),
    /** Start over, where the page starts a video its own way. */
    val onStartOver: (() -> Unit)? = null,
)

/**
 * The second line of a held menu's row. A remote's menu says what every press does. On a touch
 * screen the list is one line a row, keeping only a figure or a state: the room left for a
 * download, and where a queued one stands.
 */
internal fun heldDetail(action: DetailAction, detail: String?, touch: Boolean, free: String?): String? = when {
    !touch -> detail
    action == DetailAction.Download || action == DetailAction.SaveToDownloads -> free
    action == DetailAction.CancelDownload -> detail
    else -> null
}

/**
 * The hold menu: what the file is in one line under its name (length, size, picture, codec and
 * chat), then the same lines on every page in the order [DetailActions.heldMenu] gives them, with
 * Details right under the way to play and the page's Remove after the download line.
 */
@Composable
private fun HoldMenu(
    item: MediaItem,
    chatTitle: String,
    watched: WatchPoint?,
    rows: List<DetailRow>,
    onDismiss: () -> Unit,
    onOpenDetails: (() -> Unit)?,
    pageLines: PageLines?,
    free: String?,
    onActed: () -> Unit,
) {
    val touch = isTouch()
    val s = LocalStrings.current
    val facts = remember(item.id) { MediaFacts.of(item) }
    val subtitle = listOfNotNull(
        item.durationSec.takeIf { it > 0 }?.let { s.formatter.duration(it.toLong()) },
        item.sizeBytes.takeIf { it > 0 }?.let { com.tmplayer.data.SplitPieces.sizeFact(item, s.formatter.size(it)) },
        com.tmplayer.data.VideoCopies.qualityLabel(item) ?: facts.resolution,
        facts.videoCodec,
        chatTitle.ifBlank { null },
    ).joinToString(DOT_SEPARATOR).ifBlank { null }
    val details = onOpenDetails?.let { open ->
        MenuAction(s.detailOpenDetails, TmIcons.Info, s.detailOpenDetailsDetail.takeUnless { touch }) { onActed(); open(); onDismiss() }
    }
    val shown = rows.filter { pageLines == null || it.action !in pageLines.drop }
    val menu = DetailActions.heldMenu(shown.map { it.action }, own = listOfNotNull(details, pageLines).size)
    fun line(action: DetailAction): MenuAction {
        val row = shown.first { it.action == action }
        val label = if (action == DetailAction.SelectVideos) s.browseSelect else row.label
        return MenuAction(label, row.icon, heldDetail(action, row.detail, touch, free), row.destructive) { onActed(); row.onSelect() }
    }
    var more by remember { mutableStateOf(false) }
    val main = menu.main.map(::line).toMutableList()
    if (pageLines != null) {
        val remove = pageLines.remove
        main.add(menu.main.count(DetailActions::beforePageRemove), remove.copy(onSelect = { onActed(); remove.onSelect(); onDismiss() }))
    }
    // Details right under the way to play, where a viewer holding a tile to learn more looks.
    if (details != null) main.add(minOf(1, main.size), details)
    if (menu.more.isNotEmpty()) main.add(MenuAction(s.commonMore, TmIcons.MoreVert) { more = true })
    // The name the tile it was held on goes by, not the file's release name.
    val title = rememberVideoName(item)
    if (more) {
        key("more") { TvMenu(title, menu.more.map(::line), onDismiss = { more = false }, subtitle = subtitle, onClose = onDismiss) }
    } else {
        TvMenu(title, main, onDismiss = onDismiss, subtitle = subtitle)
    }
}

/** A queued download's line, worded for the stage it is at. */
private fun cancelRow(s: Messages, entry: OfflineDownloads.Progress, run: () -> Unit): DetailRow {
    val base = detailRow(DetailAction.CancelDownload, s, null, "", run)
    return base.copy(
        status = downloadStatusLine(entry, s),
        label = when (entry.stage) {
            OfflineDownloads.Stage.Queued, OfflineDownloads.Stage.Yielding -> s.gridCancelQueued
            OfflineDownloads.Stage.Paused -> s.gridCancelPaused
            OfflineDownloads.Stage.Failed -> s.gridCancelFailed
            OfflineDownloads.Stage.Offline -> s.gridCancelOffline
            OfflineDownloads.Stage.NoWifi -> s.gridCancelNoWifi
            OfflineDownloads.Stage.Moving -> s.gridCancelRunning
            OfflineDownloads.Stage.Running -> s.gridCancelRunning
        },
        detail = when (entry.stage) {
            OfflineDownloads.Stage.Queued -> s.gridQueuedDetail
            OfflineDownloads.Stage.Offline -> s.gridOfflineDetail
            OfflineDownloads.Stage.NoWifi -> s.gridNoWifiDetail
            OfflineDownloads.Stage.Yielding -> s.gridYieldingDetail
            else -> entry.fraction?.let { s.gridProgressKept(s.formatter.percent(it.toDouble())) }
        },
        // The ring round the button, for the download that is actually moving.
        progress = entry.fraction.takeIf {
            entry.stage == OfflineDownloads.Stage.Running || entry.stage == OfflineDownloads.Stage.Moving
        },
    )
}

/**
 * The detail as a screen of its own over everything ([MediaDetailScreen]), in a window so Back
 * closes it and the tile behind keeps its focus. Opened by a hold on a television, so the release
 * of that OK is ignored rather than choosing the focused first action.
 */
@Composable
private fun DetailScreen(
    item: MediaItem,
    chatTitle: String,
    watched: WatchPoint?,
    finished: Boolean,
    rows: List<DetailRow>,
    onDismiss: () -> Unit,
    onBack: (() -> Unit)?,
    returnTo: DetailReturn?,
    onOpenItem: ((MediaItem) -> Unit)?,
    bookmarks: List<Bookmark>,
    onPickCopy: ((MediaItem) -> Unit)?,
    copyStarted: (MediaItem) -> Boolean,
    onOpenBookmark: (Bookmark) -> Unit,
) {
    val touch = isTouch()
    val first = remember { FocusRequester() }
    // On a touch screen the page rises from the bottom on the tap frame and drags down to close.
    val motion = com.tmplayer.ui.components.rememberPageMotion(onDismiss)
    var poppedThisItem by remember(item.id) { mutableStateOf(false) }
    val stackedBack: (() -> Unit)? = onBack?.let { goBack ->
        {
            if (!poppedThisItem) {
                poppedThisItem = true
                goBack()
            }
        }
    }
    // With a page under this one, Back turns straight to it in the same window; leaving the root
    // page slides the sheet down and closes the window.
    val back = stackedBack ?: motion.close
    Dialog(
        onDismissRequest = back,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        // Only the screenshot fixture sets this (ScreenshotBarsOverride); the app never does.
        if (ScreenshotBarsOverride.hidden) HideDialogBars()
        com.tmplayer.PerfPage("detail")
        com.tmplayer.PerfReady("detail")
        motion.Frame(onBack = stackedBack) {
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
        // Keyed by the video, so one opened from "More like this" starts at its top, and the one
        // Back comes down to starts afresh, its focus on the tile it was left by.
        androidx.compose.runtime.key(item.id) {
            androidx.compose.runtime.CompositionLocalProvider(LocalDetailReturn provides returnTo) {
            MediaDetailScreen(
                item = item,
                chatTitle = chatTitle,
                watched = watched,
                finished = finished,
                rows = rows,
                onClose = back,
                modifier = if (touch) Modifier else Modifier.ignoreStrayRelease(),
                firstAction = if (touch) null else first,
                onOpenItem = onOpenItem,
                bookmarks = bookmarks,
                onOpenBookmark = onOpenBookmark,
                onPickCopy = onPickCopy,
                copyStarted = copyStarted,
                // Cast (CP73) at the top end, opposite the round Back on a phone and before Close
                // on a tablet: picked here, Play then goes straight to the TV.
                topEndAction = if (touch) ({ com.tmplayer.cast.CastPageButton() }) else null,
            )
            }
        }
        // Over the page, which is a window of its own above the app's.
        TopMessageHost()
        }
        }
    }
}

/** Whether this video is in the Downloads folder ([here]), or else which other copy of it is. */
private data class Kept(val here: Boolean, val copy: MediaItem?)
