package com.tmplayer.ui.browse

import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.lifecycle.compose.LifecycleStartEffect
import com.tmplayer.data.DetailAction
import com.tmplayer.data.runCatchingInterruptible
import com.tmplayer.ui.theme.DOT_SEPARATOR
import com.tmplayer.ui.components.origin
import com.tmplayer.ui.components.rememberPressSink
import com.tmplayer.ui.components.Micro
import com.tmplayer.ui.components.tvPressScale
import com.tmplayer.ui.components.pressScale
import com.tmplayer.ui.components.StepList
import com.tmplayer.ui.components.fromSkeleton
import com.tmplayer.ui.components.Glide
import com.tmplayer.ui.components.GlideVisit
import com.tmplayer.ui.components.arrive
import com.tmplayer.ui.theme.rememberFocusScale
import com.tmplayer.ui.components.glideJumps
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.platform.testTag
import com.tmplayer.ui.theme.focusScale
import com.tmplayer.ui.theme.focusEdge
import androidx.compose.animation.core.snap
import com.tmplayer.data.WorkStatus
import com.tmplayer.ui.components.rememberAskedRefresh
import com.tmplayer.ui.components.PageWork
import com.tmplayer.ui.components.pageWork
import com.tmplayer.ui.components.failureOnly
import com.tmplayer.ui.components.BackToTop
import com.tmplayer.ui.components.keepTopInSight
import com.tmplayer.ui.components.bringIntoViewMargin
import com.tmplayer.ui.components.pageKeys
import com.tmplayer.ui.components.pageTile
import com.tmplayer.ui.components.dropStaleArrowRepeats
import com.tmplayer.ui.components.fadingFill
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import com.tmplayer.ui.nav.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import com.tmplayer.ui.components.chevronTowardsEnd
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.traversalIndex
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Focus
import com.tmplayer.data.SettingsStore
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import com.tmplayer.ui.components.TmDropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon as M3Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme as M3MaterialTheme
import androidx.compose.material3.Text as M3Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.zIndex
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tmplayer.data.Account
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FormFactor
import com.tmplayer.data.Updates
import com.tmplayer.i18n.L
import com.tmplayer.ui.components.BigEmpty
import com.tmplayer.ui.components.MediaPreview
import com.tmplayer.ui.components.ChatListSkeleton
import com.tmplayer.ui.components.StateScaffold
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.HomeRow
import com.tmplayer.data.HomeRows
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.WatchLaterRecord
import com.tmplayer.data.WatchedRecord
import com.tmplayer.data.WatchedWhen
import com.tmplayer.data.DayGroup
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import com.tmplayer.ui.components.ScrollToTop
import com.tmplayer.ui.components.FastScroller
import com.tmplayer.ui.components.Spinner
import com.tmplayer.ui.components.TmSecondaryButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.runtime.key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.horizontalScroll
import kotlinx.coroutines.flow.map
import com.tmplayer.player.StreamStats
import com.tmplayer.ui.components.MenuAction
import com.tmplayer.ui.components.holdable
import com.tmplayer.ui.components.AppMark
import com.tmplayer.ui.i18n.LocalStrings
import kotlinx.coroutines.delay
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.components.TvConfirm
import com.tmplayer.ui.components.TvMenu
import com.tmplayer.ui.components.TvSearchField
import com.tmplayer.ui.components.UiState
import com.tmplayer.ui.components.rememberVoiceSearch
import com.tmplayer.ui.theme.Avatar
import com.tmplayer.ui.theme.Caution
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.focusRing
import com.tmplayer.ui.theme.Tv
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.rememberReducedMotion
import com.tmplayer.ui.components.ProgressLine
import com.tmplayer.ui.components.GeneratedCover
import com.tmplayer.ui.components.MediaArt
import com.tmplayer.ui.online.LocalOnlineArt
import com.tmplayer.ui.online.OnlineArt
import androidx.compose.runtime.CompositionLocalProvider
import com.tmplayer.ui.components.CoverArt
import com.tmplayer.ui.components.PressIconButton
import com.tmplayer.ui.components.PressButton
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.graphicsLayer

/** The furthest a television tab slides as it arrives. */
private val TAB_SLIDE = 48.dp

/**
 * What the line under the app bar's title counts.
 *
 * Every tab but two is a list of chats; Continue watching and Previously watched are lists of
 * videos, so they count videos.
 */
internal fun countLabel(section: BrowseSection, count: Int): String =
    if (section.listsVideos) L.browseVideosCount(count) else L.browseChatsCount(count)

// BrowseTab, BrowseSection, browseSections and filterChats live in :ui (BrowseSections.kt).

@Composable
internal fun BrowseScreen(
    state: UiState<BrowseData>,
    /**
     * The header, delivered separately from [state] so a cold start can draw the name and face
     * off the snapshot while the chat list is still loading. Falls back to what [state] carries,
     * so callers without the separate flow (previews, fixtures) change nothing.
     */
    account: Account? = null,
    favorites: Set<Long>,
    continueWatching: List<ResumeRecord>,
    onRetry: () -> Unit,
    /** The viewer's Telegram folders, chips on the Chats page beside TMPlayer's filters. Empty until TDLib says. */
    folders: List<com.tmplayer.data.ChatFolderSummary> = emptyList(),
    /** How reading the folders' members went, for a folder chip's empty page (HX32). */
    folderStatus: FolderStatus = FolderStatus(),
    /** True while a folder chip is chosen on the Chats page, so its members are read; false once it is left. */
    onFolderMembers: (Boolean) -> Unit = {},
    /** Reads the folders' members again, from a folder chip that could not be read (HX32). */
    onRetryFolders: () -> Unit = {},
    /**
     * Fetches the chat list again without clearing the screen first. The list keeps itself live
     * on its own now (HX44), so this is no longer a button anywhere: only the phone's pull to
     * refresh still reaches it, for the viewer who pulls out of habit even though nothing is
     * actually stuck.
     */
    onRefresh: () -> Unit = onRetry,
    onOpenChat: (ChatSummary) -> Unit,
    onResumeMedia: (ResumeRecord) -> Unit,
    onOpenSettings: () -> Unit,
    /**
     * The Downloads screen, from the drawer on a phone and from the rail on a television. Both
     * form factors keep the downloads the viewer asked for by name until told otherwise; only
     * the watch cache is the television's one-video, replaced-on-next-play arrangement, so a TV
     * accumulates a list worth managing exactly as a phone does.
     */
    onOpenDownloads: () -> Unit = {},
    /**
     * Back from Settings (opened from the account picture's menu, to the picture) or Downloads,
     * or a tab picked on Downloads' bar: the remote is held on the television's top bar while the
     * page comes up. Null the rest of the time.
     */
    returnToRail: RailReturn? = null,
    /** Told once [returnToRail] has been honoured, so it is not honoured again. */
    onReturnedToRail: () -> Unit = {},
    /** What the television's top bar shows and does: the phone's bar's own set. Null on a phone. */
    tvNav: TouchNav? = null,
    /** How many downloads are running, for the badge on that row of the drawer and the rail. */
    downloadCount: Int = 0,
    onToggleFavorite: (ChatSummary) -> Unit = {},
    /** "Remove from TMPlayer" in a chat's menu: unticks it in the added chats ([com.tmplayer.data.AddedChats.removing]). */
    onRemoveChat: (ChatSummary) -> Unit = {},
    /** "Turn off All chats" in a chat's menu, which takes Remove's place while that switch is on (HX86). */
    onTurnOffAllChats: () -> Unit = {},
    onRestartMedia: (ResumeRecord) -> Unit = {},
    onForgetMedia: (ResumeRecord) -> Unit = {},
    /** Empties Continue watching in one go, rather than one held-OK menu per video. */
    onClearHistory: () -> Unit = {},
    /**
     * Puts a Continue watching video on the Watched list, which also takes it off this one. For a
     * video the viewer finished somewhere else, or gave up on and wants out of the way.
     */
    onMarkMediaWatched: (ResumeRecord) -> Unit = {},
    /** Previously watched, newest first: what the player saw to the end, and what was marked. */
    watchedHistory: List<WatchedRecord> = emptyList(),
    /** Opens a finished video in the player again, from the start. */
    onOpenWatched: (WatchedRecord) -> Unit = {},
    onMarkUnwatched: (WatchedRecord) -> Unit = {},
    /** Empties Previously watched in one go, behind a confirmation. */
    onClearWatched: () -> Unit = {},
    /** Watch later, newest first: single videos saved without starring their chats. */
    watchLater: List<WatchLaterRecord> = emptyList(),
    /** Plays a Watch later video, as a Continue watching one is played. */
    onOpenWatchLater: (WatchLaterRecord) -> Unit = {},
    onRemoveWatchLater: (WatchLaterRecord) -> Unit = {},
    /** Unstars every chat in one go, the counterpart to the star in each chat's menu. */
    onClearFavorites: () -> Unit = {},
    /** The chat that reopens on launch, marked on its row so the jump is never unexplained. */
    launchChatId: Long = 0L,
    picked: BrowseSection? = null,
    onPickTab: (BrowseSection) -> Unit = {},
    /** The newer version on GitHub, if there is one. Shown on the rail, in amber. */
    updateVersion: String? = null,
    onUpdate: () -> Unit = {},
    /** Home's rows, built by [com.tmplayer.data.HomeRows] from what has loaded so far. */
    homeRows: List<HomeRow> = emptyList(),
    homeRowsReady: Boolean = true,
    /** Whether the library has been asked for New releases ([HomeViewModel.releasesRead]). */
    homeReleasesRead: Boolean = true,
    /** Hide watched left nothing on Home ([HomeViewModel.allWatched]). */
    homeAllWatched: Boolean = false,
    /** Home was drawn from last session's saved copy ([HomeViewModel.restored]): see [HomePane]'s fromSaved. */
    homeFromSaved: Boolean = false,
    /** Which of Home's rows Settings has on: the carousel, and every row off for the all-off card. */
    homeLayout: com.tmplayer.data.HomeLayout = com.tmplayer.data.HomeLayout(),
    /** The carousel's pages as last decided, and the way to keep them ([HomeViewModel.savedHero]). */
    homeSavedHero: List<String>? = null,
    onHomeHero: (List<String>) -> Unit = {},
    /** What My channels' editor lists. */
    homeChannels: List<ChatSummary> = emptyList(),
    /** Settings, on its Home page. */
    onOpenHomeSettings: () -> Unit = {},
    /** Continue watching videos as Telegram describes them, by progress key, for their pictures. */
    homeArt: Map<String, MediaItem> = emptyMap(),
    homeWatch: SeriesWatch = SeriesWatch.None,
    /** Whether the chat list may go on past the chats read ([com.tmplayer.ui.browse.ChatListViewModel.paging]). */
    chatPaging: com.tmplayer.ui.browse.ChatPaging = com.tmplayer.ui.browse.ChatPaging(),
    /** Reads the chat list's next chats, as its end comes near. */
    onMoreChats: () -> Unit = {},
    /** A row came on screen without its videos: fetch them. */
    onHomeRowShown: (HomeRow) -> Unit = {},
    /** A row came on screen while scrolling (after a short stay) and left again (HX54). */
    onHomeRowSeen: (HomeRow) -> Unit = onHomeRowShown,
    onHomeRowLeft: (HomeRow) -> Unit = {},
    onHomeArtWanted: (ResumeRecord) -> Unit = {},
    /** Recently added reads on through Home's chats as it is scrolled to its end. */
    homeFeedOf: (HomeRow) -> com.tmplayer.ui.browse.RowFeed? = { null },
    onHomeLaterArtWanted: (WatchLaterRecord) -> Unit = {},
    /** Plays a video from one of Home's rows; the second argument is its chat's name. */
    onPlayMedia: (MediaItem, String) -> Unit = { _, _ -> },
    onRefreshHome: () -> Unit = {},
    /** True while Home's rows are being fetched again in place: the phone's pull spinner stays up. */
    homeRefreshing: Boolean = false,
    /** True while the chat list is being fetched again: the pull's spinner and the status line wait for it (LS-02). */
    chatsRefreshing: Boolean = false,
    /** What the chat list's sync is doing with chats on screen ([ChatListViewModel.listStatus], WP-93). */
    chatsStatus: WorkStatus = WorkStatus.Idle,
    /** What Home's rows are doing ([HomeViewModel.status]): a failure or rows that could not be read. */
    homeStatus: WorkStatus = WorkStatus.Idle,
    /** Telegram has been slow for a few seconds with rows still out ([HomeViewModel.stalled]). */
    homeStalled: Boolean = false,
    /** Try again on Home's "chats could not be read" line ([HomeViewModel.retryFailedRows]). */
    onRetryHomeRows: () -> Unit = {},
    /** "Mark as watched" (true) or back (false) from a detail panel opened here; the third is the chat's name. */
    onSetMediaWatched: (MediaItem, String, Boolean) -> Unit = { _, _, _ -> },
    /** One line for the viewer, such as what a Download from a detail panel did. */
    onMessage: (String) -> Unit = {},
    /** Where "Videos in all chats" asks: Telegram, or the promo fixture's demo results. */
    videoSearch: VideoSearchSource = VideoSearchSource.Telegram,
    /** Remembers a search worth keeping, for the recent searches. */
    onSearched: (suspend (String) -> Unit)? = null,
    /** The viewer's named lists (HX43) as the kids lock lets them be seen; null while read. */
    namedLists: List<com.tmplayer.data.VisibleList>? = null,
    /** Where they are kept; null leaves the lists' page out (a preview, a test). */
    listsStore: com.tmplayer.data.ListsStore? = null,
    /** A line over Home's rows (the reviewer demo's banner, CP35); null in the app. See [HomePane]. */
    homeNotice: (@Composable () -> Unit)? = null,
    /**
     * Download on a video's page, in place of Telegram's queue: the reviewer demo's own (CP35),
     * which also leaves out a show's Download season. Null in the app.
     */
    onDownloadMedia: ((MediaItem, String) -> Unit)? = null,
) {
    val s = LocalStrings.current
    // The lists' page, by the list it opens on ("" for the first); null while it is closed.
    var openList by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val listsAsked by ListsPageRequest.pending.collectAsStateWithLifecycle()
    androidx.compose.runtime.DisposableEffect(Unit) {
        ListsPageRequest.hosts++
        onDispose { ListsPageRequest.hosts-- }
    }
    LaunchedEffect(listsAsked) {
        if (listsAsked) {
            openList = ""
            ListsPageRequest.taken()
        }
    }
    // An unfinished video wins the landing tab, otherwise Recent, so the first screen is never
    // empty. Those are read from disk after the first frame, so the tab settles once they arrive;
    // an explicit pick always wins. [picked] is hoisted rather than remembered here because
    // opening a chat swaps this screen out of the composition.
    val sections = remember { browseSections() }
    // Home is the first destination on every device: it leads with what is half watched, so it
    // is never a worse landing than Continue watching was, and it is never empty for long.
    val tab = picked ?: BrowseSection.of(BrowseTab.Home)
    androidx.compose.runtime.LaunchedEffect(tab) {
        com.tmplayer.data.PerfTag.screen("browse." + ((tab as? BrowseSection.Tab)?.tab?.name ?: "other"))
    }
    // The name is built only for a profiler: a release has none.
    if (com.tmplayer.data.PerfTag.sink != null) {
        com.tmplayer.PerfReady("browse." + ((tab as? BrowseSection.Tab)?.tab?.name ?: "other"), state is UiState.Content)
    }
    var query by remember { mutableStateOf("") }
    // What is held open over the pages: the hold menus and the questions ([BrowseMenus]).
    val menus = remember { BrowseMenus() }
    // Home's "Choose favourites" (phone): the chat list answers a tap with a star until Done.
    var starMode by rememberSaveable { mutableStateOf(false) }
    // The video whose detail panel is open, with its chat's name, from Home or the search, over
    // the pages "More like this" was taken from, so Back walks back through them.
    val details = rememberDetailBackStack<Pair<MediaItem, String>>(itemOf = { it.first }, labelOf = { it.second }, rebuild = { item, chat -> item to chat })
    // The search across every chat (CP73): the phone's search page and the television's.
    val search: GlobalSearchViewModel = viewModel(
        key = "global-search",
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                GlobalSearchViewModel(
                    videoSearch,
                    onSearched,
                    // A phone's keyboard at typing speed rests a shorter while; a remote's letters come further apart.
                    settleMs = if (com.tmplayer.ui.theme.Motion.television) com.tmplayer.data.SearchSettle.MS else com.tmplayer.data.SearchSettle.TYPING_MS,
                ) as T
        },
    )
    val searchStateHolder = search.state.collectAsState()
    // Back online: a search that could only list this device's videos asks Telegram again, as
    // the desktop's does, rather than saying "offline" until the viewer types something new.
    val searchConnected by com.tmplayer.data.Td.connected.collectAsState()
    LaunchedEffect(searchConnected) { if (searchConnected) search.reconnected() }
    val panelScope = rememberCoroutineScope()
    val panelContext = LocalContext.current
    // Download season on a show opened from Search (phone and TV): the same queue as Home's page.
    val searchChats = (state as? UiState.Content)?.value?.chats.orEmpty()
    val downloadFromSearch: ((SeasonDownloadRequest) -> Unit)? = if (onDownloadMedia != null) null else { request ->
        panelScope.launch {
            queueSeason(panelContext, SettingsStore(panelContext), request, byPress = true) { item -> searchChats.firstOrNull { it.id == item.chatId }?.title.orEmpty() }?.let(onMessage)
        }
    }
    // "Keep my place on all my devices?", asked once at the end of Home (FQ12).
    val keepPlaceCard = rememberKeepPlaceCardState(remember(panelContext) { SettingsStore(panelContext) }, eligible = homeRowsReady, say = onMessage)
    // A hold, the info key or a right click: the quick menu, which leads to the page by Details.
    val holdMedia: (MediaItem, String) -> Unit = { item, title -> menus.held = item to title }
    val showDetail: (MediaItem, String) -> Unit = { item, title -> details.open(item to title) }
    // A tap or OK on a video opens its page first, as a streaming app's title does, unless
    // Settings says to play at once; the page is then still a hold and Details away.
    val detailFirst by remember(panelContext) { SettingsStore(panelContext).detailFirst }.collectAsState(initial = true)
    val openMedia: (MediaItem, String) -> Unit = if (detailFirst) showDetail else onPlayMedia
    // A Continue watching tile with a resume point plays at once, whatever "Open a video's page
    // first" says (PL-2, user 2026-11-15; Netflix, Prime and Plex do the same): a resume intent is
    // one action, and the hold, the info key or a right click still lead to the page by Details.
    // A record with no resume point (or one at the very end) opens the page as before. This
    // reverses the 2026-10-23 rule that Continue and Watched answer the same press.
    val openResume: (ResumeRecord) -> Unit = { record ->
        if (detailFirst && !com.tmplayer.data.ResumeRules.canResume(record.positionMs, record.durationMs)) {
            showDetail(record.toMediaItem(), record.chatTitle)
        } else {
            onResumeMedia(record)
        }
    }
    val openLaterVideo: (WatchLaterRecord) -> Unit =
        if (detailFirst) ({ record -> showDetail(record.toMediaItem(), record.chatTitle) }) else onOpenWatchLater
    // A show saved whole (HX20) opens its page, made whole from its chat; a line whose anchor no
    // longer reads as an episode falls back to that video.
    val openLater: (WatchLaterRecord) -> Unit = { record ->
        val stub = record.stubSeries()
        if (stub != null) menus.laterShow = stub to record.chatTitle else openLaterVideo(record)
    }
    // The Watched list opens the page (a watched video has no place to resume from); Continue
    // watching plays at once since PL-2 (2026-11-15), reversing the 2026-10-23 rule that the two
    // lists answer the same press. Play again stays in the hold menu.
    val openWatched: (WatchedRecord) -> Unit =
        if (detailFirst) ({ record -> showDetail(record.toMediaItem(), record.chatTitle) }) else onOpenWatched

    // The chips over Chats and History. The Chats chip and folder last one visit ([ChatPageVisit]);
    // the order and History's tab are remembered across launches like the card layout.
    val browseSettings = remember(panelContext) { SettingsStore(panelContext) }
    // Copies named for the viewer's preferred audio language lead a search result (EG-F5).
    LaunchedEffect(browseSettings, search) {
        browseSettings.trackPreferences.collect { search.audioLanguage = com.tmplayer.player.TrackLanguages.normalise(it.audioLanguage) }
    }
    // "Search only my chats" (Settings, Posters and details): no online titles or Where to watch above the cards.
    LaunchedEffect(search) {
        com.tmplayer.online.OnlineMetadata.current?.settings?.collect { search.setOnlyMyChats(it.searchOnlyMine) }
    }
    val chatChoice = ChatPageVisit.app.choice
    val chatFilter = chatChoice.filter
    // The folder chip chosen, while Telegram still has that folder.
    val chatFolder = chatChoice.folderIn(folders.filterNot { it.id in com.tmplayer.ui.browse.HiddenFolders.ids })
    val chatSort by remember(browseSettings) { browseSettings.chatSort.map(ChatSort::decode) }
        .collectAsState(initial = ChatSort.Recent)
    val historyTab by remember(browseSettings) { browseSettings.historyTab.map(HistoryTab::decode) }
        .collectAsState(initial = HistoryTab.Continue)
    val pickChatChip: (ChatPageChoice) -> Unit = {
        // Chosen on Chats: Back no longer leads to the folder's tile on Home.
        HomeFolderReturn.opened = null
        ChatPageVisit.app.choice = it
    }
    val pickFilter: (ChatFilter) -> Unit = { pickChatChip(ChatPageChoice(it)) }
    val pickSort: (ChatSort) -> Unit = { panelScope.launch { browseSettings.setChatSort(it.name) } }
    val pickHistory: (HistoryTab) -> Unit = { panelScope.launch { browseSettings.setHistoryTab(it.name) } }
    // History's lists, their ticks and their clears.
    val history = rememberHistoryPage(historyTab, tab, continueWatching, watchLater, watchedHistory, browseSettings, panelScope)
    val pickHistorySort: (ChatSort) -> Unit = { panelScope.launch { browseSettings.setHistorySort(it.name) } }
    val touchHere = !FormFactor.isTv(LocalContext.current)
    // One question decides the whole shape of this screen: a permanent rail beside the listing on
    // a television, a drawer behind a hamburger on a phone. Everything below the chrome is the
    // same composition either way, told only how much room it has and how far in it may start.
    val touch = !FormFactor.isTv(LocalContext.current)
    // The phone's lists run under the floating bar (TouchNav) and the navigation bar, and end
    // clear of both.
    val navigationBar = with(androidx.compose.ui.platform.LocalDensity.current) {
        WindowInsets.navigationBars.getBottom(this).toDp()
    }
    val insets = if (touch) {
        TouchInsets.clearing(navigationBar + touchShellClearance(withActions = true, rail = LocalTouchRail.current) + com.tmplayer.ui.components.LocalBannerRoom.current)
    } else {
        TvInsets
    }

    // While a chip has the remote's focus, a list that changes under it (because OK picked that
    // chip) must not pull focus down to its first row: the viewer is still choosing.
    var chipsFocused by remember { mutableStateOf(false) }
    // Nor while the remote is on the television's top bar: picking a page there keeps it there.
    val tvBarFocused = remember { mutableStateOf(false) }
    var tvBarHasFocus by tvBarFocused
    // Home's carousel Play: Down from the TV top bar lands there at once, with nothing scrolled,
    // while the carousel is on screen.
    val tvPlayFocus = remember { FocusRequester() }
    // Nor while the viewer is on the search line (D1): each typed letter changes the list's first
    // chat, and pulling the focus to that row closed the keyboard after one letter.
    var searchRowFocused by remember { mutableStateOf(false) }
    // Nor while it is on the Chats page's folder rail, where OK changes the list beside it.
    var railFocused by remember { mutableStateOf(false) }
    val listMayTakeFocus: () -> Boolean = { !chipsFocused && !tvBarHasFocus && !searchRowFocused && !railFocused }
    // The folders the Chats page offers. With any of them the five filters fold into one chip, and
    // a television lists the folders down a rail rather than along the chips (FD-F).
    val shownFolders = com.tmplayer.ui.browse.chipFolders(folders, com.tmplayer.ui.browse.HiddenFolders.ids)
    // The Chats page's chips: the order, All chats, the viewer's Telegram folders, then TMPlayer's
    // own filters (chatPageChips). A folder chip narrows the chats this page lists to that folder.
    val chatChips: @Composable (BrowseSection, BrowseInsets) -> Unit = { section, insets ->
        val marks = com.tmplayer.ui.components.rememberFolderMarks(remember(folders) { com.tmplayer.ui.browse.chipFolders(folders) }, homeLayout.folderMarks)
        if (section.isChats && shownFolders.isNotEmpty()) {
            FoldedChatChips(
                folders = shownFolders,
                marks = marks,
                choice = ChatPageChoice(chatFilter, chatFolder),
                sort = chatSort,
                insets = insets,
                onFocus = { chipsFocused = it },
                onSort = pickSort,
                onPick = {
                    pickChatChip(it)
                    onPickTab(BrowseSection.of(BrowseTab.Chats))
                },
            )
        } else ChipRow(
            insets = insets,
            onFocus = { chipsFocused = it },
            resets = ChatPageVisit.app.expiries,
            chips = buildList {
                if (section.isChats) {
                    add(
                        ChipSpec(
                            key = SORT_CHIP,
                            label = chatSort.label,
                            icon = chatSort.icon,
                            selected = false,
                            description = s.browseSortBy(chatSort.label),
                        ) { pickSort(chatSort.toggled) },
                    )
                }
                chatPageChips(folders).forEach { chip ->
                    add(
                        ChipSpec(
                            chip.key,
                            chip.label,
                            chip.icon,
                            selected = chip.isSelected(section.isChats, chatFilter, chatFolder),
                            mark = (chip as? com.tmplayer.ui.browse.ChatPageChip.Folder)?.let { marks[it.folder.id] },
                        ) {
                            pickChatChip(chip.choice)
                            onPickTab(BrowseSection.of(BrowseTab.Chats))
                        },
                    )
                }
            },
        )
    }
    val historyChips: @Composable () -> Unit = {
        ChipRow(
            insets = insets,
            onFocus = { chipsFocused = it },
            chips = buildList {
                // The lists' order first, as the Chats page has its own: Recent or A to Z.
                add(
                    ChipSpec(
                        key = SORT_CHIP,
                        label = history.sort.label,
                        icon = history.sort.icon,
                        selected = false,
                        description = s.browseSortBy(history.sort.label),
                    ) { pickHistorySort(history.sort.toggled) },
                )
                HistoryTab.entries.forEach { entry ->
                    add(ChipSpec(entry.name, entry.label, entry.icon, selected = entry == historyTab) { pickHistory(entry) })
                }
            },
        )
    }

    // The bar that stands in for History's chips while cards are being ticked.
    val historySelectionBar: @Composable () -> Unit = {
        HistorySelectionBar(
            count = history.tickedShown.size,
            all = history.tickedShown.size == history.shownKeys.size,
            insets = insets,
            removeLabel = s.browseRemoveCount(history.tickedShown.size),
            onSelectAll = { history.marks.ticked = history.shownKeys },
            onSelectNone = { history.marks.ticked = emptySet() },
            onRemove = history.askRemoveTicked,
            onDone = history.leaveSelecting,
            onMore = history.tickedShown.singleOrNull()?.takeIf { touchHere }?.let { key ->
                {
                    when (historyTab) {
                        HistoryTab.Continue -> menus.mediaMenu = history.continuing.firstOrNull { SettingsStore.progressKey(it.chatId, it.messageId) == key }
                        HistoryTab.Watched -> menus.watchedMenu = history.watchedShown.firstOrNull { it.key == key }
                        HistoryTab.WatchLater -> menus.laterMenu = history.laterShown.firstOrNull { it.id == key }
                    }
                }
            },
        )
    }

    // The chat the television's list was left for is put back only on the way back from it: a
    // page with no chat list in between (Home, History) means the viewer moved on.
    LaunchedEffect(tab) { if (tab.isHome || tab.listsVideos) ChatListReturn.forget() }
    // A folder chip reads its folder's members while it is the one shown, as Add chats does (HX29).
    ChatPageFolderReads(active = tab.isChats && chatFolder != null, folderIds = folders.map { it.id }, onWant = onFolderMembers)
    ChatOrderOnScreen(tab.onChatsPage)
    val goToChats: () -> Unit = {
        pickFilter(ChatFilter.All)
        onPickTab(BrowseSection.of(BrowseTab.Chats))
        query = ""
    }
    // A phone's Back on any section but Home goes to a page of the browser, never out of the app.
    // History, Favourites and Saved go back to Home or the chat list, whichever they were opened
    // from; one opened from another of the three keeps that answer, so two never loop. First
    // composed, so the star mode, a folder, select mode, the search and a sheet all come before it.
    var openedFrom by rememberSaveable { mutableStateOf("") }
    var sectionSeen by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(tab) {
        val key = BrowseSection.encode(tab)
        if (sectionSeen == key) return@LaunchedEffect
        val before = BrowseSection.decode(sectionSeen)
        if (before != null && (before.isHome || before.onChatsPage)) openedFrom = sectionSeen
        sectionSeen = key
    }
    // Once the visit to Chats is over, Back from a list opened there goes Home rather than asking again.
    val chatsOpen = LocalChatsAccess.current.open
    BackHandler(enabled = isTouch() && !tab.isHome) {
        val back = if (tab.onChatsPage) null else BrowseSection.decode(openedFrom)?.takeIf { chatsOpen || !it.onChatsPage }
        onPickTab(back ?: BrowseSection.of(BrowseTab.Home))
        query = ""
    }
    // Star mode lives on the chat list: leaving it (another tab, a folder) ends the mode, and Back does.
    LaunchedEffect(tab) { if (!tab.isChats) starMode = false }
    BackHandler(enabled = starMode) { starMode = false }
    // A folder opened from Home stays Home's only while Chats stands on it.
    LaunchedEffect(tab) { if (!tab.onChatsPage) HomeFolderReturn.opened = null }
    val backToFolderTile: () -> Unit = {
        HomeFolderReturn.back()
        onPickTab(BrowseSection.of(BrowseTab.Home))
        query = ""
    }
    val fromHomeFolder = tab.onChatsPage && HomeFolderReturn.opened != null && !starMode
    // A television's is under its bar's handlers, which would otherwise take it first.
    BackHandler(enabled = fromHomeFolder && isTouch()) { backToFolderTile() }
    // Home does not wait for the chat list (HX8): with rows of its own (its cached copy, its starred
    // and found chats) it is drawn, under the TV's bar, while the list is still on its way.
    val savedHomeDrawn = state is UiState.Loading && homeRows.isNotEmpty()
    val paneOf: @Composable (BrowseSection) -> Unit = { tab ->
        val showsContinue = tab.listsVideos && historyTab == HistoryTab.Continue
        val showsWatched = tab.listsVideos && historyTab == HistoryTab.Watched
        val showsWatchLater = tab.listsVideos && historyTab == HistoryTab.WatchLater
        // The loader held over a cold start waits for Home only (HomeFirstPaint): another tab, an
        // error or an empty list has nothing more on its way, so it goes at once.
        val homeComing = tab.isHome && (state is UiState.Loading || state is UiState.Content)
        LaunchedEffect(homeComing) { if (!homeComing) HomeFirstPaint.markReady() }
        val paneState = if (tab.isHome && savedHomeDrawn) UiState.Content(BrowseData(emptyList(), account)) else state
        androidx.compose.runtime.CompositionLocalProvider(LocalJustStarred provides menus.justStarred) {
        StateScaffold(
            paneState,
            onRetry = onRetry,
            loading = { ChatListSkeleton(columns = if (touch) 1 else TV_CHAT_COLUMNS) },
            // "No chats yet" offers Refresh: the list may still be on its way after a sign in.
            // "No chats added" offers Choose chats: the picker, not a reload that finds the same empty list.
            onAction = { action -> action.runOnChatsList(onRetry) },
        ) { data ->
            val visible = rememberFilteredChats(data.chatsFor(tab), tab, favorites, query, chatFilter, chatSort, chatFolder)

            // The signed in account, for the picture in the heading's top right corner.
            val headerAccount = data.account ?: account
            Column(Modifier.fillMaxSize()) {
                    if (tab.isHome) {
                        val titles = remember(data.withStarred) { data.withStarred.associate { it.id to it.title } }
                        // A show card held on Home opens its menu (HX20), drawn below with the other menus.
                        // Home's thumbnails are kept on the disk for the next cold start (HomeThumbs, SP1).
                        androidx.compose.runtime.CompositionLocalProvider(
                            LocalSeriesHold provides { show -> menus.heldShow = show to titles[show.cover.chatId].orEmpty() },
                            LocalHomePicking provides menus.homePicking.takeIf { touch },
                            com.tmplayer.ui.components.LocalKeepThumbnails provides true,
                        ) {
                        Box(Modifier.fillMaxSize()) {
                            // Offline (R4): the rows as an offline Home draws them, and the cards' greying.
                            val editContext = LocalContext.current
                            val editSettings = remember(editContext) { SettingsStore(editContext.applicationContext) }
                            com.tmplayer.ui.components.TvHomeNameField {
                            HomeEditHost(
                                settings = editSettings,
                                channels = homeChannels,
                                layout = homeLayout,
                                onEditHome = onOpenHomeSettings,
                                undoToast = com.tmplayer.ui.components.rememberActionToast().takeIf { touch },
                                remote = !touch,
                                onPlay = onPlayMedia,
                                finished = homeWatch.finished,
                                onOpenFolder = FolderPageRequest::ask,
                            ) {
                            OfflineHomeScope(homeRows) { shownRows ->
                            HomePane(
                                tileHint = rememberTileOptionsHint(),
                                layout = homeLayout,
                                savedHero = homeSavedHero,
                                onHero = onHomeHero,
                                rows = shownRows,
                                rowsReady = homeRowsReady,
                                allWatched = homeAllWatched,
                                fromSaved = homeFromSaved,
                                carouselOn = homeLayout.carousel,
                                allOff = homeLayout.allOff(releasesRead = homeRowsReady && homeReleasesRead),
                                onOpenHomeSettings = onOpenHomeSettings,
                                watch = homeWatch,
                                art = homeArt,
                                chatTitle = { titles[it].orEmpty() },
                                start = insets.start,
                                // The safe area the page leaves to Home on a television (see the pane's column).
                                end = if (touch) insets.end else Tv.SafeH,
                                bottom = insets.bottom + menus.homePicking.barRoom(),
                                onRowShown = onHomeRowShown,
                                onRowSeen = onHomeRowSeen,
                                onRowLeft = onHomeRowLeft,
                                onArtWanted = onHomeArtWanted,
                                feedOf = homeFeedOf,
                                onResume = openResume,
                                onPlay = openMedia,
                                onPlayNow = onPlayMedia,
                                onDetails = showDetail,
                                onHoldMedia = holdMedia,
                                onSeeContinue = {
                                    pickHistory(HistoryTab.Continue)
                                    onPickTab(BrowseSection.of(BrowseTab.History))
                                    query = ""
                                },
                                onOpenChat = { id -> data.withStarred.firstOrNull { it.id == id }?.let(onOpenChat) },
                                onOpenFolder = FolderPageRequest::ask,
                                // Starred chats get a row each under Recently added (2026-10-23), so
                                // with none the hint says how to add them; only once the rows are
                                // built, since it flashed up while they were still coming in.
                                noFavourites = favorites.isEmpty() && homeRowsReady && homeLayout.starredRows,
                                onChooseFavourites = if (touch) {
                                    {
                                        starMode = true
                                        goToChats()
                                    }
                                } else {
                                    null
                                },
                                keepPlace = keepPlaceCard,
                                onOpenSection = { onPickTab(it); query = "" },
                                onOpenWatchLater = openLater,
                                onLaterArtWanted = onHomeLaterArtWanted,
                                mayTakeFocus = listMayTakeFocus,
                                tvPlayFocus = tvPlayFocus,
                                onSeeList = { openList = it },
                                onSeeWatchLater = {
                                    pickHistory(HistoryTab.WatchLater)
                                    onPickTab(BrowseSection.of(BrowseTab.History))
                                    query = ""
                                },
                                onDownloadSeason = if (onDownloadMedia != null) null else { request ->
                                    panelScope.launch {
                                        queueSeason(panelContext, SettingsStore(panelContext), request, byPress = true) { titles[it.chatId].orEmpty() }?.let(onMessage)
                                    }
                                },
                                // The heading stands on the carousel's picture, as the phone's
                                // status bar does, and scrolls away with it.
                                // Room for the television's top bar, which stands over the carousel's picture.
                                tvHeader = if (touch) null else { _ -> Spacer(Modifier.fillMaxWidth().height(TV_BAR_HEIGHT)) },
                                // Rows that failed or are slow are said in Home's foot (WP-93, LS-06).
                                work = homeStatus,
                                stalled = homeStalled,
                                onRetryRows = onRetryHomeRows,
                                onRefresh = onRefreshHome,
                                topNotice = homeNotice,
                            )
                            if (touch) {
                                // Another tab over Home: its ticks go, and its Back with them.
                                if (!LocalPaneShown.current) SideEffect { menus.homePicking.picks.clear() }
                                Box(Modifier.align(Alignment.BottomCenter).padding(bottom = insets.bottom).consumeWindowInsets(PaddingValues(bottom = insets.bottom))) {
                                    HomePickBar(
                                        menus.homePicking, shownRows, homeArt, { titles[it].orEmpty() },
                                        onMore = { menus.held = it.item to it.chatTitle },
                                        onMessage = onMessage,
                                    )
                                }
                            }
                            }
                            }
                            }
                        }
                        }
                    } else if (tab.listsVideos) {
                        // One branch for both tabs, so the chip row stays the same composition when
                        // OK switches tab and the remote's focus stays on the chip it pressed.
                        // On a phone the heading, the count and the actions live in the app bar, so
                        // the content area starts with the content.
                        if (!touch) {
                            val historyActions: @Composable () -> Unit = {
                                // The named lists (HX43) sit beside History's own: the same kind of keeping.
                                if (listsStore != null) HeaderAction(label = s.listsOpen, icon = TmIcons.List, onClick = { openList = "" })
                                // No Refresh here: History is read off this device and cannot be
                                // behind, so the button would be one that visibly does nothing.
                                if (history.shownKeys.isNotEmpty()) {
                                    // Icons alone (named under them in focus), so no chip gives way to them.
                                    HeaderAction(label = s.browseSelect, icon = TmIcons.Checklist, onClick = { history.startSelecting(null) }, showLabel = false)
                                    HeaderAction(
                                        label = if (showsWatchLater) s.browseClearWatchLater else s.browseClearHistory,
                                        icon = TmIcons.Delete,
                                        onClick = history.askClear,
                                        showLabel = false,
                                    )
                                }
                            }
                            // No heading under the top bar, which already names the page: the chips
                            // lead, and the page's own buttons close their line.
                            if (history.marks.selecting) historySelectionBar() else Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) { historyChips() }
                                Row(
                                    Modifier.padding(start = 12.dp, end = insets.end),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) { historyActions() }
                            }
                        } else if (history.marks.selecting) {
                            historySelectionBar()
                        } else {
                            historyChips()
                        }
                        val tickedOrNull = if (history.marks.selecting) history.tickedShown else null
                        if (showsContinue) {
                            if (history.continuing.isEmpty()) {
                                EmptyTab(tab, query = "", history = HistoryTab.Continue, onGoToChats = goToChats)
                            } else {
                                ContinueSection(
                                    records = history.continuing,
                                    byName = history.sort == ChatSort.Name,
                                    insets = insets,
                                    autoFocus = !touch,
                                    mayTakeFocus = listMayTakeFocus,
                                    pageOpen = details.top != null,
                                    text = { it.cardText() },
                                    onResume = openResume,
                                    // On a phone a hold ticks and the bar's dots open the menu (UX-A).
                                    onHold = { if (touchHere) history.startSelecting(SettingsStore.progressKey(it.chatId, it.messageId)) else menus.mediaMenu = it },
                                    dayOf = { it.updatedAt },
                                    ticked = tickedOrNull,
                                    onTick = { history.tick(SettingsStore.progressKey(it.chatId, it.messageId)) },
                                    refocusSignal = history.marks.listRefocus,
                                )
                            }
                        } else if (showsWatchLater) {
                            if (watchLater.isEmpty()) {
                                EmptyTab(tab, query = "", history = HistoryTab.WatchLater, onGoToChats = goToChats)
                            } else {
                                ContinueSection(
                                    records = history.laterShown,
                                    byName = history.sort == ChatSort.Name,
                                    text = { it.cardText() },
                                    insets = insets,
                                    autoFocus = !touch,
                                    mayTakeFocus = listMayTakeFocus,
                                    pageOpen = details.top != null,
                                    onResume = openLater,
                                    onHold = { if (touchHere) history.startSelecting(it.id) else menus.laterMenu = it },
                                    ticked = tickedOrNull,
                                    onTick = { history.tick(it.id) },
                                    refocusSignal = history.marks.listRefocus,
                                )
                            }
                        } else {
                            if (watchedHistory.isEmpty()) {
                                EmptyTab(tab, query = "", history = HistoryTab.Watched, onGoToChats = goToChats)
                            } else {
                                // Read once per visit rather than ticking: "5 minutes ago" going
                                // stale while the tab is open is harmless, and a clock here would
                                // recompose every card each minute for it.
                                val now = remember(watchedHistory) { System.currentTimeMillis() }
                                ContinueSection(
                                    records = history.watchedShown,
                                    byName = history.sort == ChatSort.Name,
                                    text = { it.cardText(now) },
                                    insets = insets,
                                    autoFocus = !touch,
                                    mayTakeFocus = listMayTakeFocus,
                                    pageOpen = details.top != null,
                                    onResume = openWatched,
                                    onHold = { if (touchHere) history.startSelecting(it.key) else menus.watchedMenu = it },
                                    dayOf = { it.watchedAt },
                                    dayText = { record, day -> record.cardText(now, day) },
                                    ticked = tickedOrNull,
                                    onTick = { history.tick(it.key) },
                                    refocusSignal = history.marks.listRefocus,
                                )
                            }
                        }
                    } else {
                        val rail = !touch && tab.onChatsPage && shownFolders.isNotEmpty()
                        val railChosen = remember { FocusRequester() }
                        val listFirst = remember { FocusRequester() }
                        // Folders that arrive, or go, with the remote on the chips or the rail hand it
                        // on; anywhere else it stays where it stands.
                        val chipsHeld = remember(rail) { chipsFocused }
                        val railHeld = remember(rail) { railFocused }
                        LaunchedEffect(rail) {
                            if (rail && chipsHeld) {
                                chipsFocused = false
                                withFrameNanos { }
                                val _ = runCatching { railChosen.requestFocus() }
                            } else if (!rail && railHeld) {
                                railFocused = false
                                withFrameNanos { }
                                val _ = runCatching { listFirst.requestFocus() }
                            }
                        }
                        // Away long enough to put All chats back: the remote on the rail follows the lit entry.
                        val resets = ChatPageVisit.app.expiries
                        val resetsAtFirst = remember { resets }
                        LaunchedEffect(resets) {
                            if (resets == resetsAtFirst || !railFocused) return@LaunchedEffect
                            withFrameNanos { }
                            val _ = runCatching { railChosen.requestFocus() }
                        }
                        // A folder opened from the rail: the remote goes to its first chat once listed.
                        var entering by remember { mutableStateOf<ChatPageChoice?>(null) }
                        LaunchedEffect(entering, chatChoice) {
                            if (entering == null || entering != chatChoice) return@LaunchedEffect
                            repeat(2) { withFrameNanos { } }
                            val _ = runCatching { listFirst.requestFocus() }
                            entering = null
                        }
                        val outer = insets
                        val largeText = LocalDensity.current.fontScale >= RAIL_LARGE_TEXT
                        Row(Modifier.fillMaxSize()) {
                            if (rail) {
                                ChatRail(
                                    folders = shownFolders,
                                    chats = data.chatsFor(tab),
                                    choices = homeLayout.folderMarks,
                                    folderStatus = folderStatus,
                                    chosen = chatFolder,
                                    chosenFocus = railChosen,
                                    modifier = Modifier
                                        .padding(start = outer.start, top = 4.dp, bottom = outer.bottom)
                                        .onFocusChanged { railFocused = it.hasFocus },
                                    onOpen = { id ->
                                        if (id != chatFolder) {
                                            val next = ChatPageChoice(chatFilter, id)
                                            entering = next
                                            pickChatChip(next)
                                            true
                                        } else if (visible.isNotEmpty()) {
                                            runCatching { listFirst.requestFocus() }.isSuccess
                                        } else {
                                            // Nothing listed: the key goes on to the page's own button.
                                            false
                                        }
                                    },
                                )
                            }
                            Column(Modifier.weight(1f).fillMaxHeight()) {
                                val insets = if (rail) BrowseInsets(RAIL_GAP, outer.end, outer.top, outer.bottom) else outer
                                if (!touch) {
                                    val chatActions: @Composable () -> Unit = {
                                        // Refresh is in the account's menu on the top bar.
                                        // Stars are added one at a time from a menu, so the only way back
                                        // from a tab full of them is here, beside the tab they fill.
                                        if (tab == BrowseSection.of(BrowseTab.Favorites) && favorites.isNotEmpty()) {
                                            HeaderAction(
                                                label = s.browseClearFavourites,
                                                icon = TmIcons.Close,
                                                onClick = { menus.confirmClearFavorites = true },
                                            )
                                        }
                                    }
                                    // The top bar names the page; the search line carries its buttons.
                                    Spacer(Modifier.height(4.dp))
                                    SearchRow(query = query, placeholder = if (tab.onChatsPage) s.searchAllChats else s.browseSearchChats, insets = insets, onQuery = { query = it }, actions = chatActions.takeIf { tab == BrowseSection.of(BrowseTab.Favorites) && favorites.isNotEmpty() }, onFocusChange = { searchRowFocused = it })
                                    Spacer(Modifier.height(if (tab.onChatsPage) 4.dp else 20.dp))
                                }
                                // Up from the top of the list reaches the chips, and Up again the search.
                                if (tab.onChatsPage) chatChips(tab, insets)

                                // The Chats page's words find videos too, under the chats (CH-1). A phone's
                                // Chats search is the search page itself.
                                val videos = if (!touch && tab.onChatsPage) {
                                    tvChatsVideoRows(
                                        query = query,
                                        filter = chatFilter,
                                        folder = chatFolder,
                                        source = videoSearch,
                                        onSearched = onSearched,
                                        chats = data.chats,
                                        watch = homeWatch,
                                        pageOpen = details.top != null || menus.held != null,
                                        onOpenMedia = openMedia,
                                        onPlayMedia = onPlayMedia,
                                        onOpenChat = onOpenChat,
                                        onMessage = onMessage,
                                        onDownloadSeason = downloadFromSearch,
                                    )
                                } else {
                                    emptyList()
                                }

                                if (visible.isEmpty() && videos.isEmpty()) {
                                    // A filter that leaves nothing of a folder says the filter's words, not that the folder is empty.
                                    val filteredOut = chatFolder != null && chatFilter != ChatFilter.All && data.chats.any { chatFolder in it.folderIds }
                                    // Beside the rail, an empty folder's button waits to be walked to rather
                                    // than taking the remote off the rail or the pills.
                                    val emptyTakesFocus = remember(rail, chatFolder, chatFilter) { !rail || (!railFocused && !chipsFocused) }
                                    EmptyTab(
                                        tab,
                                        query,
                                        chatFilter,
                                        folderRead = chatFolder?.takeUnless { filteredOut }?.let { folderStatus.read(it) },
                                        noneAdded = rememberFolderNoneAdded(chatFolder.takeUnless { filteredOut }),
                                        chats = data.chatsFor(tab),
                                        onRetryFolders = onRetryFolders,
                                        onGoToChats = goToChats,
                                        takeFocus = emptyTakesFocus,
                                        paging = chatPaging,
                                        onMoreChats = onMoreChats,
                                    )
                                } else {
                                    // A first run's chat list says how to get a first video in (CP42).
                                    if (query.isBlank() && tab != BrowseSection.of(BrowseTab.Saved)) {
                                        FirstVideoTip(
                                            // Nor for an account whose chats already have videos, which Home's rows show.
                                            nothingPlayed = continueWatching.isEmpty() && watchedHistory.isEmpty() && homeRowsReady && homeRows.none { it.hasVideos() },
                                            start = insets.start,
                                            end = insets.end,
                                        )
                                    }
                                    // A folder picked on the rail lists from its own top.
                                    key(if (rail) chatFolder else null) { ChatSection(
                                        first = listFirst,
                                        columns = if (rail && largeText) 1 else TV_CHAT_COLUMNS,
                                        chats = visible,
                                        foot = videos,
                                        favorites = favorites,
                                        sort = chatSort,
                                        // Telegram's own list is ordered by recency: when the list below
                                        // is reordered (sorted by name), the recent non-archived chats
                                        // differ from its first rows and the strip brings them to the top;
                                        // when already in recency order, [jumpBackInShown] hides the strip
                                        // so the first rows are never listed twice (T2.11).
                                        recentChats = if (
                                            tab.isChats &&
                                            chatFilter == ChatFilter.All &&
                                            chatFolder == null &&
                                            query.isBlank()
                                        ) {
                                            remember(data, tab) { data.chatsFor(tab).filterNot { it.isArchived }.take(RECENT_COUNT) }
                                        } else {
                                            emptyList()
                                        },
                                        insets = insets,
                                        autoFocus = !touch,
                                        mayTakeFocus = listMayTakeFocus,
                                        query = query,
                                        onOpenChat = onOpenChat,
                                        onHold = { menus.chatMenu = it },
                                        launchChatId = launchChatId,
                                        paging = chatPaging,
                                        onMoreChats = onMoreChats,
                                        starMode = starMode,
                                        onStar = { chat ->
                                            menus.justStarred = if (chat.id in favorites) null else chat.id
                                            onToggleFavorite(chat)
                                        },
                                        onStarDone = { starMode = false },
                                    ) }
                                }
                            }
                        }
                    }
                }
        }
    }
    }

    // A phone's Home runs up under the status bar for its carousel (see LocalUnderStatusBar); while
    // the chat list is still loading, or failed, what stands in its place keeps below the bar.
    val pane: @Composable (BrowseSection) -> Unit = { tab ->
        // Not while Home is drawn from its own rows (the chat list still loading): HomePane keeps
        // clear of the bar itself, and a second gap here pushed it down by the bar's height, which
        // then jumped back up when the list arrived.
        val homeDrawn = tab.isHome && state is UiState.Loading && homeRows.isNotEmpty()
        val under = if (tab.isHome && state !is UiState.Content && !homeDrawn) LocalUnderStatusBar.current else 0.dp
        // Left Downloads by the bar: that is a page change too, so the pane arrives.
        val fromDownloads = remember { returnToRail == RailReturn.Downloads }
        // On a television a tab arrives from its own side: Home from the start, the others from the end.
        val arrives = if (touch) Modifier else Modifier.arrive(tab to LocalPaneVisit.current, dx = if (tab.isHome) (-TAB_SLIDE) else TAB_SLIDE, ms = Glide.PageMs, first = fromDownloads)
        Box(Modifier.fillMaxSize().padding(top = under).then(arrives)) { GlideVisit(tab) { paneOf(tab) } }
    }
    // Every way to refresh (the pull, the account menu's row, F5 and Ctrl+R, the TV's menu, the screen
    // reader's action) goes through one asked refresh per page (WP-40): a refresh already running is
    // not started twice, and the status line says it runs, ended, or that Telegram asked to wait.
    val homeAsk = rememberAskedRefresh(homeRefreshing)
    val chatsAsk = rememberAskedRefresh(chatsRefreshing)
    val askHome: () -> Unit = { homeAsk.ask(onRefreshHome) }
    val askChats: () -> Unit = { chatsAsk.ask(onRefresh) }
    if (touch) {
        PhoneBrowse(
            onHoldMedia = holdMedia,
            onHoldShow = { show, title -> menus.heldShow = show to title },
            refreshOf = { page ->
                when {
                    page.isHome -> askHome
                    !page.listsVideos -> askChats
                    else -> null
                }
            },
            refreshingOf = { page ->
                when {
                    page.isHome -> homeRefreshing
                    !page.listsVideos -> chatsRefreshing
                    else -> false
                }
            },
            // A failure or Telegram's wait the view model saw stays on the line until the next
            // success (WP-93, LS-01); its Syncing is the pull spinner's to show.
            refreshStatusOf = { page ->
                val now = System.currentTimeMillis()
                when {
                    page.isHome -> pageWork(homeAsk.status, homeStatus.failureOnly(), now).status
                    !page.listsVideos -> pageWork(chatsAsk.status, chatsStatus.failureOnly(), now).status
                    else -> WorkStatus.Idle
                }
            },
            tab = tab,
            account = (state as? UiState.Content)?.value?.account ?: account,
            pane = pane,
            countOf = { section ->
                val chats = (state as? UiState.Content)?.value?.chatsFor(section)
                when {
                    section.isHome -> 0
                    section.listsVideos -> when (historyTab) {
                        HistoryTab.Continue -> history.continuing.size
                        HistoryTab.Watched -> watchedHistory.size
                        HistoryTab.WatchLater -> watchLater.size
                    }
                    else -> chats?.let { filterChats(it, section, favorites, query, chatFilter, chatSort, chatFolder).size } ?: 0
                }
            },
            // Home refreshes with a pull, and a page with nothing to offer has no pill at all.
            actions = unlessHidden(
                tab.isHome || !(tab.listsVideos || (tab == BrowseSection.of(BrowseTab.Favorites) && favorites.isNotEmpty())),
            ) actions@{
                // History's Select and Clear sit in the bar, one press each: a clear here is said
                // with Undo, so a mis-tap costs nothing. Favourites' clear has no Undo and stays
                // behind the overflow, asked first.
                if (tab.listsVideos && !history.marks.selecting && listsStore != null) {
                    BarIcon(label = s.listsOpen, icon = TmIcons.List, onClick = { openList = "" })
                }
                if (tab.listsVideos && history.shownKeys.isNotEmpty() && !history.marks.selecting) {
                    BarIcon(label = s.browseSelect, icon = TmIcons.Checklist, onClick = { history.startSelecting(null) })
                    BarIcon(
                        label = if (historyTab == HistoryTab.WatchLater) s.browseClearWatchLater else s.browseClearHistory,
                        icon = TmIcons.Delete,
                        onClick = history.askClear,
                    )
                }
                val clearFavorites = tab == BrowseSection.of(BrowseTab.Favorites) && favorites.isNotEmpty()
                if (clearFavorites) {
                    BarOverflow(items = listOf(s.browseClearFavourites to { menus.confirmClearFavorites = true }))
                }
            },
            sections = sections,
            chatFilter = chatFilter,
            chatFolder = chatFolder,
            favourites = favorites,
            downloadCount = downloadCount,
            updateVersion = updateVersion,
            onPickTab = { onPickTab(it); query = "" },
            onHistory = { pickHistory(it); onPickTab(BrowseSection.of(BrowseTab.History)) },
            onOpenDownloads = onOpenDownloads,
            onOpenSettings = onOpenSettings,
            onUpdate = onUpdate,
            search = search,
            chats = (state as? UiState.Content)?.value?.chats.orEmpty(),
            continueWatching = history.continuing,
            watchLater = watchLater,
            homeArt = homeArt,
            watch = homeWatch,
            onOpenChat = onOpenChat,
            onOpenMedia = openMedia,
            onPlayMedia = onPlayMedia,
            onResume = openResume,
            onMessage = onMessage,
            onDownloadSeason = downloadFromSearch,
        )
    } else if (tvNav != null) {
        BrowseTv(
            tvNav = tvNav,
            tab = tab,
            state = state,
            account = account,
            search = search,
            searchState = searchStateHolder,
            tvBarFocus = tvBarFocused,
            tvPlayFocus = tvPlayFocus,
            savedHomeDrawn = savedHomeDrawn,
            homeRows = homeRows,
            homeWatch = homeWatch,
            favorites = favorites,
            homeAsk = homeAsk,
            chatsAsk = chatsAsk,
            homeStatus = homeStatus,
            chatsStatus = chatsStatus,
            askHome = askHome,
            askChats = askChats,
            pane = pane,
            details = details,
            fromHomeFolder = fromHomeFolder,
            backToFolderTile = backToFolderTile,
            returnToRail = returnToRail,
            onReturnedToRail = onReturnedToRail,
            onPickTab = onPickTab,
            onClearQuery = { query = "" },
            onOpenChat = onOpenChat,
            onOpenMedia = openMedia,
            onPlayMedia = onPlayMedia,
            onMessage = onMessage,
            onDownloadSeason = downloadFromSearch,
        )
    }

    val panels = BrowsePanels(
        watch = homeWatch,
        chats = (state as? UiState.Content)?.value?.chats.orEmpty(),
        details = details,
        scope = panelScope,
        context = panelContext,
        onPlayMedia = onPlayMedia,
        onSetMediaWatched = onSetMediaWatched,
        onDownloadMedia = onDownloadMedia,
        onOpenChat = onOpenChat,
        onMessage = onMessage,
    )
    BrowseDetailPanels(panels, menus)
    BrowseChatMenus(menus, favorites, onOpenChat, onToggleFavorite, onRemoveChat, onTurnOffAllChats, onClearFavorites)
    HistoryQuestions(menus, history, historyTab)
    WatchedHeldMenu(menus, history, panels, onOpenWatched)
    ShowPanels(menus, panels)
    BrowseListPage(
        open = openList,
        onDismiss = { openList = null },
        panels = panels,
        lists = namedLists,
        store = listsStore,
        art = homeArt,
        onArtWanted = onHomeLaterArtWanted,
        onOpen = openLater,
        showDetail = showDetail,
        onOpenWatchLater = onOpenWatchLater,
    )
    LaterHeldMenu(menus, history, panels, openLater, onOpenWatchLater)
    MediaHeldMenu(menus, history, panels, touchHere, onRestartMedia, onResumeMedia, onMarkMediaWatched)
}

/**
 * The television's side of [BrowseScreen]: the top bar, the search page and the pages under them.
 * A function of its own for the method size check (scripts/perf/check-method-size.py).
 */
@Composable
private fun BrowseTv(
    tvNav: TouchNav,
    tab: BrowseSection,
    state: UiState<BrowseData>,
    account: Account?,
    search: GlobalSearchViewModel,
    searchState: androidx.compose.runtime.State<com.tmplayer.ui.browse.GlobalSearchState>,
    tvBarFocus: androidx.compose.runtime.MutableState<Boolean>,
    tvPlayFocus: FocusRequester,
    savedHomeDrawn: Boolean,
    homeRows: List<HomeRow>,
    homeWatch: SeriesWatch,
    favorites: Set<Long>,
    homeAsk: com.tmplayer.ui.components.AskedRefresh,
    chatsAsk: com.tmplayer.ui.components.AskedRefresh,
    homeStatus: WorkStatus,
    chatsStatus: WorkStatus,
    askHome: () -> Unit,
    askChats: () -> Unit,
    pane: @Composable (BrowseSection) -> Unit,
    details: DetailBackStack<Pair<MediaItem, String>>,
    fromHomeFolder: Boolean,
    backToFolderTile: () -> Unit,
    returnToRail: RailReturn?,
    onReturnedToRail: () -> Unit,
    onPickTab: (BrowseSection) -> Unit,
    onClearQuery: () -> Unit,
    onOpenChat: (ChatSummary) -> Unit,
    onOpenMedia: (MediaItem, String) -> Unit,
    onPlayMedia: (MediaItem, String) -> Unit,
    onMessage: (String) -> Unit,
    onDownloadSeason: ((SeasonDownloadRequest) -> Unit)?,
) {
    var tvBarHasFocus by tvBarFocus
    // The search across every chat: the bar's Search, and the remote's search key.
    var tvSearchOpen by rememberSaveable { mutableStateOf(false) }
    // The Search page ends a visit to Chats.
    LaunchedEffect(tvSearchOpen) { if (tvSearchOpen) com.tmplayer.data.ChatsUnlock.lock() }
    // Away for more than two minutes, or restored into a new process: the search page is shut.
    SearchFreshness {
        tvSearchOpen = false
        search.setFilters(com.tmplayer.data.SearchFilters())
        search.setSort(com.tmplayer.data.SearchSort.BestMatch)
        search.type("")
    }
    // Opened from a folder's page the search keeps to that folder, until it is shut.
    LaunchedEffect(tvSearchOpen) {
        if (tvSearchOpen) FolderSearchAsk.take()?.let(search::setFolder) else search.setFolder(null)
    }
    val barFocus = remember { FocusRequester() }
    val pageFocus = remember { FocusRequester() }
    // The account's picture, which Back from Settings returns the remote to.
    val profileFocus = remember { FocusRequester() }
    // The Choose chats button, which Back from that screen returns the remote to.
    val chooseChatsFocus = remember { FocusRequester() }
    var barRefocus by remember { mutableIntStateOf(0) }
    LaunchedEffect(barRefocus) {
        if (barRefocus == 0) return@LaunchedEffect
        withFrameNanos { }
        val _ = runCatching { barFocus.requestFocus() }
    }
    val homeShown = !tvSearchOpen && tab.isHome
    // Back anywhere in a page goes up to the bar first, on the page's own item, and Home
    // goes back to its top as it does; only Back on Home's bar asks to leave the app.
    BackHandler(enabled = !tvBarHasFocus) {
        if (homeShown) TvBarSignals.homeToTop.tryEmit(Unit)
        val _ = runCatching { barFocus.requestFocus() }
    }
    // Back on the bar of any other page: Home, the remote still on the bar.
    BackHandler(enabled = tvBarHasFocus && !homeShown) {
        tvSearchOpen = false
        onPickTab(BrowseSection.of(BrowseTab.Home))
        onClearQuery()
        barRefocus++
    }
    // Chats on a folder opened from Home: one Back, to that folder's tile.
    BackHandler(enabled = fromHomeFolder && !tvSearchOpen) { backToFolderTile() }
    // "Search all chats" from a chat or the list's filter: the search page, on those words.
    val asked by SearchRequest.pending.collectAsState()
    LaunchedEffect(asked) {
        val text = SearchRequest.take() ?: return@LaunchedEffect
        search.submit(text)
        tvSearchOpen = true
    }
    // Search picked on the bar over Downloads.
    val barAsked by TvBarSignals.searchAsked.collectAsState()
    LaunchedEffect(barAsked) {
        if (!barAsked) return@LaunchedEffect
        tvSearchOpen = true
        TvBarSignals.searchAsked.value = false
    }
    // Back from Settings (to the account picture, whose menu opened it) or Downloads, or a tab
    // picked on Downloads' bar: the remote stays on the bar, held there against the page
    // taking focus as it loads, until a key is pressed.
    val chatsInBar = LocalChatsAccess.current.inBar
    val pressedSinceArrival = remember { booleanArrayOf(false) }
    LaunchedEffect(returnToRail) {
        if (returnToRail == null) return@LaunchedEffect
        val landing = when (returnToRail) {
            RailReturn.Profile -> profileFocus
            RailReturn.ChooseChats -> if (tab.onChatsPage && chatsInBar) chooseChatsFocus else barFocus
            else -> barFocus
        }
        repeat(RETURN_HOLD_FRAMES) {
            if (pressedSinceArrival[0]) return@repeat
            withFrameNanos { }
            if (!pressedSinceArrival[0]) { val _ = runCatching { landing.requestFocus() } }
        }
        onReturnedToRail()
    }
    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyDown) pressedSinceArrival[0] = true
            if (event.type == KeyEventType.KeyDown && event.key == Key.Search) {
                tvSearchOpen = true
                true
            } else {
                false
            }
        },
    ) {
        // Home runs up under the bar, its carousel's picture with it; every other page, and
        // Home while it loads, starts below the bar.
        val underBar = homeShown && (state is UiState.Content || savedHomeDrawn)
        // The asked refresh's status (WP-40, LS-03): Updating after the menu's Refresh, or after 3 s of an automatic
        // one, then Up to date for 2 s after a pressed one (WP-93); a failure the viewer asked to see is said as words
        // for 6 s (F-02), and Try again is the page foot's line. It is drawn by the top bar in its one status slot
        // (TvStatusRules.pick: one at a time, by priority), never at the foot over the cards (Mi TV, 2026-11-25).
        val pillWork = System.currentTimeMillis().let { now ->
            when {
                tvSearchOpen -> PageWork(WorkStatus.Idle, false)
                tab.isHome -> pageWork(homeAsk.status, homeStatus, now)
                tab.onChatsPage -> pageWork(chatsAsk.status, chatsStatus, now)
                else -> PageWork(WorkStatus.Idle, false)
            }
        }
        androidx.compose.runtime.SideEffect { TvBarSignals.statusWork.value = pillWork }
        androidx.compose.runtime.DisposableEffect(Unit) {
            onDispose { TvBarSignals.statusWork.value = PageWork(WorkStatus.Idle, false) }
        }
        val homeScrolled by TvBarSignals.homeScrolled.collectAsState()
        // The ground comes in at once when the rows run up under the bar (a fade let the first row's
        // title and cards show through the bar's words on a busy TV, Mi TV 2026-12-15) and fades out on return.
        val barGroundFade by androidx.compose.animation.core.animateFloatAsState(
            if (underBar && homeScrolled) 1f else 0f,
            com.tmplayer.ui.theme.Motion.standard(com.tmplayer.ui.theme.Motion.Fast),
            label = "barGround",
        )
        val barGround = if (underBar && homeScrolled) 1f else barGroundFade
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = if (underBar) 0.dp else TV_BAR_HEIGHT, end = when {
                    homeShown -> 0.dp
                    tvSearchOpen -> Tv.SafeH
                    // With a list's own room for focus, its controls end at the safe area.
                    else -> Tv.SafeH - Tv.FocusClearance
                })
                // Every page below the bar is clipped at the bar's foot, never drawn up under it.
                .then(if (underBar) Modifier else Modifier.clipToBounds())
                // The bar is read first, then this page as one group (WP-90).
                .semantics { isTraversalGroup = true; traversalIndex = 0f }
                // A held arrow from a header pill or a row would run down the whole page otherwise.
                .dropStaleArrowRepeats()
                // Up from Home's top row to the bar brings Home back to its top, the carousel whole.
                .underTvBar(pageFocus, barFocus, onUpToBar = { if (homeShown) TvBarSignals.homeToTop.tryEmit(Unit) }),
        ) {
            if (tvSearchOpen) {
                com.tmplayer.PerfPage("search")
                TvSearchPage(
                    search = search,
                    state = searchState.value,
                    chats = (state as? UiState.Content)?.value?.chats.orEmpty(),
                    favourites = favorites,
                    homeRows = homeRows,
                    watch = homeWatch,
                    onOpenChat = onOpenChat,
                    onOpenMedia = onOpenMedia,
                    onPlayMedia = onPlayMedia,
                    onMessage = onMessage,
                    onDownloadSeason = onDownloadSeason,
                    pageOpen = details.top != null,
                    account = (state as? UiState.Content)?.value?.account ?: account,
                )
            } else if (!tab.isHome) {
                pane(tab)
            }
            // Home stays behind the other tabs, so coming back to it builds nothing.
            val keptFor = ((state as? UiState.Content)?.value?.account ?: account)?.let { it.username to it.name }
            val keptContext = LocalContext.current
            val kids by remember(keptContext) { SettingsStore(keptContext.applicationContext).appLock.map { it.kids } }
                .collectAsState(initial = false)
            com.tmplayer.ui.browse.KeptPane(shown = homeShown, dropKey = keptFor to kids) { pane(BrowseSection.of(BrowseTab.Home)) }
        }
        TvTopBar(
            nav = tvNav,
            current = when {
                tab.isHome -> TvBarTab.Home
                tab.onChatsPage -> TvBarTab.Chats
                else -> null
            },
            inProfile = !tab.isHome && !tab.onChatsPage,
            searchOpen = tvSearchOpen,
            onHome = {
                tvSearchOpen = false
                onPickTab(BrowseSection.of(BrowseTab.Home))
                onClearQuery()
            },
            onChats = {
                tvSearchOpen = false
                onClearQuery()
                tvNav.onChats()
            },
            onSearch = { tvSearchOpen = true },
            beforeProfile = {
                tvSearchOpen = false
                onClearQuery()
            },
            onRefresh = when {
                // The chat list keeps itself live on its own (HX44): titles, photos, order,
                // unread counts, mutes and a newly appeared chat all arrive through TDLib's
                // own updates, so the menu's Refresh is only Home's own (its rows, not the
                // chat list); the chats, favourites and history tabs offer none any more.
                // A remote has no pull and no F5, so the menu's Refresh is how a TV asks (WP-40):
                // Home's rows and the chat list, with the pill below to say it runs.
                //
                // The account sheet always has the row (user, 2026-11-25: the TV had none on Favourites, History or
                // the search, where a remote has no pull): on a page with no fetch of its own it asks Home's rows,
                // the lists those pages are built from.
                tvSearchOpen -> askHome
                tab.isHome -> askHome
                tab.onChatsPage -> askChats
                else -> askHome
            },
            currentFocus = barFocus,
            contentFocus = pageFocus,
            overArt = homeShown,
            modifier = Modifier.onFocusChanged { tvBarHasFocus = it.hasFocus },
            solid = { barGround },
            onDown = { homeShown && runCatching { tvPlayFocus.requestFocus(FocusDirection.Enter) }.getOrDefault(false) },
            profileFocus = profileFocus,
            // Only on Chats (and in Settings): Home and the other pages do not carry it.
            onChooseChats = if (tab.onChatsPage && !com.tmplayer.data.DataSandbox.active) ({ AddChatsRequest.ask() }) else null,
            chooseChatsFocus = chooseChatsFocus,
        )
    }
}

/** What [BrowseScreen] holds open over its pages: the hold menus, the questions, the held shows. */
internal class BrowseMenus {
    // What the viewer held OK on. Only ever one at a time, so two nullable slots cover both lists.
    var chatMenu by mutableStateOf<ChatSummary?>(null)

    /** The chat being reported to Telegram from its menu (CP35 DM14). */
    var reportingChat by mutableStateOf<ReportTarget?>(null)

    /** The chat just starred from its menu, whose row's star pops in rather than simply appearing. */
    var justStarred by mutableStateOf<Long?>(null)
    var mediaMenu by mutableStateOf<ResumeRecord?>(null)
    var watchedMenu by mutableStateOf<WatchedRecord?>(null)
    var laterMenu by mutableStateOf<WatchLaterRecord?>(null)
    val homePicking = HomePicking()

    /** A show opened from Watch later, with its chat's name (HX20). */
    var laterShow by mutableStateOf<Pair<com.tmplayer.data.Series, String>?>(null)

    /** A show card held on Home: its menu, with its chat's name (HX20). */
    var heldShow by mutableStateOf<Pair<com.tmplayer.data.Series, String>?>(null)

    /**
     * Remove from history on a Continue card, asked first under a remote only: a touch screen
     * gets Undo instead, which a remote cannot reach.
     */
    var confirmForget by mutableStateOf<ResumeRecord?>(null)
    var confirmClearFavorites by mutableStateOf(false)

    /** A hold, the info key or a right click: the quick menu, which leads to the page by Details. */
    var held by mutableStateOf<Pair<MediaItem, String>?>(null)
}

/** What a video's menu and page need wherever [BrowseScreen] opens one. */
private class BrowsePanels(
    val watch: SeriesWatch,
    val chats: List<ChatSummary>,
    val details: DetailBackStack<Pair<MediaItem, String>>,
    val scope: CoroutineScope,
    val context: android.content.Context,
    val onPlayMedia: (MediaItem, String) -> Unit,
    val onSetMediaWatched: (MediaItem, String, Boolean) -> Unit,
    val onDownloadMedia: ((MediaItem, String) -> Unit)?,
    val onOpenChat: (ChatSummary) -> Unit,
    val onMessage: (String) -> Unit,
) {
    fun download(item: MediaItem, title: String) {
        val own = onDownloadMedia
        if (own != null) {
            own(item, title)
        } else {
            scope.launch { queueDownloads(context, SettingsStore(context), listOf(item), byPress = true) { title }?.let(onMessage) }
        }
    }

    /** Opens the chat a video is in, when the list has it. */
    fun chatOpener(id: Long): (() -> Unit)? = chats.firstOrNull { it.id == id }?.let { chat -> { onOpenChat(chat) } }
}

/** The quick menu of a held video, and the video's page. */
@Composable
private fun BrowseDetailPanels(panels: BrowsePanels, menus: BrowseMenus) {
    menus.held?.let { (item, title) ->
        MediaDetailOpened(
            item = item,
            chatTitle = title,
            watched = panels.watch.point(item),
            finished = panels.watch.finished(item),
            onPlay = { panels.onPlayMedia(item, title) },
            onSetWatched = { panels.onSetMediaWatched(item, title, it) },
            onDownload = { panels.download(item, title) },
            onOpenChat = panels.chatOpener(item.chatId),
            onSelectVideos = menus.homePicking.selectOf(item),
            onDismiss = {
                menus.held = null
                menus.homePicking.offered = null
            },
            asMenu = true,
            onOpenDetails = { panels.details.open(item to title) },
        )
    }
    panels.details.top?.let { entry ->
        val (item, title) = entry.page
        fun titled(other: MediaItem) = other to (panels.chats.firstOrNull { it.id == other.chatId }?.title ?: "")
        MediaDetailOpened(
            item = item,
            chatTitle = title,
            watched = panels.watch.point(item),
            finished = panels.watch.finished(item),
            onPlay = { panels.onPlayMedia(item, title) },
            onSetWatched = { panels.onSetMediaWatched(item, title, it) },
            onDownload = { panels.download(item, title) },
            onOpenChat = panels.chatOpener(item.chatId),
            onDismiss = { panels.details.clear() },
            onOpenItem = { other -> panels.details.push(titled(other)) },
            onTurnTo = { other -> panels.details.turn(titled(other)) },
            onBack = if (panels.details.canGoBack) ({ panels.details.back() }) else null,
            returnTo = entry.returnTo,
        )
    }
}

/** The pad for what [gate] holds, in a window of its own. */
@Composable
internal fun KidsPinWindow(gate: com.tmplayer.ui.lock.KidsPinGate, settings: SettingsStore) {
    if (gate.asking) {
        com.tmplayer.ui.components.FloatingWindow(onDismiss = gate::drop) {
            com.tmplayer.ui.lock.KidsPinPad(gate, settings, Modifier.fillMaxSize())
        }
    }
}

/** "Add folder", behind the gate for chat changes. */
@Composable
internal fun rememberGatedFolderAdd(
    settings: SettingsStore,
    say: (String) -> Unit,
    add: (FolderNoneAdded) -> Unit = { addWholeFolder(settings, it, say) },
): (FolderNoneAdded) -> Unit {
    val gate = com.tmplayer.ui.lock.rememberKidsPinGate(settings, chats = com.tmplayer.data.ChatsUnlock.unlocked)
    KidsPinWindow(gate, settings)
    return { folder -> gate.run { add(folder) } }
}

/** A chat's menu, its report, and the question before every favourite is cleared. */
@Composable
internal fun BrowseChatMenus(
    menus: BrowseMenus,
    favorites: Set<Long>,
    onOpenChat: (ChatSummary) -> Unit,
    onToggleFavorite: (ChatSummary) -> Unit,
    onRemoveChat: (ChatSummary) -> Unit,
    onTurnOffAllChats: () -> Unit,
    onClearFavorites: () -> Unit,
) {
    val s = LocalStrings.current
    val context = LocalContext.current
    val settings = remember { SettingsStore(context.applicationContext) }
    val pinGate = com.tmplayer.ui.lock.rememberKidsPinGate(settings, chats = com.tmplayer.data.ChatsUnlock.unlocked)
    KidsPinWindow(pinGate, settings)
    menus.chatMenu?.let { chat ->
        val favorite = chat.id in favorites
        TvMenu(
            title = chat.title,
            subtitle = chatCaption(chat),
            onDismiss = { menus.chatMenu = null },
            actions = buildList {
                add(
                    MenuAction(s.navOpen, TmIcons.Play) {
                        menus.chatMenu = null
                        onOpenChat(chat)
                    },
                )
                add(
                    MenuAction(
                        label = if (favorite) s.browseRemoveFavourite else s.browseAddFavourite,
                        icon = if (favorite) TmIcons.Star else TmIcons.StarOutline,
                        detail = if (favorite) {
                            s.browseRemoveFavouriteDetail
                        } else {
                            s.browseAddFavouriteDetail
                        },
                    ) {
                        menus.chatMenu = null
                        menus.justStarred = if (favorite) null else chat.id
                        onToggleFavorite(chat)
                    },
                )
                // Also private to this device: the chat is unticked in Add chats, the one list of
                // which chats TMPlayer shows, so it leaves the lists at once, which is the answer;
                // no toast (user, 2026-10-22). Never Telegram.
                // While "All chats" is on nothing is carved out of it (HX86): the entry says so and
                // offers the switch instead. Remove is back once the viewer's own picks are.
                add(
                    chatRemoveAction(
                        s,
                        com.tmplayer.data.AddedChats.choice.value,
                        onRemove = {
                            menus.chatMenu = null
                            pinGate.run { onRemoveChat(chat) }
                        },
                        onTurnOffAllChats = {
                            menus.chatMenu = null
                            pinGate.run(onTurnOffAllChats)
                        },
                    ),
                )
                // Last, so the remote's order above stays. Telegram takes no report of the
                // viewer's own Saved Messages.
                if (chat.kind != ChatKind.Saved) {
                    add(
                        MenuAction(s.reportLabel, TmIcons.Warning, s.reportChatDetail) {
                            menus.chatMenu = null
                            menus.reportingChat = ReportTarget(chat.id)
                        },
                    )
                }
            },
        )
    }
    menus.reportingChat?.let { target -> ReportFlow(target) { menus.reportingChat = null } }

    if (menus.confirmClearFavorites) {
        TvConfirm(
            title = s.browseClearFavouritesTitle,
            message = s.browseClearFavouritesMessage(favorites.size),
            detail = s.browseClearFavouritesDetail,
            confirmLabel = s.commonClear,
            onConfirm = {
                menus.confirmClearFavorites = false
                onClearFavorites()
            },
            onDismiss = { menus.confirmClearFavorites = false },
        )
    }
}

/** What History asks before a remove, and Back out of its select mode. */
@Composable
private fun HistoryQuestions(menus: BrowseMenus, history: HistoryPage, historyTab: HistoryTab) {
    val s = LocalStrings.current
    if (history.marks.confirmRemoveTicked) {
        val count = history.tickedShown.size
        TvConfirm(
            title = s.browseRemoveSelectedTitle(count),
            message = if (historyTab == HistoryTab.WatchLater) s.browseRemoveSelectedLaterMessage(count) else s.browseRemoveSelectedMessage(count),
            detail = s.browseRemoveSelectedDetail,
            confirmLabel = s.commonRemove,
            onConfirm = {
                history.marks.confirmRemoveTicked = false
                history.removeTicked()
            },
            onDismiss = { history.marks.confirmRemoveTicked = false },
        )
    }

    menus.confirmForget?.let { record ->
        TvConfirm(
            title = s.browseRemoveFromHistoryTitle,
            message = s.browseRemoveFromHistoryMessage(SeriesShelf.tileTitle(record.toMediaItem())),
            detail = s.browseRemoveSelectedDetail,
            confirmLabel = s.commonRemove,
// Undone by watching again, so a second OK does it rather than cancelling unseen.
focusConfirm = true,
            onConfirm = {
                menus.confirmForget = null
                // The card leaving is the answer, and the remote moves to the one beside it.
                history.removeContinue(record)
            },
            onDismiss = { menus.confirmForget = null },
        )
    }

    // Back leaves select mode before it leaves the page.
    BackHandler(enabled = history.marks.selecting) { history.leaveSelecting() }
}

/** History's held menus are the video's own, the same as everywhere (UX-B), with the list's Remove. */
@Composable
private fun HeldVideoMenu(
    history: HistoryPage,
    panels: BrowsePanels,
    item: MediaItem,
    title: String,
    key: String,
    lines: PageLines,
    onPlay: () -> Unit,
    onSetWatched: (Boolean) -> Unit,
    close: () -> Unit,
) {
    MediaDetailOpened(
        item = item,
        chatTitle = title,
        watched = panels.watch.point(item),
        finished = panels.watch.finished(item),
        onPlay = onPlay,
        onSetWatched = onSetWatched,
        onDownload = { panels.download(item, title) },
        onSelectVideos = if (history.marks.selecting) null else ({ history.startSelecting(key) }),
        onOpenChat = panels.chatOpener(item.chatId),
        onDismiss = close,
        asMenu = true,
        onOpenDetails = { panels.details.open(item to title) },
        pageLines = lines,
    )
}

@Composable
private fun WatchedHeldMenu(menus: BrowseMenus, history: HistoryPage, panels: BrowsePanels, onOpenWatched: (WatchedRecord) -> Unit) {
    val s = LocalStrings.current
    menus.watchedMenu?.let { record ->
        // On the Watched list taking the tick off is taking it out of History, so it is called that:
        // one action with one name.
        HeldVideoMenu(
            history, panels,
            record.toMediaItem(), record.chatTitle, record.key,
            PageLines(
                remove = MenuAction(s.browseRemoveFromHistory, TmIcons.History, s.browseWatchedRemoveDetail, destructive = true) { history.removeWatched(record) },
                drop = setOf(DetailAction.RemoveFromHistory, DetailAction.MarkUnwatched),
                onStartOver = null,
            ),
            { onOpenWatched(record) },
            { panels.onSetMediaWatched(record.toMediaItem(), record.chatTitle, it) },
            { menus.watchedMenu = null },
        )
    }
}

/** A show opened from Watch later, and the menu of a show held on Home. */
@Composable
private fun ShowPanels(menus: BrowseMenus, panels: BrowsePanels) {
    menus.laterShow?.let { (series, title) ->
        SeriesOpened(
            series = series,
            watch = panels.watch,
            onPlay = { panels.onPlayMedia(it, title) },
            onDismiss = { menus.laterShow = null },
            onLongClick = { menus.held = it to title },
            onDownload = if (panels.onDownloadMedia != null) null else { request ->
                panels.scope.launch { queueSeason(panels.context, SettingsStore(panels.context), request, byPress = true) { title }?.let(panels.onMessage) }
            },
            chatTitle = title,
            onOpenChat = panels.chatOpener(series.cover.chatId)?.let { open -> { menus.laterShow = null; open() } },
        )
    }
    menus.heldShow?.let { (series, title) ->
        SeriesMenuOpened(
            series = series,
            watch = panels.watch,
            chatTitle = title,
            onOpen = { menus.laterShow = series to title },
            onDismiss = { menus.heldShow = null },
            onOpenChat = panels.chatOpener(series.cover.chatId),
        )
    }
}

/** The named lists' page (HX43). */
@Composable
private fun BrowseListPage(
    open: String?,
    onDismiss: () -> Unit,
    panels: BrowsePanels,
    lists: List<com.tmplayer.data.VisibleList>?,
    store: com.tmplayer.data.ListsStore?,
    art: Map<String, MediaItem>,
    onArtWanted: (WatchLaterRecord) -> Unit,
    onOpen: (WatchLaterRecord) -> Unit,
    showDetail: (MediaItem, String) -> Unit,
    onOpenWatchLater: (WatchLaterRecord) -> Unit,
) {
    // Home's carousel does not turn under the page.
    CoversHome(open != null && store != null)
    if (open != null && store != null) {
        ListPage(
            initial = open,
            lists = lists,
            store = store,
            art = art,
            onArtWanted = onArtWanted,
            onOpen = onOpen,
            onDetails = { record -> showDetail(record.toMediaItem(), record.chatTitle) },
            onMessage = panels.onMessage,
            onDismiss = onDismiss,
            watch = panels.watch,
            onSetWatched = panels.onSetMediaWatched,
            onPlayVideo = onOpenWatchLater,
            onStartDownload = panels.onDownloadMedia,
            // Play all and Shuffle (WP-32): the list's own order, or a seeded one, the first video opened at once
            // (not through its page, whatever "Open the video's page first" says: the press asked to play).
            onPlay = { list, shuffle ->
                val press = com.tmplayer.data.PlayAllLists.request(list.records, shuffle, com.tmplayer.data.PlayAll.newSeed(System.nanoTime()))
                val first = press?.let { p -> list.records.firstOrNull { it.chatId == p.chatId && it.messageId == p.messageId && !it.isShow } }
                if (press != null && first != null) {
                    com.tmplayer.data.PlayAll.arm(press)
                    onOpenWatchLater(first)
                }
            },
        )
    }
}

@Composable
private fun LaterHeldMenu(
    menus: BrowseMenus,
    history: HistoryPage,
    panels: BrowsePanels,
    openLater: (WatchLaterRecord) -> Unit,
    onOpenWatchLater: (WatchLaterRecord) -> Unit,
) {
    val s = LocalStrings.current
    menus.laterMenu?.let { record ->
        val remove = MenuAction(s.detailWatchLaterRemove, TmIcons.Close, destructive = true) { history.removeLater(record) }
        if (record.isShow) {
            // A show saved whole opens its page, where Play carries on from the episode up next.
            TvMenu(
                title = record.title,
                subtitle = record.chatTitle.ifBlank { null },
                onDismiss = { menus.laterMenu = null },
                actions = listOf(
                    MenuAction(s.detailOpenDetails, TmIcons.Info) {
                        menus.laterMenu = null
                        openLater(record)
                    },
                    MenuAction(s.browseSelect, TmIcons.Checklist) {
                        menus.laterMenu = null
                        history.startSelecting(record.id)
                    },
                    remove.copy(onSelect = { menus.laterMenu = null; remove.onSelect() }),
                ),
            )
        } else {
            HeldVideoMenu(
                history, panels,
                record.toMediaItem(), record.chatTitle, record.id,
                PageLines(remove, drop = setOf(DetailAction.RemoveWatchLater, DetailAction.RemoveFromHistory)),
                { onOpenWatchLater(record) },
                { panels.onSetMediaWatched(record.toMediaItem(), record.chatTitle, it) },
                { menus.laterMenu = null },
            )
        }
    }
}

@Composable
private fun MediaHeldMenu(
    menus: BrowseMenus,
    history: HistoryPage,
    panels: BrowsePanels,
    touchHere: Boolean,
    onRestartMedia: (ResumeRecord) -> Unit,
    onResumeMedia: (ResumeRecord) -> Unit,
    onMarkMediaWatched: (ResumeRecord) -> Unit,
) {
    val s = LocalStrings.current
    menus.mediaMenu?.let { record ->
        HeldVideoMenu(
            history, panels,
            record.toMediaItem(), record.chatTitle, SettingsStore.progressKey(record.chatId, record.messageId),
            PageLines(
                remove = MenuAction(s.browseRemoveFromHistory, TmIcons.History, s.browseRemoveFromHistoryDetail, destructive = true) {
                    if (touchHere) history.removeContinue(record) else menus.confirmForget = record
                },
                drop = setOf(DetailAction.RemoveFromHistory),
                onStartOver = { onRestartMedia(record) },
            ),
            { onResumeMedia(record) },
            { watched -> if (watched) onMarkMediaWatched(record) else panels.onSetMediaWatched(record.toMediaItem(), record.chatTitle, false) },
            { menus.mediaMenu = null },
        )
    }
}

/**
 * History's three lists as they are shown, the cards ticked and what can be done with them. Apart
 * from [BrowseScreen], whose one method had more registers than the check allows
 * (scripts/perf/check-method-size.py).
 */
@Composable
private fun rememberHistoryPage(
    historyTab: HistoryTab,
    tab: BrowseSection,
    continueWatching: List<ResumeRecord>,
    watchLater: List<WatchLaterRecord>,
    watchedHistory: List<WatchedRecord>,
    browseSettings: SettingsStore,
    panelScope: CoroutineScope,
): HistoryPage {
    val s = LocalStrings.current
    // History's select mode: the cards ticked, by card key, on the tab it was started on.
    val marks = remember { HistoryMarks() }
    val historyRemoval = rememberHistoryRemoval()
    // History's order, one for its three lists: most recent first, or by title (ChatSort's two).
    val historySort by remember(browseSettings) { browseSettings.historySort.map(ChatSort::decode) }
        .collectAsState(initial = ChatSort.Recent)
    // History's Continue tab, with the copies of one film or episode as one card, as on Home.
    // Built again when the viewer says two of them are not the same video.
    val corrections by com.tmplayer.data.VideoCorrections.state.collectAsState()
    val continuing = remember(continueWatching, corrections, historySort) {
        HomeRows.foldCopies(continueWatching).let { list ->
            if (historySort == ChatSort.Name) com.tmplayer.data.VideoSorting.byName(list, { SeriesShelf.tileTitle(it.toMediaItem()) }) else list
        }
    }
    val laterShown = remember(watchLater, historySort) {
        if (historySort == ChatSort.Name) com.tmplayer.data.VideoSorting.byName(watchLater, { SeriesShelf.tileTitle(it.toMediaItem()) }) else watchLater
    }
    val watchedShown = remember(watchedHistory, historySort) {
        if (historySort == ChatSort.Name) com.tmplayer.data.VideoSorting.byName(watchedHistory, { SeriesShelf.tileTitle(it.toMediaItem()) }) else watchedHistory
    }
    val touchHere = !FormFactor.isTv(LocalContext.current)

    // The cards of the History tab on screen, by the key each card is ticked by.
    val shownKeys: Set<String> = remember(historyTab, continuing, watchedShown, laterShown) {
        when (historyTab) {
            HistoryTab.Continue -> continuing.mapTo(LinkedHashSet()) { SettingsStore.progressKey(it.chatId, it.messageId) }
            HistoryTab.Watched -> watchedShown.mapTo(LinkedHashSet()) { it.key }
            HistoryTab.WatchLater -> laterShown.mapTo(LinkedHashSet()) { it.id }
        }
    }
    // A card that left the list while ticked (finished on another device, removed from its page)
    // is no longer counted or removed.
    val tickedShown = marks.ticked intersect shownKeys
    val leaveSelecting: () -> Unit = {
        if (marks.selecting && !touchHere) marks.listRefocus++
        marks.selecting = false
        marks.ticked = emptySet()
    }
    // A new tab, or another page, is a new start: nothing ticked is carried over.
    LaunchedEffect(historyTab, tab.listsVideos) { marks.selecting = false; marks.ticked = emptySet() }
    // An emptied list has nothing left to pick.
    LaunchedEffect(shownKeys.isEmpty()) { if (shownKeys.isEmpty()) { marks.selecting = false; marks.ticked = emptySet() } }
    val startSelecting: (String?) -> Unit = { key ->
        marks.selecting = true
        marks.ticked = setOfNotNull(key)
    }
    val tick: (String) -> Unit = { key -> marks.ticked = if (key in marks.ticked) marks.ticked - key else marks.ticked + key }
    // Remove from history for the ticked cards, or Remove from Watch later on that tab.
    val removeTicked: () -> Unit = {
        val keys = tickedShown
        when (historyTab) {
            HistoryTab.Continue -> {
                val cards = continuing.filter { SettingsStore.progressKey(it.chatId, it.messageId) in keys }
                historyRemoval.run({ s.browseRemovedFromHistory(it) }) { st, w -> com.tmplayer.data.HistoryEdits.removeContinueCards(st, w, cards) }
            }
            HistoryTab.Watched -> {
                val cards = watchedShown.filter { it.key in keys }
                historyRemoval.run({ s.browseRemovedFromHistory(it) }) { st, w -> com.tmplayer.data.HistoryEdits.removeWatchedCards(st, w, cards) }
            }
            HistoryTab.WatchLater -> {
                val cards = laterShown.filter { it.id in keys }
                historyRemoval.run({ s.browseRemovedFromWatchLater(it) }) { _, w -> com.tmplayer.data.HistoryEdits.removeLater(w, cards.map { it.id }, cards.size) }
            }
        }
        leaveSelecting()
    }
    // Clear history (Continue watching and Watched together), or Clear Watch later on its tab.
    val clearShown: () -> Unit = {
        if (historyTab == HistoryTab.WatchLater) {
            historyRemoval.run({ s.browseWatchLaterCleared }) { _, w -> com.tmplayer.data.HistoryEdits.clearLater(w) }
        } else {
            historyRemoval.run({ s.browseHistoryCleared }) { st, w -> com.tmplayer.data.HistoryEdits.clear(st, w) }
        }
        leaveSelecting()
    }
    // Clear history and Clear Watch later are asked first on a phone too (HX59): a wrong press on
    // a clear-all must not be the only guard. Undo still follows the answer.
    val historyCards = com.tmplayer.data.ClearAllConfirm.historyCards(continuing, watchedHistory)
    val askClearHistory = com.tmplayer.ui.components.rememberClearAllConfirm(
        // The cards both lists show, copies of one video folded into one.
        count = historyCards,
        title = s.browseClearHistoryTitle,
        message = s.browseClearHistoryMessage(historyCards),
        detail = s.browseClearHistoryDetail,
        onClear = clearShown,
    )
    val askClearLater = com.tmplayer.ui.components.rememberClearAllConfirm(
        count = watchLater.size,
        title = s.browseClearWatchLaterTitle,
        message = s.browseClearWatchLaterMessage(watchLater.size),
        detail = s.browseClearWatchLaterDetail,
        onClear = clearShown,
    )
    val askClear: () -> Unit = {
        if (historyTab == HistoryTab.WatchLater) askClearLater() else askClearHistory()
    }
    val askRemoveTicked: () -> Unit = {
        if (tickedShown.isNotEmpty()) {
            if (touchHere) removeTicked() else marks.confirmRemoveTicked = true
        }
    }
    val removeContinue: (ResumeRecord) -> Unit = { record ->
        historyRemoval.run({ s.browseRemovedFromHistory(it) }) { st, w -> com.tmplayer.data.HistoryEdits.removeContinueCards(st, w, listOf(record)) }
    }
    val removeWatched: (WatchedRecord) -> Unit = { record ->
        historyRemoval.run({ s.browseRemovedFromHistory(it) }) { st, w -> com.tmplayer.data.HistoryEdits.removeWatchedCards(st, w, listOf(record)) }
    }
    val removeLater: (WatchLaterRecord) -> Unit = { record ->
        historyRemoval.run({ s.browseRemovedFromWatchLater(it) }) { _, w -> com.tmplayer.data.HistoryEdits.removeLater(w, listOf(record.id), 1) }
    }

    return HistoryPage(
        marks = marks,
        sort = historySort,
        continuing = continuing,
        laterShown = laterShown,
        watchedShown = watchedShown,
        shownKeys = shownKeys,
        tickedShown = tickedShown,
        leaveSelecting = leaveSelecting,
        startSelecting = startSelecting,
        tick = tick,
        removeTicked = removeTicked,
        askClear = askClear,
        askRemoveTicked = askRemoveTicked,
        removeContinue = removeContinue,
        removeWatched = removeWatched,
        removeLater = removeLater,
    )
}

/** History's select mode and the question it asks, kept as long as the screen. */
private class HistoryMarks {
    var selecting by mutableStateOf(false)
    var ticked by mutableStateOf<Set<String>>(emptySet())
    var confirmRemoveTicked by mutableStateOf(false)

    /** Counts the times a remote left select mode, to put it back on the list's first card. */
    var listRefocus by mutableStateOf(0)
}

/** What [rememberHistoryPage] built this time. Equal when nothing changed, so what captures it keeps still. */
@androidx.compose.runtime.Immutable
private data class HistoryPage(
    val marks: HistoryMarks,
    val sort: ChatSort,
    val continuing: List<ResumeRecord>,
    val laterShown: List<WatchLaterRecord>,
    val watchedShown: List<WatchedRecord>,
    val shownKeys: Set<String>,
    val tickedShown: Set<String>,
    val leaveSelecting: () -> Unit,
    val startSelecting: (String?) -> Unit,
    val tick: (String) -> Unit,
    val removeTicked: () -> Unit,
    val askClear: () -> Unit,
    val askRemoveTicked: () -> Unit,
    val removeContinue: (ResumeRecord) -> Unit,
    val removeWatched: (WatchedRecord) -> Unit,
    val removeLater: (WatchLaterRecord) -> Unit,
)

/**
 * One button in the pill of a page's own buttons over the floating bar: [FloatingBarIcon], in
 * the pill's ink (an [IconButton] here took the theme's content colour, black on the dark pill),
 * sinking under the finger.
 */
@Composable
private fun RowScope.BarIcon(label: String, icon: ImageVector, onClick: () -> Unit) {
    com.tmplayer.ui.components.FloatingBarIcon(icon, label, onClick)
}

/** The three dots, and everything that should take two taps rather than one. */
@Composable
internal fun RowScope.BarOverflow(items: List<Pair<String, () -> Unit>>) {
    val s = LocalStrings.current
    var open by remember { mutableStateOf(false) }
    com.tmplayer.ui.components.FloatingBarIcon(TmIcons.MoreVert, s.commonMoreOptions, { open = true })
    TmDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        items.forEach { (label, action) ->
            DropdownMenuItem(
                text = { M3Text(label) },
                onClick = { open = false; action() },
            )
        }
    }
}

// ---- continue watching -----------------------------------------------------------------------

/**
 * What a card in either list of videos shows: Continue watching and Previously watched draw the
 * same card, and differ only in the line under the title and how full the bar is.
 */
private class VideoCardText(
    val key: String,
    val title: String,
    /** The line under the title on a tile, and the start of it on a row. */
    val detail: String,
    val chatTitle: String,
    /** The chat the video is in, which picks the colours of its generated cover. */
    val chatId: Long,
    val fraction: Float,
    /** The video as the record keeps it, with no picture: what the card shows until Telegram answers. */
    val item: MediaItem,
)

private fun ResumeRecord.cardText() = VideoCardText(
    key = "${chatId}_$messageId",
    // The release name cleaned, as on every other tile; the stored record is left as it is.
    title = SeriesShelf.tileTitle(toMediaItem()),
    detail = buildString {
        append(L.messages.formatter.clock(positionMs))
        if (remainingMs > 0) {
            append(DOT_SEPARATOR)
            append(L.browseTimeLeft(L.messages.formatter.clock(remainingMs)))
        }
    },
    chatTitle = chatTitle,
    chatId = chatId,
    fraction = fraction,
    item = toMediaItem(),
)

/** A finished video: when it was finished, and a full bar, which is what "watched" looks like. */
private fun WatchedRecord.cardText(now: Long) = VideoCardText(
    key = key,
    title = SeriesShelf.tileTitle(toMediaItem()),
    detail = WatchedWhen.phrase(watchedAt, now),
    chatTitle = chatTitle,
    chatId = chatId,
    fraction = 1f,
    item = toMediaItem(),
)

/**
 * The same card under a day heading: the line does not say again what the heading says, so
 * "Watched yesterday" goes under Yesterday and "Watched today" under Today, and the card keeps
 * only what adds to it ("Watched 5 minutes ago", "Watched on 27 Sep").
 */
private fun WatchedRecord.cardText(now: Long, day: DayGroup): VideoCardText {
    val card = cardText(now)
    val repeats = when (day) {
        DayGroup.Yesterday -> true
        DayGroup.Today -> card.detail == L.watchedTodayPhrase
        DayGroup.Earlier -> false
    }
    return if (repeats) VideoCardText(card.key, card.title, "", card.chatTitle, card.chatId, card.fraction, card.item) else card
}

/** A day heading over History's Continue watching and Watched lists. */
@Composable
private fun DayHeading(day: DayGroup) {
    val s = LocalStrings.current
    Text(
        dayWord(day, s),
        style = MaterialTheme.typography.titleSmall,
        color = Tone.muted,
        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
    )
}

/** A day heading's word: Today, Yesterday, Earlier. */
private fun dayWord(day: DayGroup, s: com.tmplayer.i18n.Messages): String = when (day) {
    DayGroup.Today -> s.watchedToday
    DayGroup.Yesterday -> s.watchedYesterday
    DayGroup.Earlier -> s.watchedEarlier
}

/**
 * A video saved for later: how long it is and how big, and no bar until it is started. A show
 * saved whole (HX20) is named as the show and says so.
 */
private fun WatchLaterRecord.cardText() = VideoCardText(
    key = id,
    title = if (isShow) title else SeriesShelf.tileTitle(toMediaItem()),
    detail = if (isShow) {
        L.messages.seriesShowLabel
    } else {
        listOfNotNull(
            durationSec.takeIf { it > 0 }?.let { L.messages.formatter.duration(it.toLong()) },
            sizeBytes.takeIf { it > 0 }?.let { L.messages.formatter.size(it) },
        ).joinToString(DOT_SEPARATOR)
    },
    chatTitle = chatTitle,
    chatId = chatId,
    fraction = 0f,
    item = toMediaItem(),
)

@Composable
private fun <T : Any> ContinueSection(
    records: List<T>,
    text: (T) -> VideoCardText,
    insets: BrowseInsets,
    /** Only a remote needs somewhere to stand; on a phone a stolen focus only opens the keyboard. */
    autoFocus: Boolean,
    onResume: (T) -> Unit,
    onHold: (T) -> Unit,
    /** Asked before [autoFocus] acts: false while the chips over the list hold the focus. */
    mayTakeFocus: () -> Boolean = { true },
    /**
     * When each record was played or finished, for Today, Yesterday and Earlier headings over the
     * list. Null for a list with no such time (Watch later). See [DayGroup.headings].
     */
    dayOf: ((T) -> Long)? = null,
    /** The card under a day heading, which need not repeat the heading's word. */
    dayText: ((T, DayGroup) -> VideoCardText)? = null,
    /** Listed A to Z: the fast scroller's bubble gives the letter rather than the day. */
    byName: Boolean = false,
    /** A video's page is up over the list: once it closes, the remote goes back to its card. */
    pageOpen: Boolean = false,
    /**
     * The keys ([VideoCardText.key]) of the cards ticked while History is in select mode, or null
     * outside it. In it a press, a tap or OK, ticks the card instead of opening it.
     */
    ticked: Set<String>? = null,
    onTick: (T) -> Unit = {},
    /** Raised to put the remote back on the first card, as when select mode ends. */
    refocusSignal: Int = 0,
) {
    val first = remember { FocusRequester() }
    // The card a page was opened from, which the remote goes back to when the page closes.
    val tileReturn = rememberTileReturn()
    val pageTiles = com.tmplayer.ui.components.rememberPageTiles()
    val now = remember(records) { System.currentTimeMillis() }
    val days = remember(records, dayOf != null) { dayOf?.let { DayGroup.headings(records, it, now) } }
    val sections: List<Pair<DayGroup?, List<T>>> = days ?: listOf(null to records)
    fun cardOf(record: T, day: DayGroup?): VideoCardText =
        if (day != null && dayText != null) dayText(record, day) else text(record)
    // The card a hold menu was opened on, and where it stood: when the menu removes it (Forget,
    // Mark unwatched, Remove from Watch later) the remote moves to the card that took its place,
    // rather than being left on nothing.
    var held by remember { mutableStateOf<Pair<String, Int>?>(null) }
    val refocus = remember { FocusRequester() }
    val heldGone = held?.let { (key, _) -> records.none { text(it).key == key } } == true
    val standIn: T? = held?.takeIf { heldGone }?.let { records.getOrNull(minOf(it.second, records.lastIndex)) }
    val holdThis: (T) -> Unit = { record ->
        if (ticked != null) {
            onTick(record)
        } else {
            held = text(record).key to records.indexOf(record)
            tileReturn.open(text(record).key)
            onHold(record)
        }
    }
    val resumeThis: (T) -> Unit = { record ->
        if (ticked != null) {
            onTick(record)
        } else {
            tileReturn.open(text(record).key, records.indexOf(record))
            onResume(record)
        }
    }
    // Only the first card asks for focus.
    fun focusOf(record: T): Modifier {
        val base = if (record === records.firstOrNull()) Modifier.focusRequester(first) else Modifier
        return if (record === standIn) base.focusRequester(refocus) else base
    }

    // The same start inset the chat list uses, so the cards line up under their heading instead of
    // butting against the rail.
    val bleed = if (isTouch()) 0.dp else LIST_ROW_PAD
    // Beside a rail History's pill (lists, Select, Clear) stands over the rows' end corner.
    val pillRoom = if (LocalTouchRail.current && ticked == null) railActionsRoom(buttons = 3) else 0.dp
    val listState = com.tmplayer.ui.components.rememberAheadListState(column = true)
    // The remote's hint on a row (WP-14): the tip names Menu and a held OK, at most once a visit.
    val tileHint = rememberTileOptionsHint()
    val hintSlot = remember { com.tmplayer.ui.components.HintSlot() }
    // A television says the hint at the foot, and the list's end keeps its room only while the hint is due.
    val tileStrip = remember { com.tmplayer.ui.components.TileStrip() }
    val hints = tileHint?.settings?.hintState?.collectAsStateWithLifecycle(initialValue = null)?.value
    val hintDue = !isTouch() && (
        tileStrip.hint != null ||
            com.tmplayer.ui.components.hintAllowed(hints, com.tmplayer.data.HintIds.TILE_OPTIONS, com.tmplayer.ui.components.TILE_OPTIONS_HINT_SHOWS)
        )
    val footRoom = if (hintDue) tvFootRoom() else 0.dp
    val padding = PaddingValues(
        start = (insets.start - bleed).coerceAtLeast(0.dp),
        end = maxOf(insets.end - bleed, pillRoom, 0.dp),
        // Room above the first row for a focused tile to grow into; nothing on a phone.
        top = if (isTouch()) 0.dp else Tv.FocusClearance,
        // The list runs to the screen's foot; its end alone stays clear of the foot strip.
        bottom = maxOf(insets.bottom, footRoom),
    )
    androidx.compose.runtime.CompositionLocalProvider(
        com.tmplayer.ui.components.LocalTileOptionsHint provides tileHint,
        com.tmplayer.ui.components.LocalHintSlot provides hintSlot,
        com.tmplayer.ui.components.LocalTileStrip provides tileStrip.takeIf { !isTouch() },
    ) {
    Box(Modifier.fillMaxSize()) {
            // The rows of a chat's list, poster, type and spacing alike: History's list is the same
            // kind of list, and a card around each row here made it the one list that was boxed.
            ClearOfFootStrip(footRoom, { listState.layoutInfo.viewportSize.height }) {
                StepList(listState) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.glideJumps(horizontal = false).keepTopInSight(listState, enabled = !isTouch(), footRoom = footRoom).pageKeys(listState, pageTiles),
                        verticalArrangement = Arrangement.spacedBy(if (isTouch()) 2.dp else 4.dp),
                        contentPadding = padding,
                    ) {
                        sections.forEach { (day, members) ->
                        if (day != null) item(key = "day-$day") { Box(Modifier.padding(start = bleed)) { DayHeading(day) } }
                        items(members, key = { text(it).key }) { record ->
                            val card = cardOf(record, day)
                            TickedCard(ticked?.let { card.key in it }, row = true) {
                                VideoListRow(
                                    item = card.item,
                                    title = card.title,
                                    detail = card.detail,
                                    chatTitle = card.chatTitle,
                                    fraction = card.fraction,
                                    finished = card.fraction >= 1f,
                                    onClick = { resumeThis(record) },
                                    onHold = { holdThis(record) },
                                    // More is the hold menu; while ticking, the tick has that corner.
                                    onMore = if (ticked == null) ({ holdThis(record) }) else null,
                                    modifier = focusOf(record).pageTile(pageTiles, text(record).key).returnTile(tileReturn, text(record).key),
                                )
                            }
                        }
                        }
                    }
                }
            }

        ScrollToTop(listState)
        // The hold to scroll handle: its bubble says the letter A to Z, else the day.
        val s = LocalStrings.current
        val labels = remember(sections, byName) {
            buildMap<Any, String> {
                sections.forEach { (day, members) ->
                    members.forEach { record ->
                        val said = if (byName) ScrollLabels.letter(text(record).title) else day?.let { dayWord(it, s) }
                        if (said != null) put(text(record).key, said)
                    }
                }
            }
        }
        val scrollLabel: (Any) -> String? = { labels[it] }
        FastScroller(listState, label = scrollLabel)
        if (!isTouch()) {
            TvFootStrip(
                name = { null },
                hint = { tileStrip.hint },
                modifier = Modifier.align(Alignment.BottomCenter),
                ground = Tone.background,
            )
        }
    }
    }

    // This is the landing tab for anyone with a video on the go, and the remote has nowhere to go
    // until something holds focus.
    LaunchedEffect(records.firstOrNull()?.let { text(it).key }, autoFocus) {
        if (autoFocus && mayTakeFocus()) { val _ = runCatching { first.requestFocus() } }
    }
    // Select mode over: the bar the remote stood on is gone, so it goes back to the list, at the
    // top, where the first card is drawn.
    LaunchedEffect(refocusSignal) {
        if (refocusSignal == 0 || !autoFocus) return@LaunchedEffect
        androidx.compose.runtime.withFrameNanos { }
        val _ = runCatchingInterruptible { listState.scrollToItem(0) }
        androidx.compose.runtime.withFrameNanos { }
        val _ = runCatching { first.requestFocus() }
    }
    // Back from a video's page, the remote lands on the card it was opened from, scrolled back
    // to where the list went while the page was up. Its lazy index counts the day headings.
    ReturnToTile(
        tileReturn,
        pageOpen,
        ready = records.isNotEmpty(),
        // A video gone meanwhile (deleted, forgotten): the card now at its place, or the last one.
        nearest = { at -> if (at < 0) null else records.getOrNull(at.coerceAtMost(records.lastIndex))?.let { text(it).key } },
    ) { key ->
        var index = 0
        var found = -1
        for ((day, members) in sections) {
            if (day != null) index++
            val at = members.indexOfFirst { text(it).key == key }
            if (at >= 0) {
                found = index + at
                break
            }
            index += members.size
        }
        if (found < 0) return@ReturnToTile false
        listState.scrollToItem(found)
        true
    }
    LaunchedEffect(standIn?.let { text(it).key }, heldGone) {
        if (!heldGone) return@LaunchedEffect
        if (autoFocus && standIn != null) {
            androidx.compose.runtime.withFrameNanos { }
            val _ = runCatching { refocus.requestFocus() }
        }
        held = null
    }
}

/**
 * History's select mode bar, in place of its chips: how many are ticked, Select all (or none once
 * all are), Remove (n) and Done. On a television Up from the first row reaches it.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun HistorySelectionBar(
    count: Int,
    all: Boolean,
    insets: BrowseInsets,
    removeLabel: String,
    onSelectAll: () -> Unit,
    onSelectNone: () -> Unit,
    onRemove: () -> Unit,
    onDone: () -> Unit,
    /** The one ticked video's menu, behind the dots; null with none or several ticked. */
    onMore: (() -> Unit)? = null,
) {
    val s = LocalStrings.current
    val label = s.browseSelectedCount(count)
    if (isTouch()) {
        // As the chat grid's bar: words only where there is room for them beside the count.
        val iconsOnly = rememberLargeFont() || androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600
        Row(
            Modifier.fillMaxWidth().padding(start = insets.start, end = insets.end, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            com.tmplayer.ui.components.IconTip(s.commonDone, side = com.tmplayer.ui.components.TipSide.Below) {
                PressIconButton(onClick = onDone) { M3Icon(TmIcons.Close, contentDescription = s.commonDone) }
            }
            // The actions drop under the count where the two do not fit side by side, so it is never cut.
            androidx.compose.foundation.layout.FlowRow(Modifier.weight(1f)) {
                M3Text(
                    label,
                    style = M3MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    if (iconsOnly) {
                        val toggleLabel = if (all) s.browseSelectNone else s.browseSelectAll
                        com.tmplayer.ui.components.IconTip(toggleLabel, side = com.tmplayer.ui.components.TipSide.Below) {
                            PressIconButton(onClick = if (all) onSelectNone else onSelectAll) { M3Icon(TmIcons.Check, contentDescription = toggleLabel) }
                        }
                        com.tmplayer.ui.components.IconTip(removeLabel, side = com.tmplayer.ui.components.TipSide.Below) {
                            PressIconButton(onClick = onRemove, enabled = count > 0) { M3Icon(TmIcons.Delete, contentDescription = removeLabel) }
                        }
                    } else {
                        androidx.compose.material3.TextButton(onClick = if (all) onSelectNone else onSelectAll) {
                            M3Text(if (all) s.browseSelectNone else s.browseSelectAll, maxLines = 1)
                        }
                        PressButton(
                            onClick = onRemove,
                            enabled = count > 0,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            M3Icon(TmIcons.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            M3Text(removeLabel, maxLines = 1)
                        }
                    }
                    if (onMore != null) SelectionDots(onMore)
                }
            }
        }
        return
    }

    Row(
        Modifier.fillMaxWidth().padding(start = insets.start, end = insets.end, top = 4.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.headlineSmall, color = Tone.text, modifier = Modifier.weight(1f))
        HeaderAction(label = if (all) s.browseSelectNone else s.browseSelectAll, icon = TmIcons.Check, onClick = if (all) onSelectNone else onSelectAll)
        HeaderAction(label = removeLabel, icon = TmIcons.Delete, onClick = onRemove)
        HeaderAction(label = s.commonDone, icon = TmIcons.Close, onClick = onDone)
    }
}

/**
 * Artwork for a History card (Continue watching, Watch later, Watched), with a play mark on it.
 *
 * Home's art: a record keeps no picture, so the card asks Telegram for its video once
 * ([rememberRecordItem]) and wears its thumbnail, under the show's or the film's own picture
 * where online pictures are on. The generated cover, drawn from the title and the chat alone,
 * stands in until then and for good when there is no thumbnail, so the card never waits on the
 * network and still works offline. Both are dark enough in either theme for the progress line.
 *
 * [modifier] carries the size, because the row wants a thumbnail and the tile wants the whole
 * width of its column. [badge] follows it: a 34 dp disc that reads as a play button over a 96 dp
 * thumbnail is a speck over art three times that wide.
 */
@Composable
private fun ContinueArt(text: VideoCardText, modifier: Modifier = Modifier, badge: Dp) {
    val cover = remember(text.chatId, text.title) { CoverArt.of(text.chatId, text.title) }
    val item = rememberRecordItem(text.item.chatId, text.item.messageId, text.item)
    Box(modifier.clip(RoundedCornerShape(Corner.Small)), contentAlignment = Alignment.Center) {
        CompositionLocalProvider(LocalOnlineArt provides true) {
            com.tmplayer.ui.components.SensitiveShield(item) {
                OnlineArt(item, Modifier.fillMaxSize()) {
                    MediaArt(item.miniThumbnail, item.thumbnailFileId, Modifier.fillMaxSize()) {
                        // No title on the cover: the card prints it beside or under the art already.
                        GeneratedCover(cover, Modifier.fillMaxSize(), compact = true, showTitle = false)
                    }
                }
            }
        }
        Icon(
            imageVector = TmIcons.PlaySolid,
            contentDescription = null,
            tint = Tone.onArt,
            modifier = Modifier.size(badge * 0.88f),
        )
    }
}



// ---- the television's top bar ----------------------------------------------------------------

/**
 * Back from Downloads, or a tab picked on its top bar: the remote goes to the browser's bar, on the
 * page's own item. Back from Settings ([Profile]): onto the account's picture, whose menu opened it.
 * Back from Choose chats ([ChooseChats]): onto the bar's button that opened it.
 */
enum class RailReturn { Downloads, Settings, Profile, ChooseChats }

/** How many frames, about a second and a half at 60 Hz, the top bar holds focus on its item. */
private const val RETURN_HOLD_FRAMES = 90

/**
 * The signed in account's picture, first on the television's top bar. In this order: Telegram's
 * picture once it is there; else the profile's saved photo; else the first letter of the name on
 * the profile's own colour (never an empty disc while the account loads, WP-01); and only when no
 * name is known at all, the person glyph.
 */
@Composable
internal fun AccountPicture(account: Account?, profile: com.tmplayer.data.Profile?, size: androidx.compose.ui.unit.Dp = Avatar.Compact) {
    val name = account?.name?.takeIf { it.isNotBlank() } ?: profile?.shownName?.takeIf { it.isNotBlank() }
    val saved = profile?.photo
    Box(Modifier.size(size).clip(CircleShape).background(Tone.surfaceHigh), contentAlignment = Alignment.Center) {
        val telegram = account != null && (account.photoFileId > 0 || account.miniThumbnail?.isNotEmpty() == true)
        when {
            // Telegram's own picture; its stand-in (before it decodes, or if it never arrives) is
            // the saved photo or the letter.
            telegram && account != null -> com.tmplayer.ui.components.MediaArt(
                miniThumbnail = account.miniThumbnail,
                thumbnailFileId = account.photoFileId,
                modifier = Modifier.fillMaxSize().clip(CircleShape),
                fallback = { SavedOrLetter(name.orEmpty(), saved, size) },
            )
            name != null -> SavedOrLetter(name, saved, size)
            else -> Icon(TmIcons.Account, contentDescription = null, tint = Tone.muted, modifier = Modifier.size(size * 0.6f))
        }
    }
}

/**
 * The profile's saved photo, else the first letter of [name] on the colour its name hashes to, at
 * the bar's 40 dp, also when the saved file is gone. The letter is 22 sp: the picker's own letter
 * scales with its disc and is about 12 sp here, and the old headline size touched the disc's edge
 * (U-TV-05). It is drawn, not a text node, so a screen reader never reads it after the name.
 */
@Composable
private fun SavedOrLetter(name: String, saved: String?, size: androidx.compose.ui.unit.Dp) {
    com.tmplayer.ui.lock.ProfileAvatar(name, saved, size, letterSize = 22.sp * (size.value / Avatar.Compact.value))
}

// ---- content ---------------------------------------------------------------------------------

/**
 * A chip beside a heading, for the action that applies to the whole list under it.
 *
 * Sized and coloured like the rows below it rather than like a button, so it reads as part of the
 * heading and not as the first item of the list.
 *
 * [label] is always given, even where [showLabel] hides it: it is what a screen reader announces,
 * and an icon with no name is a button nobody can identify.
 */
@Composable
internal fun HeaderAction(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    showLabel: Boolean = true,
) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val background = if (focused) Tone.focusFill else Tone.surface
    val foreground = if (focused) Tone.onFocusFill else Tone.text

    // A wordless chip says its name under it while the remote is on it, as the rail's icons do.
    Box {
        if (!showLabel && !isTouch()) com.tmplayer.ui.components.FocusTip(focused, label)
        Row(
            Modifier
                .pressScale(interactions, Micro.PillPressScale)
                .clip(CircleShape)
                .fadingFill(background, CircleShape)
                .focusRing(focused, CircleShape)
                .clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onClick)
                // Even padding with no words, so a wordless chip comes out round rather than wide.
                .padding(horizontal = if (showLabel) 18.dp else 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            // Named once: by the words beside it, or by itself when it stands alone.
            Icon(icon, contentDescription = if (showLabel) null else label, tint = foreground, modifier = Modifier.size(20.dp))
            if (showLabel) {
                Spacer(Modifier.width(8.dp))
                Text(label, style = MaterialTheme.typography.bodyLarge, color = foreground, maxLines = 1)
            }
        }
    }
}


@Composable
private fun SearchRow(
    query: String,
    /** What the field says it searches: chats, or on the Chats page chats and videos (CH-1). */
    placeholder: String,
    insets: BrowseInsets,
    onQuery: (String) -> Unit,
    /** The page's own buttons at the end of the line, where the bar has taken the heading's place. */
    actions: (@Composable () -> Unit)? = null,
    /** Whether the remote is anywhere on this line (the field, the mic, Clear or a page button). */
    onFocusChange: (Boolean) -> Unit = {},
) {
    val s = LocalStrings.current
    // On Fire TV the voice button opens the keyboard, which the remote's mic dictates into.
    var keyboardRequests by remember { mutableStateOf(0) }
    val startVoice = rememberVoiceSearch(
        s.browseVoicePromptChat,
        onKeyboard = { keyboardRequests++ },
        onResult = onQuery,
    )
    val searchField = remember { FocusRequester() }
    Row(
        Modifier.fillMaxWidth().onFocusChanged { onFocusChange(it.hasFocus) }.padding(start = insets.start, end = insets.end),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TvSearchField(
            value = query,
            onValueChange = onQuery,
            placeholder = placeholder,
            modifier = Modifier.weight(1f).focusRequester(searchField),
            editRequests = keyboardRequests,
        )
        if (startVoice != null) {
            // A microphone on its own says it, and leaves the room to the search field.
            PillButton(label = s.browseVoiceSearch, icon = TmIcons.Mic, showLabel = false, onClick = startVoice)
        }
        if (query.isNotBlank()) {
            // Clearing the query removes this pill, and a control that deletes itself while
            // focused takes the focus with it, leaving the D-pad nowhere to go. Move focus to the
            // search field first, which is where the viewer wants to be next anyway.
            val scope = rememberCoroutineScope()
            PillButton(s.commonClear, TmIcons.Close) {
                val _ = runCatching { searchField.requestFocus() }
                onQuery("")
                // Again once the pill has left the composition (D2): the first request can land
                // on a focus that is dropped with it.
                scope.launch {
                    withFrameNanos { }
                    withFrameNanos { }
                    val _ = runCatching { searchField.requestFocus() }
                }
            }
        }
        if (actions != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { actions() }
        }
    }
}

internal const val SORT_CHIP = "sort"
internal const val FILTER_CHIP = "filter"

/** How wide the fade is at a chip row's scrolled ends on a television. */
private val CHIP_EDGE_FADE = 40.dp

/**
 * Fades this sideways scroller out over [fade] at the start while it is scrolled from its start,
 * and at the end while there is more past it, so a chip half out of view reads as going on rather
 * than as cut off. Nothing changes on a row that fits.
 */
internal fun Modifier.fadeScrolledEdges(scroll: androidx.compose.foundation.ScrollState, fade: Dp): Modifier =
    graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val width = fade.toPx().coerceAtMost(size.width / 2)
            val rtl = layoutDirection == LayoutDirection.Rtl
            val atStart = scroll.value > 0
            val atEnd = scroll.value < scroll.maxValue
            // Left and right on screen, which in a right-to-left row are the end and the start.
            val left = if (rtl) atEnd else atStart
            val right = if (rtl) atStart else atEnd
            if (left) {
                drawRect(
                    androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = 0f, endX = width),
                    size = androidx.compose.ui.geometry.Size(width, size.height),
                    blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                )
            }
            if (right) {
                drawRect(
                    androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - width, endX = size.width),
                    topLeft = androidx.compose.ui.geometry.Offset(size.width - width, 0f),
                    size = androidx.compose.ui.geometry.Size(width, size.height),
                    blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                )
            }
        }

/** One choice of an [OrderChips] row. */
internal class OrderChip(val key: String, val label: String, val icon: ImageVector, val selected: Boolean, val onClick: () -> Unit)

/**
 * A short row of chips that pick one order (the Downloads page's Newest, Name, Largest), drawn as
 * the chips over Chats and History are on each device: Material filter chips on a phone, the
 * rail's pills under a remote, where Left and Right walk them and OK picks.
 */
@Composable
internal fun OrderChips(chips: List<OrderChip>, description: String, modifier: Modifier = Modifier) {
    val touch = isTouch()
    Row(
        modifier
            .fillMaxWidth()
            .semantics { contentDescription = description }
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(if (touch) 8.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        chips.forEach { chip ->
            key(chip.key) {
                if (touch) {
                    TouchFilterChip(chip.label, chip.icon, chip.selected, onClick = chip.onClick)
                } else {
                    TvChip(ChipSpec(chip.key, chip.label, chip.icon, chip.selected, onClick = chip.onClick))
                }
            }
        }
    }
}

/**
 * One chip over Chats or History: a filter, a tab, or the sort toggle (which is never "selected",
 * since it shows the order in use rather than one of several to pick).
 */
@androidx.compose.runtime.Immutable
internal class ChipSpec(
    val key: String,
    val label: String,
    val icon: ImageVector,
    val selected: Boolean,
    /** What a screen reader says instead of [label], when the label alone is unclear. */
    val description: String? = null,
    /** A Telegram folder's mark, drawn in [icon]'s place. */
    val mark: com.tmplayer.data.FolderMark? = null,
    /** A phone draws it as a round chip with the icon alone; [description] then says what it is. */
    val iconOnly: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * The chips over Chats (the order, then All, Unread, Channels, Groups, People and Archived) and
 * over History (Continue and Watched). The choices themselves are the shared ones in :ui
 * ([ChatFilter], [ChatSort], [HistoryTab]), so the desktop offers the same chips.
 *
 * A phone gets Material filter chips that scroll sideways. A television gets 48 dp pills in the
 * rail's colours: Left and Right walk them, OK picks one, Down goes into the list and Up from the
 * list's first row comes back here.
 */
@Composable
internal fun ChipRow(
    chips: List<ChipSpec>,
    insets: BrowseInsets,
    onFocus: (Boolean) -> Unit,
    /** Changes when the chips were put back to their defaults ([ChatPageVisit.expiries]). */
    resets: Int = 0,
) {
    val touch = isTouch()
    // Coming up from the list lands on the chip in use (or the last one the remote was on), not on
    // whichever chip happens to sit nearest the row the focus left.
    val chosen = remember { FocusRequester() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scroll = rememberScrollState()
    // A remote on a chip when the defaults come back follows the lit one. Read while composing,
    // before the chip it stands on is made anew ([ChipRowItems]).
    var focused by remember { mutableStateOf(false) }
    val resetsAtFirst = remember { resets }
    val wasFocused = remember(resets) { focused }
    LaunchedEffect(resets) {
        if (touch || resets == resetsAtFirst || !wasFocused) return@LaunchedEffect
        withFrameNanos { }
        val _ = runCatching { chosen.requestFocus() }
    }
    val rowModifier = Modifier
        .fillMaxWidth()
        .onFocusChanged {
            focused = it.hasFocus
            onFocus(it.hasFocus)
        }
        .then(if (touch || chips.none { it.selected }) Modifier else Modifier.focusRestorer(chosen))
        // On a television a chip scrolled past the start used to stop dead at the rail's edge,
        // cut in half; the row fades out at whichever end has more chips past it instead.
        .then(if (touch) Modifier else Modifier.fadeScrolledEdges(scroll, CHIP_EDGE_FADE))
        .horizontalScroll(scroll)
        .padding(
            start = insets.start,
            end = insets.end,
            top = if (touch) 4.dp else 8.dp,
            bottom = if (touch) 8.dp else 20.dp,
        )
    // On a phone one pill slides from chip to chip behind the row (ChipSlider); a television's
    // chips keep their own fills, which its focus colours replace.
    if (touch) {
        ChipSliderBox(rowModifier) { ChipRowItems(chips, insets, chosen, touch, rtl, Modifier, scroll) }
    } else {
        ChipRowItems(chips, insets, chosen, touch, rtl, rowModifier, scroll, resets)
    }
}

@Composable
private fun ChipRowItems(
    chips: List<ChipSpec>,
    insets: BrowseInsets,
    chosen: FocusRequester,
    touch: Boolean,
    rtl: Boolean,
    modifier: Modifier,
    scroll: androidx.compose.foundation.ScrollState,
    /** A television's chips are made anew when this changes, so the row forgets the one it was on. */
    resets: Int = 0,
) {
    // A chip taken away under the remote (a folder deleted in Telegram) hands the focus to the
    // chip in use rather than to nowhere, where the next key press would start from the top.
    var focusedKey by remember { mutableStateOf<String?>(null) }
    val keys = chips.map { it.key }
    val keysNow by rememberUpdatedState(keys)
    LaunchedEffect(keys) {
        if (focusedKey == null || focusedKey in keys) return@LaunchedEffect
        focusedKey = null
        if (!touch) runCatching { chosen.requestFocus() }
    }
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(if (touch) 8.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        chips.forEach { chip ->
            key(chip.key, resets) {
                // The chosen chip scrolls into view, so a choice remembered from last time is
                // never hidden past the edge of a narrow screen.
                // The margin keeps a gap between it and the edge rather than parking it there.
                val view = remember { BringIntoViewRequester() }
                var size by remember { mutableStateOf(IntSize.Zero) }
                val margin = with(LocalDensity.current) { insets.end.toPx() }
                val onScreen = LocalPageOnScreen.current
                // On a phone, again whenever the chip or the row's room moves under it: back from a
                // folder the chips before it arrive late and pushed it half past the edge.
                var place by remember { mutableIntStateOf(0) }
                if (chip.selected && size != IntSize.Zero && onScreen) {
                    LaunchedEffect(if (touch) listOf(place, size.width, scroll.maxValue, scroll.viewportSize) else Unit) {
                        // Once the row has been laid out, or the request finds nothing to scroll.
                        androidx.compose.runtime.withFrameNanos { }
                        val _ = runCatchingInterruptible { view.bringIntoView(Rect(-margin, 0f, size.width + margin, size.height.toFloat())) }
                    }
                }
                val last = chip === chips.last()
                Box(
                    Modifier
                        .bringIntoViewRequester(view)
                        .onSizeChanged { size = it }
                        .onGloballyPositioned { place = it.positionInParent().x.toInt() }
                        .onFocusChanged { state ->
                            // Kept when the chip itself went (keysNow no longer has it), so the effect above moves the focus on.
                            if (state.hasFocus) focusedKey = chip.key else if (focusedKey == chip.key && chip.key in keysNow) focusedKey = null
                        }
                        .then(if (chip.selected) Modifier.focusRequester(chosen) else Modifier)
                        // The row stops at its end (Right, or Left in a right-to-left language) rather than
                        // jumping up to the heading.
                        .then(
                            when {
                                !last || touch -> Modifier
                                rtl -> Modifier.focusProperties { left = FocusRequester.Cancel }
                                else -> Modifier.focusProperties { right = FocusRequester.Cancel }
                            },
                        ),
                ) {
                    if (touch) TouchChip(chip) else TvChip(chip)
                }
            }
            // The order is a different kind of control from the filters after it, so a hairline
            // sets it apart rather than letting it read as one more filter.
            // With the filters folded into one chip there is no run of them to set apart.
            if (chip.key == SORT_CHIP && chips.none { it.key == FILTER_CHIP }) {
                Box(Modifier.width(1.dp).height(24.dp).background(Tone.outline))
            }
        }
    }
}

@Composable
private fun TouchChip(chip: ChipSpec) {
    TouchFilterChip(chip.label, chip.icon, chip.selected, chip.description, chip.mark, chip.iconOnly, chip.onClick)
}

/**
 * One of the phone's chips, as History's tabs and the Chats page's filters draw them: also what
 * Downloads switches its tabs with, so the pages behind the picture look alike.
 */
@Composable
internal fun TouchFilterChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    description: String? = null,
    mark: com.tmplayer.data.FolderMark? = null,
    iconOnly: Boolean = false,
    onClick: () -> Unit,
) {
    // A pick cross-fades the chip into its chosen colours rather than switching them, and the chip
    // gives a little under the finger, as the bar's buttons do.
    // Material's own filter chip colours, which its chip switches between at once. In a row with
    // a sliding pill behind it ([ChipSliderBox]) the pill is the chosen chip's fill.
    val scheme = androidx.compose.material3.MaterialTheme.colorScheme
    val sliding = LocalChipSlider.current != null
    val ink by androidx.compose.animation.animateColorAsState(
        if (selected) Tone.onSelected else scheme.onSurfaceVariant,
        Motion.standard(Motion.Fast),
        label = "chipInk",
    )
    val glyph by androidx.compose.animation.animateColorAsState(
        if (selected) Tone.onSelected else scheme.primary,
        Motion.standard(Motion.Fast),
        label = "chipIcon",
    )
    val toggleTick = com.tmplayer.ui.components.rememberToggleTick()
    com.tmplayer.ui.components.TmFilterChip(
        selected = selected,
        selectedFill = if (sliding) Color.Transparent else Tone.selectedFill,
        // A chip taken is felt; pressing the one already chosen is not news.
        onClick = { if (!selected) toggleTick(true); onClick() },
        label = {
            if (iconOnly) {
                com.tmplayer.ui.components.SelectableIcon(icon, selected = selected, tint = glyph, size = 18.dp)
            } else {
                M3Text(label, maxLines = 1)
            }
        },
        // A pill, like the television's chips and every other chip in the app.
        shape = CircleShape,
        // The chosen chip's glyph fills in with a drop, as the bar's do.
        leadingIcon = when {
            iconOnly -> null
            mark != null -> ({ com.tmplayer.ui.components.FolderMarkTile(mark, 20.dp) })
            else -> ({ com.tmplayer.ui.components.SelectableIcon(icon, selected = selected, tint = glyph, size = 18.dp) })
        },
        colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
            containerColor = Color.Transparent,
            selectedContainerColor = Color.Transparent,
            labelColor = ink,
            selectedLabelColor = ink,
            iconColor = glyph,
            selectedLeadingIconColor = glyph,
        ),
        modifier = Modifier.chipSlot(selected).then(
            description?.let { words -> Modifier.semantics { contentDescription = words } } ?: Modifier,
        ),
    )
}

/**
 * A row of [TouchFilterChip]s that scrolls sideways, spaced and inset as History's tabs are.
 */
@Composable
internal fun TouchChipStrip(content: @Composable RowScope.() -> Unit) {
    ChipSliderBox(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(start = TouchInsets.start, end = TouchInsets.end, top = 4.dp, bottom = 8.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

@Composable
private fun TvChip(chip: ChipSpec) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val background = when {
            focused -> Tone.focusFill
            chip.selected -> Tone.accent.copy(alpha = 0.16f)
            else -> Tone.surfaceHigh
        }
    val foreground = when {
        focused -> Tone.onFocusFill
        chip.selected -> Tone.accent
        else -> Tone.text
    }
    Row(
        Modifier
            .height(48.dp)
            .pressScale(interactions, Micro.PillPressScale)
            .clip(CircleShape)
            .fadingFill(background, CircleShape)
            .semantics {
                selected = chip.selected
                chip.description?.let { contentDescription = it }
            }
            .clickable(interactionSource = interactions, indication = null, role = Role.Tab, onClick = chip.onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (chip.mark != null) {
            com.tmplayer.ui.components.FolderMarkTile(chip.mark, 24.dp)
        } else {
            com.tmplayer.ui.components.SelectableIcon(chip.icon, selected = chip.selected, tint = foreground, size = 22.dp)
        }
        Text(
            chip.label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (chip.selected || focused) FontWeight.SemiBold else FontWeight.Normal,
            color = foreground,
            maxLines = 1,
        )
    }
}

@Composable
internal fun PillButton(
    label: String,
    icon: ImageVector?,
    /** False draws the icon alone; the label is still what a screen reader says. */
    showLabel: Boolean = true,
    onClick: () -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val background = if (focused) Tone.focusFill else Tone.surfaceHigh
    val foreground = if (focused) Tone.onFocusFill else Tone.text

    // An icon on its own says its name under it while the remote is on it.
    Box {
        if (!showLabel && !isTouch()) com.tmplayer.ui.components.FocusTip(focused, label)
        Row(
            Modifier
                .height(48.dp)
                .pressScale(interactions, Micro.PillPressScale)
                .clip(CircleShape)
                .fadingFill(background, CircleShape)
                .clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onClick)
                // An icon on its own gets even padding, so the pill comes out round rather than wide.
                .padding(horizontal = if (showLabel) 18.dp else 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (icon != null) {
                Icon(
                    icon,
                    // A wordless pill still hands its label to the screen reader; a worded one says
                    // it once, through the text.
                    contentDescription = if (showLabel) null else label,
                    tint = foreground,
                    modifier = Modifier.size(22.dp),
                )
            }
            if (showLabel) {
                Text(
                    label,
                    style = MaterialTheme.typography.bodyLarge,
                    color = foreground,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * The chat list's foot while its older chats are read: placeholder rows the shape of a chat's,
 * or why the read failed with Try again.
 */
@Composable
private fun MoreChatsFoot(paging: com.tmplayer.ui.browse.ChatPaging, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    com.tmplayer.ui.components.PageFoot(paging.loading, paging.failure, onRetry, modifier) {
        val shimmer = com.tmplayer.ui.components.rememberShimmer()
        val touch = isTouch()
        Column(modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            repeat(MORE_CHATS_PLACEHOLDERS) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    com.tmplayer.ui.components.SkeletonBox(shimmer, Modifier.size(if (touch) 56.dp else 64.dp), CircleShape)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        com.tmplayer.ui.components.SkeletonBox(shimmer, Modifier.width(160.dp).height(14.dp))
                        com.tmplayer.ui.components.SkeletonBox(shimmer, Modifier.width(96.dp).height(12.dp))
                    }
                }
            }
        }
    }
}

/**
 * The line over the chat list while it is in star mode: what a tap does, and Done to leave. The
 * mode ends by itself on leaving the list, and Back ends it too.
 */
@Composable
internal fun StarModeBar(onDone: () -> Unit, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    Row(
        modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(TmIcons.StarOutline, contentDescription = null, tint = Tone.accent, modifier = Modifier.size(20.dp))
        Text(s.browseStarModeHint, style = MaterialTheme.typography.bodyMedium, color = Tone.muted, modifier = Modifier.weight(1f))
        TextButton(onClick = onDone) { M3Text(s.commonDone) }
    }
}

/** Placeholder rows at the chat list's foot while its older chats are read. */
private const val MORE_CHATS_PLACEHOLDERS = 2

/** The recent chats strip's lazy item key, which a jump to the top can land on. */
private const val STRIP_KEY = "recent-strip"

@Composable
internal fun ChatSection(
    chats: List<ChatSummary>,
    favorites: Set<Long>,
    /** The strip's chats ([JUMP_BACK_IN_COUNT] of them); it shows only over a list longer than that ([jumpBackInShown]). */
    recentChats: List<ChatSummary>,
    insets: BrowseInsets,
    /** Only a remote needs somewhere to stand; on a phone a stolen focus only opens the keyboard. */
    autoFocus: Boolean,
    onOpenChat: (ChatSummary) -> Unit,
    onHold: (ChatSummary) -> Unit,
    launchChatId: Long,
    /** Asked before [autoFocus] acts: false while the chips over the list hold the focus. */
    mayTakeFocus: () -> Boolean = { true },
    /** The search text: a new one lists from the top rather than following the old first key (D2). */
    query: String = "",
    /** The list's order, for the fast scroller's bubble: a letter when listed by name. */
    sort: ChatSort = ChatSort.Recent,
    /** Whether Telegram may hold older chats than were read, and whether they are on their way. */
    paging: com.tmplayer.ui.browse.ChatPaging = com.tmplayer.ui.browse.ChatPaging(),
    /** Reads the next chats, as the list's end comes near. */
    onMoreChats: () -> Unit = {},
    /**
     * The phone's star mode (Raju 4.4, Home's "Choose favourites"): a tap on a chat stars or
     * unstars it ([onStar]) instead of opening it, under a line that says so with a Done
     * ([onStarDone]). A touch screen only: a remote has the hold menu.
     */
    starMode: Boolean = false,
    onStar: (ChatSummary) -> Unit = {},
    onStarDone: () -> Unit = {},
    listState: LazyListState = com.tmplayer.ui.components.rememberAheadListState(column = true),
    /** Full width lines under the last chat: the videos of the Chats search (CH-1). */
    foot: List<FootRow> = emptyList(),
    /** Stands on the first chat or tile; the folder rail moves the remote to it. */
    first: FocusRequester = remember { FocusRequester() },
    /** The television's columns of chats. */
    columns: Int = TV_CHAT_COLUMNS,
) {
    val s = LocalStrings.current
    val rowsAreFullBleed = isTouch()
    val recent = if (jumpBackInShown(chats, recentChats)) recentChats else emptyList()
    val starring = starMode && rowsAreFullBleed
    // Around the strip's tiles, for the television's focus scale. A phone does not grow them.
    val clearance = if (rowsAreFullBleed) 0.dp else Tv.FocusClearance
    // The rows a Page or Channel key, or the first Back from deep in the list, can land on (WP-12).
    val chatContext = androidx.compose.ui.platform.LocalContext.current
    val pageTiles = com.tmplayer.ui.components.rememberPageTiles(
        remember(chatContext) { com.tmplayer.data.SettingsStore(chatContext) },
    )
    // The strip is what a viewer lands on when it is there, because it is the largest thing on the
    // screen; otherwise the first card takes it.
    fun focusOf(chat: ChatSummary, inStrip: Boolean): Modifier = when {
        inStrip -> if (chat === recent.firstOrNull()) Modifier.focusRequester(first) else Modifier
        recent.isNotEmpty() -> Modifier
        chat === chats.firstOrNull() -> Modifier.focusRequester(first)
        else -> Modifier
    }

    // A television lists its chats in two columns (user, 2026-10-27): one row stretched across a
    // 16:9 screen left most of every row empty, as the desktop's wide window did (237dbe2). The
    // remote moves left and right between the columns and up and down within one, by the grid's
    // own focus search, and the grid composes only the rows on screen and the next, so a 3,000
    // chat account costs what a short one does. A phone keeps its one column of full bleed rows.
    val twoColumns = !rowsAreFullBleed
    // The chat this list was left for, read once as the list comes back from it (Back from that
    // chat's videos), so the remote lands on its row again rather than on the first chat.
    val back = remember { if (autoFocus) ChatListReturn.key else null }
    val backFocus = remember { FocusRequester() }
    val backOn = remember { BooleanArray(1) }
    fun backOf(key: Any): Modifier =
        if (back != null && key == back) {
            Modifier.focusRequester(backFocus).onFocusChanged { backOn[0] = it.hasFocus }
        } else {
            Modifier
        }
    val startIndex = if (back != null) ChatListReturn.firstIndex else 0
    val startOffset = if (back != null) ChatListReturn.firstOffset else 0

    val rowsState = com.tmplayer.ui.components.rememberAheadGridState(
        initialFirstVisibleItemIndex = if (twoColumns) startIndex else 0,
        initialFirstVisibleItemScrollOffset = if (twoColumns) startOffset else 0,
    )
    // The grid the remote is in, when it is in one: the television's two columns.
    val shownGrid: LazyGridState? = if (twoColumns) rowsState else null
    // Opening a chat on a television notes which card it was and where the list stood.
    val open: (ChatSummary, Any) -> Unit = { chat, key ->
        if (starring) {
            onStar(chat)
        } else {
            if (autoFocus && shownGrid != null) {
                ChatListReturn.key = key
                ChatListReturn.firstIndex = shownGrid.firstVisibleItemIndex
                ChatListReturn.firstOffset = shownGrid.firstVisibleItemScrollOffset
            }
            onOpenChat(chat)
        }
    }
    // The strip of recent chats is the grid's first line, across both columns.
    val stripLines = if (recent.isNotEmpty()) 1 else 0

    // Telegram's older chats read as the end of the list comes near, a screen ahead.
    val readMore = paging.more && !paging.loading && paging.failure == null
    if (twoColumns) {
        com.tmplayer.ui.components.LoadMoreAhead(rowsState, readMore, onLoadMore = onMoreChats)
    } else {
        com.tmplayer.ui.components.LoadMoreAhead(listState, readMore, onLoadMore = onMoreChats)
    }
    // Chats pressed again on the bar: back to the top of the list.
    ScrollToTopOnReselect(TouchDestination.Chats) { animate ->
        if (twoColumns) rowsState.toTop(animate) else listState.toTop(animate)
    }
    // Changing the sort order starts at the top of the new order rather than following the old
    // top chat's key down into the middle of the alphabet.
    var lastSort by remember { mutableStateOf(sort) }
    LaunchedEffect(sort) {
        if (sort != lastSort) {
            lastSort = sort
            if (twoColumns) rowsState.scrollToItem(0) else listState.scrollToItem(0)
        }
    }
    var lastQuery by remember { mutableStateOf(query) }
    LaunchedEffect(query) {
        if (query != lastQuery) {
            lastQuery = query
            if (twoColumns) rowsState.scrollToItem(0) else listState.scrollToItem(0)
        }
    }
    // The strip of recent chats, over the list on either device.
    val strip: @Composable () -> Unit = {
        // The rows below are full bleed on a phone, but a heading is not a row: with
        // the list's side padding dropped for their sake, this heading has to put it
        // back or it prints hard against the panel edge.
        Column(
            (if (rowsAreFullBleed) {
                Modifier.padding(start = insets.start, end = insets.end)
            } else {
                Modifier
            }).pageTile(pageTiles, STRIP_KEY),
        ) {
            Text(
                s.browseJumpBackIn,
                style = MaterialTheme.typography.titleLarge,
                color = Tone.text,
                modifier = Modifier.padding(bottom = 14.dp),
            )
            StepList { stepState ->
                LazyRow(
                    // Drawn [clearance] past every side and padded back in by as much, so
                    // a focused tile keeps its border and the strip still lines up under its
                    // heading and sits where it did.
                    modifier = Modifier.bleed(clearance),
                    contentPadding = PaddingValues(clearance),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    state = stepState,
                ) {
                    items(recent, key = { "r-${it.id}" }) { chat ->
                        ChatTile(
                            chat = chat,
                            favorite = chat.id in favorites,
                            opensOnLaunch = chat.id == launchChatId,
                            onClick = { open(chat, "r-${chat.id}") },
                            onHold = { onHold(chat) },
                            modifier = focusOf(chat, inStrip = true)
                                .then(backOf("r-${chat.id}"))
                                .width(RECENT_TILE_WIDTH),
                        )
                    }
                }
            }
            Text(
                // Not "All chats": that is the name of a rail tab, and repeating it as
                // a sub-heading inside a different tab reads as if the viewer moved.
                s.browseMoreChats,
                style = MaterialTheme.typography.titleLarge,
                color = Tone.text,
                modifier = Modifier.padding(top = 32.dp, bottom = 4.dp),
            )
        }
    }
    // On a phone a chip, a sort or a search fades newcomers in and leaving rows out without
    // sliding placement: placement travel carried rows in from stale offsets after paging appended
    // during a fast fling (I10). Not past a few hundred chats, where the bookkeeping costs more.
    val animateRows = rowsAreFullBleed && !(rememberReducedMotion() || Motion.reduced) && chats.size <= ANIMATED_ROWS_MAX
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        // A tablet's or an open foldable's chat list stands in a centred column (U17); zero on a
        // phone and on the television, whose two columns already use the width.
        val gutter = com.tmplayer.ui.components.largePaneGutter(maxWidth, touch = rowsAreFullBleed)
        when {
            twoColumns -> StepList(rowsState) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    state = rowsState,
                    modifier = Modifier.fillMaxSize().glideJumps(horizontal = false).keepTopInSight(rowsState).dropStaleArrowRepeats().pageKeys(rowsState, pageTiles),
                    // The television's rows are cards, with room on every side to grow a border.
                    contentPadding = PaddingValues(start = insets.start, end = insets.end, bottom = insets.bottom),
                    horizontalArrangement = Arrangement.spacedBy(TV_CHAT_COLUMN_GAP),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (recent.isNotEmpty()) {
                        item(key = "recent-strip", span = { GridItemSpan(maxLineSpan) }, contentType = "recent-strip") { strip() }
                    }
                    gridItems(chats, key = { it.id }, contentType = { "chat" }) { chat ->
                        ChatRow(
                            chat = chat,
                            favorite = chat.id in favorites,
                            opensOnLaunch = chat.id == launchChatId,
                            onClick = { open(chat, chat.id) },
                            onHold = { onHold(chat) },
                            modifier = focusOf(chat, inStrip = false).pageTile(pageTiles, chat.id).then(backOf(chat.id)).bringIntoViewMargin(CHAT_FOOT_ROOM),
                        )
                    }
                    if (paging.loading || paging.failure != null) {
                        item(key = "more-chats", span = { GridItemSpan(maxLineSpan) }, contentType = "more-chats") {
                            MoreChatsFoot(paging, onMoreChats)
                        }
                    }
                    gridItems(foot, key = { it.key }, span = { GridItemSpan(maxLineSpan) }, contentType = { "foot" }) { it.content() }
                }
            }

            else -> StepList(listState) {
                LazyColumn(
                    Modifier.fillMaxSize().fromSkeleton().glideJumps(horizontal = false).keepTopInSight(listState, enabled = !isTouch()).pageKeys(listState, pageTiles).testTag("chat-list"),
                    state = listState,
                    // Rows carry their own side padding on a phone so the ripple reaches both edges, and
                    // they sit against each other with no gap: the list is one surface, not a stack of
                    // cards. The television keeps both, because its cards need room to grow a border.
                    contentPadding = if (rowsAreFullBleed) {
                        PaddingValues(start = gutter, end = gutter, bottom = insets.bottom)
                    } else {
                        PaddingValues(start = insets.start, end = insets.end, bottom = insets.bottom)
                    },
                    verticalArrangement = Arrangement.spacedBy(if (rowsAreFullBleed) 0.dp else 14.dp),
                ) {
                    if (starring) {
                        item(key = "star-mode", contentType = "star-mode") { StarModeBar(onStarDone, Modifier.padding(horizontal = insets.start)) }
                    } else if (rowsAreFullBleed) {
                        // The sponsor flow's quiet line at the top of Chats (place 7): a phone's and a tablet's only.
                        item(key = "sponsor-quiet", contentType = "sponsor-quiet") {
                            com.tmplayer.ui.sponsor.SponsorQuietRow(Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                        }
                    }
                    if (recent.isNotEmpty()) {
                        item(key = "recent-strip") { strip() }
                    }

                    items(chats, key = { it.id }) { chat ->
                        ChatRow(
                            chat = chat,
                            favorite = chat.id in favorites,
                            opensOnLaunch = chat.id == launchChatId,
                            onClick = { open(chat, chat.id) },
                            onHold = { onHold(chat) },
                            modifier = focusOf(chat, inStrip = false)
                                .pageTile(pageTiles, chat.id)
                                .testTag("chat-row-${chat.id}")
                                .then(if (animateRows) Modifier.animateItem(placementSpec = null) else Modifier),
                        )
                    }
                    if (paging.loading || paging.failure != null) {
                        item(key = "more-chats", contentType = "more-chats") {
                            MoreChatsFoot(paging, onMoreChats, Modifier.padding(horizontal = if (rowsAreFullBleed) insets.start else 0.dp))
                        }
                    }
                    items(foot, key = { it.key }, contentType = { "foot" }) { it.content() }
                }
            }

        }
        if (twoColumns) ScrollToTop(rowsState) else ScrollToTop(listState)
        // On the television the first Back from deep in the list goes to its top (WP-12).
        if (twoColumns) BackToTop(rowsState, pageTiles) else BackToTop(listState, pageTiles)
        // The hold to scroll handle; listed by name, its bubble gives the letter.
        val byId = remember(chats) { chats.associateBy { it.id } }
        val scrollLabel: ((Any) -> String?)? = if (sort != ChatSort.Name) null else { key -> byId[key]?.let { ScrollLabels.letter(it.title) } }
        if (twoColumns) FastScroller(rowsState, label = scrollLabel) else FastScroller(listState, label = scrollLabel)
        if (rowsAreFullBleed) {
            // The rows pass under the pinned title and chips: a short fade at the top edge lets
            // them go softly rather than being cut by a hard line, once the list has moved.
            val scrolled by remember { derivedStateOf { listState.canScrollBackward } }
            val fade by androidx.compose.animation.core.animateFloatAsState(if (scrolled) 1f else 0f, Motion.standard(Motion.Fast), label = "listFade")
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(LIST_FADE)
                    .graphicsLayer { alpha = fade }
                    .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Tone.background, Tone.background.copy(alpha = 0f)))),
            )
        }
    }

    // The remote has nowhere to go until something holds focus.
    LaunchedEffect(chats.firstOrNull()?.id, recent.firstOrNull()?.id, autoFocus) {
        if (!autoFocus || !mayTakeFocus()) return@LaunchedEffect
        // Back from a chat: its card again, scrolled back into the list if the list went back to
        // its top. Held a few frames against the list's own first claim, as a video's page is
        // (TileReturn). A chat gone from the list (archived, filtered out) falls to the first.
        if (back != null && ChatListReturn.key == back && shownGrid != null) {
            val index = when (back) {
                is Long -> chats.indexOfFirst { it.id == back }.let { if (it < 0) -1 else it + stripLines }
                else -> if (recent.any { "r-${it.id}" == back }) 0 else -1
            }
            if (index >= 0) {
                var settled = 0
                for (frame in 0 until CHAT_RETURN_FRAMES) {
                    withFrameNanos { }
                    if (backOn[0]) {
                        if (++settled >= CHAT_RETURN_SETTLED_FRAMES) break
                        continue
                    }
                    settled = 0
                    val placed = runCatching { backFocus.requestFocus() }.getOrDefault(false)
                    if (!placed) { val _ = runCatchingInterruptible { shownGrid.scrollToItem(index) } }
                }
            }
            ChatListReturn.forget()
            if (backOn[0]) return@LaunchedEffect
        }
        val _ = runCatching { first.requestFocus() }
    }
}

/**
 * The chat a television's list was left for, so Back from its videos puts the remote on that card
 * again rather than on the first chat. The list leaves the composition while a chat is open, so
 * this outlives it; plain fields, read once as the list comes back, and forgotten once used or
 * once the viewer goes to a page with no chat list ([BrowseScreen]).
 */
internal object ChatListReturn {
    /** The card's list key: the chat's id, or "r-" and the id for the strip of recent chats. */
    @Volatile var key: Any? = null
    @Volatile var firstIndex: Int = 0
    @Volatile var firstOffset: Int = 0

    fun forget() {
        key = null
        firstIndex = 0
        firstOffset = 0
    }
}

/** Columns of chat rows on a television, and the gap between them. */
internal const val TV_CHAT_COLUMNS = 2
private val TV_CHAT_COLUMN_GAP = 20.dp

/** How many frames after coming back from a chat its card is held against other claims. */
private const val CHAT_RETURN_FRAMES = 12

/** Frames in a row the remote has to stay on the card for it to count as back. */
private const val CHAT_RETURN_SETTLED_FRAMES = 3

/**
 * A chat as a tile: the "Jump back in" strip and the grid are the same card at two widths, so
 * [modifier] is what sets that width rather than the tile deciding for itself.
 */
@Composable
internal fun ChatTile(
    chat: ChatSummary,
    favorite: Boolean,
    opensOnLaunch: Boolean,
    onClick: () -> Unit,
    onHold: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    val touch = isTouch()
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    PrefetchWhileFocused(chat.id, focused)
    val tileHeight = recentTileHeight()

    val body: @Composable ColumnScope.() -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MediaPreview(
                miniThumbnail = chat.miniThumbnail,
                thumbnailFileId = chat.photoFileId,
                fallbackLabel = chat.title,
                modifier = Modifier.size(Avatar.Card).clip(CircleShape),
            )
            Spacer(Modifier.weight(1f))
            if (favorite) {
                Spacer(Modifier.width(6.dp))
                Icon(
                    TmIcons.Star,
                    contentDescription = s.browseFavourite,
                    tint = Tone.accent,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            chat.title,
            style = MaterialTheme.typography.titleMedium,
            color = Tone.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            // Ellipsis keeps the row tidy but hides the end of a long channel name. Scrolling it
            // while focused keeps the whole name readable, for that one tile only.
            modifier = Modifier.weight(1f).marqueeWhen(focused),
        )
        Text(
            when {
                focused -> HOLD_HINT
                opensOnLaunch -> s.browseOpensOnLaunch
                else -> chatCaption(chat)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = Tone.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }

    if (touch) {
        Card(
            modifier = modifier
                // Fixed, not wrapped: a chat whose name runs to two lines would otherwise stand
                // taller than its neighbours and leave the row visibly ragged.
                .height(tileHeight)
                .holdable(interactionSource = interactions, onClick = onClick, onHold = onHold),
            shape = M3MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = Tone.surface),
        ) {
            Column(Modifier.fillMaxSize().padding(16.dp), content = body)
        }
    } else {
        Column(
            modifier
                .height(tileHeight)
                .origin(interactions)
                .focusGrow(focused, focusScale, rememberPressSink(interactions, Micro.PillPressScale))
                .clip(RoundedCornerShape(Corner.Large))
                .background(if (focused) Tone.surfaceHigh else Tone.surface)
                .focusEdge(focused, RoundedCornerShape(Corner.Large))
                .holdable(interactionSource = interactions, onClick = onClick, onHold = onHold)
                .padding(16.dp),
            content = body,
        )
    }
}

/**
 * Grows a card to [scale] while the remote is on it, over [Motion.Fast]: with the ring and the
 * raised fill, the third of the signals that say where focus is. Dropped when the system's
 * animations are off; the ring and the fill still say it.
 */
@Composable
private fun Modifier.focusGrow(focused: Boolean, scale: Float, press: androidx.compose.runtime.State<Float>): Modifier {
    val still = rememberReducedMotion()
    val grown by rememberFocusScale(focused && !still, scale, "focusGrow")
    return graphicsLayer {
        scaleX = grown * press.value
        scaleY = grown * press.value
    }
}

/** How much a chat row the width of the content grows under focus. */
private const val ROW_FOCUS_SCALE = 1.02f

/** Scrolls overflowing text, but only while [active]; a wall of moving labels is unreadable. */
@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.marqueeWhen(active: Boolean): Modifier =
    if (active) basicMarquee(iterations = Int.MAX_VALUE) else this

/**
 * A chat as a full-bleed row, the way a phone's list of conversations is drawn.
 *
 * On a phone the list is rows on the window background with nothing between them, which is how
 * every phone app whose main screen is a chat list draws it, and it fits far more on a screen. The
 * television keeps cards, where focus has to be visible from a sofa and a border is how that is
 * said.
 */
/**
 * A chat the remote rests on is likely the next one opened: its first page is fetched behind
 * ([com.tmplayer.data.PageQueries]), so its grid opens with it rather than with placeholders.
 */
@Composable
private fun PrefetchWhileFocused(chatId: Long, focused: Boolean) {
    LaunchedEffect(chatId, focused) {
        if (!focused) return@LaunchedEffect
        delay(com.tmplayer.data.PageQueries.PREFETCH_DWELL_MS)
        com.tmplayer.data.PageQueries.prefetchChat(chatId)
    }
}

@Composable
private fun ChatRow(
    chat: ChatSummary,
    favorite: Boolean,
    opensOnLaunch: Boolean,
    onClick: () -> Unit,
    onHold: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    if (isTouch()) {
        TouchChatRow(chat, favorite, opensOnLaunch, onClick, onHold, modifier, interactions)
        return
    }
    PrefetchWhileFocused(chat.id, focused)

    Row(
        modifier
            .fillMaxWidth()
            .height(84.dp)
            // 1.02, not the tiles' 1.05: a row the width of the content grown by that much would
            // reach past the safe area.
            .origin(interactions)
            .focusGrow(focused, ROW_FOCUS_SCALE, rememberPressSink(interactions, Micro.PillPressScale))
            .clip(RoundedCornerShape(Corner.Large))
            .background(if (focused) Tone.surfaceHigh else Tone.surface)
            .focusEdge(focused, RoundedCornerShape(Corner.Large))
            .holdable(interactionSource = interactions, onClick = onClick, onHold = onHold)
            .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MediaPreview(
            miniThumbnail = chat.miniThumbnail,
            thumbnailFileId = chat.photoFileId,
            fallbackLabel = chat.title,
            modifier = Modifier.size(Avatar.Card).clip(CircleShape),
        )
        Spacer(Modifier.width(24.dp))
        Column(Modifier.weight(1f)) {
            Text(
                chat.title,
                style = MaterialTheme.typography.titleLarge,
                color = Tone.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.marqueeWhen(focused),
            )
            Text(
                // The row says what it is, then what can be done to it once focus arrives. The
                // launch marker explains why this chat opens straight away on the next start.
                when {
                    focused -> "${chatCaption(chat)}  ·  $HOLD_HINT"
                    opensOnLaunch -> "${chatCaption(chat)}  ·  ${s.browseOpensOnLaunch}"
                    else -> chatCaption(chat)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = Tone.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChatMarkers(chat, size = 20.dp)
            if (favorite) {
                Icon(
                    TmIcons.Star,
                    contentDescription = s.browseFavourite,
                    tint = Tone.accent,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
    }
}

/**
 * What the second line of a chat row says about the chat, beyond what kind of thing it is.
 *
 * Pinned and muted are not spelled out here: [ChatMarkers] draws them as glyphs, where Telegram
 * draws them, which leaves this one line free to say what the chat is.
 */
private fun chatCaption(chat: ChatSummary): String = when (chat.kind) {
    ChatKind.Saved -> L.browseTabSavedHeading
    ChatKind.Channel -> L.browseFilterChannels
    ChatKind.Group -> L.browseFilterGroups
    ChatKind.Direct -> L.browseFilterPeople
}

/**
 * The pin and the silent bell, at the end of the row where a chat list puts them.
 *
 * Both are drawn muted rather than in the accent colour: they are facts about the row, and the one
 * thing on a chat row allowed to ask for attention is the unread count. They trail after that
 * count, which keeps the position nearest the text.
 */
@Composable
private fun ChatMarkers(chat: ChatSummary, size: Dp) {
    val s = LocalStrings.current
    if (chat.isMuted) {
        Icon(
            TmIcons.BellOff,
            contentDescription = s.browseMuted,
            tint = Tone.muted,
            modifier = Modifier.size(size),
        )
    }
    if (chat.isPinned) {
        Icon(
            TmIcons.Pin,
            contentDescription = s.browsePinned,
            tint = Tone.muted,
            modifier = Modifier.size(size),
        )
    }
}

/**
 * The phone's chat row, which is Material's two-line list item and nothing more.
 *
 * [ListItem] handles the avatar gap, the two type styles and the scheme colours, in a light theme
 * and a dark one alike. The container is transparent so the rows sit on the window the way a
 * phone's list of conversations does, and the height is pinned so the shimmer that stands in for
 * this row lands on the same metric.
 */
@Composable
private fun TouchChatRow(
    chat: ChatSummary,
    favorite: Boolean,
    opensOnLaunch: Boolean,
    onClick: () -> Unit,
    onHold: () -> Unit,
    modifier: Modifier,
    interactions: MutableInteractionSource,
) {
    val s = LocalStrings.current
    ListItem(
        headlineContent = {
            // Two lines, because a channel name is regularly longer than a phone is wide.
            M3Text(chat.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
        },
        modifier = modifier
            .fillMaxWidth()
            // A floor rather than a fixed height: a one-line name keeps Material's 72dp row, and
            // only a name that needs the second line makes its row taller.
            .heightIn(min = TOUCH_ROW_HEIGHT)
            // No clip and no background: the row sits on the window, so a press ripples across
            // the whole width of the screen the way a phone's list rows do.
            .tvPressScale(interactions)
            .holdable(interactionSource = interactions, onClick = onClick, onHold = onHold),
        supportingContent = {
            M3Text(
                // No hold hint on a phone: there is no focused row for it to attach to.
                if (opensOnLaunch) {
                    "${chatCaption(chat)}  ·  ${s.browseOpensOnLaunch}"
                } else {
                    chatCaption(chat)
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        leadingContent = {
            MediaPreview(
                miniThumbnail = chat.miniThumbnail,
                thumbnailFileId = chat.photoFileId,
                fallbackLabel = chat.title,
                modifier = Modifier.size(TOUCH_AVATAR).clip(CircleShape),
            )
        },
        trailingContent = if (favorite || chat.isPinned || chat.isMuted) {
            {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChatMarkers(chat, size = 16.dp)
                    if (favorite) {
                        // Starred a moment ago from the hold menu: the star comes in like any small
                        // thing. Any other time (a scroll, a launch) it is simply there.
                        val motion = com.tmplayer.ui.theme.rememberMotion()
                        val pop = LocalJustStarred.current == chat.id && motion != com.tmplayer.data.Effects.Off
                        val shown = remember { androidx.compose.animation.core.MutableTransitionState(!pop).apply { targetState = true } }
                        androidx.compose.animation.AnimatedVisibility(
                            visibleState = shown,
                            enter = androidx.compose.animation.fadeIn(Motion.enter(Motion.Role.Small, motion)) +
                                if (motion != com.tmplayer.data.Effects.Full) {
                                    androidx.compose.animation.EnterTransition.None
                                } else {
                                    androidx.compose.animation.scaleIn(Motion.enter(Motion.Role.Small, motion), initialScale = Motion.SmallFrom)
                                },
                        ) {
                            M3Icon(
                                TmIcons.Star,
                                contentDescription = s.browseFavourite,
                                tint = Tone.accent,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        } else {
            null
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
internal fun EmptyTab(
    tab: BrowseSection,
    query: String,
    filter: ChatFilter = ChatFilter.All,
    history: HistoryTab? = null,
    /** How the chosen folder chip's members were read, or null when no folder chip is chosen. */
    folderRead: FolderRead? = null,
    /** Reads the folders again, offered when the folder could not be read. */
    onRetryFolders: () -> Unit = {},
    /**
     * Back to every chat, with Telegram's filters cleared: the way on from a tab that fills from
     * the chats (Favourites, Unread, Archived, the History tabs), which on a television saves a
     * trip through the rail. Null where the tab is already all of them.
     */
    onGoToChats: (() -> Unit)? = null,
    noneAdded: FolderNoneAdded? = null,
    chats: List<ChatSummary> = emptyList(),
    /** False leaves the remote where it is rather than on the page's button. */
    takeFocus: Boolean = true,
    /** Where the chat list's reading stands: a list read short cannot say a tab of it is empty. */
    paging: com.tmplayer.ui.browse.ChatPaging = com.tmplayer.ui.browse.ChatPaging(),
    onMoreChats: () -> Unit = {},
) {
    val s = LocalStrings.current
    val context = LocalContext.current
    when (com.tmplayer.ui.browse.emptyTabUnsure(tab, query, filter, history, folderRead, paging)) {
        com.tmplayer.ui.browse.EmptyTabUnsure.Loading ->
            return BigEmpty(s.browseLoadingChats, icon = emptyTabIcon(tab, query, filter, history), takeFocus = false)
        com.tmplayer.ui.browse.EmptyTabUnsure.Short ->
            return BigEmpty(s.chatsSomeNotLoaded, icon = emptyTabIcon(tab, query, filter, history), takeFocus = takeFocus, actionLabel = s.commonTryAgain, onAction = onMoreChats)
        com.tmplayer.ui.browse.EmptyTabUnsure.Older ->
            return BigEmpty(s.browseEmptyOlder, icon = emptyTabIcon(tab, query, filter, history), takeFocus = takeFocus, actionLabel = s.browseMoreChats, onAction = onMoreChats)
        null -> Unit
    }
    // Each empty tab says what to do about it, in its own words.
    val message = when {
        query.isNotBlank() -> s.browseEmptyNoMatch(query)
        history == HistoryTab.Continue ->
            s.browseEmptyContinue
        history == HistoryTab.Watched ->
            s.browseEmptyWatched
        history == HistoryTab.WatchLater ->
            s.browseEmptyWatchLater
        tab == BrowseSection.of(BrowseTab.Favorites) ->
            if (isTouch()) s.browseEmptyFavouritesTouch else s.browseEmptyFavourites
        tab.isChats && folderRead != null && noneAdded != null ->
            s.browseFolderNoneAdded(name = noneAdded.name, count = noneAdded.members.size) + "\n" + s.browseFolderNoneAddedBlurb
        // Folders are made and filled in Telegram itself, so a read empty one says where to go.
        tab.isChats && folderRead == FolderRead.Loading -> s.browseFolderLoading
        tab.isChats && folderRead == FolderRead.NotLoaded -> s.browseFolderNotLoaded
        tab.isChats && folderRead != null -> s.browseEmptyFolder
        tab.isChats && filter == ChatFilter.Unread -> s.browseEmptyUnread
        tab.isChats && filter == ChatFilter.Archived -> s.browseEmptyArchived
        tab == BrowseSection.of(BrowseTab.Saved) ->
            s.browseEmptySaved
        else -> s.browseEmptyOther
    }
    // A search that came back empty is a different situation from a tab with nothing in it yet, so
    // the glyph follows whichever one the viewer is looking at, drawn for the empty page where the
    // tab's own icon would say less (a ticked bubble for nothing unread).
    val icon = emptyTabIcon(tab, query, filter, history, folder = folderRead != null)
    // One decision for the three platforms (emptyTabNext): Search all chats for a search, Go to
    // Chats for every other tab that fills from them.
    val folderToast = com.tmplayer.ui.components.rememberToast()
    when (com.tmplayer.ui.browse.emptyTabNext(tab, query, filter, history, folderRead, noneAdded != null)) {
        com.tmplayer.ui.browse.EmptyTabNext.AddFolder -> {
            val addFolder = rememberGatedFolderAdd(remember { SettingsStore(context.applicationContext) }, folderToast)
            BigEmpty(
                message,
                icon = icon,
                takeFocus = takeFocus,
                actionLabel = s.browseAddFolder,
                onAction = { noneAdded?.let(addFolder) },
                secondLabel = s.pickerChooseChats,
                onSecondAction = { AddChatsRequest.ask() },
            )
        }
        com.tmplayer.ui.browse.EmptyTabNext.SearchAllChats ->
            // The remote stays in the search field: a button that took it here closed the keyboard on
            // the letter that stopped matching.
            BigEmpty(
                message,
                icon = icon,
                actionLabel = s.searchAllChats,
                onAction = { SearchRequest.ask(query) },
                takeFocus = false,
            )
        com.tmplayer.ui.browse.EmptyTabNext.ReadFoldersAgain ->
            BigEmpty(message, icon = icon, takeFocus = takeFocus, actionLabel = s.commonTryAgain, onAction = onRetryFolders, actionIcon = TmIcons.Refresh)
        com.tmplayer.ui.browse.EmptyTabNext.GoToChats ->
        {
            // With the Chats tab hidden there is no Chats to go to: the way on is Choose chats.
            val inBar = LocalChatsAccess.current.inBar
            BigEmpty(
                message, icon = icon, takeFocus = takeFocus,
                actionLabel = onGoToChats?.let { if (inBar) s.browseGoToChats else s.pickerChooseChats },
                onAction = onGoToChats?.let { go -> if (inBar) go else ({ AddChatsRequest.ask() }) },
            )
        }
        com.tmplayer.ui.browse.EmptyTabNext.None -> BigEmpty(message, icon = icon, takeFocus = takeFocus)
    }
}

private const val RECENT_COUNT = 8

/**
 * Whether the "Jump back in" strip is worth its place over [chats]: only when the list is longer
 * than [RECENT_COUNT] and [recentChats] are not already the list's own first rows (recency sort
 * already puts them first, so the strip repeated More chats; sorting by name reorders the list
 * below and makes the strip useful again, T2.11).
 */
internal fun jumpBackInShown(chats: List<ChatSummary>, recentChats: List<ChatSummary>): Boolean =
    recentChats.isNotEmpty() &&
        chats.size > RECENT_COUNT &&
        recentChats.map { it.id } != chats.take(recentChats.size).map { it.id }

/**
 * Shown on the focused row only.
 *
 * A hold is invisible until someone tries it. Attached to the focused row the hint arrives exactly
 * when it is actionable, and costs no layout: it takes the place of a label the row already had.
 */
private val HOLD_HINT: String get() = L.browseHoldHint
private val RECENT_TILE_WIDTH = 224.dp
private val RECENT_TILE_HEIGHT = 154.dp

/** What the tile's two lines of words add to its height for each whole step the font grows past normal. */
private val RECENT_TILE_TEXT_ROOM = 48.dp

/**
 * The recent chat tile's height. Fixed so a row of tiles stays level, but taller as the font grows:
 * at 154 dp the name had 20 dp left at a 1.3 font and was cut off.
 */
@Composable
internal fun recentTileHeight(): androidx.compose.ui.unit.Dp {
    val scale = LocalDensity.current.fontScale
    return RECENT_TILE_HEIGHT + RECENT_TILE_TEXT_ROOM * (scale - 1f).coerceIn(0f, 1f)
}

/**
 * A phone chat row, at Material's list-item metrics.
 *
 * 72 dp with a 56 dp avatar is the two-line list item, and it is what Telegram, Gmail and the
 * dialler all draw. The chat list skeleton has to match this figure.
 */
private val TOUCH_ROW_HEIGHT = 72.dp
private val TOUCH_AVATAR = Avatar.List

/**
 * How far the listing keeps from each edge.
 *
 * A television crops its outermost few percent, so the TV figures are overscan clearance and have
 * nothing to do with taste. A phone crops nothing, so it spends far less of its width on margins.
 */
/**
 * Grows a lazy row by [by] on every side without taking any more room, so it may draw that far past
 * the space it was given. Paired with a content padding of the same size.
 */
private fun Modifier.bleed(by: Dp): Modifier = layout { measurable, constraints ->
    val extra = by.roundToPx()
    if (extra == 0 || !constraints.hasBoundedWidth) {
        val placeable = measurable.measure(constraints)
        return@layout layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
    val wide = constraints.maxWidth + extra * 2
    val placeable = measurable.measure(constraints.copy(minWidth = wide, maxWidth = wide))
    layout(constraints.maxWidth, placeable.height - extra * 2) { placeable.place(-extra, -extra) }
}

internal class BrowseInsets(val start: Dp, val end: Dp, val top: Dp, val bottom: Dp) {
    /** The same insets with [extra] more at the bottom, for something floating over the end of the list. */
    fun clearing(extra: Dp) = BrowseInsets(start, end, top, bottom + extra)
}

/** Under the top bar: the page starts at the bar's first item, right under the bar. */
private val TvInsets = BrowseInsets(start = TV_START, end = Tv.FocusClearance, top = 4.dp, bottom = Tv.SafeV)
internal val TouchInsets = BrowseInsets(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)

/** The longest chat list whose rows move to a new order rather than being redrawn in it. */
private const val ANIMATED_ROWS_MAX = 300

/** How tall the fade is where the chat list passes under the pinned title and chips. */
private val LIST_FADE = 12.dp

/** The chat just starred from its hold menu, for its row's star to pop in. */
private val LocalJustStarred = androidx.compose.runtime.compositionLocalOf<Long?> { null }

/** [content] for a page's action pill, or none at all where [hidden]. */
private fun unlessHidden(hidden: Boolean, content: @Composable RowScope.() -> Unit): (@Composable RowScope.() -> Unit)? =
    if (hidden) null else content

/** The room a television's chat row keeps under it as the remote scrolls down to it (D4). */
private val CHAT_FOOT_ROOM = 72.dp

private fun HomeRow.hasVideos(): Boolean = when (this) {
    is HomeRow.Recent -> entries.isNotEmpty()
    is HomeRow.Chat -> entries.isNotEmpty()
    is HomeRow.FolderVideos -> entries.isNotEmpty()
    else -> false
}

/** While [on] and the screen is in front (not under the player), the chat list's order is kept live. */
@Composable
private fun ChatOrderOnScreen(on: Boolean) {
    LifecycleStartEffect(on) {
        val gone = if (on) com.tmplayer.ui.browse.ChatOrderWatch.show() else null
        onStopOrDispose { gone?.invoke() }
    }
}
