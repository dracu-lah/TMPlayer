package com.tmplayer.ui.browse

import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.saveable.rememberSaveable
import com.tmplayer.ui.theme.DOT_SEPARATOR
import com.tmplayer.ui.components.TileGrid
import com.tmplayer.ui.components.origin
import com.tmplayer.ui.components.StepList
import com.tmplayer.ui.components.joinMotion
import com.tmplayer.ui.components.overhang
import com.tmplayer.ui.components.glideJumps
import com.tmplayer.ui.components.secondaryPress
import com.tmplayer.ui.components.holdable
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.border
import com.tmplayer.ui.components.EdgeStep
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.foundation.background
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.gestures.scrollBy
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.derivedStateOf
import com.tmplayer.ui.theme.focusDrawn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import com.tmplayer.ui.components.dropStaleArrowRepeats
import com.tmplayer.ui.components.staleRepeat
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import com.tmplayer.ui.components.liveMessage
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tmplayer.data.HomeRow
import com.tmplayer.data.HomeOrder
import com.tmplayer.data.HomeRows
import com.tmplayer.data.WorkStatus
import com.tmplayer.data.MediaItem
import com.tmplayer.ui.components.warmUpOnIntent
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.Series
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.WatchLaterRecord
import com.tmplayer.ui.components.ScrollToTop
import com.tmplayer.ui.components.FastScroller
import com.tmplayer.ui.components.TmSecondaryButton
import com.tmplayer.ui.components.WithinMargins
import com.tmplayer.ui.components.edgeFade
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.components.PressIconButton
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.online.LocalOnlineArt
import com.tmplayer.data.OfflineHomeRows
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.Tv
import kotlinx.coroutines.launch
import androidx.compose.material3.MaterialTheme as M3MaterialTheme
import androidx.compose.material3.Text as M3Text
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.drawBehind

/**
 * Home: a row of what the viewer was part way through, a row of what they saved for later, the new episodes of the shows they
 * are watching, a row per starred chat, and the newest videos across the starred chats (the rows
 * are built by [com.tmplayer.data.HomeRows]).
 *
 * Continue watching is wide cards with the name written on the art and the time left in a chip.
 * A starred chat's row and Recently added keep the chat's own order in one strip of 2:3 posters.
 *
 * One vertical lazy list of horizontal lazy rows, so only the rows on screen exist and only the
 * tiles on screen in each of those. Every row and tile is keyed, and every tile is a fixed width,
 * which is what lets a 1 GB television scroll this without measuring anything twice.
 *
 * On a television the D-pad moves along a row and between rows, each row remembering the tile it
 * was left on. Home opens on the first tile. A row that leaves videos out offers "See all" on its
 * heading.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun HomePane(
    rows: List<HomeRow>,
    watch: SeriesWatch,
    /** Continue watching videos as Telegram describes them, for their pictures. */
    art: Map<String, MediaItem>,
    chatTitle: (Long) -> String,
    start: Dp,
    end: Dp,
    bottom: Dp,
    onRowShown: (HomeRow) -> Unit,
    /** A row came on screen while scrolling: asked for after a short stay ([HomeViewModel.rowShown], HX54), so a flick past rows asks for none. */
    onRowSeen: (HomeRow) -> Unit = onRowShown,
    /** That row left the screen again: a fetch still queued for it is taken back ([HomeViewModel.rowGone]). */
    onRowLeft: (HomeRow) -> Unit = {},
    onArtWanted: (ResumeRecord) -> Unit,
    onResume: (ResumeRecord) -> Unit,
    onPlay: (MediaItem, String) -> Unit,
    /** A long press, a held OK or the info key on a video's tile: its detail panel. */
    onHoldMedia: (MediaItem, String) -> Unit,
    onSeeContinue: () -> Unit,
    onOpenChat: (Long) -> Unit,
    /** A tile of the Folders row: Chats, on that folder. */
    onOpenFolder: (Int) -> Unit = {},
    /**
     * True when no chat is starred, so Home has no chat rows to show and says how to get them.
     * Not needed when [rows] is empty: the empty state already says the same.
     */
    noFavourites: Boolean = false,
    /** The phone's "Choose favourites": the chat list, its rows answering a tap with a star. Null leaves the card without a button. */
    onChooseFavourites: (() -> Unit)? = null,
    /** The one question about keeping the viewer's place on all their devices, asked under Continue watching. */
    keepPlace: KeepPlaceCardState? = null,
    /** False when Settings turned the carousel off: Home opens on its rows, Recently added among them. */
    carouselOn: Boolean = true,
    /** Every row of Home off in Settings ([com.tmplayer.data.HomeLayout.allOff]): a card says so, with the way back. */
    allOff: Boolean = false,
    /** Settings, on its Home page: from the all-off card and from Recently added's "no chosen chats" line. */
    onOpenHomeSettings: () -> Unit = {},
    /** Hide watched left nothing on Home ([HomeViewModel.allWatched]): the empty page says so, not the first run's card. */
    allWatched: Boolean = false,
    /** False while the rows have not been built from an answer yet ([HomeViewModel.rowsSettled]). */
    rowsReady: Boolean = true,
    /**
     * True when last session's saved Home was read ([HomeViewModel.restored]): the placeholders are
     * only the rows being built from it, so "Still loading" waits [HomeWait.SAVED_STALL_MS] (TV pass 2).
     */
    fromSaved: Boolean = false,
    /** What the first-run state says and where its button goes: Saved Messages, or a folder. */
    /** Opens the first-run state's target. */
    onOpenSection: (BrowseSection) -> Unit = {},
    /** A Watch later tile: its detail or the player, as a Continue watching tile does. */
    onOpenWatchLater: (WatchLaterRecord) -> Unit = {},
    onLaterArtWanted: (WatchLaterRecord) -> Unit = {},
    onSeeWatchLater: () -> Unit = {},
    /** A named list's row (HX43): its page, by the list's id. */
    onSeeList: (String) -> Unit = {},
    /** Download season and Download unwatched on a show's page; null leaves them out. */
    onDownloadSeason: ((SeasonDownloadRequest) -> Unit)? = null,
    /**
     * Starts a video at once, whatever "Open a video's page first" says: a show's page plays from
     * its Play pill and its episodes. [onPlay] is a tile's, which may open the page first, and a
     * page opened from the show's own Play sat behind the show and sent the viewer round again.
     */
    onPlayNow: (MediaItem, String) -> Unit = onPlay,
    /** A video's page, whatever "Open a video's page first" says: the carousel's Details on a television. */
    onDetails: (MediaItem, String) -> Unit = onHoldMedia,
    /**
     * The television's page heading. With the carousel up it stands on the carousel's picture
     * (true: the words in the colours for art) and scrolls away with it; otherwise it sits over
     * the rows. Null on a phone, whose heading is the app bar.
     */
    tvHeader: (@Composable (onArt: Boolean) -> Unit)? = null,
    /** Asked before Home takes the remote for its first row: not while the TV top bar holds it. */
    mayTakeFocus: () -> Boolean = { true },
    /** On the TV carousel's Play, for Down from the top bar. */
    tvPlayFocus: FocusRequester? = null,
    /**
     * Recently added reads on through Home's chats as it is scrolled to its end
     * ([com.tmplayer.ui.browse.HomeViewModel.seeAll]); null keeps each row to what Home holds.
     */
    feedOf: (HomeRow) -> com.tmplayer.ui.browse.RowFeed? = { null },
    /**
     * What Home's rows are doing ([com.tmplayer.ui.browse.HomeViewModel.status], WP-93): rows that
     * could not be read (Partial), or none at all (Failed), said in Home's foot with Try again.
     */
    work: WorkStatus = WorkStatus.Idle,
    /** Telegram has been slow for a few seconds with rows still out: the foot says so, with Retry (LS-06). */
    stalled: Boolean = false,
    /** Try again on the foot's failure: the rows that failed are asked again. */
    onRetryRows: () -> Unit = {},
    /** Retry on the foot's slow line: Home's rows asked again in place. */
    onRefresh: () -> Unit = {},
    /** Whether the device has no network at all: only then does an empty Home stop waiting for its rows ([HomeWait]). */
    noNetwork: kotlinx.coroutines.flow.Flow<Boolean> = HomeWait.noNetwork,
    /**
     * A line over Home's rows, the reviewer demo's banner (CP35), on Home's gutters: on a phone under
     * the carousel, on a television above it, under the top bar, so Up from the carousel reaches it
     * before the bar. Null in the app, which draws nothing there.
     */
    topNotice: (@Composable () -> Unit)? = null,
    /** Edit Home's choices: where the carousel and the hint cards stand, and whether they show. */
    layout: com.tmplayer.data.HomeLayout = com.tmplayer.data.HomeLayout(),
    /** The carousel's pages as last decided ([HomeViewModel.savedHero]). */
    savedHero: List<String>? = null,
    /** The carousel's pages were decided ([HomeViewModel.noteHero]). */
    onHero: (List<String>) -> Unit = {},
    /** How a remote reaches a card's options ([rememberTileOptionsHint]), said here as in a chat's grid. */
    tileHint: com.tmplayer.ui.components.TileOptionsHint? = null,
) {
    val s = LocalStrings.current
    val touch = isTouch()
    val offerContext = LocalContext.current
    val offerStore = remember { SettingsStore(offerContext.applicationContext) }
    val offerGate = com.tmplayer.ui.lock.rememberKidsPinGate(offerStore)
    KidsPinWindow(offerGate, offerStore)
    // Offline (R4): a press on a card that cannot play with no line opens its page, which says so,
    // instead of starting something that fails after the press.
    val offlineHome = LocalOfflineHome.current
    // Home drawn from the disk before Telegram is ready (EarlyHome): a press waits for it, the
    // offline gate then decides as it would on a live Home. Read at the press, so nothing recomposes.
    val onDetails = remember(onDetails) { HomeWarmup.gate(onDetails) }
    val onPlay = remember(offlineHome, onPlay, onDetails) { HomeWarmup.gate(offlineHome.gate(onPlay, onDetails)) }
    val onPlayNow = remember(offlineHome, onPlayNow, onDetails) { HomeWarmup.gate(offlineHome.gate(onPlayNow, onDetails)) }
    val onResume = remember(offlineHome, onResume, onDetails) { HomeWarmup.gateResume(offlineHome.gateResume(onResume, onDetails)) }
    val onOpenWatchLater = remember(offlineHome, onOpenWatchLater, onDetails) { HomeWarmup.gateLater(offlineHome.gateLater(onOpenWatchLater, onDetails)) }
    // On a phone the page runs up under the status bar (see LocalUnderStatusBar).
    val under = if (touch) LocalUnderStatusBar.current else 0.dp
    // The slim sponsor card under Continue watching (place 2), on a phone and a tablet: let in by
    // the shared rule once Home has rows (after 3 days of use, one ask a week at most), it counts
    // as that week's ask. Its X is Remind me; a press opens the sheet. A television has none here.
    val sponsor = if (touch) com.tmplayer.ui.sponsor.LocalSponsor.current else null
    val homeHasRows = rows.isNotEmpty()
    // Android's "fully drawn" figure: the first real row.
    androidx.activity.compose.ReportDrawnWhen { rows.isNotEmpty() }
    // Fast mode's card comes first: the other Home cards wait until it is answered.
    val fastCard = com.tmplayer.ui.theme.FastNotice.due && topNotice == null &&
        !migrationBannerShown(touch, com.tmplayer.BuildConfig.UPDATE_CHECK) &&
        rows.none { it is HomeRow.Recent && it.noneChosen }
    val hintsOn = layout.isOn(com.tmplayer.data.HomeOrder.HINTS)
    // "TMPlayer is on Google Play", in Fast mode's place once that card is not there.
    val playCard = com.tmplayer.data.PlayNotice.due && hintsOn && !fastCard && topNotice == null &&
        !migrationBannerShown(touch, com.tmplayer.BuildConfig.UPDATE_CHECK)
    if (sponsor != null) {
        LaunchedEffect(sponsor, homeHasRows, rowsReady, fastCard, playCard) {
            if (homeHasRows && rowsReady && !fastCard && !playCard) { val _ = sponsor.claimCard(com.tmplayer.data.SponsorPlace.Home) }
        }
    }
    val sponsorCard = hintsOn && !fastCard && !playCard && sponsor != null && sponsor.available && com.tmplayer.data.SponsorPlace.Home in sponsor.cards
    if (rows.isEmpty()) {
        HomeWithoutRows(
            allOff = allOff,
            under = under,
            start = start,
            touch = touch,
            tvHeader = tvHeader,
            rowsReady = rowsReady,
            fromSaved = fromSaved,
            allWatched = allWatched,
            noNetwork = noNetwork,
            mayTakeFocus = mayTakeFocus,
            onRefresh = onRefresh,
            onOpenSection = onOpenSection,
            onOpenHomeSettings = onOpenHomeSettings,
            fastCard = fastCard,
        )
        return
    }
    // Recently added is the featured carousel at the top as well as a row, on a phone and a
    // television alike: its frame is held from the first frame whenever the row is, so nothing
    // below it moves when it fills, and given up (the rows moving up) once its fill finds no
    // complete page, a moment after the row is in at most ([HomeFeatured.FILL_WAIT_MS]).
    val recent = rows.firstNotNullOfOrNull { it as? HomeRow.Recent }
    // Off in Settings, nothing is picked or turned over for it either.
    // It leads with the video being watched (PL-1): see [rememberFeatured].
    val onlineFeatured = rememberFeatured(recent.takeIf { carouselOn }, rows.firstNotNullOfOrNull { it as? HomeRow.Continue }.takeIf { carouselOn }, art)
    // Offline the hero is the first video on this phone, and with none there is no hero (R4).
    val offlineHero = remember(rows, offlineHome.offline) {
        if (!offlineHome.offline) {
            null
        } else {
            OfflineHomeRows.hero(rows)?.let { listOf(com.tmplayer.data.FeaturedPick(com.tmplayer.data.ShelfEntry.File(it.toMediaItem()))) }.orEmpty()
        }
    }
    // Until this run's are decided, the last run's pages; after a run with none, none. A saved Home
    // with no decision at all (the first start after an update) draws none either.
    val noHero = noHeroHeld(savedHero, fromSaved)
    val savedPages = rememberSavedPages(savedHero, rows, art)
    // A page the viewer has stays the same video at the same place when the rows are read again.
    val featured = rememberHeldPages(offlineHero ?: if (noHero) emptyList() else onlineFeatured ?: savedPages, rows, offline = offlineHero != null)
    // What the next start draws is this run's own decision, never the pages held up now: held
    // pages still in the rows would keep every newer one out, start after start.
    val heroKeys = onlineFeatured
        .takeIf { onlineFeatured != null && carouselOn && offlineHero == null && recent?.loaded == true }
        // Nothing is not noted while pages stand: the next start would open without them.
        ?.takeIf { it.isNotEmpty() || featured.isNullOrEmpty() }
        ?.map { it.key }
    LaunchedEffect(heroKeys, savedHero == null) { heroKeys?.let(onHero) }
    val hero = carouselOn && (recent != null || offlineHero != null) && featured?.isEmpty() != true
    // Recently added is a row of its own as well, under Continue watching (user, 2026-10-23),
    // unless Settings turned the row off and kept the carousel it feeds. Its "no chosen chats"
    // line shows either way, so the carousel's empty place is explained.
    val listed = remember(rows) { rows.filter { it !is HomeRow.Recent || it.asRow || it.noneChosen } }
    // Edit Home can move the carousel below some rows: at the top it is Home's opening picture, lower
    // it is one item among the rows and Home opens as it does without one.
    val heroSlot = remember(listed, layout.order) {
        com.tmplayer.data.HomeOrder.slot(listed.map { it.key }, com.tmplayer.data.HomeOrder.CAROUSEL, layout.order)
    }
    val carousel = hero && heroSlot == 0
    val movedHero = hero && heroSlot > 0
    val edit = LocalHomeEdit.current
    // With no carousel the rows are the whole first screen; with one, its first picture tells
    // HomeFirstPaint (through the carousel), so the loader lifts over a finished Home.
    // Not at once: the starred chats' row can arrive a moment after the rest, bringing the carousel
    // (and its picture) with it, and the loader lifting before that let Home jump down.
    LaunchedEffect(carousel) {
        if (carousel) return@LaunchedEffect
        kotlinx.coroutines.delay(if (touch) NO_CAROUSEL_SETTLE_MS else NO_CAROUSEL_SETTLE_TV_MS)
        HomeFirstPaint.markReady()
    }
    val first = remember { FocusRequester() }
    // The TV banner's Details button and which of its buttons the remote was last on, held here
    // so the place survives the banner scrolling out of the list and coming back.
    val bannerDetails = remember { FocusRequester() }
    // Play of a carousel Edit Home moved below some rows.
    val lowerPlay = remember { FocusRequester() }
    val bannerSpot = remember { androidx.compose.runtime.mutableIntStateOf(0) }
    // Whether a key has been pressed on Home yet: until then the remote may still be put on the banner.
    val keyed = remember { booleanArrayOf(false) }
    val scope = rememberCoroutineScope()
    // Kept across a turn of the phone: the show is looked up again in the rows once they are back.
    // A carousel page's show may be in no row (an episode being watched), so it is looked for there too.
    val opened = rememberOpenSeries { key, chatId ->
        HomeLaunch.find(key, chatId, rows) ?: featured.orEmpty().firstNotNullOfOrNull { pick ->
            com.tmplayer.data.HomeFeatured.showOf(pick, rows)?.takeIf { it.key == key && it.cover.chatId == chatId }
        }
    }
    // Recently added's See all page, by the row's key, so a turn of the phone keeps it open.
    var seeAllKey by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val seeAllRow = seeAllKey?.let { key -> rows.firstOrNull { it.key == key && (it is HomeRow.Recent || it is HomeRow.FolderVideos) } }
    // The New releases row's key while the page opened from it, and so with its chip on, is up.
    var freshFrom by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    // The rows' own scroll, for [HomeReleasesHold].
    val releasesScroll = com.tmplayer.ui.components.rememberAheadListState()
    val recentScroll = com.tmplayer.ui.components.rememberAheadListState()
    var fingerOn by remember { mutableStateOf<String?>(null) }
    var remoteOn by remember { mutableStateOf<String?>(null) }
    // Read off the frame: a scroll must not recompose Home.
    LaunchedEffect(releasesScroll, recentScroll) {
        androidx.compose.runtime.snapshotFlow {
            fingerOn != null || remoteOn == HomeOrder.RELEASES || remoteOn == HomeOrder.RECENT ||
                listOf(releasesScroll, recentScroll).any { it.isScrollInProgress || it.firstVisibleItemIndex > 0 || it.firstVisibleItemScrollOffset > 0 }
        }.collect { com.tmplayer.ui.browse.HomeReleasesHold.held = it }
    }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { com.tmplayer.ui.browse.HomeReleasesHold.held = false } }
    // The "New row" line under New releases' heading, and its Hide.
    val noteContext = androidx.compose.ui.platform.LocalContext.current
    val noteSettings = remember(noteContext) { SettingsStore(noteContext) }
    val releasesNote = com.tmplayer.ui.browse.rememberReleasesNote(noteSettings, rows.any { it is HomeRow.Releases })
    val noteScope = rememberCoroutineScope()
    val hideReleases: () -> Unit = { noteScope.launch { noteSettings.setHomeRowOn(HomeOrder.RELEASES, false) } }
    // The row whose tiles the remote goes back to once its page closes.
    var returnTo by remember { mutableStateOf<String?>(null) }
    // More behind than a chat's grid: on the way up to the hero the row under the peeking one stays
    // composed also when it is a tall poster row (a little over the window's 0.3).
    val listState = com.tmplayer.ui.components.rememberAheadListState(column = true, behindFraction = 0.6f)
    // Home pressed again on the bar: back to the top, the featured carousel whole.
    ScrollToTopOnReselect(TouchDestination.Home) { animate -> listState.toTop(animate) }
    // Back from Home's rows to the TV top bar: the same, as Home looks when it opens.
    if (!touch) {
        // The bar takes the page's ground behind it once the rows run up under it.
        LaunchedEffect(listState) {
            androidx.compose.runtime.snapshotFlow { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 }
                .collect { TvBarSignals.homeScrolled.value = it }
        }
        androidx.compose.runtime.DisposableEffect(Unit) { onDispose { TvBarSignals.homeScrolled.value = false } }
        val still = com.tmplayer.ui.theme.rememberReducedMotion() || com.tmplayer.ui.theme.Motion.reduced
        LaunchedEffect(listState, still) { TvBarSignals.homeToTop.collect { listState.toTop(!still) } }
    }
    // A show's card on the TV home screen asked for its page: opened once the show is in the rows.
    val showAsk by HomeLaunch.show.collectAsState()
    // Not before this window has focus: the launcher is still on top while the app comes up, and a
    // page opened then never got the remote's focus on its Play button.
    // Kept behind another tab ([KeptPane]) counts as not focused: nothing turns, opens or restores.
    val paneShown = LocalPaneShown.current
    val visit = LocalPaneVisit.current
    val windowFocused = LocalWindowInfo.current.isWindowFocused && paneShown
    // Where the remote stands on Home, for putting it back after the player (see [HomeFocusMemory]).
    val shellLifecycle = LocalLifecycleOwner.current.lifecycle
    val shellState by shellLifecycle.currentStateFlow.collectAsState()
    val windowFocusedNow by androidx.compose.runtime.rememberUpdatedState(windowFocused)
    // The Continue watching card a hold menu was opened on, and where it stood in the row: when
    // the menu takes it out of History the remote moves to the card that took its place (or, the
    // row gone, to the top of Home), rather than being left on nothing. Forgotten once the shell
    // is covered (the player), so a card finished there does not move the remote on the way back.
    var heldContinue by remember { mutableStateOf<Pair<String, Int>?>(null) }
    val continueRefocus = remember { FocusRequester() }
    val continueRecords = (listed.firstOrNull { it is HomeRow.Continue } as? HomeRow.Continue)?.records.orEmpty()
    val heldContinueGone = heldContinue?.let { (key, _) ->
        continueRecords.none { SettingsStore.progressKey(it.chatId, it.messageId) == key }
    } == true
    val continueStandIn = if (heldContinueGone) continueRecords.getOrNull(minOf(heldContinue?.second ?: 0, continueRecords.lastIndex)) else null
    LaunchedEffect(shellState.isAtLeast(Lifecycle.State.RESUMED)) {
        if (!shellState.isAtLeast(Lifecycle.State.RESUMED)) heldContinue = null
    }
    LaunchedEffect(heldContinueGone, continueStandIn?.let { SettingsStore.progressKey(it.chatId, it.messageId) }) {
        if (!heldContinueGone) return@LaunchedEffect
        if (!touch) {
            withFrameNanos { }
            if (continueStandIn != null) { val _ = runCatching { continueRefocus.requestFocus() } } else { val _ = runCatching { first.requestFocus() } }
        }
        heldContinue = null
    }
    // The row (by key) or the carousel the remote is in right now, null when it is elsewhere.
    val focusedSpot = remember { arrayOfNulls<String>(1) }
    // Whether the remote has been in Home in this composition, so the first "no focus" report a
    // freshly built Home makes is not taken for the remote leaving it.
    val homeHad = remember { booleanArrayOf(false) }
    // Back from a folder opened from this Home: its tile takes the remote again.
    val landing = remember(visit) { HomeFolderReturn.landing }
    // The same for a My channels tile.
    val landingChat = remember(visit) { HomeChannelReturn.landing }
    // And for a chat row's See all tile, by the row's key.
    val landingSeeAll = remember(visit) { HomeChannelReturn.seeAll }
    val landingFocus = remember { FocusRequester() }
    // Set once the remote has been put back after the player, which the first row's own focus
    // grab below then leaves alone.
    val restored = remember { booleanArrayOf(false) }
    if (landing != null || landingChat != null || landingSeeAll != null) restored[0] = true
    // Left for another tab: the remote went on purpose, so the player over that tab puts nothing back.
    LaunchedEffect(paneShown) {
        if (!paneShown) {
            focusedSpot[0] = null
            HomeFocusMemory.forget()
        }
    }
    // Each row's tiles, by row key, for putting the remote back into the row it was in.
    val rowFocus = remember { HashMap<String, FocusRequester>() }
    // A row taken off from a hold menu, or put back: the remote goes to the row now in its place.
    if (!touch) {
        androidx.compose.runtime.DisposableEffect(Unit) { onDispose { HomeRowAsk.focused = null } }
        val settled = HomeRowAsk.settled
        val rowsNow by androidx.compose.runtime.rememberUpdatedState(listed)
        val before = remember { settled }
        LaunchedEffect(settled) {
            if (settled == before) return@LaunchedEffect
            repeat(3) { withFrameNanos { } }
            val target = rowsNow.getOrNull(minOf(HomeRowAsk.focusedAt, rowsNow.lastIndex))
            if (runCatching { rowFocus.getValue(target?.key.orEmpty()).requestFocus() }.isFailure) { val _ = runCatching { first.requestFocus() } }
        }
    }
    // The tile of Recently added or a chat's row the remote is on. Read as new rows arrive, before
    // the list lets the old tile go, so only a tile the remote is really on gets a stand-in.
    val tileSpot = remember { arrayOfNulls<TileSpot>(1) }
    val tileStandIn = remember { FocusRequester() }
    val lostTile = remember(listed) { if (touch) null else tileSpot[0]?.let { standInFor(listed, it) } }
    LaunchedEffect(lostTile) {
        val to = lostTile ?: return@LaunchedEffect
        withFrameNanos { }
        val target = if (to.key != null) tileStandIn else rowFocus[to.row] ?: first
        val _ = runCatching { target.requestFocus() }
    }
    // Whether the foot's status line was up last time (WP-93): kept through the retry it offered.
    val footHeld = remember { booleanArrayOf(false) }
    if (!touch) {
        androidx.compose.runtime.DisposableEffect(shellLifecycle) {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                // The player (another activity) covering the shell, with the remote on Home.
                if (event == Lifecycle.Event.ON_STOP && HomeFocusMemory.spot != null) HomeFocusMemory.away = true
            }
            shellLifecycle.addObserver(observer)
            onDispose {
                shellLifecycle.removeObserver(observer)
                // Home left for another page while the app is in use: nothing to put back. Gone
                // because the activity is being destroyed behind the player, it is kept for the
                // Home built when the viewer comes back.
                if (shellLifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) HomeFocusMemory.forget()
            }
        }
    }
    LaunchedEffect(showAsk, rows, windowFocused) {
        val ask = showAsk ?: return@LaunchedEffect
        if (!windowFocused) return@LaunchedEffect
        val series = HomeLaunch.find(ask, rows) ?: return@LaunchedEffect
        opened.open(series)
        HomeLaunch.show.compareAndSet(ask, null)
    }

    // The carousel arrives after the rows under it (Recently added is read last), and a list keeps
    // its first row on screen when something is put above it: Home would open scrolled past the
    // carousel. Until the viewer has scrolled, the carousel's arrival takes Home back to its top.
    // A phone's Home built again after a folder's page, a chat or Settings comes back to the place
    // it was left at, which is the viewer's own scroll too.
    var scrolled by remember { mutableStateOf(touch && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.first { it }
        scrolled = true
    }
    // A refresh does not move the page (user, 2026-11-25): Home keeps its place while rows answer.
    if (touch) HoldPlaceWhileWorking(listState, working = work != WorkStatus.Idle)
    // The name stands below the status bar and fades out as the page scrolls up to it, so it is never
    // drawn under the clock: one name at a time, gone from the list once it would sit under the bar.
    val brandRoomPx = with(LocalDensity.current) { (if (carousel) BRAND_TOP else 4.dp + BRAND_TOP).toPx() }
    val brandFade: () -> Float = { brandFadeOf(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset, brandRoomPx) }
    val brandShown by remember(listState, brandRoomPx) { androidx.compose.runtime.derivedStateOf { brandFade() > 0f } }
    if (touch) {
        // The account's picture leaves with the name, rather than float over the rows' tiles.
        DisposableEffect(listState, brandRoomPx) {
            PhoneHomeTop.shown = brandFade
            onDispose { PhoneHomeTop.shown = { 1f } }
        }
    }
    LaunchedEffect(carousel) {
        // On a television too: a carousel arriving after the rows otherwise sits above the screen,
        // out of reach of Up.
        if (carousel && !scrolled) listState.scrollToItem(0)
        // The carousel gone (no complete page once its fill decided) with the remote on its
        // stand-in: the remote moves to the first row, now at the top, rather than onto nothing.
        if (!carousel && !movedHero && !touch && focusedSpot[0] == FEATURED_KEY) {
            focusedSpot[0] = null
            withFrameNanos { }
            val _ = runCatching { first.requestFocus() }
        }
    }

    // Asked for as the row would be when it first came on screen, and again after a refresh.
    // The carousel is built from the starred chats' newest videos, so while it waits they are asked
    // for straight away, not only once their rows scroll into view (below the fold on a TV they
    // never did, and the carousel waited for good).
    if (recent != null) LaunchedEffect(recent.key, recent.loaded) {
        if (recent.loaded) return@LaunchedEffect
        onRowShown(recent)
        rows.filterIsInstance<HomeRow.Chat>().filterNot { it.loaded }.take(com.tmplayer.ui.browse.HomeViewModel.EAGER_CHATS).forEach(onRowShown)
    }
    val density = LocalDensity.current
    // On a phone Home shares a pager with Chats and stays composed beside it: only while most of
    // it is on screen does the carousel move on or the status bar take its colours from it.
    var shown by remember { mutableStateOf(true) }
    val windowSize = LocalWindowInfo.current.containerSize
    var containerSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val effectiveSize = if (containerSize.width > 0 && containerSize.height > 0) containerSize else windowSize
    val maxWidth = with(density) { effectiveSize.width.toDp() }
    val maxHeight = with(density) { effectiveSize.height.toDp() }
    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { if (it.width > 0 && it.height > 0 && it != containerSize) containerSize = it }
            .then(
                if (touch) {
                    Modifier.onGloballyPositioned { coordinates ->
                        val width = coordinates.size.width
                        shown = width > 0 && coordinates.boundsInWindow().width > width / 2f
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        // Fixed from the window alone, so it is the same before and after the pages arrive. A
        // television takes the window's own height: the pane's is measured a frame later.
        val carouselHeight = if (touch) {
            val card = continueWidth(true) * 9f / 16f
            featuredHeight(maxWidth, maxHeight - under, density.fontScale, card, com.tmplayer.ui.components.LocalBottomChrome.current) + under
        } else tvFeaturedHeight(with(density) { windowSize.height.toDp() })
        val carouselPx = with(density) { carouselHeight.roundToPx() }
        // In touch landscape the shell's floating account picture sits at the top end corner over
        // the rows' vertical band (T2.12): give rows the same ACCOUNT_ROOM end clearance the bars
        // reserve, honouring RTL and any unconsumed display cutout on the end side.
        val touchLandscape = touch && maxWidth > maxHeight
        val layoutDirection = androidx.compose.ui.platform.LocalLayoutDirection.current
        val unconsumedSafeEnd = WindowInsets.safeDrawing
            .only(WindowInsetsSides.End)
            .asPaddingValues()
            .calculateEndPadding(layoutDirection)
        val rowEnd = if (touchLandscape) maxOf(end, unconsumedSafeEnd + ACCOUNT_ROOM) else end
        val rowEndClearance = if (touchLandscape) unconsumedSafeEnd + ACCOUNT_ROOM else 0.dp
        // At rest (scrollOffset == 0) overArt is true so statusGround alpha stays 0f over hero art;
        // once scrolled halfway down the carousel (before the bottom white overview text reaches
        // the status bar clock) overArt turns false so statusGround fades in.
        val pictureShown = carousel && !featured.isNullOrEmpty()
        val overArt by remember(pictureShown, carouselPx) {
            derivedStateOf {
                homeStatusOverArt(
                    pictureShown = pictureShown,
                    firstVisibleIndex = listState.firstVisibleItemIndex,
                    scrollOffsetPx = listState.firstVisibleItemScrollOffset,
                    carouselPx = carouselPx,
                )
            }
        }
        if (touch) StatusIconsOverArt(overArt && shown)
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val lifecycleState by lifecycle.currentStateFlow.collectAsState()
        val heroLower by androidx.compose.runtime.rememberUpdatedState(movedHero)
        val carouselOnScreen by remember {
            derivedStateOf {
                if (heroLower) listState.layoutInfo.visibleItemsInfo.any { it.key == FEATURED_KEY } else listState.firstVisibleItemIndex == 0
            }
        }
        // A sheet or a dialog takes the window's focus, which is what stops the pages moving under it;
        // what is drawn in this window over Home is asked for by name.
        // Asked inside the carousel's own item: read here, the carousel leaving the screen or coming
        // back composed all of Home in the frame of the key.
        val active = {
            heroActive(
                resumed = lifecycleState.isAtLeast(Lifecycle.State.RESUMED),
                windowFocused = windowFocused,
                onScreen = carouselOnScreen && shown,
                covered = opened.series != null || seeAllRow != null || com.tmplayer.ui.browse.HomeCover.up,
            )
        }
        // Tiles here may wear the show's or the film's picture (see LocalOnlineArt); a chat's grid keeps frames.
        val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
        val rowStep = with(density) { TV_DOWN_STEP.toPx() }
        val headerOnArt = !touch && carousel && tvHeader != null
        // Under the TV top bar, Home's own list keeps still while the remote stays in its upper part
        // (the carousel's Play, the first row): the television's default moved every focused item
        // to a fixed height, which scrolled Home down and back each time Play took the remote.
        val barPx = with(density) { TV_BAR_HEIGHT.toPx() }
        // A window less the bar and less the shortest row, which the room below the last one never needs to exceed.
        val endRoom = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp - TV_BAR_HEIGHT - TV_SHORTEST_ROW
        // A row the remote moves into stands just under the bar, its heading in sight, wherever it
        // was reached from, as the web app's and Google TV's rows do. Brought to three tenths of the
        // way down instead, a row reached by Up sat with its heading under the bar and one reached
        // by Down with it in sight; the first row was held at the list's top with its tiles cut off
        // at the screen's foot, and a second Down moved the page that the next Left or Right took
        // back (user, 2026-10-28). Found by where the request lands: inside a row's own place.
        val rowKeys by androidx.compose.runtime.rememberUpdatedState(remember(listed) { listed.mapTo(HashSet()) { it.key } })
        // Without the carousel the bar stands above the list rather than over it.
        val rowLine by androidx.compose.runtime.rememberUpdatedState(if (headerOnArt) barPx else 0f)
        val lastRow by androidx.compose.runtime.rememberUpdatedState(listed.lastOrNull()?.key)
        val focusRoom = with(density) { Tv.FocusClearance.toPx() }
        // The list runs to the screen's foot: a button brought there stays over the overscan, and a
        // first row left where Home opened it stays over the foot strip.
        val safeFoot = with(density) { Tv.SafeV.toPx() }
        val stripRoom = if (touch) 0.dp else tvFootRoom()
        val stripPx by androidx.compose.runtime.rememberUpdatedState(with(density) { stripRoom.toPx() })
        val firstRow by androidx.compose.runtime.rememberUpdatedState(listed.firstOrNull()?.key)
        val carouselAbove by androidx.compose.runtime.rememberUpdatedState(carousel)
        val calm = remember(barPx, listState) {
            calmVertical(barPx) { offset, size, container ->
                val info = listState.layoutInfo
                for (row in info.visibleItemsInfo) {
                    // The item's offset counts from inside the list's top padding; the request's from the list's top.
                    val top = (row.offset - info.viewportStartOffset).toFloat()
                    if (offset < top - 1f || offset + size > top + row.size + 1f) continue
                    // The banner's own buttons: the list goes whole back to its top and stays there.
                    // Play stands low in the banner (past the band's sixty per cent), so the band's
                    // rule took the whole page up by about a third of the screen every time the
                    // remote reached Play, banner half gone.
                    if (row.key == FEATURED_KEY) return@calmVertical minOf(top, 0f)
                    // A line under the last row (the hint, the keep my place card, Edit Home): in sight
                    // whole, nothing moves; else by as little as shows it, never past the bar. The band's
                    // rule threw the page up into the empty room under the list, a sliver of the last row
                    // left over it (Mi TV, 2026-12-23).
                    // Known by its key, the last row may have scrolled out of the window (a short one,
                    // big text). The index covers the effects card, a foot line only when the carousel
                    // stands at the foot.
                    val last = info.visibleItemsInfo.firstOrNull { it.key == lastRow }
                    if (row.key in FOOT_KEYS || (last != null && row.index > last.index)) {
                        val foot = top + row.size
                        return@calmVertical when {
                            top < rowLine -> top - rowLine
                            foot <= container - safeFoot -> 0f
                            else -> minOf(foot - (container - safeFoot) + focusRoom, top - rowLine)
                        }
                    }
                    if (row.key !in rowKeys) return@calmVertical null
                    // With no carousel the first row stands where Home opened it, at the list's very
                    // top, when it fits there whole: taking the start focus must not move the page.
                    if (!carouselAbove && row.key == firstRow && listState.firstVisibleItemIndex == 0) {
                        val scrolledBy = listState.firstVisibleItemScrollOffset
                        if (row.offset - info.viewportStartOffset + scrolledBy + row.size <= container - stripPx) return@calmVertical -scrolledBy.toFloat()
                    }
                    return@calmVertical top - rowLine
                }
                null
            }
        }
        val platformSpec = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
        // The states every tile reads, collected once for Home rather than per tile ([LocalTileShared]).
        val tileShared = com.tmplayer.ui.components.rememberTileShared()
        val hintSlot = remember { com.tmplayer.ui.components.HintSlot() }
        // The hint and a cut name are said at the foot, over the rows' fade ([TvFootStrip]).
        val tileStrip = remember { com.tmplayer.ui.components.TileStrip() }
        CompositionLocalProvider(
            com.tmplayer.ui.components.LocalTileOptionsHint provides tileHint,
            com.tmplayer.ui.components.LocalHintSlot provides hintSlot,
            com.tmplayer.ui.components.LocalTileStrip provides tileStrip.takeIf { !touch },
            LocalOnlineArt provides true,
            com.tmplayer.ui.components.LocalTileShared provides tileShared,
            androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides if (!touch) calm else platformSpec,
        ) {
          // While a See all page stands over Home, the remote cannot move into the rows under it.
          val pageOpen by androidx.compose.runtime.rememberUpdatedState(seeAllRow != null)
          // The last key pressed anywhere on Home, which stops the TV carousel turning once nobody is there.
          val homeIdle = remember { HomeIdle() }
          Column(
              Modifier
                  .fillMaxSize()
                  .then(
                      if (touch) {
                          Modifier
                      } else {
                          Modifier.onPreviewKeyEvent {
                              homeIdle.key(it)
                              keyed[0] = true
                              false
                          }.onFocusChanged { state ->
                              if (state.hasFocus) {
                                  homeHad[0] = true
                              } else if (homeHad[0]) {
                                  homeHad[0] = false
                                  focusedSpot[0] = null
                                  // Moved off Home by the viewer (the top bar, a page over it):
                                  // nothing to put back. Lost because the player covered the
                                  // window, the place is kept.
                                  if (shellLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && windowFocusedNow) HomeFocusMemory.forget()
                              }
                          }
                      },
                  )
                  .focusProperties { onEnter = { if (pageOpen) cancelFocusChange() } }
                  .focusGroup(),
          ) {
            if (!touch && !headerOnArt) tvHeader?.invoke(false)
            StepList(listState) {
                LazyColumn(
                    state = listState,
                    // No keepTopInSight here: with one row it scrolled the page back to the top after `held` had
                    // put the row under the bar, so every Left or Right moved the page up and down (2026-12-21).
                    // The carousel comes back whole by scrollToItem(0) and FEATURED_KEY in `held`.
                    modifier = Modifier.fillMaxSize().glideJumps(horizontal = false).then(
                        if (touch) {
                            Modifier
                        } else {
                            // Down from a row of tiles finds nothing when the next row is wholly below
                            // the screen (the row's own lazy layout answers the search first), which
                            // the carousel at the top made the usual case on Home: the list then moves
                            // down by a row's height and the remote follows into the row that appeared.
                            Modifier.onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                if ((event.key == Key.DirectionDown || event.key == Key.DirectionUp) && staleRepeat(event)) return@onPreviewKeyEvent true
                                // Up the same way: the row above may be wholly over the screen now
                                // that every row stands at the bar.
                                if (event.key == Key.DirectionUp) {
                                    if (focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Up)) return@onPreviewKeyEvent true
                                    if (!listState.canScrollBackward) return@onPreviewKeyEvent false
                                    scope.launch {
                                        listState.scrollBy(-rowStep)
                                        focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Up)
                                    }
                                    return@onPreviewKeyEvent true
                                }
                                if (event.key != Key.DirectionDown) return@onPreviewKeyEvent false
                                if (focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)) return@onPreviewKeyEvent true
                                if (!listState.canScrollForward) return@onPreviewKeyEvent false
                                // The last line is in sight whole: under it is only the room the last row
                                // comes up by, and there is nothing to show by moving into it.
                                val page = listState.layoutInfo
                                val foot = page.visibleItemsInfo.lastOrNull()
                                if (foot != null && foot.index == page.totalItemsCount - 1 &&
                                    foot.offset - page.viewportStartOffset + foot.size <= page.viewportSize.height - safeFoot
                                ) {
                                    return@onPreviewKeyEvent true
                                }
                                // From the last row there is nothing to move into: the list shows what
                                // is left under it (the favourites hint) but keeps the row whole, so the
                                // next Left or Right does not have to bring it back.
                                val lastKey = listed.lastOrNull()?.key
                                if (lastKey != null && focusedSpot[0] == lastKey) {
                                    val info = listState.layoutInfo
                                    val row = info.visibleItemsInfo.firstOrNull { it.key == lastKey } ?: return@onPreviewKeyEvent true
                                    val room = (row.offset - info.viewportStartOffset - barPx).coerceIn(0f, rowStep)
                                    if (room > 0f) scope.launch { listState.scrollBy(room) }
                                    return@onPreviewKeyEvent true
                                }
                                scope.launch {
                                    // In one step, as the rows move: a slide here drew a dozen slow frames.
                                    listState.scrollBy(rowStep)
                                    focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)
                                }
                                true
                            }
                        },
                    ),
                    contentPadding = PaddingValues(
                        top = if (headerOnArt) 0.dp else if (!touch) Tv.FocusClearance else if (carousel) 0.dp else under + 4.dp,
                        // Under the banner the last row must still come up under the bar, however little
                        // stands below it: the hint is one line, so the list keeps that room itself.
                        bottom = when {
                            touch -> if (headerOnArt) maxOf(bottom, endRoom) else bottom
                            // The list's end alone stays clear of the foot strip.
                            headerOnArt -> maxOf(stripRoom, endRoom)
                            else -> stripRoom
                        },
                    ),
                    verticalArrangement = Arrangement.spacedBy(if (touch) ROW_GAP_TOUCH else ROW_GAP_TV),
                ) {
                    if (!touch && topNotice != null) {
                        item(key = NOTICE_KEY, contentType = NOTICE_KEY) {
                            // The bar stands over the list's top while the carousel's picture is there.
                            Box(Modifier.padding(start = start, end = end, top = if (headerOnArt) TV_BAR_HEIGHT else 0.dp)) { topNotice() }
                        }
                    }
                    if (carousel) {
                        if (!touch) item(key = FEATURED_KEY, contentType = FEATURED_KEY) {
                            KeepHeroComposed(paneShown)
                            TvFeaturedCarousel(
                                picks = featured,
                                height = carouselHeight,
                                start = start,
                                end = end,
                                watch = watch,
                                chatTitle = chatTitle,
                                active = active(),
                                inView = carouselOnScreen,
                                onPlay = onPlayNow,
                                onDetails = { pick ->
                                    val series = com.tmplayer.data.HomeFeatured.showOf(pick, rows)
                                    if (series != null) opened.open(series) else onDetails(pick.item, chatTitle(pick.item.chatId))
                                },
                                // With a notice above it, the notice keeps the bar's room instead.
                                header = tvHeader?.takeIf { topNotice == null }?.let { heading -> { heading(true) } },
                                playFocus = tvPlayFocus,
                                detailsFocus = bannerDetails,
                                spot = bannerSpot,
                                idle = homeIdle,
                                modifier = Modifier.onFocusChanged { state ->
                                    if (state.hasFocus) {
                                        // Up from the first row, which moved Home up to stand whole,
                                        // brings the carousel back whole, picture and title.
                                        if (focusedSpot[0] != FEATURED_KEY && (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0)) {
                                            scope.launch { listState.backToHero(heroAt = if (topNotice != null) 1 else 0) }
                                        }
                                        focusedSpot[0] = FEATURED_KEY
                                        HomeFocusMemory.spot = FEATURED_KEY
                                    } else if (focusedSpot[0] == FEATURED_KEY) {
                                        focusedSpot[0] = null
                                    }
                                },
                            )
                        } else item(key = FEATURED_KEY, contentType = FEATURED_KEY) {
                          val holdShow = LocalSeriesHold.current
                          Box {
                            FeaturedCarousel(
                                picks = featured,
                                height = carouselHeight,
                                under = under,
                                start = start,
                                end = end,
                                watch = watch,
                                chatTitle = chatTitle,
                                active = active(),
                                held = { listState.heroHeld() },
                                onPlay = onPlayNow,
                                onDetails = { pick ->
                                    val series = com.tmplayer.data.HomeFeatured.showOf(pick, rows)
                                    if (series != null) opened.open(series) else onDetails(pick.item, chatTitle(pick.item.chatId))
                                },
                                onHold = { pick ->
                                    val series = pick.series
                                    if (series != null) (holdShow ?: opened::open)(series) else onHoldMedia(pick.item, chatTitle(pick.item.chatId))
                                },
                            )
                            // The app's mark and name in the picture's top start corner, under the
                            // status bar, on the content gutter, as the desktop sets them (user,
                            // 2026-10-22). Held sideways it stays there too: the right corner is the
                            // account's picture's (user, 2026-11-25, "TMPl" under the avatar), and the
                            // title's words sit lower, at the start.
                            if (brandShown) PhoneHomeCorner(start, under, fade = brandFade)
                          }
                        }
                    } else if (touch) {
                        // No carousel: the name heads the rows instead.
                        item(key = BRAND_KEY, contentType = BRAND_KEY) {
                            if (brandShown) {
                                PhoneHomeBrand(Modifier.padding(start = start, top = BRAND_TOP, bottom = 4.dp), onArt = false, fade = brandFade)
                            } else {
                                androidx.compose.foundation.layout.Spacer(Modifier.height(BRAND_ROOM))
                            }
                        }
                    }

                    // Right below the carousel, or at the top of the rows without one.
                    if ((fastCard || playCard) && !movedHero) {
                        item(key = FAST_KEY, contentType = FAST_KEY) {
                            if (fastCard) HomeFastModeCard(start, if (touch) rowEnd else end) else HomePlayCard(start, if (touch) rowEnd else end)
                        }
                    }

                    if (touch && topNotice != null) {
                        item(key = NOTICE_KEY, contentType = NOTICE_KEY) {
                            // On Home's gutters, where the migration card sits in the GitHub build.
                            Box(Modifier.padding(start = start, end = rowEnd, top = 8.dp, bottom = 8.dp)) { topNotice() }
                        }
                    }
                    // Never under the demo's notice: the demo is no install to move.
                    if (topNotice == null && migrationBannerShown(touch, com.tmplayer.BuildConfig.UPDATE_CHECK)) {
                        item(key = "migration-banner", contentType = "migration-banner") {
                            MigrationCard(Modifier.padding(start = start, end = rowEnd, bottom = 16.dp, top = 8.dp))
                        }
                    }
                    val rowsOf: androidx.compose.foundation.lazy.LazyListScope.(List<HomeRow>) -> Unit = { part ->
                    // One kind for all of a television's rows: a lazy list learns how a row prepares
                    // ahead per kind, so with one each every row was the first of its kind and was
                    // measured in one piece in the middle of the glide.
                    items(part, key = { it.key }, contentType = { if (touch) it::class else TV_ROW_CONTENT }) { row ->
                        val loaded = row.isLoaded
                        // Asked for whenever the row comes on screen: the model fetches it the first
                        // time, and again only when a refresh passed it by (HomeViewModel.request).
                        androidx.compose.runtime.DisposableEffect(row.key) {
                            onRowSeen(row)
                            onDispose {
                                if (fingerOn == row.key) fingerOn = null
                                onRowLeft(row)
                            }
                        }
                        val isFirst = row === listed.first()
                        val title = homeRowTitle(row, s)
                        // Only a row that leaves something out offers the rest of it.
                        val seeAll: (() -> Unit)? = when (row) {
                            is HomeRow.Continue -> onSeeContinue
                            is HomeRow.WatchLater -> onSeeWatchLater
                            // Always: the list's page is also where it is renamed, taken off Home or deleted.
                            is HomeRow.Listed -> { { onSeeList(row.listId) } }
                            is HomeRow.Chat -> { { if (!touch) HomeChannelReturn.seeAll = row.key; onOpenChat(row.chatId) } }
                            is HomeRow.Recent, is HomeRow.FolderVideos -> { { seeAllKey = row.key } }
                            is HomeRow.NewEpisodes, is HomeRow.Unwatched, is HomeRow.MyChannels, is HomeRow.Folders -> null
                            // Recently added's page, New releases already on.
                            is HomeRow.Releases -> rows.firstOrNull { it is HomeRow.Recent && it.hasMore }?.let { recent -> { freshFrom = row.key; seeAllKey = recent.key } }
                        }?.takeIf { row.hasMore || row is HomeRow.Listed }
                        // On a television "See all" is the row's last tile, where Right past the last
                        // video lands, as a television's rows end (user, 2026-10-28); a phone keeps it
                        // on the heading. On the heading it took a press of its own, Up or Right, and
                        // Up stopping there made going up two presses a row.
                        val seeAllEnd = if (touch || seeAll == null) null else SeeAllEnd(
                            seeAll,
                            poster = row is HomeRow.Recent || row is HomeRow.Releases || row is HomeRow.Chat || row is HomeRow.FolderVideos,
                            label = title,
                            landing = landingFocus.takeIf { row.key == landingSeeAll || row.key == returnTo },
                        )
                        // This row's tiles, for the remote to be put back into: back from its See all
                        // page, or from the player.
                        val tilesFocus = remember { FocusRequester() }
                        if (!touch) androidx.compose.runtime.DisposableEffect(row.key) {
                            rowFocus[row.key] = tilesFocus
                            onDispose { if (rowFocus[row.key] === tilesFocus) rowFocus.remove(row.key) }
                        }
                        val rowSpot = if (touch) {
                            Modifier
                        } else {
                            Modifier.onFocusChanged { state ->
                                if (state.hasFocus) {
                                    focusedSpot[0] = row.key
                                    remoteOn = row.key
                                    HomeFocusMemory.spot = row.key
                                    HomeRowAsk.focused = HomeRowTarget(row.key, title)
                                    HomeRowAsk.focusedAt = listed.indexOf(row)
                                } else if (focusedSpot[0] == row.key) {
                                    focusedSpot[0] = null
                                    remoteOn = null
                                    HomeRowAsk.focused = null
                                }
                            }
                        }
                        val rowTiles = Modifier.focusRequester(tilesFocus)
                        val rowIndex = listed.indexOf(row)
                        fun tileFocus(entry: ShelfEntry, index: Int): Modifier = if (touch) {
                            Modifier
                        } else {
                            Modifier
                                .onFocusChanged { state ->
                                    if (state.hasFocus) {
                                        tileSpot[0] = TileSpot(row.key, rowIndex, entry.key, index)
                                    } else if (tileSpot[0]?.let { it.row == row.key && it.key == entry.key } == true) {
                                        tileSpot[0] = null
                                    }
                                }
                                .then(if (lostTile?.row == row.key && lostTile.key == entry.key) Modifier.focusRequester(tileStandIn) else Modifier)
                        }
                        val heldState = when (row) {
                            is HomeRow.Releases -> releasesScroll
                            is HomeRow.Recent -> recentScroll
                            else -> null
                        }
                        val finger = if (!touch || heldState == null) {
                            Modifier
                        } else {
                            Modifier.pointerInput(row.key) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val down = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).changes.any { it.pressed }
                                        if (down) fingerOn = row.key else if (fingerOn == row.key) fingerOn = null
                                    }
                                }
                            }
                        }
                        Column(joinMotion(few = true).then(rowSpot).then(finger)) {
                            RowHeading(
                                title,
                                start = start,
                                end = rowEnd,
                                seeAll = seeAll.takeIf { touch },
                                onHold = edit?.let { { it.open(row.key, title) } }.takeIf { touch },
                                mark = (row as? HomeRow.FolderVideos)?.let { folder -> { FolderHeadingMark(folder.folderId, layout.folderMarks) } },
                                // Its name is long for a phone: wrapped rather than cut.
                                lines = if (row is HomeRow.Releases) 3 else 1,
                                under = touch && releasesNote && row is HomeRow.Releases,
                                after = if (!touch && releasesNote && row is HomeRow.Releases) ({ ReleasesNoteLine(start = 0.dp, end = 0.dp, onHide = hideReleases) }) else null,
                            )
                            if (touch && releasesNote && row is HomeRow.Releases) ReleasesNoteLine(start, rowEnd, hideReleases)
                            if (!loaded) {
                                PlaceholderRow(start, endClearance = rowEndClearance, poster = row is HomeRow.Recent || row is HomeRow.Chat || row is HomeRow.FolderVideos)
                                return@Column
                            }
                            when (row) {
                                is HomeRow.Continue -> TileRow(start, end, rowTiles, endClearance = rowEndClearance, seeAll = seeAllEnd?.copy(width = continueWidth(touch))) {
                                    items(row.records, key = { "r-${it.chatId}_${it.messageId}" }) { record ->
                                        val key = SettingsStore.progressKey(record.chatId, record.messageId)
                                        LaunchedEffect(key) { onArtWanted(record) }
                                        val item = art[key] ?: remember(record) { record.toMediaItem() }
                                        val chat = record.chatTitle.ifEmpty { chatTitle(record.chatId) }
                                        val strings = LocalStrings.current
                                        // Parsed once per card, not on each recomposition of the tile.
                                        val lines = remember(item, strings) { continueLines(item, strings) }
                                        val facts = telegramFacts(chat, item)
                                        val factsLine = remember(lines, facts) { continueFactsLine(lines, facts) }
                                        val pick = homeCardPick(
                                            item, chat,
                                            onClick = { com.tmplayer.ui.components.SensitiveGate.openOrReveal(item) { onResume(record) } },
                                            onHold = {
                                                heldContinue = key to row.records.indexOf(record)
                                                onHoldMedia(item, chat)
                                            },
                                        )
                                        VideoTile(
                                            // The name under the picture, then Telegram's facts; none on the picture.
                                            title = lines.title,
                                            selected = pick.selected,
                                            onClick = pick.onClick,
                                            // The detail panel, as on every other tile here: it already
                                            // offers Resume, Start over and Mark watched for a video with
                                            // a saved place.
                                            onLongClick = pick.onLongClick,
                                            needsInternet = offlineHome.offline && !offlineHome.plays(record.chatId, record.messageId),
                                            modifier = Modifier.width(continueWidth(touch))
                                                .then(if (isFirst && record === row.records.first()) Modifier.focusRequester(first) else Modifier)
                                                .then(if (record === continueStandIn) Modifier.focusRequester(continueRefocus) else Modifier),
                                            meta = { ink -> CaptionLine(factsLine, ink) },
                                        ) {
                                            ContinueCardArt(record, item, Modifier.fillMaxSize())
                                        }
                                    }
                                }
                                is HomeRow.WatchLater, is HomeRow.Listed -> {
                                    // A named list (HX43) draws as Watch later does: its cards are the same lines, a show as one.
                                    val laterRecords = if (row is HomeRow.WatchLater) row.records else (row as HomeRow.Listed).records
                                    TileRow(start, end, rowTiles, endClearance = rowEndClearance, seeAll = seeAllEnd?.copy(width = wideWidth(touch))) {
                                    items(laterRecords, key = { "l-${it.id}" }) { record ->
                                        LaunchedEffect(record.key) { onLaterArtWanted(record) }
                                        val known = art[record.key] ?: remember(record) { record.toMediaItem() }
                                        // Offline: a video in Downloads says so, as every grid tile does (PL-13).
                                        val downloaded = offlineHome.offline && record.key in offlineHome.downloadedKeys
                                        val item = remember(known, downloaded) { if (downloaded) known.withLocality(MediaItem.Locality.Downloaded) else known }
                                        val holdShow = LocalSeriesHold.current
                                        val stub = remember(record) { record.stubSeries() }
                                        val chat = record.chatTitle.ifEmpty { chatTitle(record.chatId) }
                                        // A show's card opens and holds as ever: it is not one video to tick.
                                        val pick = if (record.isShow) null else homeCardPick(item, chat, { onOpenWatchLater(record) }) { onHoldMedia(item, chat) }
                                        MediaCard(
                                            item = item,
                                            watched = if (record.isShow) null else watch.point(item),
                                            // A show saved whole (HX20) is named as the show, its episode's picture on it.
                                            title = record.title.takeIf { record.isShow },
                                            selected = pick?.selected,
                                            onClick = pick?.onClick ?: { onOpenWatchLater(record) },
                                            // The detail panel, which offers Remove from Watch later; a show's menu for a show.
                                            onLongClick = if (pick != null) {
                                                pick.onLongClick
                                            } else if (stub != null && holdShow != null) {
                                                { holdShow(stub) }
                                            } else {
                                                { onHoldMedia(item, chat) }
                                            },
                                            dense = touch,
                                            needsInternet = !record.isShow && offlineHome.offline && !offlineHome.plays(item),
                                            modifier = Modifier.width(wideWidth(touch))
                                                .then(if (isFirst && record === laterRecords.first()) Modifier.focusRequester(first) else Modifier),
                                        )
                                    }
                                }
                                }
                                // The tile's own inset is taken back, so the pictures line up with the heading.
                                is HomeRow.MyChannels -> TileRow(
                                    start - HomeTileInset, end, rowTiles,
                                    // Back from a chat opened here: the row starts at that tile.
                                    row = rememberLazyListState(row.channels.indexOfFirst { it.id == landingChat }.coerceAtLeast(0)),
                                    endClearance = rowEndClearance,
                                ) {
                                    items(row.channels, key = { "c-${it.id}" }) { chat ->
                                        val interactions = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                                        val focused = interactions.collectIsFocusedAsState()
                                        HomeChannelTile(
                                            chat,
                                            width = if (touch) CHANNEL_TILE_TOUCH else CHANNEL_TILE_TV,
                                            focused = focused.takeUnless { touch },
                                            press = com.tmplayer.ui.components.rememberPressSink(interactions, com.tmplayer.ui.components.Micro.PillPressScale),
                                            quietFor = SINCE_LAST_INPUT,
                                            modifier = Modifier
                                                .then(if (isFirst && chat === row.channels.firstOrNull()) Modifier.focusRequester(first) else Modifier)
                                                .then(if (chat.id == landingChat) Modifier.focusRequester(landingFocus) else Modifier)
                                                .homeTilePlace(touch, focused)
                                                .origin(interactions)
                                                .holdable(interactions, onClick = { if (!touch) HomeChannelReturn.landing = chat.id; onOpenChat(chat.id) }, onHold = { edit?.open(row.key, title) }),
                                        )
                                    }
                                }
                                is HomeRow.Folders -> {
                                    // Back from a folder opened here: the row starts at that tile.
                                    val landingAt = row.folders.indexOfFirst { it.id == landing }.coerceAtLeast(0)
                                    val marks = com.tmplayer.ui.components.rememberFolderMarks(row.folders, layout.folderMarks)
                                    TileRow(start - HomeTileInset, end, rowTiles, row = rememberLazyListState(landingAt), endClearance = rowEndClearance) {
                                        items(row.folders, key = { "f-${it.id}" }) { folder ->
                                            val interactions = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                                            val focused = interactions.collectIsFocusedAsState()
                                            HomeFolderTile(
                                                folder,
                                                marks.getValue(folder.id),
                                                width = if (touch) CHANNEL_TILE_TOUCH else CHANNEL_TILE_TV,
                                                focused = focused.takeUnless { touch },
                                                press = com.tmplayer.ui.components.rememberPressSink(interactions, com.tmplayer.ui.components.Micro.PillPressScale),
                                                modifier = Modifier
                                                    .then(if (isFirst && folder === row.folders.firstOrNull()) Modifier.focusRequester(first) else Modifier)
                                                    .then(if (folder.id == landing) Modifier.focusRequester(landingFocus) else Modifier)
                                                    .homeTilePlace(touch, focused)
                                                    .origin(interactions)
                                                    .holdable(interactions, onClick = { onOpenFolder(folder.id) }, onHold = { edit?.openFolder(row.key, title, folder, row.folders) }),
                                            )
                                        }
                                    }
                                }
                                is HomeRow.NewEpisodes -> TileRow(start, end, rowTiles, endClearance = rowEndClearance) {
                                    items(row.episodes, key = { "n-${it.item.id}" }) { episode ->
                                        val item = episode.item
                                        val chat = chatTitle(item.chatId)
                                        // The show's name, then which episode: the file name would say the
                                        // same less readably. Under it Telegram's facts, as on every other
                                        // row; the New badge on the art says it is new.
                                        // A television cuts a long title at its end, so there the code
                                        // leads the line of facts instead, where nothing cuts it.
                                        val codeBelow = !touch && episode.show.isNotBlank()
                                        val pick = homeCardPick(item, chat, { onPlay(item, chat) }) { onHoldMedia(item, chat) }
                                        MediaCard(
                                            item = item,
                                            watched = null,
                                            selected = pick.selected,
                                            onClick = pick.onClick,
                                            onLongClick = pick.onLongClick,
                                            dense = touch,
                                            title = when {
                                                episode.show.isBlank() -> episode.code
                                                codeBelow -> episode.show
                                                else -> "${episode.show}  ·  ${episode.code}"
                                            },
                                            badge = { NewBadge(compact = touch) },
                                            needsInternet = offlineHome.needsInternet(item),
                                            meta = { ink ->
                                                val facts = telegramFacts(chat, item)
                                                val line = if (codeBelow) listOf(episode.code, facts).filter { it.isNotEmpty() }.joinToString(DOT_SEPARATOR) else facts
                                                CaptionLine(line, ink)
                                            },
                                            modifier = Modifier.width(wideWidth(touch))
                                                .then(if (isFirst && episode === row.episodes.first()) Modifier.focusRequester(first) else Modifier),
                                        )
                                    }
                                }
                                is HomeRow.FolderVideos -> ShelfRows(row.entries, watch, touch, isFirst, first, chatTitle, onPlay, onHoldMedia, start, end, rowTiles, seeAllEnd, endClearance = rowEndClearance, tileFocus = ::tileFocus) { opened.open(it) }
                                is HomeRow.Releases -> {
                                    // Back from its See all page, the remote lands on this row again.
                                    if (!touch) LaunchedEffect(returnTo) {
                                        if (returnTo != row.key) return@LaunchedEffect
                                        withFrameNanos {}
                                        val _ = runCatching { tilesFocus.requestFocus() }
                                        returnTo = null
                                    }
                                    ShelfRows(row.entries, watch, touch, isFirst, first, chatTitle, onPlay, onHoldMedia, start, end, rowTiles, seeAllEnd, state = heldState, endClearance = rowEndClearance, tileFocus = ::tileFocus) { opened.open(it) }
                                }
                                is HomeRow.Unwatched -> ShelfRows(row.entries, watch, touch, isFirst, first, chatTitle, onPlay, onHoldMedia, start, end, rowTiles, seeAllEnd, endClearance = rowEndClearance, tileFocus = ::tileFocus) { opened.open(it) }
                                is HomeRow.Chat -> ShelfRows(row.entries, watch, touch, isFirst, first, { row.title }, onPlay, onHoldMedia, start, end, rowTiles, seeAllEnd, endClearance = rowEndClearance, tileFocus = ::tileFocus) { opened.open(it) }
                                is HomeRow.Recent -> if (row.noneChosen) {
                                    com.tmplayer.ui.browse.HomeNoneChosenCard(
                                        start = start,
                                        end = rowEnd,
                                        focus = if (isFirst) first else null,
                                    )
                                } else {
                                    // Its tiles alone, as every row: the rest is on its See all page,
                                    // which reads on through Home's chats. Read on in the row itself,
                                    // it asked Telegram for more each time it neared its end, on every
                                    // device (user, 2026-10-28: fewer requests, and See all for the rest).
                                    // Back from its See all page, the remote lands on this row's See all again.
                                    if (!touch) LaunchedEffect(returnTo) {
                                        if (returnTo != row.key) return@LaunchedEffect
                                        withFrameNanos {}
                                        if (!runCatching { landingFocus.requestFocus() }.getOrDefault(false)) {
                                            val _ = runCatching { tilesFocus.requestFocus() }
                                        }
                                        returnTo = null
                                    }
                                    ShelfRows(row.drawn, watch, touch, isFirst, first, chatTitle, inOrder(row.drawn, onPlay), onHoldMedia, start, end, rowTiles, seeAllEnd, state = heldState, endClearance = rowEndClearance, tileFocus = ::tileFocus) { opened.open(it) }
                                }
                            }
                            // "Keep my place on all my devices?" (FQ12), right under Continue watching and
                            // only when that row has a card. The remote never lands on it by itself.
                            if (hintsOn && !fastCard && keepPlace?.visible == true && row is HomeRow.Continue && row.records.isNotEmpty()) {
                                KeepPlaceCard(
                                    onYes = keepPlace::yes, onNotNow = keepPlace::notNow, start = start, end = rowEnd,
                                    modifier = Modifier.padding(top = 16.dp), found = keepPlace.found, offer = keepPlace.offer,
                                    onUseOffer = keepPlace::useOffer, offerGate = offerGate, onSeen = keepPlace::shown,
                                )
                            }
                            // Under Continue watching, or under the first row when there is none.
                            if (sponsorCard && sponsor != null && row === (listed.firstOrNull { it is HomeRow.Continue } ?: listed.firstOrNull())) {
                                com.tmplayer.ui.about.SponsorCard(
                                    text = s.supportPlaceCard,
                                    onOpen = { sponsor.open(com.tmplayer.data.SponsorPlace.Home) },
                                    onDismiss = { sponsor.remindLater(com.tmplayer.data.SponsorPlace.Home) },
                                    modifier = Modifier.padding(start = start, end = rowEnd, top = 12.dp),
                                    art = androidx.compose.ui.res.painterResource(com.tmplayer.R.drawable.clay_sponsor),
                                )
                            }
                        }
                    }
                    }
                    // The rows, with the carousel where Edit Home put it when that is not the top.
                    val cut = if (movedHero) heroSlot.coerceAtMost(listed.size) else listed.size
                    rowsOf(listed.subList(0, cut))
                    if (movedHero) item(key = FEATURED_KEY, contentType = FEATURED_KEY) {
                        if (touch) {
                            FeaturedCarousel(
                                picks = featured, height = carouselHeight, under = 0.dp, start = start, end = end, watch = watch,
                                chatTitle = chatTitle, active = active(), onPlay = onPlayNow, held = { listState.heroHeld() },
                                onDetails = { pick ->
                                    val series = com.tmplayer.data.HomeFeatured.showOf(pick, rows)
                                    if (series != null) opened.open(series) else onDetails(pick.item, chatTitle(pick.item.chatId))
                                },
                                onHold = { pick -> onHoldMedia(pick.item, chatTitle(pick.item.chatId)) },
                            )
                        } else {
                            TvFeaturedCarousel(
                                picks = featured, height = carouselHeight, start = start, end = end, watch = watch,
                                chatTitle = chatTitle, active = active(), onPlay = onPlayNow,
                                onDetails = { pick ->
                                    val series = com.tmplayer.data.HomeFeatured.showOf(pick, rows)
                                    if (series != null) opened.open(series) else onDetails(pick.item, chatTitle(pick.item.chatId))
                                },
                                header = null, playFocus = lowerPlay, detailsFocus = bannerDetails, spot = bannerSpot, idle = homeIdle,
                                modifier = Modifier.onFocusChanged { state ->
                                    if (state.hasFocus) {
                                        focusedSpot[0] = FEATURED_KEY
                                        HomeFocusMemory.spot = FEATURED_KEY
                                    } else if (focusedSpot[0] == FEATURED_KEY) {
                                        focusedSpot[0] = null
                                    }
                                },
                            )
                        }
                    }
                    if ((fastCard || playCard) && movedHero) {
                        item(key = FAST_KEY, contentType = FAST_KEY) {
                            if (fastCard) HomeFastModeCard(start, if (touch) rowEnd else end) else HomePlayCard(start, if (touch) rowEnd else end)
                        }
                    }
                    rowsOf(listed.subList(cut, listed.size))
                    // Rows that could not be read, or a Telegram slow enough that rows are still out,
                    // said under the last row with Try again (WP-93, LS-06): before this a failed row
                    // went empty and vanished, and a stall dropped the rows still out, both silently.
                    // In the foot, so it never pushes a row; reached with Down from the last row. On a
                    // phone a failure of every row is the line under the title's to say.
                    val footWork: WorkStatus? = when {
                        work is WorkStatus.Partial -> work
                        work is WorkStatus.Failed && !touch -> work
                        // Kept through the retry it offered, so focus on Try again has somewhere to go.
                        footHeld[0] && work is WorkStatus.Syncing -> work
                        else -> null
                    }
                    footHeld[0] = footWork != null
                    if (footWork != null || stalled) {
                        item(key = WORK_FOOT_KEY, contentType = WORK_FOOT_KEY) {
                            Box(Modifier.fillMaxWidth().padding(start = start, end = rowEnd, top = 8.dp)) {
                                if (footWork != null) {
                                    com.tmplayer.ui.components.WorkStatusLine(
                                        status = footWork,
                                        asked = true,
                                        onRetry = onRetryRows,
                                        sendLogs = { com.tmplayer.ui.settings.SendLogsButton() },
                                        // Try again leaves focus on the last row, never on a line that goes.
                                        focusAfterRetry = if (touch) null else listed.lastOrNull()?.let { rowFocus[it.key] },
                                    )
                                } else {
                                    // The desktop's slow line (HomeStalledLine): "Telegram is slow to answer", Retry.
                                    com.tmplayer.ui.components.WorkStatusLine(
                                        shown = com.tmplayer.ui.components.ShownWork(WorkStatus.Syncing(), slow = true),
                                        asked = true,
                                        onRetry = onRefresh,
                                        focusAfterRetry = if (touch) null else listed.lastOrNull()?.let { rowFocus[it.key] },
                                    )
                                }
                            }
                        }
                    }
                    // Where the starred chats' rows would be, a card saying how to get them; otherwise a
                    // Home of Continue watching alone gives no clue that it could hold more. Never
                    // focusable but for its Not now button, and the way to star a chat is in the chat
                    // list, which the hint names.
                    if (noFavourites && hintsOn) {
                        item(key = FAVOURITES_HINT_KEY, contentType = FAVOURITES_HINT_KEY) {
                            val context = androidx.compose.ui.platform.LocalContext.current
                            val settings = remember { SettingsStore(context.applicationContext) }
                            val card = com.tmplayer.ui.components.rememberCardDismissal(
                                com.tmplayer.data.CardIds.FAVOURITES_HINT, settings,
                                // The card moves the remote up itself ([FavouritesHintCard]); a second move here
                                // climbed one row too many while the list shrank (.hack//, 2026-12-18).
                                refocus = null,
                            )
                            if (card.shown && touch && onChooseFavourites != null) {
                                // A phone's card has a button: "press and hold" in a card was an
                                // instruction to find a gesture (Raju 4.4).
                                FavouritesHintCard(
                                    s.homeFavouritesStar,
                                    start = start,
                                    end = rowEnd,
                                    buttonLabel = s.homeFavouritesChoose,
                                    onChoose = onChooseFavourites,
                                    onDismiss = card.dismiss,
                                )
                            } else if (card.shown) {
                                FavouritesHintCard(s.homeFavouritesHint(if (touch) "phone" else "tv"), start = start, end = rowEnd, onDismiss = card.dismiss)
                            }
                        }
                    }
                    // No Continue watching row, and another device found to sync: the question, at the foot.
                    if (hintsOn && !fastCard && keepPlace?.atFoot(listed) == true) {
                        item(key = KEEP_PLACE_KEY, contentType = KEEP_PLACE_KEY) {
                            KeepPlaceCard(
                                onYes = keepPlace::yes, onNotNow = keepPlace::notNow, start = start, end = rowEnd,
                                modifier = Modifier.padding(top = 16.dp), found = keepPlace.found, offer = keepPlace.offer,
                                onUseOffer = keepPlace::useOffer, offerGate = offerGate, onSeen = keepPlace::shown,
                            )
                        }
                    }
                    item(key = EDIT_HOME_KEY, contentType = EDIT_HOME_KEY) {
                        Box(Modifier.fillMaxWidth().padding(start = start, end = rowEnd, top = 8.dp), contentAlignment = Alignment.Center) {
                            EditHomeButton(onClick = onOpenHomeSettings)
                        }
                    }
                }
            }
          }
        }
        if (touch && under > 0.dp) HomeStatusGround(overArt, under)
        if (!touch) {
            TvFootStrip(
                name = { tileStrip.name },
                hint = { tileStrip.hint },
                modifier = Modifier.align(Alignment.BottomCenter),
                ground = Tone.background,
            )
        }
        ScrollToTop(listState)
        // Home's rows are not in an order a bubble could name, so the handle carries no label.
        FastScroller(listState)
    }

    // The carousel alone on Home (every row off in Settings): the remote stands on its Play.
    val carouselOnly = !touch && carousel && listed.isEmpty() && !featured.isNullOrEmpty()
    LaunchedEffect(carouselOnly) {
        if (!carouselOnly || HomeFocusMemory.away || !mayTakeFocus()) return@LaunchedEffect
        withFrameNanos { }
        tvPlayFocus?.let { play -> val _ = runCatching { play.requestFocus() } }
    }

    // Somewhere for the remote to stand the moment Home opens. Keyed on the first row, so a row
    // arriving above (Continue appearing after a first play) moves focus to the new top.
    // The banner arriving after the first row has taken the remote (the starred chats are read
    // last): the remote moves up onto its Play, but only while nothing has been pressed yet.
    // Not when the banner leads with a new title and Continue watching is the first row: a
    // habitual OK on the start focus must resume what the viewer is watching, not start something
    // new (PL-1), so the remote stays on the first Continue card then.
    val continueLeads = continueStartsTheRemote(listed.firstOrNull(), featured)
    val bannerUp = !touch && carousel && !featured.isNullOrEmpty() && !continueLeads
    LaunchedEffect(bannerUp) {
        if (!bannerUp || keyed[0] || HomeFocusMemory.away || restored[0] || !mayTakeFocus()) return@LaunchedEffect
        withFrameNanos { }
        if (keyed[0] || focusedSpot[0] == FEATURED_KEY) return@LaunchedEffect
        val _ = runCatching { tvPlayFocus?.requestFocus() }
        listState.scrollToItem(0)
    }
    val firstKey = listed.firstOrNull()?.key
    val firstReady = listed.firstOrNull()?.isLoaded == true
    LaunchedEffect(firstKey, firstReady) {
        // Back from the player the remote goes back where it was (below), and a row arriving
        // above afterwards (Continue watching after a first play) does not move it.
        if (!touch && (HomeFocusMemory.away || HomeFolderReturn.landing != null || HomeChannelReturn.landing != null || HomeChannelReturn.seeAll != null || (restored[0] && focusedSpot[0] != null))) return@LaunchedEffect
        if (!touch && firstReady && mayTakeFocus()) {
            // The banner first when there is one: the top of the page is where the remote starts,
            // and a ring on a card under a whole banner was a second thing that looked selected.
            val banner = tvPlayFocus?.takeIf { carousel && !featured.isNullOrEmpty() && !continueLeads }
            val onBanner = banner != null
            val target = banner ?: first
            val _ = runCatching { target.requestFocus() }
            // A row of channel or folder tiles is composed a frame after the list: ask again until one
            // holds the remote, or the first key press only wakes the focus.
            for (frame in 0 until RESTORE_FRAMES) {
                if (focusedSpot[0] != null || keyed[0]) break
                withFrameNanos { }
                val _ = runCatching { target.requestFocus() }
            }
            // The focused row asks to be brought into view with room round it, which scrolled the
            // carousel above it half away; Home opens at its top, the carousel whole over the row.
            // The same for a card above the first row (the effects card), with no carousel: the
            // start focus must not have scrolled it away.
            withFrameNanos { }
            val firstAt = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == firstKey }?.index ?: 0
            if (carousel || firstAt > 0) listState.scrollToItem(0)
        }
    }

    // Back from the player (or anything else that covered the app) the remote goes back to the
    // carousel's Play or the row it was on. The player is another activity: the shell's view lost
    // the focus behind it, or was built again from scratch where the system had destroyed it, and
    // either way the remote came back to the first thing on screen, the top bar's Home tab.
    // Held for a few frames, so whatever else takes the focus as the shell comes back (the
    // window's own first focus) is put right.
    val shellResumed = shellState.isAtLeast(Lifecycle.State.RESUMED)
    if (!touch) LaunchedEffect(shellResumed, windowFocused, firstReady) {
        if (!shellResumed || !windowFocused || !firstReady || !HomeFocusMemory.away) return@LaunchedEffect
        HomeFocusMemory.away = false
        val spot = HomeFocusMemory.spot ?: return@LaunchedEffect
        restored[0] = true
        // The carousel's lazy index is 0; the rows follow it.
        suspend fun putBack(): Boolean {
            if (spot == FEATURED_KEY && movedHero) {
                if (listState.layoutInfo.visibleItemsInfo.none { it.key == FEATURED_KEY }) {
                    listState.scrollToItem(heroSlot.coerceAtMost(listed.size))
                    withFrameNanos { }
                }
                return runCatching { if (bannerSpot.intValue == 1) bannerDetails.requestFocus() else lowerPlay.requestFocus() }.isSuccess
            }
            if (spot == FEATURED_KEY) {
                val play = tvPlayFocus ?: return false
                if (!carousel) return false
                // Offset too: Down from Play moves a tall carousel up inside item 0, which the
                // index alone does not show, and Play came back with the carousel shifted.
                if (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0) listState.scrollToItem(0)
                // The button it was on: Details when that was it.
                return runCatching { if (bannerSpot.intValue == 1) bannerDetails.requestFocus() else play.requestFocus() }.isSuccess
            }
            val at = listed.indexOfFirst { it.key == spot }
            if (at < 0) return false
            val index = at + if (carousel || (movedHero && at >= heroSlot)) 1 else 0
            if (listState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
                listState.scrollToItem(index)
                withFrameNanos { }
            }
            val tiles = rowFocus[spot] ?: return false
            return runCatching { tiles.requestFocus() }.isSuccess
        }
        var settled = 0
        for (frame in 0 until RESTORE_FRAMES) {
            withFrameNanos { }
            if (focusedSpot[0] == spot) {
                if (++settled >= RESTORE_SETTLED_FRAMES) break
                continue
            }
            settled = 0
            if (!putBack()) break
        }
        // The place is gone (the row emptied or the carousel left): the first row, as Home opens.
        if (focusedSpot[0] == null) { val _ = runCatching { first.requestFocus() } }
    }

    LaunchedEffect(landing, landingChat, landingSeeAll, firstReady, visit) {
        if ((landing == null && landingChat == null && landingSeeAll == null) || !firstReady) return@LaunchedEffect
        val at = listed.indexOfFirst {
            when {
                landingSeeAll != null -> it.key == landingSeeAll
                landingChat != null -> it is HomeRow.MyChannels
                else -> it.key == com.tmplayer.data.HomeOrder.FOLDERS
            }
        }
        if (!touch && at >= 0) {
            val index = at + if (carousel || (movedHero && at >= heroSlot)) 1 else 0
            val spot = listed[at].key
            listState.scrollToItem(index)
            var settled = 0
            for (frame in 0 until RESTORE_FRAMES) {
                withFrameNanos { }
                if (focusedSpot[0] == spot) {
                    if (++settled >= RESTORE_SETTLED_FRAMES) break
                } else {
                    settled = 0
                    val _ = runCatching { landingFocus.requestFocus() }
                }
            }
        }
        HomeFolderReturn.landing = null
        HomeChannelReturn.landing = null
        HomeChannelReturn.seeAll = null
        // The tile is gone: the first row, as Home opens.
        if (!touch && focusedSpot[0] == null) { val _ = runCatching { first.requestFocus() } }
    }

    seeAllRow?.takeIf { paneShown }?.let { row ->
        RowSeeAll(
            row = row,
            startFresh = freshFrom != null,
            title = homeRowTitle(row, LocalStrings.current),
            feed = remember(row.key) { feedOf(row) },
            watch = watch,
            start = start,
            end = end,
            bottom = bottom,
            chatTitle = chatTitle,
            onPlay = onPlay,
            onHold = onHoldMedia,
            onOpenSeries = { opened.open(it) },
            onClose = {
                returnTo = freshFrom ?: row.key
                freshFrom = null
                seeAllKey = null
            },
        )
    }
    // Not composed behind another tab: its Back would answer for a page nobody can see.
    opened.series?.takeIf { paneShown }?.let { series ->
        SeriesOpened(
            series = series,
            watch = watch,
            onPlay = { onPlayNow(it, chatTitle(it.chatId)) },
            onDismiss = { opened.open(null) },
            onLongClick = { onHoldMedia(it, chatTitle(it.chatId)) },
            onDownload = onDownloadSeason,
            // Home is outside every chat: the page names the show's and goes to it (HX20).
            chatTitle = chatTitle(series.cover.chatId),
            onOpenChat = { opened.open(null); onOpenChat(series.cover.chatId) },
        )
    }
}

/**
 * Home with no rows to show: every row off, still loading, or a first run. Apart from [HomePane],
 * whose one method was over the size the check allows (scripts/perf/check-method-size.py).
 */
@Composable
private fun HomeWithoutRows(
    allOff: Boolean,
    under: Dp,
    start: Dp,
    touch: Boolean,
    tvHeader: (@Composable (onArt: Boolean) -> Unit)?,
    rowsReady: Boolean,
    fromSaved: Boolean,
    allWatched: Boolean,
    noNetwork: kotlinx.coroutines.flow.Flow<Boolean>,
    mayTakeFocus: () -> Boolean,
    onRefresh: () -> Unit,
    onOpenSection: (BrowseSection) -> Unit,
    onOpenHomeSettings: () -> Unit,
    fastCard: Boolean,
) {
    val s = LocalStrings.current
    // Fast mode's card stands where the first row would, and scrolls with what is under it. Not
    // over the placeholders: the carousel coming in would move it under the remote.
    val card: @Composable () -> Unit = { if (fastCard) HomeFastModeCard(0.dp, 0.dp) }
    if (allOff) {
        LaunchedEffect(Unit) { HomeFirstPaint.markReady() }
        val focus = remember { FocusRequester() }
        Column(Modifier.fillMaxSize().padding(top = under)) {
            tvHeader?.invoke(false)
            if (touch) PhoneHomeBrand(Modifier.padding(start = start, top = BRAND_TOP), onArt = false)
            Box(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = if (touch) 16.dp else 72.dp, vertical = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    card()
                    com.tmplayer.ui.browse.HomeOffCard(onSettings = onOpenHomeSettings, focus = focus)
                }
            }
        }
        // The remote lands on the one thing there is to press, unless the top bar holds it.
        if (!touch) LaunchedEffect(Unit) { if (mayTakeFocus()) { val _ = runCatching { focus.requestFocus() } } }
        return
    }
    LaunchedEffect(Unit) { HomeFirstPaint.markReady() }
    // Rows still being built: the placeholders, not the first run's card. Telegram slow,
    // however slow (a TV stick took up to 35 s for its first rows, 2026-12-07), never gives way
    // to the card; only a device with no network does, after a while, so a first run offline
    // still says what to do ([HomeWait]).
    // Offline, the rows are also held till the download index and watch cache have been read.
    val held = !rowsReady || !LocalOfflineHome.current.settled
    val givenUp by remember(held, noNetwork) {
        if (held) HomeWait.givenUp(noNetwork) else kotlinx.coroutines.flow.flowOf(false)
    }.collectAsState(initial = false)
    if (held && !givenUp) {
        // Why the placeholders and not rows, once each time they come up (`adb logcat -s tm-perf`):
        // no rows handed to Home yet, and whether it waits on an answer or on the offline reads.
        val offlineSettled = LocalOfflineHome.current.settled
        LaunchedEffect(Unit) {
            com.tmplayer.data.PerfLog.note("home placeholders: no rows built yet (rows ready $rowsReady, offline reads done $offlineSettled)")
        }
        // Placeholder rows under the heading, and from a second on the words for them (LS-05):
        // a heading over a blank page for up to ten seconds read as a Home that had broken.
        Column(Modifier.fillMaxSize().padding(top = under)) {
            tvHeader?.invoke(false)
            if (touch) PhoneHomeBrand(Modifier.padding(start = start, top = BRAND_TOP), onArt = false)
            HomeRowsWaiting(
                start = start,
                touch = touch,
                label = s.homeLoadingRows,
                onRetry = onRefresh,
                stallAfterMs = if (fromSaved) HomeWait.SAVED_STALL_MS else com.tmplayer.ui.components.SkeletonTimeouts.STILL_LOADING_AFTER_MS,
            )
        }
        return
    }
    // Nothing played and nothing starred: a first run, so say how to get a first video in.
    Column(Modifier.fillMaxSize().padding(top = under)) {
        tvHeader?.invoke(false)
        if (touch) PhoneHomeBrand(Modifier.padding(start = start, top = BRAND_TOP), onArt = false)
        Box(Modifier.fillMaxSize()) { FirstVideoEmpty(onOpenSection, allWatched, onOpenHomeSettings, above = card) }
    }
}

/** The page's ground behind a phone's status bar, once the rows run up under it. */
@Composable
private fun HomeStatusGround(overArt: Boolean, under: Dp) {
    val ground by androidx.compose.animation.core.animateFloatAsState(
        if (overArt) 0f else 1f,
        com.tmplayer.ui.theme.Motion.standard(com.tmplayer.ui.theme.Motion.Fast),
        label = "statusGround",
    )
    val background = Tone.background
    Box(
        Modifier
            .fillMaxWidth()
            .height(under + 48.dp)
            .graphicsLayer { alpha = ground }
            .drawWithCache {
                // Whole behind the clock and the icons, so no heading reads through them,
                // then the soft fade under the bar.
                val solid = under.toPx()
                val brush = com.tmplayer.ui.theme.Scrims.statusTop(background, size.height - solid)
                onDrawBehind {
                    drawRect(background, size = size.copy(height = solid))
                    translate(top = solid) { drawRect(brush, size = size.copy(height = size.height - solid)) }
                }
            },
    )
}

/** Whether Home's carousel may turn and fill: in front, in sight and with nothing over it. */
internal fun heroActive(resumed: Boolean, windowFocused: Boolean, onScreen: Boolean, covered: Boolean): Boolean =
    resumed && windowFocused && onScreen && !covered

/**
 * A starred chat's row or Recently added: one strip in the row's own order, films, shows and other
 * videos together, all as 2:3 posters ([SeriesShelf.posterKeys]).
 */
@Composable
private fun ShelfRows(
    entries: List<ShelfEntry>,
    watch: SeriesWatch,
    touch: Boolean,
    isFirstRow: Boolean,
    first: FocusRequester,
    chatTitle: (Long) -> String,
    onPlay: (MediaItem, String) -> Unit,
    onHold: (MediaItem, String) -> Unit,
    start: Dp,
    end: Dp,
    modifier: Modifier,
    /** A television's See all tile at the row's end; null on a phone and for a row that holds everything. */
    seeAll: SeeAllEnd? = null,
    endClearance: Dp = 0.dp,
    /** The row's scroll where Home watches it ([com.tmplayer.ui.browse.HomeReleasesHold]). */
    state: androidx.compose.foundation.lazy.LazyListState? = null,
    tileFocus: (ShelfEntry, Int) -> Modifier = { _, _ -> Modifier },
    onOpenSeries: (Series) -> Unit,
) {
    val poster = remember(entries) { SeriesShelf.posterKeys(entries).isNotEmpty() }
    TileRow(
        start, end, modifier,
        // Back from the chat its See all opened: the row starts at that tile.
        row = state ?: com.tmplayer.ui.components.rememberAheadListState(if (seeAll?.landing != null) entries.size else 0),
        endClearance = endClearance,
        seeAll = seeAll?.copy(width = if (poster) posterWidth(touch) else wideWidth(touch), poster = poster),
    ) {
        entries(entries, poster, watch, touch, if (isFirstRow) entries.firstOrNull() else null, first, chatTitle, onPlay, onHold, onOpenSeries, tileFocus)
    }
}

private fun LazyListScope.entries(
    entries: List<ShelfEntry>,
    poster: Boolean,
    watch: SeriesWatch,
    touch: Boolean,
    lead: ShelfEntry?,
    first: FocusRequester,
    chatTitle: (Long) -> String,
    onPlay: (MediaItem, String) -> Unit,
    onHold: (MediaItem, String) -> Unit,
    onOpenSeries: (Series) -> Unit,
    tileFocus: (ShelfEntry, Int) -> Modifier = { _, _ -> Modifier },
) {
    items(entries, key = { it.key }, contentType = { if (poster) "poster-${it::class.simpleName}" else it::class }) { entry ->
        val focus = if (entry === lead) Modifier.focusRequester(first) else Modifier
        val width = if (poster) posterWidth(touch) else wideWidth(touch)
        ShelfTile(entry, poster, watch, touch, chatTitle, onPlay, onHold, onOpenSeries, Modifier.width(width).then(focus).then(tileFocus(entry, entries.indexOf(entry))))
    }
}

/** [onPlay] for a row whose own order the player steps through (GitHub 72). */
private fun inOrder(entries: List<ShelfEntry>, onPlay: (MediaItem, String) -> Unit): (MediaItem, String) -> Unit = { item, title ->
    com.tmplayer.data.SourceOrder.arm(item, entries.filterIsInstance<ShelfEntry.File>().map { it.item })
    onPlay(item, title)
}

/**
 * Recently added's See all on a phone and a television: the row's tiles as a grid, read on
 * through Home's chats as it nears its end ([com.tmplayer.ui.browse.RowFeed], the same reading
 * the row itself pages with). Back, or the arrow on a phone, goes back to Home.
 */
@Composable
private fun RowSeeAll(
    row: HomeRow,
    title: String,
    feed: com.tmplayer.ui.browse.RowFeed?,
    watch: SeriesWatch,
    start: Dp,
    end: Dp,
    bottom: Dp,
    chatTitle: (Long) -> String,
    onPlay: (MediaItem, String) -> Unit,
    onHold: (MediaItem, String) -> Unit,
    onOpenSeries: (Series) -> Unit,
    onClose: () -> Unit,
    /** Opened from the New releases row: its chip is on already. */
    startFresh: Boolean = false,
) {
    val s = LocalStrings.current
    val touch = isTouch()
    // While videos are ticked Back is the selection bar's, though this page came up after it.
    val fed = feed?.state?.collectAsState()?.value
    LaunchedEffect(feed, row) { feed?.reshape(row) }
    val entries = fed?.entries ?: (row as? HomeRow.Recent)?.entries ?: (row as? HomeRow.FolderVideos)?.entries.orEmpty()
    val poster = remember(entries) { SeriesShelf.posterKeys(entries).isNotEmpty() }
    // Recently added's filters: kept while a video is opened from the page, gone when it is left.
    val filterable = row is HomeRow.Recent
    var saved by rememberSaveable { mutableStateOf(SeeAllPicks(fresh = startFresh).encode()) }
    // A kept New releases pick does nothing where releases are not offered.
    val offered = SeeAllFilters.releasesOffered
    val picks = SeeAllPicks.decode(saved).let { if (offered) it else it.copy(fresh = false) }
    val settings = androidx.compose.ui.platform.LocalContext.current.let { context -> remember(context) { SettingsStore(context) } }
    // The one thing remembered. Null until read, so the remote does not land on a list about to turn.
    val stored by remember(settings) { settings.recentSort }.collectAsState(initial = null)
    val order = if (filterable && offered) stored ?: com.tmplayer.data.VideoSort.Newest else com.tmplayer.data.VideoSort.Newest
    val byRelease = order == com.tmplayer.data.VideoSort.Released
    val asksIndex = filterable && (byRelease || picks.fresh)
    // With the chats it was asked about: an answer from before a lock or a hidden chat is not used.
    var releases by remember { mutableStateOf<Pair<List<Long>, SeeAllReleases>?>(null) }
    val chatsNow = (row as? HomeRow.Recent)?.chatIds
    LaunchedEffect(asksIndex, entries, chatsNow) {
        if (!asksIndex) return@LaunchedEffect
        val chats = chatsNow.orEmpty()
        releases = chats.toList() to SeeAllReleases(entries, com.tmplayer.data.LibraryIndex.releaseDates(), freshIds(chats))
    }
    // The list the index answered about, so a page that lands moves in once its dates are known.
    val known = releases?.takeIf { asksIndex && it.first == chatsNow.orEmpty() }?.second
    val listed = known?.entries ?: entries
    val waitingDates = asksIndex && known == null
    val chatIds by rememberUpdatedState((row as? HomeRow.Recent)?.chatIds.orEmpty())
    val progressOf: (MediaItem) -> com.tmplayer.data.VideoSorting.Progress = { item ->
        when {
            watch.finished(item) -> com.tmplayer.data.VideoSorting.Progress.Watched
            watch.point(item) != null -> com.tmplayer.data.VideoSorting.Progress.InProgress
            else -> com.tmplayer.data.VideoSorting.Progress.Untouched
        }
    }
    // Reads the picks when called, so a read already running counts under the ones in force.
    val inForce = { SeeAllPicks.decode(saved).let { kept -> if (offered) kept else kept.copy(fresh = false) } }
    fun screened(list: List<ShelfEntry>, fresh: Set<String>? = known?.fresh) =
        SeeAllFilters.screen(SeeAllFilters.ordered(list, order, known), inForce(), chatIds, progressOf, System.currentTimeMillis() / 1000, fresh)
    // By release date nothing is drawn before the dates are in, so no tile is seen to move.
    val shown = remember(listed, saved, chatIds, watch, order, known) { if (byRelease && known == null) emptyList() else screened(listed) }
    var sorting by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(false) }
    val sortAnchor = com.tmplayer.ui.components.rememberPopoverAnchor()
    val typeAnchor = com.tmplayer.ui.components.rememberPopoverAnchor()
    val firstPill = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val setPicks: (SeeAllPicks) -> Unit = { next ->
        saved = next.encode()
        feed?.rearm()
        // A television's panel closes on a pick, the remote back on the pill that opened it.
        if (!touch) {
            sorting = false
            typing = false
        }
    }
    LocalHomePicking.current?.let { picking ->
        androidx.compose.runtime.SideEffect { picking.seeAll = shown.filterIsInstance<ShelfEntry.File>().map { it.item } }
        androidx.compose.runtime.DisposableEffect(picking) { onDispose { picking.seeAll = null } }
    }
    val grid = com.tmplayer.ui.components.rememberAheadGridState()
    val more: () -> Unit = {
        if (feed != null) {
            if (byRelease && !picks.on) {
                // One go of pages, then Keep looking: the order moves only when asked.
                feed.loadMore({ 0 }, want = 1)
            } else if (!picks.on) {
                feed.loadMore()
            } else {
                // Short of three lines: one go of pages towards a screenful, then Keep looking. The pages
                // just read are asked of the index again: `known` was answered before them.
                feed.loadMore(
                    { screened(it, if (inForce().fresh) freshIds(chatIds) else null).size },
                    want = maxOf(shown.size + 1, grid.layoutInfo.maxSpan * 3),
                )
            }
        }
    }
    val clearPicks: () -> Unit = {
        setPicks(SeeAllPicks())
        if (!touch) {
            scope.launch {
                grid.scrollToItem(0)
                withFrameNanos {}
                val _ = runCatching { firstPill.requestFocus() }
            }
        }
    }
    // While videos are ticked Back is the selection bar's, though this page came up after it.
    // On a television Back takes the filters off first.
    com.tmplayer.ui.nav.BackHandler(enabled = LocalHomePicking.current?.picks?.on != true) {
        if (!touch && picks.on) clearPicks() else onClose()
    }
    if (feed != null) {
        com.tmplayer.ui.components.LoadMoreAhead(
            grid,
            // By release date nothing joins while scrolling, so no tile moves under a finger.
            // Not before the kept order is read: a page asked for then would stand in that order's way.
            enabled = (!filterable || stored != null) && !byRelease && (fed == null || fed.wants(scrolling = false) || (fed.wants(scrolling = true) && grid.isScrollInProgress)),
        ) { more() }
    }
    // Choosing Release date reads a go of pages, once: coming back from a video does not read again.
    var readForOrder by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(feed, byRelease) {
        if (stored == null || feed == null) return@LaunchedEffect
        if (!byRelease) {
            readForOrder = false
        } else if (!readForOrder) {
            // A read already running would swallow this one.
            feed.state.first { !it.loading }
            readForOrder = true
            feed.loadMore({ 0 }, want = 1)
        }
    }
    // Another order or other filters start from the top: the grid would else follow the tile that stood first.
    var scrolledFor by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(order, saved, waitingDates, stored) {
        if (stored == null || waitingDates) return@LaunchedEffect
        val listing = "${order.name}|$saved"
        if (scrolledFor != null && scrolledFor != listing) grid.scrollToItem(0)
        scrolledFor = listing
    }
    // And cards that arrive later leave an unscrolled page at its top.
    com.tmplayer.ui.components.HoldTop(grid, shown)
    // The remote lands on the first tile as the page opens, and only then: a pick that waits for
    // the index turns [ready] off and on again, and the remote stays on the pill that was pressed.
    val firstTile = remember { FocusRequester() }
    var landed by remember { mutableStateOf(false) }
    val ready = !filterable || stored != null && !waitingDates
    if (!touch) LaunchedEffect(ready) {
        if (!ready || landed) return@LaunchedEffect
        withFrameNanos {}
        val _ = runCatching { firstTile.requestFocus() }
        landed = true
        if (filterable) {
            // The pills stay in view where they and the whole first card fit (a large font may not let
            // them); else the page opens on the card at the top, and Up reaches the pills.
            withFrameNanos {}
            withFrameNanos {}
            grid.scrollToItem(0)
            val card = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.index == 1 }
            if (card == null || card.offset.y + card.size.height > grid.layoutInfo.viewportEndOffset) {
                grid.scrollToItem(1)
                // A card a few pixels short of fitting takes them from the room kept over it for the focus.
                val top = grid.layoutInfo
                val over = top.visibleItemsInfo.firstOrNull { it.index == 1 }?.let { it.offset.y + it.size.height - top.viewportEndOffset } ?: 0
                if (over > 0) grid.scrollBy(minOf(over, top.beforeContentPadding).toFloat())
            }
        }
    }
    val lastTile = remember { FocusRequester() }
    val keepLooking: () -> Unit = {
        if (!touch) {
            val _ = runCatching { if (shown.isEmpty()) firstPill.requestFocus() else lastTile.requestFocus() }
        }
        more()
    }
    // A chosen chat the kids lock has since hidden is not named either.
    val pickTitle: (Long) -> String = { if (it in chatIds) chatTitle(it) else s.homeSeeAllChat }
    val chips = SeeAllFilters.chips(picks, s, pickTitle)
    val gap = if (touch) TILE_GAP_TOUCH else TILE_GAP_TV
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Tone.background)
                // Taps and the remote stop here: nothing reaches Home under the page.
                .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
                .then(if (touch) Modifier.statusBarsPadding() else Modifier.padding(top = TV_BAR_HEIGHT)),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = if (touch) 4.dp else start, end = end).heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (touch) {
                    PressIconButton(onClick = onClose) {
                        androidx.compose.material3.Icon(TmIcons.ArrowBack, contentDescription = s.commonBack, tint = Tone.text)
                    }
                    M3Text(
                        title,
                        style = M3MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = Tone.text,
                        // Wraps as far as it needs: a large font beside the button takes four lines.
                        modifier = Modifier.weight(1f).padding(start = 4.dp),
                    )
                    if (filterable) {
                        val words = if (picks.on) s.gridFilterOn else s.gridSort
                        val ink = if (picks.on) Tone.accent else Tone.text
                        val button = sortAnchor.modifier.testTag("see-all-sort")
                        if (com.tmplayer.ui.components.usesFloatingChrome()) {
                            PressIconButton(onClick = { sorting = true }, modifier = button) {
                                androidx.compose.material3.Icon(TmIcons.Sort, contentDescription = words, tint = ink)
                            }
                            if (picks.on) M3Text(picks.count.toString(), style = M3MaterialTheme.typography.labelLarge, color = ink)
                        } else {
                            androidx.compose.material3.TextButton(onClick = { sorting = true }, modifier = button) {
                                androidx.compose.material3.Icon(TmIcons.Sort, contentDescription = null, tint = ink)
                                M3Text(if (picks.on) "${s.gridSort} (${picks.count})" else s.gridSort, color = ink, modifier = Modifier.padding(start = 8.dp))
                            }
                        }
                    }
                } else {
                    Text(
                        title,
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = Tone.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            // The order and the filters in words, which never scroll away.
            if (filterable) {
                Row(
                    Modifier.fillMaxWidth().padding(start = if (touch) 16.dp else start, end = end),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    M3Text(
                        SeeAllFilters.line(picks, shown.size, fed?.done != false, s, pickTitle, order),
                        style = M3MaterialTheme.typography.bodySmall,
                        color = Tone.muted,
                        modifier = Modifier.weight(1f).padding(vertical = 4.dp).testTag("see-all-line"),
                    )
                    if (touch && picks.on) {
                        androidx.compose.material3.TextButton(onClick = clearPicks, modifier = Modifier.testTag("see-all-clear")) { M3Text(s.commonClear) }
                    }
                }
            }
            val chipLine: @Composable (PaddingValues) -> Unit = { padding ->
                SeeAllChipLine(
                    picks = picks,
                    onPicks = setPicks,
                    chips = chips,
                    onType = { typing = true },
                    typeAnchor = typeAnchor,
                    onSort = { sorting = true },
                    onClear = clearPicks,
                    first = firstPill,
                    below = if (shown.isEmpty()) null else firstTile,
                    contentPadding = padding,
                )
            }
            if (filterable && touch) chipLine(PaddingValues(start = start, end = end))
            // Home follows the smallest video shown (50 MB by default), said here with where to change it.
            val context = androidx.compose.ui.platform.LocalContext.current
            val smallest by remember(context) { SettingsStore(context).minSizeBytes }.collectAsState(initial = com.tmplayer.data.SizeFilter.DEFAULT_MIN)
            if (smallest > com.tmplayer.data.SizeFilter.FLOOR) {
                M3Text(
                    s.homeSmallLeftOut(com.tmplayer.data.SizeFilter.label(smallest)),
                    style = M3MaterialTheme.typography.bodySmall,
                    color = Tone.muted,
                    modifier = Modifier.padding(start = if (touch) 16.dp else start, end = end, bottom = 4.dp),
                )
            }
            // On a phone as many across as a chat's grid has (TileGrid), at the same cover size.
            val window = LocalWindowInfo.current.containerSize
            val density = LocalDensity.current
            val cover = com.tmplayer.ui.theme.LocalCoverSize.current
            val landscapeCards = com.tmplayer.ui.components.LocalLandscapeCards.current
            val phoneColumns = if (!touch) 0 else {
                val room = with(density) { window.width.toDp() } - start - end
                val turned = window.width > window.height
                if (poster && !landscapeCards) {
                    TileGrid.posterColumns(room, true, turned, density.fontScale, cover)
                } else {
                    TileGrid.wideColumns(room, true, turned, cover)
                }
            }
            StepList(grid) {
                androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                    columns = if (touch) {
                        androidx.compose.foundation.lazy.grid.GridCells.Fixed(phoneColumns)
                    } else {
                        androidx.compose.foundation.lazy.grid.GridCells.Adaptive(if (poster) posterWidth(touch) else wideWidth(touch))
                    },
                    state = grid,
                    modifier = Modifier.fillMaxSize().dropStaleArrowRepeats(),
                    contentPadding = PaddingValues(
                        start = start,
                        end = end,
                        top = if (touch) 4.dp else Tv.FocusClearance,
                        bottom = bottom + if (touch) 24.dp else Tv.FocusClearance,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                    verticalArrangement = Arrangement.spacedBy(if (touch) 16.dp else gap + Tv.FocusClearance),
                ) {
                    // On a television the pills are the grid's first line and scroll away with it.
                    if (filterable && !touch) {
                        item(key = "see-all-chips", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }, contentType = "see-all-chips") {
                            chipLine(PaddingValues(vertical = 4.dp))
                        }
                    }
                    items(
                        shown.size,
                        key = { shown[it].key },
                        // As the row's own: a show's tile and a video's are built differently, so each reuses its own kind.
                        contentType = { if (poster) "poster-${shown[it]::class.simpleName}" else shown[it]::class },
                    ) { index ->
                        val entry = shown[index]
                        val focus = (if (index == 0) Modifier.focusRequester(firstTile) else Modifier)
                            .then(if (index == shown.lastIndex) Modifier.focusRequester(lastTile) else Modifier)
                        ShelfTile(entry, poster, watch, touch, chatTitle, inOrder(shown, onPlay), onHold, onOpenSeries, Modifier.fillMaxWidth().then(focus))
                    }
                    // A filtered page with nothing to show yet waits in the shape of what is coming.
                    val waiting = shown.isEmpty() && (waitingDates || picks.on && fed != null && !fed.done && !fed.resting)
                    if (fed != null && (fed.loading || fed.failure != null || waiting)) {
                        item(key = "more-foot", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }, contentType = "more-foot") {
                            com.tmplayer.ui.components.PageFoot(fed.loading || waiting, fed.failure, onRetry = more) {
                                // A whole row of placeholders, as many as the grid fits across and as wide
                                // as its cells, so the next page arrives in the shape it is waiting in
                                // (user, 2026-10-23), rather than one card alone at the start of a line.
                                val footDensity = LocalDensity.current
                                val fallbackWidth = (with(footDensity) { LocalWindowInfo.current.containerSize.width.toDp() } - start - end).coerceAtLeast(0.dp)
                                var footWidthPx by remember { mutableIntStateOf(0) }
                                val footWidth = if (footWidthPx > 0) with(footDensity) { footWidthPx.toDp() } else fallbackWidth
                                val least = if (poster) posterWidth(touch) else wideWidth(touch)
                                val across = if (touch) phoneColumns else ((footWidth + gap) / (least + gap)).toInt().coerceAtLeast(1)
                                val cell = if (footWidth > 0.dp) ((footWidth - gap * (across - 1)) / across).coerceAtLeast(0.dp) else least
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .onSizeChanged { if (it.width > 0 && it.width != footWidthPx) footWidthPx = it.width },
                                    horizontalArrangement = Arrangement.spacedBy(gap),
                                ) {
                                    repeat(across) { PlaceholderTile(cell, touch, poster) }
                                }
                            }
                        }
                    }
                    if ((picks.on || byRelease) && !waitingDates && fed?.loading != true && fed?.failure == null) {
                        val done = fed?.done != false
                        val stopped = !done && (byRelease || fed?.resting == true)
                        if (picks.on && shown.isEmpty() && (done || stopped)) {
                            item(key = "see-all-none", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }, contentType = "see-all-none") {
                                FilterHidesAll(
                                    if (done) s.homeSeeAllNone else s.homeSeeAllNoneFits(entries.size),
                                    onClear = clearPicks,
                                    onKeepLooking = keepLooking.takeIf { stopped },
                                    takeFocus = false,
                                )
                            }
                        } else if (stopped) {
                            item(key = "see-all-stopped", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }, contentType = "search-note") {
                                SearchNoteRow(s.gridFilterBudget(count = entries.size), onDeeper = keepLooking)
                            }
                        }
                    }
                }
            }
        }
        if (filterable) {
            val menu = VideoMenuState(
                sort = order,
                filter = com.tmplayer.data.VideoFilter.All,
                onSort = { next ->
                    scope.launch { settings.setRecentSort(next) }
                    // As every order: the card and the panel close on it.
                    sorting = false
                    feed?.rearm()
                },
                onFilter = {},
                facets = picks.facets,
                languages = remember(entries, saved) { com.tmplayer.data.VideoFaceting.languagesIn(entries, picks.facets.language) },
                years = remember(entries, saved) { com.tmplayer.data.VideoFaceting.yearsIn(entries, picks.facets.year) },
                onFacets = { setPicks(SeeAllPicks.decode(saved).copy(facets = it)) },
                orders = SeeAllFilters.orders,
                groups = SeeAllFilters.GROUPS,
                type = picks.type,
                onType = { setPicks(SeeAllPicks.decode(saved).copy(type = it)) },
                chats = chatIds.map { it to chatTitle(it) },
                chat = picks.chatId,
                onChat = { setPicks(SeeAllPicks.decode(saved).copy(chatId = it)) },
            )
            if (touch) {
                VideoMenuPopover(open = sorting, anchor = sortAnchor, state = menu, onDismiss = { sorting = false })
                com.tmplayer.ui.components.ChoicePopover(
                    open = typing,
                    anchor = typeAnchor,
                    choices = SeeAllType.entries.map { com.tmplayer.ui.components.PopoverChoice(it, seeAllTypeLabel(it, s), seeAllTypeIcon(it)) },
                    selected = picks.type,
                    onPick = {
                        setPicks(picks.copy(type = it))
                        typing = false
                    },
                    onDismiss = { typing = false },
                )
            } else {
                if (sorting) VideoSortSheet(menu) { sorting = false }
                if (typing) SeeAllTypeSheet(picks.type, onPick = { setPicks(picks.copy(type = it)) }, onDismiss = { typing = false })
            }
        }
    }
}

/** The videos of [chatIds] that are new releases, as [SeeAllReleases] names them. */
private suspend fun freshIds(chatIds: List<Long>): Set<String> =
    com.tmplayer.data.LibraryIndex.releases(chatIds.toSet(), limit = Int.MAX_VALUE).flatMapTo(HashSet()) { SeeAllReleases.ids(it.entry) }

/** One of a shelf's tiles: a video's card, or a show's that opens its page. */
@Composable
private fun ShelfTile(
    entry: ShelfEntry,
    poster: Boolean,
    watch: SeriesWatch,
    touch: Boolean,
    chatTitle: (Long) -> String,
    onPlay: (MediaItem, String) -> Unit,
    onHold: (MediaItem, String) -> Unit,
    onOpenSeries: (Series) -> Unit,
    modifier: Modifier,
) {
    when (entry) {
        is ShelfEntry.File -> {
            val chat = chatTitle(entry.item.chatId)
            val pick = homeCardPick(entry.item, chat, { onPlay(entry.item, chat) }) { onHold(entry.item, chat) }
            MediaCard(
                item = entry.item,
                watched = watch.point(entry.item),
                finished = watch.finished(entry.item),
                selected = pick.selected,
                onClick = pick.onClick,
                onLongClick = pick.onLongClick,
                dense = touch,
                poster = poster,
                needsInternet = LocalOfflineHome.current.needsInternet(entry.item),
                // Its first bytes asked for while the card is in focus or under the finger.
                modifier = modifier,
            )
        }
        is ShelfEntry.Show -> {
            val progress = remember(entry.series, watch) { watch.progress(entry.series) }
            // A show's card warms the episode its page would play.
            val next = remember(progress, watch) {
                (progress.next ?: entry.series.episodes.firstOrNull())?.let { watch.pick(it, progress) }
            }
            SeriesCard(
                series = entry.series,
                progress = progress,
                fresh = remember(entry.series, watch) { watch.newEpisodes(entry.series) > 0 },
                onClick = { onOpenSeries(entry.series) },
                dense = touch,
                poster = poster,
                modifier = modifier.warmUpOnIntent(next),
            )
        }
    }
}

/** One horizontal lazy row, padded to line up with the heading, remembering its tile for the D-pad. */
@Composable
private fun TileRow(
    start: Dp,
    end: Dp,
    modifier: Modifier = Modifier,
    row: androidx.compose.foundation.lazy.LazyListState = com.tmplayer.ui.components.rememberAheadListState(),
    /** On a television, a last tile that opens the rest of the row; null for none. */
    seeAll: SeeAllEnd? = null,
    /** Extra room after the row's last card (e.g. [ACCOUNT_ROOM] in touch landscape, T2.12). */
    endClearance: Dp = 0.dp,
    content: LazyListScope.() -> Unit,
) {
    // Set once the remote has moved the row on a television, so new videos at its front do not
    // send it back to its start under the viewer.
    val moved = remember { booleanArrayOf(false) }
    com.tmplayer.ui.components.KeepAtStart(row) { moved[0] }
    if (!isTouch()) {
        // On a television the tiles fade out over the margins rather than being cut off at the
        // rail, and the tile the remote moves to stays inside them.
        // Left and Right move the focus across the tiles on screen, as a television's home screen
        // does, and the row moves only when the next tile is past its edge, by that tile, in one
        // step ([EdgeStep]). The remote held at the row's start with the row jumping under it on
        // every press read as the whole row swapping (user, 2026-10-28); slid, each press drew
        // about nine frames of some 40 ms on a 1 GB stick (Mi TV).
        val stepping = Modifier.onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            if (event.key != Key.DirectionRight && event.key != Key.DirectionLeft) return@onPreviewKeyEvent false
            // A held button's repeats queue up behind slow frames; one already stale is
            // dropped, so the row stops where the viewer let go instead of running on.
            if (staleRepeat(event)) return@onPreviewKeyEvent true
            moved[0] = true
            false
        }
        // Laid out one card wider on each side where the row glides, every tile standing where it did.
        val room = com.tmplayer.ui.components.rememberGlideRoom()
        EdgeStep(start + room, end + room) {
            StepList(row) {
                LazyRow(
                    state = row,
                    // Coming back down into a row lands on the tile it was left on, not whichever is nearest.
                    modifier = modifier.then(stepping).fillMaxWidth().focusRestorer().edgeFade(row, start, end, ground = Tone.background)
                        .glideJumps(horizontal = true).overhang(room),
                    // Room above and below for a focused tile to grow into without being clipped by the row.
                    contentPadding = PaddingValues(start = start + room, end = end + room, top = Tv.FocusClearance, bottom = Tv.FocusClearance),
                    horizontalArrangement = Arrangement.spacedBy(TILE_GAP_TV),
                ) {
                    content()
                    if (seeAll != null) item(key = SEE_ALL_TILE, contentType = SEE_ALL_TILE) { SeeAllTile(seeAll) }
                }
            }
        }
        return
    }
    LazyRow(
        state = row,
        // The row runs to the screen's edge; the clearance is room after its last card, not a cut.
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = start, end = if (endClearance > 0.dp) endClearance + 8.dp else end),
        horizontalArrangement = Arrangement.spacedBy(TILE_GAP_TOUCH),
        content = content,
    )
}

/**
 * True while Home's hero art still stands clean under the status bar (statusGround alpha = 0f);
 * turns false halfway through the carousel ([carouselPx] / 2) before the bottom white overview
 * text reaches the status bar clock.
 */
internal fun homeStatusOverArt(
    pictureShown: Boolean,
    firstVisibleIndex: Int,
    scrollOffsetPx: Int,
    carouselPx: Int,
): Boolean = pictureShown && firstVisibleIndex == 0 && scrollOffsetPx < (carouselPx / 2).coerceAtLeast(1)

/** The Telegram facts under a continue card: where it was posted, its quality and its size. */
@Composable
private fun telegramFacts(chat: String, item: MediaItem): String {
    val s = LocalStrings.current
    return remember(chat, item, s) {
        listOfNotNull(
            chat.ifBlank { null },
            com.tmplayer.data.QualityRead.of(item),
            item.sizeBytes.takeIf { it > 0 }?.let { s.formatter.size(it) },
        ).joinToString(DOT_SEPARATOR)
    }
}

/** One line of facts under a card, in the tile's [ink]: muted at rest, the full text under focus. */
@Composable
private fun CaptionLine(text: String, ink: androidx.compose.ui.graphics.ColorProducer) {
    TileCaption(text, if (isTouch()) M3MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelMedium, ink)
}

/**
 * A row's name, SemiBold: titleLarge on a phone and on a television. A row that leaves videos out
 * offers the rest at the end of the heading, as a link with a chevron and no fill ([SeeAllLink]);
 * on a television it takes focus only from the row under it (see [HomePane]).
 */
@Composable
internal fun RowHeading(
    title: String,
    start: Dp,
    end: Dp,
    /** A phone's See all; a television's is the row's last tile ([SeeAllTile]). */
    seeAll: (() -> Unit)?,
    /** A held or right-clicked heading: the row's menu. */
    onHold: (() -> Unit)? = null,
    /** A folder row's own coloured mark, before the name. */
    mark: (@Composable () -> Unit)? = null,
    /** What stands at the heading's right end on a television: New releases' line and its Hide. */
    after: (@Composable () -> Unit)? = null,
    lines: Int = 1,
    /** A line of its own follows on a phone, which keeps the gap to the tiles. */
    under: Boolean = false,
) {
    val s = LocalStrings.current
    val touch = isTouch()
    val removeLabel = s.homeRemoveRow
    val held by androidx.compose.runtime.rememberUpdatedState(onHold)
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (onHold == null) {
                    Modifier
                } else {
                    Modifier
                        .semantics { onLongClick(removeLabel) { held?.invoke(); true } }
                        .secondaryPress { held?.invoke() }
                        .pointerInput(Unit) { detectTapGestures(onLongPress = { held?.invoke() }) }
                },
            )
            .padding(start = start, end = end, bottom = if (touch && !under) HEADING_TO_ROW else 0.dp)
            // Every heading is as tall as its button, with or without one, so the gap between a
            // title and its tiles is the same on every row.
            .heightIn(min = if (touch) SEE_ALL_CHIP else TV_SEE_ALL_HEIGHT),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (mark != null) {
            mark()
            Spacer(Modifier.width(HEADING_MARK_GAP))
        }
        if (touch) {
            M3Text(
                title,
                style = M3MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = Tone.text,
                maxLines = lines,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
        } else {
            Text(
                title,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = Tone.text,
                maxLines = lines,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
        }
        after?.invoke()
        if (seeAll != null) {
            // The touch target is Material's 48 dp round the link.
            SeeAllLink(
                label = s.homeSeeAll,
                onClick = seeAll,
                modifier = Modifier.padding(start = 12.dp).minimumInteractiveComponentSize(),
            )
        }
    }
}

/** "New row: ..." and Hide: under the heading on a phone, at its right end on a television, one stop for the remote. */
@Composable
private fun ReleasesNoteLine(start: Dp, end: Dp, onHide: () -> Unit) {
    val s = LocalStrings.current
    if (isTouch()) {
        Row(Modifier.fillMaxWidth().padding(start = start, end = end, bottom = HEADING_TO_ROW), verticalAlignment = Alignment.CenterVertically) {
            M3Text(
                s.homeRowNewReleasesNote,
                style = M3MaterialTheme.typography.bodyMedium,
                color = Tone.muted,
                modifier = Modifier.weight(1f).testTag("releases-note"),
            )
            SeeAllLink(label = s.commonHide, onClick = onHide, modifier = Modifier.padding(start = 12.dp).minimumInteractiveComponentSize(), chevron = false)
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                s.homeRowNewReleasesNote,
                style = MaterialTheme.typography.bodyMedium,
                color = Tone.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 12.dp).testTag("releases-note"),
            )
            TvPill(s.commonHide, null, modifier = Modifier.testTag("releases-hide"), onClick = onHide)
        }
    }
}

/**
 * A row still asking Telegram: blank cards the size of the real ones, so nothing jumps when it
 * fills. The caption is the cards' own, in the same type with nothing visible in it, rather than
 * a guessed height: it then matches at any font scale.
 *
 * [poster] for a row whose cards are 2:3 ([SeriesShelf.posterKeys]: Recently added and a chat's
 * row). Drawn 16:9 there, the row grew by half when its posters came in (TV, 2026-10-27).
 */
@Composable
private fun PlaceholderRow(start: Dp, endClearance: Dp = 0.dp, poster: Boolean = false) {
    val touch = isTouch()
    val width = if (poster) posterWidth(touch) else wideWidth(touch)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = start, end = endClearance, top = if (touch) 0.dp else Tv.FocusClearance, bottom = if (touch) 0.dp else Tv.FocusClearance),
        horizontalArrangement = Arrangement.spacedBy(if (touch) TILE_GAP_TOUCH else TILE_GAP_TV),
    ) {
        repeat(PLACEHOLDER_TILES) { PlaceholderTile(width, touch, poster) }
    }
}

/**
 * Home while its first rows are still being built (LS-05): three [PlaceholderRow]s where the rows
 * will be, and from a second on one line that says what loads, spoken once. One node for a screen
 * reader, an indeterminate progress bar named by [label], as every skeleton is (WP-92). Never
 * focusable: the remote stays where it is (the top bar) until the rows come.
 */
@Composable
internal fun HomeRowsWaiting(
    start: Dp,
    touch: Boolean,
    label: String,
    onRetry: (() -> Unit)? = null,
    stallAfterMs: Long = com.tmplayer.ui.components.SkeletonTimeouts.STILL_LOADING_AFTER_MS,
) {
    val due = com.tmplayer.ui.components.rememberSkeletonLabelDue(label)
    // With no snapshot to draw, after 3 s the wait is plain words with Retry, never an endless shimmer (UX2).
    // With one, the rows being built from it are not a stall: [stallAfterMs] is longer then.
    val stalled = com.tmplayer.ui.components.rememberSkeletonStalled(label, stallAfterMs)
    Column(
        Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription = label
                progressBarRangeInfo = androidx.compose.ui.semantics.ProgressBarRangeInfo.Indeterminate
            },
        verticalArrangement = Arrangement.spacedBy(if (touch) ROW_GAP_TOUCH else ROW_GAP_TV),
    ) {
        // Its height held from the first frame, so the rows under it never move when the words come.
        Box(Modifier.fillMaxWidth().padding(start = start, end = start, top = if (touch) 12.dp else 0.dp).height(HOME_WAIT_LABEL_HEIGHT), contentAlignment = Alignment.CenterStart) {
            if (stalled) {
                com.tmplayer.ui.components.StillLoadingLine(onRetry)
            } else if (due) {
                M3Text(
                    label,
                    style = M3MaterialTheme.typography.bodyLarge,
                    color = Tone.muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.liveMessage(),
                )
            }
        }
        repeat(HOME_WAIT_ROWS) { index -> PlaceholderRow(start, poster = index > 0) }
    }
}

/** One blank card the size of a real one: a [PlaceholderRow]'s, and the foot of a row reading on. */
@Composable
private fun PlaceholderTile(width: Dp, touch: Boolean, poster: Boolean = false) {
    Column(Modifier.width(width)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(if (poster && !com.tmplayer.ui.components.LocalLandscapeCards.current) 2f / 3f else 16f / 9f)
                .clip(RoundedCornerShape(Corner.Medium))
                .background(Tone.surface),
        )
        Spacer(Modifier.height(if (touch) 8.dp else 10.dp))
        // A landscape film card wears its name on the art, so it has no name line to hold.
        val onArt = poster && com.tmplayer.ui.components.LocalLandscapeCards.current
        if (touch) {
            if (!onArt) {
                M3Text(" ", style = M3MaterialTheme.typography.titleSmall, minLines = 2, maxLines = 2)
                Spacer(Modifier.height(2.dp))
            }
            M3Text(" ", style = M3MaterialTheme.typography.labelMedium, maxLines = 1)
        } else {
            // The card's own style and two lines, so no row moves when its names arrive.
            val name = if (poster) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium
            if (!onArt) Text(" ", style = tvCardName(name), minLines = 2, maxLines = 2)
            if (!onArt) Spacer(Modifier.height(2.dp))
            Text(" ", style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

/**
 * A film's or a show's poster: 126 x 189 dp on both, Nuvio's measure, which on a phone held
 * upright shows about 2.8 across, the cut third saying there is more this way.
 */
@Composable
private fun posterWidth(touch: Boolean): Dp =
    if (com.tmplayer.ui.components.LocalLandscapeCards.current) wideWidth(touch) else covered(com.tmplayer.ui.theme.CardSize.Poster, touch)

/**
 * [width] at the television's cover size ([com.tmplayer.data.CoverSize]): the width of the card is
 * all that changes, so a row's height, which follows from the card, and the column count of a grid
 * follow it; the text and the focus ring stay as they are. A phone's cards never change.
 */
@Composable
private fun covered(width: Dp, touch: Boolean): Dp = com.tmplayer.ui.theme.CardSize.covered(width, touch, com.tmplayer.ui.theme.LocalCoverSize.current)

/**
 * Any other video's 16:9 card. A television's fits [Tv.FocusClearance] when it grows, and is about
 * the size Netflix and Google TV give a landscape card: five or so across rather than four
 * (user, 2026-10-23: the cards made everything look big and showed too little).
 */
@Composable
private fun wideWidth(touch: Boolean): Dp = covered(if (touch) com.tmplayer.ui.theme.CardSize.WideTouch else com.tmplayer.ui.theme.CardSize.WideTv, touch)

/**
 * A Continue watching card, a little wider, as it carries its name on the art. On a television four
 * or so across, so the first row under the carousel fits whole on the first screen.
 */
@Composable
private fun continueWidth(touch: Boolean): Dp = covered(if (touch) com.tmplayer.ui.theme.CardSize.ContinueTouch else com.tmplayer.ui.theme.CardSize.ContinueTv, touch)

private const val PLACEHOLDER_TILES = 5

private val HEADING_MARK_GAP = 12.dp

/** The TV button's own height, which every TV row heading takes so the rows space evenly. */
private val TV_SEE_ALL_HEIGHT = Tv.CompactPill

/** A heading and a row of landscape tiles: the least a television's Home row takes. */
private val TV_SHORTEST_ROW = 160.dp

/**
 * A television's See all at a row's end: what it opens, and its tile's size. [label] is the row's
 * heading, written on the tile under "See all" and spoken with it, so the tile clearly belongs to its row.
 */
private data class SeeAllEnd(
    val onClick: () -> Unit,
    val width: Dp = 0.dp,
    val poster: Boolean = false,
    val label: String = "",
    /** Asks this tile for the remote, on coming back from what it opened. */
    val landing: FocusRequester? = null,
)

private const val SEE_ALL_TILE = "see-all"

/**
 * A row's last tile on a television, where Right past the last video lands: the art the size of
 * the row's own, with the same focus, and "See all" on it in the accent with a chevron. Nothing under it:
 * a count read "0 videos" on Recently added, which cannot tell, and the words on the art read
 * at a glance (user, 2026-10-28).
 */
@Composable
private fun SeeAllTile(end: SeeAllEnd) {
    val s = LocalStrings.current
    VideoTile(
        title = if (end.label.isBlank()) s.homeSeeAll else "${s.homeSeeAll}: ${end.label}",
        onClick = end.onClick,
        poster = end.poster,
        showTitle = false,
        modifier = Modifier.width(end.width).then(end.landing?.let { Modifier.focusRequester(it) } ?: Modifier),
    ) {
        // Card shape set to Landscape: the tile is 16:9 and only about 90 dp tall, so the chevron
        // stands beside "See all" and each line of words is one line.
        val short = com.tmplayer.ui.components.LocalLandscapeCards.current
        Column(
            // The app's accent, faint over the surface, so it reads as the row's way on without
            // shouting over the pictures beside it (user, 2026-10-28: "too big").
            Modifier.fillMaxSize().background(Tone.surface).background(Tone.accent.copy(alpha = 0.10f)),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val chevron: @Composable (Dp) -> Unit = { size ->
                Icon(TmIcons.ChevronRight, contentDescription = null, tint = Tone.accent, modifier = Modifier.size(size))
            }
            if (!short) {
                chevron(32.dp)
                Spacer(Modifier.height(4.dp))
            }
            val words: @Composable (Modifier) -> Unit = { modifier ->
                Text(
                    s.homeSeeAll,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = Tone.accent,
                    maxLines = if (short) 1 else 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = modifier,
                )
            }
            if (short) {
                Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    words(Modifier.weight(1f, fill = false))
                    chevron(20.dp)
                }
            } else {
                words(Modifier.padding(horizontal = 12.dp))
            }
            // The row it belongs to, small and muted under the words: "See all" alone could be any row's.
            if (end.label.isNotBlank()) Text(
                end.label,
                style = MaterialTheme.typography.labelMedium,
                color = Tone.muted,
                maxLines = if (short) 1 else 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 2.dp),
            )
        }
    }
}

/** The phone's See all chip. */
private val SEE_ALL_CHIP = 32.dp

/** Between a phone row's heading and its cards. */
private val HEADING_TO_ROW = 10.dp

private val ROW_GAP_TOUCH = 24.dp

/** A television's rows already keep [Tv.FocusClearance] above and below their tiles. */
private val ROW_GAP_TV = 12.dp

private val TILE_GAP_TOUCH = 10.dp
private val TILE_GAP_TV = 12.dp

/** Between a row's poster strip and its strip of cards, on a phone. */
private val STRIP_GAP = 12.dp


/**
 * The television's way back to the very top as the remote comes up onto the hero, from at most the
 * hero's own place ([heroAt]). Scrolled, not `scrollToItem`: that empties the list's cache window,
 * which fills again only on the next scroll, so the next Down composed a whole row of posters inside
 * the key press. More than any way there is to go; the list stops at its start.
 */
private suspend fun LazyListState.backToHero(heroAt: Int) {
    if (firstVisibleItemIndex <= heroAt) scrollBy(-3f * layoutInfo.viewportSize.height) else scrollToItem(0)
}

/**
 * Holds the lazy item it is in (the television's hero) composed once scrolled away, while Home is
 * the page [shown], so Up from the rows does not build it again in the middle of the glide. A held
 * item is not among the visible ones, so the carousel reads as off screen and stands still.
 */
@Composable
private fun KeepHeroComposed(shown: Boolean) {
    val item = androidx.compose.ui.layout.LocalPinnableContainer.current
    androidx.compose.runtime.DisposableEffect(item, shown) {
        val held = if (shown) item?.pin() else null
        onDispose { held?.release() }
    }
}

/** The content type every television Home row shares. */
private const val TV_ROW_CONTENT = "row"

/** How far the carousel's foot and the row gap under it are from the list's top, in px; far off while it is not in the list. */
internal fun androidx.compose.foundation.lazy.LazyListState.heroHeld(): Float {
    val info = layoutInfo
    val hero = info.visibleItemsInfo.firstOrNull { it.key == FEATURED_KEY } ?: return Float.MAX_VALUE
    return (hero.offset - info.viewportStartOffset + hero.size + info.mainAxisItemSpacing).toFloat()
}

/** The lazy key of the phone's featured carousel at the top of Home. */
internal const val FEATURED_KEY = "featured"

/** A My channels tile: the picture and two lines of name. */
private val CHANNEL_TILE_TOUCH = 96.dp
private val CHANNEL_TILE_TV = 128.dp

/** How long ago a key or a touch was last heard: a held key repeats, so it stays near nothing. */
private val SINCE_LAST_INPUT: () -> Long = { android.os.SystemClock.elapsedRealtime() - com.tmplayer.MainActivity.lastInputAt }

private const val FAST_KEY = "fast-mode-card"

@Composable
private fun HomeFastModeCard(start: Dp, end: Dp) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val settings = remember { SettingsStore(context.applicationContext) }
    // Other questions wait only while the card can be seen.
    if (LocalPaneShown.current) {
        androidx.compose.runtime.DisposableEffect(Unit) {
            com.tmplayer.ui.theme.FastNotice.cardShown(true)
            onDispose { com.tmplayer.ui.theme.FastNotice.cardShown(false) }
        }
    }
    com.tmplayer.ui.browse.FastModeCard(settings, start, end, Modifier.padding(vertical = 4.dp))
}

/** [com.tmplayer.ui.browse.PlayListedCard] wired to the app: Open goes to the store, and either answer ends it. */
@Composable
private fun HomePlayCard(start: Dp, end: Dp) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val settings = remember { SettingsStore(context.applicationContext) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val seen = {
        val _ = scope.launch { val _ = com.tmplayer.data.runCatchingCancellable { settings.dismissCard(com.tmplayer.data.CardIds.PLAY_LISTED) } }
    }
    fun answered() {
        seen()
        com.tmplayer.data.PlayNotice.due = false
    }
    com.tmplayer.ui.browse.PlayListedCard(
        onOpen = {
            val _ = com.tmplayer.data.PlayListing.open(context)
            answered()
        },
        onNotNow = ::answered,
        // Seen is enough: it does not come back at the next start, answered or not.
        onSeen = seen,
        start = start,
        end = end,
        modifier = Modifier.padding(vertical = 4.dp),
    )
}

/** The list keys of the lines under Home's last row, [WORK_FOOT_KEY] with them. */
private const val FAVOURITES_HINT_KEY = "favourites-hint"
private const val KEEP_PLACE_KEY = "keep-place"
private const val EDIT_HOME_KEY = "edit-home"
private val FOOT_KEYS: Set<Any> = setOf(WORK_FOOT_KEY, FAVOURITES_HINT_KEY, KEEP_PLACE_KEY, EDIT_HOME_KEY)

/** The list key of Home's [HomePane] topNotice. */
private const val NOTICE_KEY = "top-notice"

/** How far Home moves down on a television when Down finds no row on screen below the remote. */
private val TV_DOWN_STEP = 200.dp

/**
 * The carousel's pages from the Recently added row [recent] mixed with the video being watched
 * ([resume], PL-1 2026-11-15): the first page is the video last played within about two weeks
 * and not near its end ([com.tmplayer.data.HomeFeatured.leading]), so Play on the lead page
 * resumes; the rest alternate new and being watched, at most
 * [com.tmplayer.data.HomeFeatured.RESUME_SHARE] of the latter. A record joins once its video is in
 * [art]. It needs no online match or picture of its own: a video with neither leads on its
 * generated cover and Resume, a match that lands later swaps its picture in. Only a new page needs
 * a complete match, so a carousel can still lead with a new title (no resume point, or the
 * lookups off), which [leadsWithResume] says. Null while that row is still being asked for or the
 * fill is still deciding (the carousel then holds its frame with a stand-in, at most
 * [HomeFeatured.FILL_WAIT_MS] once the row is in), empty for nothing to feature, which hides the
 * carousel. Only complete pages ([com.tmplayer.ui.online.completeFeatured]), decided once per
 * fill so no page comes or goes while it is looked at; a refresh keeps the pages up until the
 * new ones are decided. With online lookups off there are no complete pages, so none at once.
 */
@Composable
private fun rememberFeatured(
    recent: HomeRow.Recent?,
    resume: HomeRow.Continue?,
    art: Map<String, MediaItem>,
): List<com.tmplayer.data.FeaturedPick>? {
    val online = com.tmplayer.online.OnlineMetadata.current
    val enabled = online?.settings?.collectAsState()?.value?.enabled == true
    val candidates = remember(recent) {
        recent?.takeIf { it.loaded }?.let(com.tmplayer.data.HomeFeatured::candidates)
    }
    // The videos being watched, newest first. A record's picture arriving refills only when it adds
    // a film or a show, not for every card.
    val resumable = remember(resume, art) {
        val now = System.currentTimeMillis()
        com.tmplayer.data.HomeFeatured.leading(resume?.records.orEmpty(), now).asSequence()
            .mapNotNull { art[SettingsStore.progressKey(it.chatId, it.messageId)] }
            .map { com.tmplayer.data.FeaturedPick(com.tmplayer.data.ShelfEntry.File(it)) }
            .filter(com.tmplayer.data.HomeFeatured::eligible)
            .take(com.tmplayer.data.HomeFeatured.LIMIT).toList()
    }
    val resumeKeys = remember(resumable) { resumable.map { it.key } }
    val latestResumable by androidx.compose.runtime.rememberUpdatedState(resumable)
    val corrections by com.tmplayer.data.VideoCorrections.state.collectAsState()
    val hasOwnPosters = remember(corrections) { corrections.values.any { it.ownPoster } }
    // Nothing decided for one profile is ever handed to another.
    val profile = com.tmplayer.data.Accounts.stamp
    var decided by remember(profile) { mutableStateOf<List<com.tmplayer.data.FeaturedPick>?>(null) }
    LaunchedEffect(profile, candidates, resumeKeys, online, enabled, corrections) {
        if (!enabled && !hasOwnPosters) {
            decided = emptyList()
            return@LaunchedEffect
        }
        // Recently added still on its way: the loaded row decides, not a carousel of resume pages alone.
        if (recent != null && candidates == null) return@LaunchedEffect
        decided = com.tmplayer.ui.online.mixedFeatured(candidates.orEmpty(), latestResumable, resumeFirst = true, scope = this)
    }
    return if (!enabled && !hasOwnPosters) emptyList() else decided
}

/**
 * [decided] with the pages already up kept at their places ([com.tmplayer.data.HomeFeatured.hold]),
 * never one [rows] no longer show ([com.tmplayer.data.HomeFeatured.present]). [offline]'s page is
 * a video on this device, which no such row holds.
 */
@Composable
private fun rememberHeldPages(
    decided: List<com.tmplayer.data.FeaturedPick>?,
    rows: List<HomeRow>,
    offline: Boolean,
): List<com.tmplayer.data.FeaturedPick>? {
    val profile = com.tmplayer.data.Accounts.stamp
    val up = remember(profile) { arrayOfNulls<List<com.tmplayer.data.FeaturedPick>>(1) }
    val off = com.tmplayer.online.OnlineMetadata.current?.settings?.collectAsState()?.value?.enabled != true
    return remember(decided, rows, off, offline, profile) {
        // Lookups off with nothing to feature stays nothing.
        val next = if (off && decided?.isEmpty() == true) decided else com.tmplayer.data.HomeFeatured.hold(up[0], decided, rows)
        (if (offline) next else com.tmplayer.data.HomeFeatured.present(next, rows)).also { up[0] = it }
    }
}

/**
 * Whether the carousel's lead page is a video being watched (the first of [picks] against
 * [resume]'s records), so the remote's start on its Play resumes. False for a carousel led by a
 * new title: the television then starts on the first Continue watching card instead.
 */
internal fun leadsWithResume(picks: List<com.tmplayer.data.FeaturedPick>?, resume: HomeRow.Continue?): Boolean {
    val lead = picks?.firstOrNull() ?: return false
    val records = resume?.records ?: return false
    val keys = records.map { SettingsStore.progressKey(it.chatId, it.messageId) }.toHashSet()
    return SettingsStore.progressKey(lead.item.chatId, lead.item.messageId) in keys
}

/**
 * Whether the television's start focus stays on the first Continue watching card instead of the
 * carousel's Play: Continue is the first row with something in it and the carousel's lead page is
 * not that video ([leadsWithResume]). A lead page of a video being watched, with or without a
 * picture of its own (PL-1), takes the remote on its Resume.
 */
internal fun continueStartsTheRemote(first: HomeRow?, picks: List<com.tmplayer.data.FeaturedPick>?): Boolean =
    first is HomeRow.Continue && first.records.isNotEmpty() && !leadsWithResume(picks, first)

/** Placeholder rows Home draws while its first rows are built (LS-05). */
private const val HOME_WAIT_ROWS = 3

/** The waiting line's height, held before its words show. */
private val HOME_WAIT_LABEL_HEIGHT = 48.dp

/** The key of Home's foot status line ([WorkStatus], WP-93). */
internal const val WORK_FOOT_KEY = "work-foot"

/** How long Home without a carousel waits for one to turn up before the cold start's loader lifts. */
private const val NO_CAROUSEL_SETTLE_MS = 1_500L

/** The same on a television, where getting to the rows fast matters more than a jump the focus hides. */
private const val NO_CAROUSEL_SETTLE_TV_MS = 300L


/**
 * A phone's "See all" at the end of a Home row's heading: muted words and a chevron with no fill at rest. Under
 * the remote, or pressed, the words and the chevron turn the accent, grow a little and are
 * underlined, so the place reads from across the room without a pill round it.
 */
@Composable
private fun SeeAllLink(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, chevron: Boolean = true) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val pressed by interactions.collectIsPressedAsState()
    val lit = focused || pressed
    val still = com.tmplayer.ui.theme.rememberReducedMotion() || com.tmplayer.ui.theme.Motion.reduced
    val scale by com.tmplayer.ui.theme.rememberFocusScale(!still && focused, com.tmplayer.ui.theme.focusScale, "seeAllScale")
    val sink = com.tmplayer.ui.components.rememberPressSink(interactions, com.tmplayer.ui.theme.Motion.PressScale)
    val ink by androidx.compose.animation.animateColorAsState(
        if (lit) Tone.accent else Tone.muted,
        com.tmplayer.ui.theme.Motion.standard(com.tmplayer.ui.theme.Motion.Fast),
        label = "seeAllInk",
    )
    val line by androidx.compose.animation.core.animateFloatAsState(
        if (focused) 1f else 0f,
        com.tmplayer.ui.theme.Motion.standard(com.tmplayer.ui.theme.Motion.Fast),
        label = "seeAllLine",
    )
    Row(
        modifier
            .graphicsLayer {
                scaleX = scale * sink.value
                scaleY = scale * sink.value
            }
            .clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onClick)
            .padding(vertical = 4.dp)
            .drawBehind {
                if (line <= 0f) return@drawBehind
                val stroke = 2.dp.toPx()
                drawRect(ink, topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - stroke), size = androidx.compose.ui.geometry.Size(size.width * line, stroke))
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        M3Text(label, style = M3MaterialTheme.typography.labelLarge, color = ink, maxLines = 1)
        if (chevron) androidx.compose.material3.Icon(TmIcons.ChevronRight, contentDescription = null, tint = ink, modifier = Modifier.size(20.dp))
    }
}

/**
 * Home's vertical list under the TV top bar: a focused item already standing between the bar's foot
 * ([barPx]) and three fifths of the way down stays where it is; anything above that band, under
 * the bar, or below it is brought to three tenths of the way down, as the television does.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun calmVertical(
    barPx: Float,
    /** A distance of its own for a request (the first row under the carousel), or null for the band's. */
    held: (offset: Float, size: Float, containerSize: Float) -> Float? = { _, _, _ -> null },
) = object : androidx.compose.foundation.gestures.BringIntoViewSpec {
    // At once rather than slid: a slide down to the next row drew some seventeen frames on the
    // 1 GB stick, each 20 to 130 ms, so the page swam for half a second after every Up and Down.
    // The rows already move in one step ([EdgeStep]); the page now does too.
    @Deprecated("Matches the interface; the snap is the point.")
    override val scrollAnimationSpec: androidx.compose.animation.core.AnimationSpec<Float> =
        androidx.compose.animation.core.snap()

    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        held(offset, size, containerSize)?.let { return it }
        val lead = containerSize * 0.3f
        return when {
            offset < barPx -> offset - lead
            offset + size > containerSize -> offset - lead
            offset > containerSize * 0.6f -> offset - lead
            else -> 0f
        }
    }
}

/**
 * Where the remote stood on the television's Home: the carousel ([FEATURED_KEY]) or a row's key.
 * For the process rather than the screen, since the system may destroy the shell behind the
 * player and build Home again when the viewer comes back. [away] is set as the player (or
 * anything else) covers the app with the remote on Home, and cleared once it has been put back.
 */
internal object HomeFocusMemory {
    @Volatile var spot: String? = null
    @Volatile var away: Boolean = false

    /** The remote left Home on purpose: nothing to put back. */
    fun forget() {
        spot = null
        away = false
    }
}

/**
 * A folder opened from Home's Folders row: Back from Chats on it comes back to Home, with the
 * remote on that tile.
 */
internal object HomeFolderReturn {
    /** The folder Chats was opened on from Home, until the viewer chooses something else there. */
    var opened by mutableStateOf<Int?>(null)

    /** The folder whose tile takes the remote as Home is built again. */
    var landing: Int? = null

    fun back() {
        landing = opened
        opened = null
    }
}

/** A chat opened from Home on a television: Back comes home to the tile it was opened from. */
internal object HomeChannelReturn {
    /** The My channels tile, by chat. */
    var landing: Long? = null

    /** The See all tile of a chat's row, by the row's key. */
    var seeAll: String? = null
}

/** How many frames after coming back the remote's place on Home is held against other claims. */
private const val RESTORE_FRAMES = 12

/** Frames in a row the remote has to stay put for its place to count as restored. */
private const val RESTORE_SETTLED_FRAMES = 3

/** The list key of the name over Home's rows when there is no carousel. */
private const val BRAND_KEY = "brand"

/**
 * The one switch for the phone Home card that tells GitHub users to move from com.tmplayer to
 * org.tmplayer. Off (user, 2026-12-12: "do not migrate GitHub users for now"); turn it on to bring it back.
 */
internal const val SHOW_ORG_MIGRATION_BANNER = false

/** The name's distance below the status bar on a phone's Home. */
internal val BRAND_TOP = 12.dp

/**
 * The top corner of a phone's Home over the carousel's picture, under the status bar: the app's
 * mark and name at the start, on the content gutter, upright or on its side (the end corner is the
 * account's picture's, which the name must never sit under). Choose chats is not here: it lives on
 * Chats and in Settings.
 */
@Composable
internal fun BoxScope.PhoneHomeCorner(start: Dp, under: Dp, fade: () -> Float = { 1f }) {
    PhoneHomeBrand(Modifier.align(Alignment.TopStart).padding(start = start, top = under + BRAND_TOP), onArt = true, fade = fade)
}

/**
 * How much of the name Home's list leaves in view: 1 at the top, down to 0 by the time the page has
 * scrolled up by the room (the gap the name stands below the status bar), so the name fades out before
 * it reaches the clock and the system icons, and is gone from the list once it would sit under them.
 */
internal fun brandFadeOf(firstIndex: Int, scrollOffsetPx: Int, roomPx: Float): Float =
    if (firstIndex > 0) 0f else if (roomPx <= 0f) 1f else (1f - scrollOffsetPx / roomPx).coerceIn(0f, 1f)

/** The height the name takes in the list when it has faded away, so the rows under it do not jump. */
private val BRAND_ROOM = BRAND_TOP + 32.dp + 4.dp

/** The mark and "TMPlayer" at the top of a phone's Home, in the colours for art over the carousel. */
@Composable
internal fun PhoneHomeBrand(modifier: Modifier, onArt: Boolean, fade: () -> Float = { 1f }) {
    com.tmplayer.ui.components.BrandLockup(
        modifier.graphicsLayer { alpha = fade() },
        layout = com.tmplayer.ui.components.BrandLayout.Row,
        color = if (onArt) Tone.onArt else Tone.text,
    )
}

/**
 * How much of the top corner's furniture a phone's Home shows: 1 at the top, 0 once the rows have
 * run up to it ([brandFadeOf]). The shell's account picture reads it where it draws.
 */
internal object PhoneHomeTop {
    var shown by androidx.compose.runtime.mutableStateOf<() -> Float>({ 1f })
}

/** How long after its work ends Home still puts the page back where the viewer left it. */
private const val HOLD_TAIL_MS = 600L

/**
 * Keeps a phone's Home where the viewer left it while [working] (a refresh, a retry) and a moment
 * after: rows answering one by one, a carousel taking new picks or a row changing height must not
 * scroll the page, so the name and the carousel do not end up under the status bar. The place
 * follows the viewer's own scrolling and every quiet moment; only a move nobody asked for during the
 * work is put back.
 */
@Composable
internal fun HoldPlaceWhileWorking(listState: androidx.compose.foundation.lazy.LazyListState, working: Boolean) {
    var holding by remember { mutableStateOf(false) }
    val workingNow by androidx.compose.runtime.rememberUpdatedState(working)
    val holdingNow by androidx.compose.runtime.rememberUpdatedState(holding)
    LaunchedEffect(working) {
        if (working) {
            holding = true
        } else {
            kotlinx.coroutines.delay(HOLD_TAIL_MS)
            holding = false
        }
    }
    LaunchedEffect(listState) {
        var index = listState.firstVisibleItemIndex
        var offset = listState.firstVisibleItemScrollOffset
        androidx.compose.runtime.snapshotFlow {
            Triple(listState.isScrollInProgress, listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
        }.collect { (moving, i, o) ->
            when {
                moving || !(holdingNow || workingNow) -> {
                    index = i
                    offset = o
                }
                i != index || o != offset -> listState.requestScrollToItem(index, offset)
            }
        }
    }
}

/**
 * "TMPlayer is moving to org.tmplayer" on the GitHub build's phone Home, with a close button: closed
 * once, it stays closed (the card's own words are in en.json, `home.migration_*`).
 */
@Composable
internal fun MigrationCard(modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val settings = remember { SettingsStore(context.applicationContext) }
    com.tmplayer.ui.components.DismissibleCard(com.tmplayer.data.CardIds.MIGRATION, settings, modifier) {
        com.tmplayer.ui.components.UpdateCard(
            title = s.homeMigrationTitle,
            installed = null,
            points = listOf(s.homeMigrationNoUpdates, s.homeMigrationBackup, s.homeMigrationSync),
            status = null,
            tv = false,
            actions = {},
        )
    }
}

/** The "moving to org.tmplayer" card is for GitHub build users only: Play and F-Droid (UPDATE_CHECK false) never draw it. */
internal fun migrationBannerShown(touch: Boolean, updateCheck: Boolean): Boolean = SHOW_ORG_MIGRATION_BANNER && touch && updateCheck

/**
 * A square tile's shape for a press. On a television nothing is drawn round the focused one (it
 * grows and its name lights, [HomeChannelTile]), except with High contrast focus on.
 */
@Composable
private fun Modifier.homeTilePlace(touch: Boolean, focused: androidx.compose.runtime.State<Boolean>): Modifier {
    val shape = RoundedCornerShape(Corner.Large)
    return when {
        touch -> clip(shape).border(2.dp, Color.Transparent, shape)
        com.tmplayer.ui.theme.LocalFocusStyle.current.highContrast -> focusDrawn(focused, Tone.accent, shape)
        else -> this
    }
}
