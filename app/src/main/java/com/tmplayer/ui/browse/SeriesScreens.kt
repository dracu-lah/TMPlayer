package com.tmplayer.ui.browse

import com.tmplayer.ui.theme.DOT_SEPARATOR
import com.tmplayer.data.logFailure
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.ui.components.TopMessageHost
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import com.tmplayer.App
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tmplayer.data.MediaItem
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.cancel
import com.tmplayer.data.Series
import com.tmplayer.data.SeriesEpisode
import com.tmplayer.data.SeriesProgress
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.Tv

/**
 * A show's tile in a chat's grid or a row on Home: the frame a video's tile has ([VideoTile]), with
 * the show's art and "2 seasons · 18 eps" under its name, as a 2:3 [poster] card or a 16:9 one.
 * [badge] goes in the art's top end corner.
 */
@Composable
internal fun SeriesCard(
    series: Series,
    progress: SeriesProgress,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dense: Boolean = false,
    onFocused: (() -> Unit)? = null,
    badge: (@Composable () -> Unit)? = null,
    /** A 2:3 poster card, in a grid of films and shows; a 16:9 card in a row of videos. */
    poster: Boolean = false,
    /** Episodes posted since the viewer last watched the show: a "New" badge on the picture. */
    fresh: Boolean = false,
    /** A long press or a held OK: the show's menu ([ShowMenu]), as a video's tile opens its panel (HX20). */
    onLongClick: (() -> Unit)? = null,
    /** False in a chat's grid not yet read to its start: see [com.tmplayer.ui.browse.seriesCardCounts]. */
    allRead: Boolean = true,
) {
    val summary = listOfNotNull(com.tmplayer.ui.browse.rememberSeriesCardCounts(series, allRead).line, seriesProgressLine(progress)).joinToString(DOT_SEPARATOR)
    VideoTile(
        title = series.title,
        // A show whose newest episode is 18+ reveals first, then opens (LG7).
        onClick = remember(series.cover, onClick) { { com.tmplayer.ui.components.SensitiveGate.openOrReveal(series.cover, onClick) } },
        onFocused = onFocused,
        onLongClick = onLongClick ?: LocalSeriesHold.current?.let { hold -> { hold(series) } },
        dense = dense,
        poster = poster,
        modifier = modifier,
        meta = { ink ->
            // A show already begun keeps its line in the accent; otherwise the tile's own colour.
            val accent = Tone.accent
            val begun = progress.watched > 0
            TileCaption(
                summary,
                if (poster) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
                remember(begun, accent, ink) { if (begun) androidx.compose.ui.graphics.ColorProducer { accent } else ink },
            )
            // Debug builds with "No poster only" on: the show's parsed title and why there is no poster.
            com.tmplayer.ui.browse.DebugPosterCaption(series.cover)
        },
    ) {
        // VideoTile already rounds the art's corners.
        SeriesArt(series, progress, Modifier.fillMaxSize(), compact = dense, badge = badge, poster = poster, fresh = fresh, clip = false, allRead = allRead)
    }
}

/**
 * A show card's menu on a phone and a television (HX20): Details, Watch later, Mark as watched and
 * Go to the chat, on the show made whole from its chat so "the whole show" means every episode.
 */
@Composable
internal fun SeriesMenuOpened(
    series: Series,
    watch: SeriesWatch,
    chatTitle: String,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    onOpenChat: (() -> Unit)? = null,
) {
    val whole = com.tmplayer.ui.browse.rememberWholeSeries(series)
    val context = androidx.compose.ui.platform.LocalContext.current
    val actions = rememberShowActions(
        whole, watch,
        remember(context) { com.tmplayer.data.SettingsStore(context) },
        remember(context) { com.tmplayer.data.WatchedStore(context) },
        chatTitle = chatTitle,
        onMessage = { com.tmplayer.ui.components.showMessage(context, it) },
        onOpenChat = onOpenChat,
        undoToast = com.tmplayer.ui.components.rememberActionToast().takeIf { isTouch() },
    )
    ShowMenu(whole, watch, actions, onDismiss = onDismiss, onOpen = onOpen)
}

/**
 * A show, opened: a page of its own over everything, on a phone and a television alike. Choosing
 * an episode plays it with the page left open under the player, so Back from the player lands on
 * the show again, on the episode that was pressed.
 */
@Composable
internal fun SeriesOpened(
    series: Series,
    watch: SeriesWatch,
    onPlay: (MediaItem) -> Unit,
    onDismiss: () -> Unit,
    onLongClick: ((MediaItem) -> Unit)? = null,
    /** Download season and Download unwatched; see [queueSeason]. Null leaves them out. */
    onDownload: ((SeasonDownloadRequest) -> Unit)?,
    /** The chat the show is in, for the page's facts line. */
    chatTitle: String? = null,
    /** The show's chat, from a page opened outside it (Home, search, Watch later); null leaves Go to out. */
    onOpenChat: (() -> Unit)? = null,
    /**
     * "Find in other chats" on a missing episode: runs after the page has closed, to take the viewer
     * to the search. A chat's grid goes back to the chat list first, where the search opens.
     */
    onSearchOpened: () -> Unit = {},
) {
    // Every episode its chat holds, not only those the screen behind had read.
    var checkAgain by remember(series.key) { androidx.compose.runtime.mutableIntStateOf(0) }
    val wholeRead = com.tmplayer.ui.browse.rememberWhole(series, attempt = checkAgain)
    val whole = wholeRead.series
    // Which episodes are in the Downloads folder, for the season's download buttons: read again
    // whenever the index changes (a download finishing, or one deleted while the page is open),
    // each file asked of the disk off the drawing thread, as [queueSeason] does.
    val context = androidx.compose.ui.platform.LocalContext.current
    val settings = remember(context) { com.tmplayer.data.SettingsStore(context) }
    val history by remember(settings) { settings.downloadHistory }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val downloadedIds by produceState(initialValue = emptySet<String>(), history) {
        value = withContext(Dispatchers.IO) {
            history.filter { com.tmplayer.data.LocalDownloads.presentVideo(it) != null }
                .mapTo(HashSet()) { "${it.chatId}:${it.messageId}" }
        }
    }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // The saved place goes first, so the player opening a moment later finds nothing to resume
    // from, as the video page's Start over does.
    val startOver: (MediaItem) -> Unit = { item ->
        scope.launch {
            val _ = runCatchingCancellable { settings.clearResumePosition(item.chatId, item.messageId, item) }.logFailure("SeriesScreens", "settings.clearResumePosition")
            onPlay(item)
        }
    }
    // Watch later, Mark as watched and Go to the chat for the show as a whole (HX20).
    val showActions = rememberShowActions(
        whole, watch, settings, remember(context) { com.tmplayer.data.WatchedStore(context) },
        chatTitle = chatTitle.orEmpty(),
        onMessage = { com.tmplayer.ui.components.showMessage(context, it) },
        onOpenChat = onOpenChat,
        undoToast = com.tmplayer.ui.components.rememberActionToast().takeIf { isTouch() },
    )
    val onlyMine by remember(settings) { settings.seriesOnlyMine }.collectAsStateWithLifecycle(initialValue = false)
    // Smart downloads (WP-84): on a phone or a tablet, where the runner runs ([KeepNextDownloads]);
    // never on a television. Turned on, it says what it does and asks for a pass at once.
    val keepShows by remember(settings) { settings.keepNextShows }.collectAsStateWithLifecycle(initialValue = emptySet())
    val keepChat = whole.episodes.firstOrNull()?.item?.chatId
    val keepNext = if (keepChat == null || !isTouch() || com.tmplayer.data.FormFactor.isTv(context)) {
        null
    } else {
        val show = com.tmplayer.data.KeepNextShow(keepChat, whole.key)
        KeepNextSwitch(on = show in keepShows) { on ->
            scope.launch {
                val _ = runCatchingCancellable { settings.setKeepNext(show, on) }.logFailure("SeriesScreens", "settings.setKeepNext")
                if (on) {
                    com.tmplayer.ui.components.showMessage(context, com.tmplayer.i18n.L.downloadsKeepNextDetail)
                    KeepNextDownloads.ask()
                }
            }
        }
    }
    // Group versions of an episode (issue #43): on, an episode's 1080p and 720p are one row with a
    // versions chip, and the version the viewer chose is remembered on this device; off, each is a row.
    val groupVersions by remember(settings) { settings.groupEpisodeVersions }.collectAsStateWithLifecycle(initialValue = true)
    val picks by remember(settings) { settings.copyPicks }.collectAsStateWithLifecycle(initialValue = emptyMap())
    val shownSeries = remember(whole, groupVersions) { if (groupVersions) whole else com.tmplayer.data.EpisodeVersions.ungrouped(whole) }
    val versionChoice = if (groupVersions) {
        remember(picks) { EpisodeVersionChoice(picks) { copy -> scope.launch { val _ = runCatchingCancellable { settings.setCopyPick(copy) }.logFailure("SeriesScreens", "settings.setCopyPick") } } }
    } else {
        null
    }
    // Fix match: the sheet of a video's page, over the show's first episode (the match is the show's).
    val fixItem = whole.episodes.firstOrNull()?.item
    var fixing by remember { mutableStateOf(false) }
    val strings = com.tmplayer.ui.i18n.LocalStrings.current
    if (fixing && fixItem != null) {
        val corrections by com.tmplayer.data.VideoCorrections.state.collectAsStateWithLifecycle()
        val fixState = com.tmplayer.ui.browse.rememberFixVideoState(
            fixItem,
            corrections[fixItem.id],
            com.tmplayer.ui.online.rememberMatched(fixItem)?.info,
            canReportTitle = com.tmplayer.data.TitleReports.canReport(fixItem),
        )
        FixVideoSheet(
            state = fixState,
            onSave = {
                val app = context.applicationContext
                fixing = false
                App.backgroundScope.launch {
                    val fault = runCatchingCancellable { com.tmplayer.ui.browse.saveFix(settings, fixState, chatTitle?.ifBlank { null }) }.getOrNull()
                    if (fault != null) {
                        withContext(Dispatchers.Main) {
                            com.tmplayer.ui.components.showMessage(app, strings.fixOwnSavedNot(com.tmplayer.ui.browse.ownPosterMessage(fault, strings)))
                        }
                    }
                }
            },
            onDismiss = { fixing = false },
        )
    }
    SeriesPage(
        shownSeries, watch, onPlay, startOver, onDismiss, onLongClick.takeIf { isTouch() }, onDownload, chatTitle, downloadedIds, showActions,
        versions = versionChoice,
        complete = wholeRead.complete,
        wholeRead = wholeRead,
        onCheckAgain = { checkAgain++ },
        keepNext = keepNext,
        onlyMine = onlyMine,
        onOnlyMine = { on -> scope.launch { settings.setSeriesOnlyMine(on) } },
        onFixMatch = if (fixItem != null) ({ fixing = true }) else null,
        // The search page opens on the show and the episode's code, once this page has gone.
        onFindElsewhere = { words ->
            SearchRequest.ask(words)
            onDismiss()
            onSearchOpened()
        },
    )
}

/**
 * The show's page: full screen, edge to edge, its backdrop under the status bar, in a window of
 * its own like [com.tmplayer.ui.components.TvMenu], so Back (the key, the gesture or the round
 * button at the top start) closes it and the grid behind keeps the focus it had. On a television
 * it keeps inside the overscan, with the play button focused first.
 */
@Composable
private fun SeriesPage(
    series: Series,
    watch: SeriesWatch,
    onPlay: (MediaItem) -> Unit,
    onStartOver: (MediaItem) -> Unit,
    onDismiss: () -> Unit,
    onLongClick: ((MediaItem) -> Unit)?,
    onDownload: ((SeasonDownloadRequest) -> Unit)?,
    chatTitle: String?,
    downloadedIds: Set<String>,
    showActions: ShowActions,
    keepNext: KeepNextSwitch?,
    onlyMine: Boolean,
    onOnlyMine: (Boolean) -> Unit,
    onFindElsewhere: (String) -> Unit,
    onFixMatch: (() -> Unit)? = null,
    versions: EpisodeVersionChoice? = null,
    complete: Boolean = true,
    wholeRead: com.tmplayer.ui.browse.WholeSeries.Whole? = null,
    onCheckAgain: () -> Unit = {},
) {
    val cancelContext = androidx.compose.ui.platform.LocalContext.current
    val touch = isTouch()
    // On a touch screen the show's page rises from the bottom on the tap frame and drags down to close.
    val motion = com.tmplayer.ui.components.rememberPageMotion(onDismiss)
    // Multi select from an episode's menu: on a phone or a tablet, where a chat's grid has it too.
    val picks = remember(series.key) { VideoPicks() }
    var listed by remember(series.key) { mutableStateOf<List<MediaItem>>(emptyList()) }
    fun picked(item: MediaItem) = Picked(item, chatTitle.orEmpty())
    val selection = if (!touch) {
        null
    } else {
        EpisodeSelection(
            active = picks.on,
            ticked = { it.id in picks.picked },
            toggle = { picks.toggle(it.id, picked(it)) },
            onListed = { listed = it },
        )
    }
    Dialog(
        onDismissRequest = motion.close,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        if (ScreenshotBarsOverride.hidden) HideDialogBars()
        com.tmplayer.PerfPage("series")
        com.tmplayer.PerfReady("series", complete)
        motion.Frame {
        Box(Modifier.fillMaxSize().background(Tone.background)) {
            SeriesPanel(
                selection = selection,
                complete = complete,
                wholeRead = wholeRead,
                onCheckAgain = onCheckAgain,
                series = series,
                watch = watch,
                // The page stays open under the player, so Back from an episode lands on the
                // show again, with its progress and Continue line brought up to date.
                onPlay = onPlay,
                onStartOver = onStartOver,
                onLongClick = onLongClick,
                onDownload = onDownload,
                onCancelDownload = onDownload?.let { { item: MediaItem -> OfflineDownloads.cancel(cancelContext, item.fileId) } },
                downloadedIds = downloadedIds,
                chatTitle = chatTitle,
                showActions = showActions,
                onlyMine = onlyMine,
                onOnlyMine = onOnlyMine,
                onFixMatch = onFixMatch,
                onFindElsewhere = onFindElsewhere,
                keepNext = keepNext,
                versions = versions,
                contentPadding = if (touch) {
                    // Room for the selection bar, so the last episode can be ticked.
                    PaddingValues(start = 16.dp, end = 16.dp, bottom = if (picks.on) 104.dp else 24.dp)
                } else {
                    PaddingValues(start = Tv.SafeH, end = Tv.SafeH, bottom = Tv.SafeV)
                },
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
                // A remote has Back on it; a finger needs something to press.
                // While episodes are ticked, back leaves the selection first.
                onBack = (if (picks.on) ({ picks.clear() }) else motion.close).takeIf { touch },
                barInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top),
            )
            if (picks.on) {
                Box(Modifier.align(androidx.compose.ui.Alignment.BottomCenter)) {
                    VideoPickBar(
                        picks = picks,
                        all = withEpisodes(picks.picked, listed.map(::picked), series.episodes),
                        shown = listed.size,
                        onMore = onLongClick?.let { more -> { only: Picked -> more(only.item) } },
                        onMessage = { com.tmplayer.ui.components.showMessage(cancelContext, it) },
                    )
                }
            }
            // Over the page, which is a window of its own above the app's.
            TopMessageHost()
        }
        }
    }
}

/**
 * Select all on a show's page: the [listed] videos added to what is [ticked] (another season's
 * stays), leaving out an episode already ticked as another copy.
 */
internal fun withEpisodes(ticked: Map<String, Picked>, listed: List<Picked>, episodes: List<SeriesEpisode>): Map<String, Picked> {
    val held = episodes.filter { episode -> episode.copies.any { it.id in ticked } }.flatMapTo(HashSet()) { episode -> episode.copies.map { it.id } }
    return ticked + listed.filterNot { it.item.id in held }.associateBy { it.item.id }
}

/**
 * Set by the promo build's screenshot fixture when it hides the system bars (`--ez nobars true`):
 * the show's page is a window of its own, so it has to hide them again for itself. Never set in
 * the app.
 */
object ScreenshotBarsOverride {
    @Volatile
    var hidden: Boolean = false
}

@Composable
internal fun HideDialogBars() {
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.LaunchedEffect(view) {
        val window = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window ?: return@LaunchedEffect
        androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(androidx.core.view.WindowInsetsCompat.Type.statusBars() or androidx.core.view.WindowInsetsCompat.Type.navigationBars())
        }
    }
}

/**
 * A show card's hold (HX20) where the card's own caller hands it none: Home's rows, whose tiles sit
 * several functions down. The browse screen provides it and draws the show's menu.
 */
internal val LocalSeriesHold = androidx.compose.runtime.staticCompositionLocalOf<((Series) -> Unit)?> { null }
