package com.tmplayer.desktop.ui

import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.ui.components.rememberToast
import com.tmplayer.ui.components.Micro
import com.tmplayer.ui.components.TmMenuItem
import com.tmplayer.ui.components.pressScale
import com.tmplayer.ui.components.joinMotion
import com.tmplayer.ui.browse.homeSecondaryClick
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.HomeLayout
import com.tmplayer.data.HomeRow
import com.tmplayer.data.HomeRows
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaMapper
import com.tmplayer.data.NewEpisode
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.Series
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.WatchLaterRecord
import com.tmplayer.ui.browse.BrowseSection
import com.tmplayer.ui.browse.BrowseTab
import com.tmplayer.ui.browse.ChatListViewModel
import com.tmplayer.ui.browse.ContinueCardArt
import com.tmplayer.ui.browse.FirstVideoCard
import com.tmplayer.ui.browse.HomeViewModel
import com.tmplayer.ui.components.LoadMoreAhead
import com.tmplayer.ui.browse.NewBadge
import com.tmplayer.ui.browse.rememberHomeRows
import com.tmplayer.ui.browse.homeRowTitle
import com.tmplayer.ui.browse.isLoaded
import com.tmplayer.ui.components.warmUpOnIntent
import com.tmplayer.ui.components.ScrollToTop
import com.tmplayer.ui.components.FastScroller
import com.tmplayer.ui.components.UiState
import com.tmplayer.ui.components.WithinMargins
import com.tmplayer.ui.components.edgeFade
import com.tmplayer.ui.components.PressIconButton
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.nav.BackHandler
import com.tmplayer.ui.online.LocalOnlineArt
import com.tmplayer.ui.online.OnlineArt
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.pointerHoverIcon

/**
 * The Home layout last read for a profile's settings, so Home's first frame after a visit elsewhere
 * is built from it rather than from nothing while the setting is read again.
 */
internal object HomeLayoutMemory {
    private var owner: Any? = null
    private var last: HomeLayout? = null

    fun of(settings: Any): HomeLayout? = if (owner === settings) last else null

    fun remember(settings: Any, layout: HomeLayout) {
        owner = settings
        last = layout
    }
}

/** A tile of the Folders row: the folder's page; its Back comes back to Home. */
internal fun openFolder(state: ShellState, folderId: Int) = state.showFolder(folderId)

/**
 * Home on the desktop: the same rows as the phone and the television (see
 * [com.tmplayer.data.HomeRows]), each row a horizontal strip that loads when it scrolls into view.
 */
@Composable
fun HomePage(state: ShellState, chats: ChatListViewModel) {
    val model = rememberViewModel(Unit) {
        HomeViewModel(
            sizeLimits = { state.settings.minSizeBytes.first() to state.settings.maxSizeBytes.first() },
            cached = true,
            // Nothing is asked of Telegram before the session is ready (Home drawn from the disk, UX2).
            signedIn = { com.tmplayer.data.EarlyHome.signedIn(com.tmplayer.data.Td.auth.value) },
        )
    }
    // Up to date while Home is open: when its rows are a minute old, then every few minutes, in
    // place, the cards staying where they are.
    LaunchedEffect(model) {
        model.refreshIfStale()
        while (true) {
            kotlinx.coroutines.delay(HomeViewModel.AUTO_REFRESH_MS)
            model.refreshInPlace(background = true)
        }
    }
    val chatState by chats.state.collectAsState()
    val list = (chatState as? UiState.Content)?.value?.withStarred.orEmpty()
    val favourites by state.settings.favorites.collectAsState(initial = emptySet())
    val history by state.settings.continueWatching.collectAsState(initial = emptyList())
    val later by state.watched.watchLater.items.collectAsState(initial = emptyList())
    val watched by state.watched.watched.collectAsState(initial = emptyMap())
    val art by model.art.collectAsState()
    // Recently added fills the carousel, so one starred chat is enough for it, as on the phone and
    // the television; with fewer than two it is not drawn as a row as well (see HomeRowsView).
    // Which rows Settings has on; null until read, so a row that is off is never fetched.
    // Started from the layout last read (HomeLayoutMemory), not from null: with nothing known the page
    // built no rows and drew its empty frame for a moment at every return to Home, so the sections
    // under the carousel cut away and came back (user, 2026-11-25).
    val layout by remember { state.settings.homeLayout }.collectAsState(initial = HomeLayoutMemory.of(state.settings))
    LaunchedEffect(layout) { layout?.let { HomeLayoutMemory.remember(state.settings, it) } }
    // Recently added's search is asked for as soon as the setting is read (rememberHomeRows), not
    // once the chat list has loaded and the row is drawn: the loader waits on the carousel, and
    // the carousel on this row. Only while the row or the carousel is on.
    val named by remember { state.watched.lists.visible }.collectAsState(initial = emptyList())
    val upNextDismissed by state.settings.upNextDismissed.collectAsState(initial = emptyMap())
    // Places a finish left behind before 1.29.13, dropped once per profile.
    LaunchedEffect(state, com.tmplayer.data.Accounts.stamp) { val _ = runCatchingCancellable { com.tmplayer.data.HistoryEdits.tidyFinished(state.settings, state.watched) } }
    val rows = rememberHomeRows(model, list, favourites, history, later, watched.values, upNextDismissed, recentMinStarred = 1, layout = layout, lists = named, onNeedFolders = { chats.wantFolders(com.tmplayer.ui.browse.FolderReader.Home) })
    // With nothing of its own to show yet, Home waits on the chat list, or says why it failed,
    // rather than greet somebody with starred chats as a first run. With starred chats it waits a
    // moment for them, so the carousel does not land over Continue watching, but never for the
    // whole list: an account with thousands of chats sat on "Loading your chats" for hours (HX8).
    // Home's own chats (the last ones, or the starred ones read one by one) stand in meanwhile.
    val ownChats by model.ownChats.collectAsState()
    val starredUnknown = favourites.isNotEmpty() && list.isEmpty() && ownChats.none { it.id in favourites }
    val listBriefly = rememberBriefWait(chatState is UiState.Loading)
    val savedHero by model.savedHero.collectAsState()
    // Until the setting is read, the layout Home had last: for drawing only.
    val savedLayout by model.savedLayout.collectAsState()
    val drawn = layout ?: savedLayout ?: HomeLayout()
    val releasesRead by model.releasesRead.collectAsState()
    val allOff = layout?.allOff(releasesRead = model.loadState(rows).ready && releasesRead) == true
    val waitForChats = (rows.isEmpty() && !allOff) || (starredUnknown && listBriefly && layout?.starredRows != false)
    if (waitForChats && (chatState is UiState.Loading || chatState is UiState.Error)) {
        // Retry goes on with the load that is running rather than asking again from the top.
        StateBox(chatState, onRetry = chats::retry) {}
        return
    }
    val stalled by model.stalled.collectAsState()
    // F5, Ctrl+R, the account menu's Refresh and the stalled line's Refresh are one asked refresh
    // (WP-40): a second press while it runs is ignored, and the line over the page's foot says it runs,
    // ended or that Telegram asked to wait (LS-20).
    val refreshing by model.refreshing.collectAsState()
    val asked = com.tmplayer.ui.components.rememberAskedRefresh(refreshing)
    val toast = com.tmplayer.ui.components.rememberToast()
    val strings = LocalStrings.current
    // F5 during a flood wait asks nothing (asking extends the wait) and says so, as the chat list does (LS-19).
    val refreshHome: () -> Unit = {
        asked.ask {
            val waiting = model.refreshInPlaceUnlessRateLimited()
            if (waiting > 0) toast(strings.chatsRefreshWait(waiting))
        }
    }
    Box(Modifier.fillMaxSize()) {
    // Offline (R4): the rows as an offline Home draws them, and the cards' greying.
    val hostWatch = rememberSeriesWatch(state)
    com.tmplayer.ui.browse.HomeEditHost(
        settings = state.settings,
        channels = model.channels,
        layout = drawn,
        onEditHome = { state.openSettings(SettingsCategory.Library) },
        undoToast = com.tmplayer.ui.components.rememberActionToast(),
        remote = false,
        onPlay = { item, _ -> state.openPlayer(item, startFromBeginning = false) },
        finished = hostWatch.finished,
        onOpenFolder = { openFolder(state, it) },
    ) {
    com.tmplayer.ui.browse.OfflineHomeScope(rows) { offlineRows ->
    // Home's thumbnails are kept on the disk for the next cold start (HomeThumbs, SP1).
    androidx.compose.runtime.CompositionLocalProvider(com.tmplayer.ui.components.LocalKeepThumbnails provides true) {
    com.tmplayer.ui.browse.SavedCardShape(model) {
        HomeRowsView(
            savedHero = savedHero,
            onHero = model::noteHero,
            rowsReady = model.loadState(rows).ready,
            releasesRead = releasesRead,
            allWatched = model.allWatched,
            layout = drawn,
            onOpenHomeSettings = { state.openSettings(SettingsCategory.Library) },
            state = state,
            rows = offlineRows,
            chats = list.ifEmpty { ownChats },
            stalled = stalled,
            art = art,
            onRowShown = { row ->
                when (row) {
                    is HomeRow.Chat -> model.request(row.chatId)
                    is HomeRow.Recent -> model.requestRecent()
                    is HomeRow.FolderVideos -> model.folderShown(row.folderId)
                    is HomeRow.Continue, is HomeRow.WatchLater, is HomeRow.Listed, is HomeRow.NewEpisodes, is HomeRow.Unwatched, is HomeRow.MyChannels, is HomeRow.Folders, is HomeRow.Releases -> Unit
                }
            },
            onRowSeen = { row ->
                when (row) {
                    is HomeRow.Chat -> model.rowShown(row.chatId)
                    is HomeRow.Recent -> model.requestRecent()
                    is HomeRow.FolderVideos -> model.folderShown(row.folderId)
                    is HomeRow.Continue, is HomeRow.WatchLater, is HomeRow.Listed, is HomeRow.NewEpisodes, is HomeRow.Unwatched, is HomeRow.MyChannels, is HomeRow.Folders, is HomeRow.Releases -> Unit
                }
            },
            onRowLeft = { row ->
                if (row is HomeRow.Chat) model.rowGone(row.chatId)
                if (row is HomeRow.FolderVideos) model.folderGone(row.folderId)
            },
            onArtWanted = model::requestArt,
            onLaterArtWanted = model::requestArt,
            onRefresh = refreshHome,
            seeAll = model::seeAll,
        )
    }
    }
    }
    }
    com.tmplayer.ui.components.AskedRefreshLine(
        status = asked.status,
        onRetry = refreshHome,
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp),
    )
    }
}

/**
 * Home's rows as drawn, given everything they are built from; the render test calls this directly.
 *
 * Continue watching as wide cards with the name on the art, and in a starred chat's row and in
 * Recently added the films and shows as 2:3 posters in one strip with the other videos as cards in
 * a strip under it.
 *
 * Like a desktop app rather than a stretched phone: the cards are sized from the page's width so
 * whole cards fill a row and a wider window shows more of them; a hovered row shows arrows at its
 * ends and scrolls sideways under a trackpad or Shift and the wheel; every row has "See all",
 * which opens the row as a page of its own ([RowPage]). From the keyboard the arrows move between
 * cards and rows, Enter opens a card's details and Space plays it; a click opens the details and
 * a double click plays, as everywhere else.
 */
@Composable
internal fun HomeRowsView(
    state: ShellState,
    rows: List<HomeRow>,
    chats: List<ChatSummary>,
    art: Map<String, MediaItem>,
    onRowShown: (HomeRow) -> Unit,
    onArtWanted: (ResumeRecord) -> Unit,
    onRefresh: () -> Unit,
    onLaterArtWanted: (WatchLaterRecord) -> Unit = {},
    /** A row's See all page read on through its chats ([HomeViewModel.seeAll]); null keeps it to what Home holds. */
    seeAll: (HomeRow) -> com.tmplayer.ui.browse.RowFeed? = { null },
    /** False while the rows have not been built from an answer yet ([HomeViewModel.rowsSettled]). */
    rowsReady: Boolean = true,
    releasesRead: Boolean = true,
    /** Hide watched left nothing on Home ([HomeViewModel.allWatched]). */
    allWatched: Boolean = false,
    /** Telegram has been slow for a few seconds ([HomeViewModel.stalled]): a line says so, with Refresh. */
    stalled: Boolean = false,
    /** Which rows Settings has on ([HomeLayout]): the carousel, and every row off for the all-off card. */
    layout: HomeLayout = HomeLayout(),
    /** The carousel's pages as last decided, and the way to keep them ([HomeViewModel.savedHero]). */
    savedHero: List<String>? = null,
    onHero: (List<String>) -> Unit = {},
    /** Settings, on its Home page: from the all-off card and Recently added's "no chosen chats" line. */
    onOpenHomeSettings: () -> Unit = {},
    /** A row came on screen while scrolling: asked for after a short stay ([HomeViewModel.rowShown]), so a flick past rows asks for none. */
    onRowSeen: (HomeRow) -> Unit = onRowShown,
    /** That row left the screen again: a fetch still queued for it is taken back ([HomeViewModel.rowGone]). */
    onRowLeft: (HomeRow) -> Unit = {},
) {
    val s = LocalStrings.current
    val edit = com.tmplayer.ui.browse.LocalHomeEdit.current
    var openSeries by remember { mutableStateOf<Series?>(null) }
    var openRow by remember { mutableStateOf<String?>(null) }
    // Recently added's filters on that page, kept over a video or a show opened from it.
    var seeAllMemory by remember { mutableStateOf(SeeAllMemory()) }
    // Where New releases and Recently added are scrolled to, and whether the pointer or the keyboard is on one.
    val releaseStrips = rememberStripStates()
    val recentStrips = rememberStripStates()
    val onPointer = remember { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }
    val onKeys = remember { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }
    val titles = remember(chats) { chats.associate { it.id to it.title } }
    LaunchedEffect(titles) { state.noteChatTitles(chats) }
    // Held above the show and "See all" pages, so coming back from either finds the rows where
    // they were rather than at the top.
    val list = com.tmplayer.ui.components.rememberAheadListState(state.homeScrollIndex, state.homeScrollOffset)
    androidx.compose.runtime.DisposableEffect(list) {
        onDispose {
            state.homeScrollIndex = list.firstVisibleItemIndex
            state.homeScrollOffset = list.firstVisibleItemScrollOffset
        }
    }
    val shown = openSeries
    if (shown != null) {
        SeriesPage(state, shown, rememberSeriesWatch(state), onClose = { openSeries = null })
        return
    }
    // The named lists' page (HX43), from a list's row or History: under a show opened from it.
    if (state.openList != null) {
        ListsPage(state, art, onLaterArtWanted, onOpenSeries = { openSeries = it }, onBack = { state.openList = null })
        return
    }
    val paged = openRow?.let { key -> rows.firstOrNull { it.key == key } }
    if (paged != null) {
        RowPage(
            state = state,
            row = paged,
            feed = remember(paged.key) { seeAll(paged) },
            titles = titles,
            chats = chats,
            art = art,
            onArtWanted = onArtWanted,
            onLaterArtWanted = onLaterArtWanted,
            onOpenSeries = { openSeries = it },
            onBack = { openRow = null },
            memory = seeAllMemory,
        )
        return
    }
    // F5 and Ctrl+R still refresh Home. No "Home" heading, as on the phone, and no buttons over
    // the carousel either: a desktop page needs no refresh button, and the poster size, which
    // Home's cards follow, is set from a chat's page and History.
    RegisterRefresh(state, onRefresh)
    // Those two rows are not swapped under a pointer, the keyboard or a scroll; read off the frame.
    LaunchedEffect(releaseStrips, recentStrips) {
        androidx.compose.runtime.snapshotFlow {
            onPointer.values.any { it } || onKeys.values.any { it } || releaseStrips.moved() || recentStrips.moved()
        }.collect { com.tmplayer.ui.browse.HomeReleasesHold.held = it }
    }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { com.tmplayer.ui.browse.HomeReleasesHold.held = false } }
    // The "New row" line under New releases' heading, and its Hide.
    val releasesNote = com.tmplayer.ui.browse.rememberReleasesNote(state.settings, rows.any { it is HomeRow.Releases })
    val noteScope = rememberCoroutineScope()
    val recentRow = rows.firstOrNull { it is HomeRow.Recent } as HomeRow.Recent?
    val continueRow = rows.firstOrNull { it is HomeRow.Continue } as HomeRow.Continue?
    // The carousel is filled from Recently added, wherever that row sits on the page, and from
    // Continue watching, whose cards need their videos asked for to have a picture.
    // The starred chats' newest videos feed it too: asked for while it waits, not only on scroll.
    LaunchedEffect(recentRow?.loaded) {
        if (recentRow == null || recentRow.loaded) return@LaunchedEffect
        onRowShown(recentRow)
        rows.filterIsInstance<HomeRow.Chat>().filterNot { it.loaded }.take(HomeViewModel.EAGER_CHATS).forEach(onRowShown)
    }
    LaunchedEffect(continueRow?.records) { continueRow?.records?.forEach(onArtWanted) }
    // Settings can turn the carousel off: then nothing is picked or turned over for it either.
    val carouselOn = layout.carousel
    val onlineFeatured = rememberFeatured(recentRow.takeIf { carouselOn }, continueRow.takeIf { carouselOn }, art)
    // Offline the hero is the first video on this phone, and with none there is no hero (R4).
    val offlineHome = com.tmplayer.ui.browse.LocalOfflineHome.current
    val offlineHero = remember(rows, offlineHome.offline) {
        if (!offlineHome.offline) {
            null
        } else {
            com.tmplayer.data.OfflineHomeRows.hero(rows)?.let { listOf(com.tmplayer.data.FeaturedPick(ShelfEntry.File(it.toMediaItem()))) }.orEmpty()
        }
    }
    // Until this run's are decided, the last run's pages; after a run with none, none.
    val noHero = com.tmplayer.ui.browse.noHeroHeld(savedHero)
    val savedPages = com.tmplayer.ui.browse.rememberSavedPages(savedHero, rows, art)
    val featured = offlineHero ?: if (noHero) emptyList() else onlineFeatured ?: savedPages
    // What the next start draws is this run's own decision, never the pages held up now: held
    // pages still in the rows would keep every newer one out, start after start.
    val heroKeys = onlineFeatured
        .takeIf { onlineFeatured != null && carouselOn && offlineHero == null && recentRow?.loaded == true }
        ?.map { it.key }
    LaunchedEffect(heroKeys, savedHero == null) { heroKeys?.let(onHero) }
    // Every discovered tile on Home has a picture of its own (Continue watching and Watch later keep
    // every card, with the generated cover); "See all" still lists the whole row. Recently
    // added is a row too, under Continue watching, as well as the carousel (user, 2026-10-23).
    // Recently added turned off as a row is still there for the carousel, and is not drawn; its
    // "no chosen chats" line is, so the carousel's empty place is explained.
    val shownRows = remember(rows, art) {
        rows.filter { it !is HomeRow.Recent || it.asRow || it.noneChosen }.mapNotNull { HomeRows.withArt(it, art) { chat, message -> com.tmplayer.data.GoneVideos.reasonFor(chat, message) != null } }
    }
    val watch = rememberSeriesWatch(state)
    // In line with the page header's title, whatever the window's width.
    val side = pageMargin()
    // "Keep my place on all my devices?", asked under Continue watching (FQ12).
    val toast = com.tmplayer.ui.components.rememberToast()
    val keepPlace = com.tmplayer.ui.browse.rememberKeepPlaceCardState(state.settings, eligible = rows.isNotEmpty() && rowsReady, say = toast)
    val offerGate = com.tmplayer.ui.lock.rememberKidsPinGate(state.settings)
    KidsPinDialog(offerGate, state.settings)
    // The slim sponsor card under Continue watching, else under the first row (place 2, S4a): let in
    // by the shared rule once Home has rows (after 3 days of use, one ask a week at most), it counts
    // as that week's ask. It waits while "Keep my place" is asked, so a visit never has two questions.
    // Its X is Remind me; a press opens the sheet.
    val sponsor = com.tmplayer.ui.sponsor.LocalSponsor.current
    // Fast mode's card comes first: the other Home cards wait until it is answered.
    val fastCard = com.tmplayer.ui.theme.FastNotice.due && shownRows.none { it is HomeRow.Recent && it.noneChosen }
    // The question stands under Continue watching, or at the foot once another device is known to sync.
    val keepAsked = keepPlace.asks(shownRows)
    val homeSettled = rows.isNotEmpty() && rowsReady && !keepAsked && !fastCard
    if (sponsor != null) {
        LaunchedEffect(sponsor, homeSettled) {
            if (homeSettled) { val _ = sponsor.claimCard(com.tmplayer.data.SponsorPlace.Home) }
        }
    }
    val sponsorCard = !fastCard && sponsor != null && sponsor.available && com.tmplayer.data.SponsorPlace.Home in sponsor.cards
    val sponsorUnder = (shownRows.firstOrNull { it is HomeRow.Continue } ?: shownRows.firstOrNull())?.key
    // Edit Home can move the carousel below some rows: it is then one item among them, and Home
    // opens as it does without one.
    val heroShown = carouselOn && (recentRow != null || continueRow != null) && featured?.isEmpty() != true
    val heroSlot = remember(shownRows, layout.order) {
        com.tmplayer.data.HomeOrder.slot(shownRows.map { it.key }, com.tmplayer.data.HomeOrder.CAROUSEL, layout.order)
    }
    val movedHero = heroShown && heroSlot > 0
    // The big-screen mode's bar is drawn over Home while its carousel is up: the picture runs up
    // under it and the bar takes the page's ground only once the rows have scrolled up there
    // (the Android TV app's Home: `underBar` and `homeScrolled`).
    val tvBar = state.tvBar
    val carouselUnderBar = BigScreen.on && rows.isNotEmpty() && heroShown && !movedHero
    androidx.compose.runtime.DisposableEffect(carouselUnderBar) {
        tvBar.overArt = carouselUnderBar
        onDispose {
            tvBar.overArt = false
            tvBar.scrolled = false
        }
    }
    LaunchedEffect(list, carouselUnderBar) {
        androidx.compose.runtime.snapshotFlow {
            carouselUnderBar && (list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0)
        }.collect { tvBar.scrolled = it }
    }
    // The hero holds while nothing of it can be seen: the window away, something over Home, or the rows scrolled past it.
    val window = androidx.compose.ui.platform.LocalWindowInfo.current
    val heroActive by remember(state, list, window, movedHero) {
        androidx.compose.runtime.derivedStateOf {
            val seen = if (movedHero) list.layoutInfo.visibleItemsInfo.any { it.key == HERO_LOWER } else list.firstVisibleItemIndex == 0
            window.isWindowFocused && !state.covered && seen
        }
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (rows.isEmpty()) {
                LaunchedEffect(Unit) { com.tmplayer.ui.browse.HomeFirstPaint.markReady() }
                Box(Modifier.fillMaxWidth().height(TOP_DRAG).windowDrag()) {
                    HomeBrand(Modifier.align(Alignment.TopStart).padding(start = side, top = BRAND_TOP))
                }
                // Every row off in Settings: say so, with the way back to them.
                if (layout.allOff(releasesRead = rowsReady && releasesRead)) {
                    Box(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        com.tmplayer.ui.browse.HomeOffCard(onSettings = onOpenHomeSettings)
                    }
                    return@Column
                }
                // Rows still being built off the main thread: the brand over a blank page, not the
                // first run's card, which flashed up at every start for accounts full of videos.
                // Given up after a while, so a first run without a connection still says what to do.
                var waitedOut by remember { mutableStateOf(false) }
                // Offline, the rows are also held till the download index and watch cache have been read.
                val held = !rowsReady || !com.tmplayer.ui.browse.LocalOfflineHome.current.settled
                if (held) LaunchedEffect(Unit) {
                    kotlinx.coroutines.delay(10_000)
                    waitedOut = true
                }
                if (held && !waitedOut) return@Column
                // Nothing played and nothing starred: a first run, so say how to get a first video in:
                // forward it to Saved Messages, which the button opens.
                Box(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    com.tmplayer.ui.browse.HomeEmptyCard(
                        onOpenSaved = { state.showChats(BrowseSection.of(BrowseTab.Saved)) },
                        allWatched = allWatched,
                        onSettings = onOpenHomeSettings,
                    )
                }
                return@Column
            }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val sizes = CardSizes.of(state.posterWidth, maxWidth - side * 2, landscape = com.tmplayer.ui.components.LocalLandscapeCards.current)
                LazyColumn(
                    Modifier.fillMaxSize().homeEndScrolls(list).remembersRemoteItem(),
                    state = list,
                    contentPadding = PaddingValues(bottom = 24.dp + com.tmplayer.ui.components.LocalBottomChrome.current),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    val hero: @Composable (Dp, Dp?) -> Unit = { height, topFade ->
                        val heroDetails: (com.tmplayer.data.FeaturedPick) -> Unit = { pick ->
                            val show = com.tmplayer.data.HomeFeatured.showOf(pick, rows)
                            if (show != null) {
                                openSeries = show
                            } else {
                                state.openDetail(DetailRequest(pick.item, titles[pick.item.chatId].orEmpty(), outsideChat = true))
                            }
                        }
                        FeaturedCarousel(
                            picks = featured,
                            height = height,
                            topFade = topFade,
                            side = side,
                            active = heroActive,
                            watch = watch,
                            chatTitle = { titles[it].orEmpty() },
                            onPlay = { state.openPlayer(it, startFromBeginning = false) },
                            onDetails = heroDetails,
                            menu = { pick, playing, open, onDismiss ->
                                TileMenu(
                                    state, playing, titles[playing.chatId].orEmpty(), expanded = open, onDismiss = onDismiss,
                                    extra = null, watchedToggle = watch.finished(playing), onDetails = { heroDetails(pick) },
                                )
                            },
                        )
                    }
                    // With nothing to feature, a strip the window can be dragged by stands in for it.
                    item(key = "featured", contentType = "featured") {
                        if (!heroShown || movedHero) {
                            // No carousel: the rows are the first screen, once one has had a moment to turn up.
                            LaunchedEffect(Unit) {
                                kotlinx.coroutines.delay(1_500L)
                                com.tmplayer.ui.browse.HomeFirstPaint.markReady()
                            }
                            // The name in the strip the window is dragged by, where the carousel would set it.
                            Box(Modifier.fillMaxWidth().height(TOP_DRAG).windowDrag()) {
                                HomeBrand(Modifier.align(Alignment.TopStart).padding(start = side, top = BRAND_TOP))
                            }
                        } else {
                            // The app's name over the carousel's empty top corner, as the side bar sets it
                            // (user, 2026-10-22), with the browser's Beta word beside it.
                            // Read here: the Box below hides the frame's own measures.
                            // In the big-screen mode the picture also stands behind the bar: as much
                            // taller as the bar is, fading in over the bar and a little more (the
                            // Android TV carousel's own reach, eased back from 1.7 times the bar's
                            // height: user, 2026-11-01, a deeper reach read as a heavy cap over the
                            // top of the picture rather than just enough for the bar to read).
                            val underBar = if (BigScreen.on) TV_BAR_HEIGHT else 0.dp
                            val heroHeight = featuredHeight(maxWidth, maxHeight) + underBar
                            Box {
                                hero(heroHeight, if (underBar > 0.dp) underBar * 1.2f else null)
                                HomeBrand(Modifier.align(Alignment.TopStart).padding(start = side, top = BRAND_TOP))
                            }
                        }
                    }
                    // Right below the carousel, or at the top of the rows without one.
                    if (fastCard && !movedHero) item(key = "fast-mode-card") { com.tmplayer.ui.browse.FastModeCard(state.settings, side, side) }
                    if (stalled) item(key = "stalled", contentType = "stalled") { HomeStalledLine(side, onRefresh) }
                    val rowsOf: androidx.compose.foundation.lazy.LazyListScope.(List<HomeRow>) -> Unit = { part ->
                    items(part, key = { it.key }, contentType = { it::class }) { row ->
                        val loaded = row.isLoaded()
                        // Every time it comes on screen: a row a refresh passed by is asked again then.
                        androidx.compose.runtime.DisposableEffect(row.key) {
                            onRowSeen(row)
                            onDispose { onRowLeft(row) }
                        }
                        val watchedRow = row is HomeRow.Releases || row is HomeRow.Recent
                        Column(joinMotion(few = true).then(if (watchedRow) Modifier.watched(row.key, onPointer, onKeys) else Modifier)) {
                            RowHeading(
                                title = row.title(s, titles),
                                count = row.countLabel(s),
                                side = side,
                                mark = (row as? HomeRow.FolderVideos)?.let { folder -> { com.tmplayer.ui.browse.FolderHeadingMark(folder.folderId, layout.folderMarks) } },
                                onHold = edit?.let { e -> { e.open(row.key, row.title(s, titles)) } },
                                // Every loaded row opens as a page of its own.
                                onSeeAll = when {
                                    row is HomeRow.Listed -> ({ state.openList = row.listId })
                                    row is HomeRow.MyChannels || row is HomeRow.Folders || row is HomeRow.Unwatched -> null
                                    // Recently added's page, New releases already on.
                                    row is HomeRow.Releases -> rows.firstOrNull { it is HomeRow.Recent && it.hasMore }?.let { recent ->
                                        { seeAllMemory = SeeAllMemory(com.tmplayer.ui.browse.SeeAllPicks(fresh = true)); openRow = recent.key }
                                    }
                                    loaded && !(row is HomeRow.Recent && row.noneChosen) -> ({ seeAllMemory = SeeAllMemory(); openRow = row.key })
                                    else -> null
                                },
                            )
                            if (releasesNote && row is HomeRow.Releases) {
                                ReleasesNoteLine(side) { noteScope.launch { state.settings.setHomeRowOn(com.tmplayer.data.HomeOrder.RELEASES, false) } }
                            }
                            if (!loaded) {
                                PlaceholderStrip(side, sizes.card)
                                return@Column
                            }
                            when (row) {
                                is HomeRow.Continue -> Strip(side) {
                                    items(row.records, key = { "r-${it.chatId}_${it.messageId}" }) { record ->
                                        Box(Modifier.width(sizes.wide)) { ContinueCell(state, record, art, titles, onArtWanted) }
                                    }
                                }
                                // The card a chat's grid draws, so the pane offers Remove from Watch later.
                                is HomeRow.WatchLater -> Strip(side) {
                                    items(row.records, key = { "l-${it.id}" }) { record ->
                                        Box(Modifier.width(sizes.card)) { LaterCell(state, record, art, onLaterArtWanted, onOpenShow = { series -> openSeries = series }) }
                                    }
                                }
                                is HomeRow.MyChannels -> Strip(side - com.tmplayer.ui.browse.HomeTileInset) {
                                    items(row.channels, key = { "c-${it.id}" }) { chat ->
                                        val interactions = remember { MutableInteractionSource() }
                                        com.tmplayer.ui.browse.HomeChannelTile(
                                            chat,
                                            width = 128.dp,
                                            modifier = Modifier
                                                .pressScale(interactions, Micro.PillPressScale)
                                                .clip(MaterialTheme.shapes.large)
                                                .keyboardRing(interactions, MaterialTheme.shapes.large)
                                                .homeSecondaryClick { edit?.open(row.key, row.title(s, titles)) }
                                                .clickable(interactionSource = interactions, indication = androidx.compose.foundation.LocalIndication.current) { state.openChat(chat) },
                                        )
                                    }
                                }
                                is HomeRow.Folders -> {
                                    val marks = com.tmplayer.ui.components.rememberFolderMarks(row.folders, layout.folderMarks)
                                        Strip(side - com.tmplayer.ui.browse.HomeTileInset) {
                                        items(row.folders, key = { "f-${it.id}" }) { folder ->
                                            val interactions = remember { MutableInteractionSource() }
                                            com.tmplayer.ui.browse.HomeFolderTile(
                                                folder,
                                                marks.getValue(folder.id),
                                                width = 128.dp,
                                                modifier = Modifier
                                                    .pressScale(interactions, Micro.PillPressScale)
                                                    .clip(MaterialTheme.shapes.large)
                                                    .keyboardRing(interactions, MaterialTheme.shapes.large)
                                                    .homeSecondaryClick { edit?.openFolder(row.key, row.title(s, titles), folder, row.folders) }
                                                    .clickable(interactionSource = interactions, indication = androidx.compose.foundation.LocalIndication.current) { openFolder(state, folder.id) },
                                            )
                                        }
                                    }
                                }
                                is HomeRow.Listed -> Strip(side) {
                                    items(row.records, key = { "l-${it.id}" }) { record ->
                                        Box(Modifier.width(sizes.card)) { LaterCell(state, record, art, onLaterArtWanted, onOpenShow = { series -> openSeries = series }, laterLine = false) }
                                    }
                                }
                                is HomeRow.NewEpisodes -> Strip(side) {
                                    items(row.episodes, key = { "n-${it.item.id}" }) { episode ->
                                        Box(Modifier.width(sizes.card)) { NewEpisodeCell(state, episode, titles) }
                                    }
                                }
                                is HomeRow.Chat -> ShelfStrips(state, side, sizes, row.entries, { row.title }) { openSeries = it }
                                is HomeRow.FolderVideos -> ShelfStrips(state, side, sizes, row.entries, { titles[it].orEmpty() }) { openSeries = it }
                                is HomeRow.Releases -> ShelfStrips(state, side, sizes, row.entries, { titles[it].orEmpty() }, strips = releaseStrips) { openSeries = it }
                                is HomeRow.Unwatched -> ShelfStrips(state, side, sizes, row.entries, { titles[it].orEmpty() }) { openSeries = it }
                                is HomeRow.Recent -> if (row.noneChosen) {
                                    com.tmplayer.ui.browse.HomeNoneChosenCard(start = side, end = side)
                                } else {
                                    ShelfStrips(state, side, sizes, row.drawn, { titles[it].orEmpty() }, ordered = true, strips = recentStrips) { openSeries = it }
                                }
                            }
                            // "Keep my place on all my devices?" (FQ12), right under Continue watching.
                            if (layout.isOn(com.tmplayer.data.HomeOrder.HINTS) && !fastCard && keepPlace.visible && row is HomeRow.Continue && row.records.isNotEmpty()) {
                                com.tmplayer.ui.browse.KeepPlaceCard(
                                    onYes = keepPlace::yes, onNotNow = keepPlace::notNow, start = side, end = side,
                                    modifier = Modifier.padding(top = 16.dp), found = keepPlace.found, offer = keepPlace.offer,
                                    onUseOffer = keepPlace::useOffer, offerGate = offerGate, onSeen = keepPlace::shown,
                                )
                            }
                            if (sponsorCard && sponsor != null && row.key == sponsorUnder) {
                                com.tmplayer.ui.about.SponsorCard(
                                    text = s.supportPlaceCard,
                                    onOpen = { sponsor.open(com.tmplayer.data.SponsorPlace.Home) },
                                    onDismiss = { sponsor.remindLater(com.tmplayer.data.SponsorPlace.Home) },
                                    modifier = Modifier.padding(start = side, end = side, top = 12.dp).widthIn(max = 720.dp),
                                    art = com.tmplayer.ui.about.clayPainter(com.tmplayer.ui.about.ClayPicture.Sponsor),
                                )
                            }
                        }
                    }
                    }
                    // The rows, with the carousel where Edit Home put it when that is not the top.
                    val cut = if (movedHero) heroSlot.coerceAtMost(shownRows.size) else shownRows.size
                    rowsOf(shownRows.subList(0, cut))
                    if (movedHero) item(key = HERO_LOWER, contentType = "featured") { hero(featuredHeight(maxWidth, maxHeight), null) }
                    if (fastCard && movedHero) item(key = "fast-mode-card") { com.tmplayer.ui.browse.FastModeCard(state.settings, side, side) }
                    rowsOf(shownRows.subList(cut, shownRows.size))
                    if (layout.isOn(com.tmplayer.data.HomeOrder.HINTS) && !fastCard && keepPlace.atFoot(shownRows)) {
                        item(key = "keep-place", contentType = "keep-place") {
                            com.tmplayer.ui.browse.KeepPlaceCard(
                                onYes = keepPlace::yes, onNotNow = keepPlace::notNow, start = side, end = side,
                                modifier = Modifier.padding(top = 16.dp), found = keepPlace.found, offer = keepPlace.offer,
                                onUseOffer = keepPlace::useOffer, offerGate = offerGate, onSeen = keepPlace::shown,
                            )
                        }
                    }
                    item(key = "edit-home", contentType = "edit-home") {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            com.tmplayer.ui.browse.EditHomeButton(onClick = onOpenHomeSettings)
                        }
                    }
                }
                ScrollToTop(list)
                FastScroller(list)
            }
        }
    }
}

/**
 * A Home row opened by its "See all": every video the row holds, Home's own cards in a grid as
 * wide as the page, under a header with the row's name, how many there are and the way back (the
 * back button or Esc). A starred chat's row also offers its chat, which holds every video rather
 * than the ones Home fetched.
 */
@Composable
private fun RowPage(
    state: ShellState,
    row: HomeRow,
    feed: com.tmplayer.ui.browse.RowFeed?,
    titles: Map<Long, String>,
    chats: List<ChatSummary>,
    art: Map<String, MediaItem>,
    onArtWanted: (ResumeRecord) -> Unit,
    onLaterArtWanted: (WatchLaterRecord) -> Unit,
    onOpenSeries: (Series) -> Unit,
    onBack: () -> Unit,
    memory: SeeAllMemory,
) {
    val s = LocalStrings.current
    // The row's chats read on a page at a time as the foot comes near: the row's own tiles
    // first, then everything else, newest first, growing only at the foot.
    val fed = feed?.state?.collectAsState()?.value
    LaunchedEffect(feed, row) { (feed ?: return@LaunchedEffect).reshape(row) }
    // Recently added's page has filters and a second order.
    val recent = (row as? HomeRow.Recent)?.let {
        rememberRecentSeeAll(state, it, feed, fed, memory, rememberSeriesWatch(state)) { id -> titles[id].orEmpty() }
    }
    // The big-screen mode is a remote's: there Back takes the filters off first, as on a television.
    BackHandler(enabled = true) { if (BigScreen.on && recent?.picks?.on == true) recent.setPicks(com.tmplayer.ui.browse.SeeAllPicks()) else onBack() }
    val title = row.title(s, titles)
    // A starred chat's row holds what Home fetched; the chat itself holds every video.
    val more: Pair<String, () -> Unit>? = (row as? HomeRow.Chat)?.let { chatRow ->
        chats.firstOrNull { it.id == chatRow.chatId }?.let { chat -> s.detailOpenChat(chatRow.title) to { state.openChat(chat) } }
    }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        PageHeader(
            title,
            // Recently added says its count on the line under the header, filters and all.
            if (recent == null) row.countLabel(s) else null,
            leading = {
                // As About's back arrow: the keyboard's ring, and Esc named, which this page's Back also takes.
                val interactions = remember { MutableInteractionSource() }
                BarTooltip(s.commonBack, "Esc", below = true) {
                    PressIconButton(onClick = onBack, interactionSource = interactions, modifier = Modifier.keyboardRing(interactions, CircleShape)) {
                        Icon(TmIcons.ArrowBack, contentDescription = s.commonBack)
                    }
                }
            },
            actions = {
                if (recent != null) SeeAllSortButton(recent)
                if (more != null) {
                    TextButton(onClick = more.second) {
                        Text(more.first)
                        Icon(TmIcons.ChevronRight, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }
            },
        )
        val side = pageMargin()
        if (recent != null) SeeAllBar(recent, side)
        // Home follows the smallest video shown (50 MB by default), said here with where to change it.
        val smallest by state.settings.minSizeBytes.collectAsState(initial = com.tmplayer.data.SizeFilter.DEFAULT_MIN)
        if ((row is HomeRow.Recent || row is HomeRow.Chat || row is HomeRow.FolderVideos) && smallest > com.tmplayer.data.SizeFilter.FLOOR) {
            Text(
                s.homeSmallLeftOut(com.tmplayer.data.SizeFilter.label(smallest)),
                style = MaterialTheme.typography.bodySmall,
                color = Tone.muted,
                modifier = Modifier.padding(start = side, end = side, bottom = 8.dp),
            )
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val sizes = CardSizes.of(state.posterWidth, maxWidth - side * 2, peek = false, landscape = com.tmplayer.ui.components.LocalLandscapeCards.current)
            val fedEntries = fed?.entries
            // Laid out once for the row and the viewer's corrections, not again as each card's art
            // or a new width arrives.
            val corrections by com.tmplayer.data.VideoCorrections.state.collectAsState()
            val wholeParts by com.tmplayer.data.PieceHeads.wholeParts.collectAsState()
            val moreEntries = remember(row, corrections, wholeParts) {
                if (row is HomeRow.Chat) SeriesShelf.arrange(row.more, corrections) else emptyList()
            }
            // Each kind of card in its own grid, a row of cells at a time, so the grid stays lazy.
            val screened = recent?.shown
            val sections: List<CardSection> = remember(row, art, sizes, fedEntries, moreEntries, screened) {
                when (row) {
                    is HomeRow.Continue -> listOf(
                        sizes.wide cards (row.records + row.more).map { record ->
                            "r-${record.chatId}_${record.messageId}" to @Composable { ContinueCell(state, record, art, titles, onArtWanted) }
                        },
                    )
                    is HomeRow.WatchLater -> listOf(
                        sizes.card cards (row.records + row.more).map { record ->
                            "l-${record.id}" to @Composable { LaterCell(state, record, art, onLaterArtWanted, onOpenSeries) }
                        },
                    )
                    is HomeRow.Listed -> listOf(
                        sizes.card cards row.records.map { record ->
                            "l-${record.id}" to @Composable { LaterCell(state, record, art, onLaterArtWanted, onOpenSeries, laterLine = false) }
                        },
                    )
                    is HomeRow.NewEpisodes -> listOf(
                        sizes.card cards row.episodes.map { episode -> "n-${episode.item.id}" to @Composable { NewEpisodeCell(state, episode, titles) } },
                    )
                    is HomeRow.Chat -> shelfSections(state, sizes, fedEntries ?: (row.entries + moreEntries), { row.title }, onOpenSeries)
                    is HomeRow.Recent -> shelfSections(state, sizes, screened.orEmpty(), { titles[it].orEmpty() }, onOpenSeries, ordered = true)
                    is HomeRow.FolderVideos -> shelfSections(state, sizes, fedEntries ?: row.entries, { titles[it].orEmpty() }, onOpenSeries)
                    is HomeRow.Unwatched -> shelfSections(state, sizes, row.entries, { titles[it].orEmpty() }, onOpenSeries)
                    // No See all: every channel is in the row itself.
                    is HomeRow.MyChannels, is HomeRow.Folders, is HomeRow.Releases -> emptyList()
                }
            }
            val list = com.tmplayer.ui.components.rememberAheadListState()
            val perLine = sizes.columnsFor(sizes.poster)
            if (feed != null && fed != null) {
                // By release date nothing joins while scrolling, so no card moves under the pointer.
                LoadMoreAhead(list, enabled = recent?.orderRead != false && recent?.byRelease != true && fed.wants(scrolling = list.isScrollInProgress), ahead = FEED_LINES_AHEAD) {
                    if (recent != null) recent.more(perLine) else feed.loadMore()
                }
            }
            // Another order or other filters start from the top.
            val listing = recent?.order to recent?.picks
            var drawn by remember { mutableStateOf(listing) }
            LaunchedEffect(listing) {
                if (drawn != listing) {
                    drawn = listing
                    list.scrollToItem(0)
                }
            }
            // And cards that arrive later leave an unscrolled page at its top.
            com.tmplayer.ui.components.HoldTop(list, sections)
            // A filtered page with nothing to show yet waits in the shape of what is coming.
            val waiting = recent != null && recent.shown.isEmpty() &&
                (recent.waitingDates || recent.picks.on && fed != null && !fed.done && !fed.resting)
            LazyColumn(
                Modifier.fillMaxSize().homeEndScrolls(list).remembersRemoteItem(),
                state = list,
                contentPadding = PaddingValues(start = side, end = side, top = 8.dp, bottom = 24.dp + com.tmplayer.ui.components.LocalBottomChrome.current),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                sections.forEachIndexed { at, (width, cells) ->
                    val columns = sizes.columnsFor(width)
                    val lines = cells.chunked(columns)
                    lines.forEachIndexed { line, cellsInLine ->
                        item(key = "s$at-$line-${cellsInLine.first().first}") {
                            Row(horizontalArrangement = Arrangement.spacedBy(CARD_GAP)) {
                                cellsInLine.forEach { (_, cell) -> Box(Modifier.width(width)) { cell() } }
                            }
                        }
                    }
                }
                if (feed != null && fed != null && (fed.loading || fed.failure != null || waiting)) {
                    item(key = "foot", contentType = "foot") {
                        com.tmplayer.ui.components.PageFoot(fed.loading || waiting, fed.failure, onRetry = { if (recent != null) recent.more(perLine) else feed.loadMore() }) {
                            // A line of placeholder cards shaped as the page's last grid, where the next ones land.
                            val width = sections.lastOrNull()?.width ?: if (recent != null) sizes.poster else sizes.card
                            // The section says so: a landscape poster card is as wide as any other.
                            val poster = sections.lastOrNull()?.poster ?: (recent != null)
                            val shimmer = com.tmplayer.ui.components.rememberShimmer()
                            Row(horizontalArrangement = Arrangement.spacedBy(CARD_GAP)) {
                                repeat(sizes.columnsFor(width)) { index ->
                                    PosterSkeleton(shimmer, poster, index, modifier = Modifier.width(width))
                                }
                            }
                        }
                    }
                }
                if (recent != null && (recent.picks.on || recent.byRelease) && !recent.waitingDates && fed?.loading != true && fed?.failure == null) {
                    val done = fed?.done != false
                    val stopped = !done && (recent.byRelease || fed?.resting == true)
                    if (stopped || recent.picks.on && recent.shown.isEmpty() && done) {
                        item(key = "see-all-foot", contentType = "see-all-foot") {
                            SeeAllFoot(recent, done, onKeepLooking = { recent.more(perLine) }.takeIf { stopped })
                        }
                    }
                }
            }
            ScrollToTop(list)
            FastScroller(list)
        }
    }
    if (recent != null) SeeAllPopovers(recent)
    }
}

/** One grid of a See all page: cards [width] wide, the films' and shows' own where [poster]. */
private data class CardSection(val width: Dp, val cells: List<Pair<String, @Composable () -> Unit>>, val poster: Boolean = false)

private infix fun Dp.cards(cells: List<Pair<String, @Composable () -> Unit>>) = CardSection(this, cells)

/** Lines of cards ahead of a See all page's foot that its next page is asked for at. */
private const val FEED_LINES_AHEAD = 3

/** A row's posters and its other videos, as two grids of their own (see [ShelfStrips]). */
private fun shelfSections(
    state: ShellState,
    sizes: CardSizes,
    entries: List<ShelfEntry>,
    chatTitle: (Long) -> String,
    onOpenSeries: (Series) -> Unit,
    ordered: Boolean = false,
): List<CardSection> {
    val (posters, videos) = entries.distinctBy { it.key }.partition(SeriesShelf::isPoster)
    val order = orderOf(entries, ordered)
    return listOf(
        CardSection(sizes.poster, posters.map { entry -> entry.key to @Composable { Ordered(entry, order) { ShelfCell(state, entry, true, chatTitle, onOpenSeries) } } }, poster = true),
        sizes.card cards videos.map { entry -> entry.key to @Composable { Ordered(entry, order) { ShelfCell(state, entry, false, chatTitle, onOpenSeries) } } },
    ).filter { it.cells.isNotEmpty() }
}

/** The videos of a row whose own order the player steps through (GitHub 72): Recently added. */
private fun orderOf(entries: List<ShelfEntry>, ordered: Boolean): List<com.tmplayer.data.MediaItem> =
    if (ordered) entries.filterIsInstance<ShelfEntry.File>().map { it.item } else emptyList()

@Composable
private fun Ordered(entry: ShelfEntry, order: List<com.tmplayer.data.MediaItem>, card: @Composable () -> Unit) {
    val item = (entry as? ShelfEntry.File)?.item
    if (item == null || order.isEmpty()) return card()
    Box(Modifier.armsSourceOrder(item) { order }, propagateMinConstraints = true) { card() }
}

/** The list key of a carousel Edit Home moved below some rows. */
private const val HERO_LOWER = "featured-lower"

/** A row's heading: its name, and "See all" with how many videos it holds. */
@Composable
private fun RowHeading(title: String, count: String?, side: Dp, onSeeAll: (() -> Unit)?, onHold: (() -> Unit)? = null, mark: (@Composable () -> Unit)? = null) {
    val s = LocalStrings.current
    Row(
        Modifier.fillMaxWidth().homeSecondaryClick { onHold?.invoke() }.padding(start = side, end = side).heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (mark != null) {
            mark()
            androidx.compose.foundation.layout.Spacer(Modifier.width(12.dp))
        }
        Text(
            title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        // The words alone, no count (user, 2026-10-22: "just a see all button").
        // Named for its row ("See all Continue watching"), for a screen reader and the tooltip, and set
        // out by its own padding so its text ends on the page's gutter, as the carousel's dots do.
        if (onSeeAll != null) SeeAllLink(s.homeSeeAll, s.homeSeeAllRow(title), onSeeAll)
    }
}

/** A row still asking Telegram: a card's art and its caption with nothing in it, so the rows below stay put. */
@Composable
private fun PlaceholderStrip(side: Dp, width: Dp) {
    Row(Modifier.padding(start = side, top = 8.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(CARD_GAP)) {
        repeat(4) {
            Column(Modifier.width(width), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    Modifier.padding(bottom = 4.dp).fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .background(Tone.surface, MaterialTheme.shapes.medium),
                )
                Text(" ", style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text(" ", style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        }
    }
}

/** A Continue watching card: the name and the progress on the art, Telegram's facts under it. */
@Composable
internal fun ContinueCell(
    state: ShellState,
    record: ResumeRecord,
    art: Map<String, MediaItem>,
    titles: Map<Long, String>,
    onArtWanted: (ResumeRecord) -> Unit,
) {
    val key = SettingsStore.progressKey(record.chatId, record.messageId)
    LaunchedEffect(key) { onArtWanted(record) }
    LaunchedEffect(key) { state.noteChatTitle(record.chatId, record.chatTitle) }
    val item = art[key] ?: remember(record) { record.toMediaItem() }
    val chatTitle = record.chatTitle.ifEmpty { titles[record.chatId].orEmpty() }
    val s = LocalStrings.current
    val offlineHome = com.tmplayer.ui.browse.LocalOfflineHome.current
    // Parsed once per card, not on each recomposition.
    val lines = remember(item, s) { com.tmplayer.ui.browse.continueLines(item, s) }
    val factsLine = remember(lines, chatTitle, item) { com.tmplayer.ui.browse.continueFactsLine(lines, telegramFacts(chatTitle, item)) }
    val toast = rememberToast()
    val undoToast = com.tmplayer.ui.components.rememberActionToast()
    Poster(
        state = state,
        nav = null,
        index = 0,
        item = item,
        chatTitle = chatTitle,
        needsInternet = offlineHome.offline && !offlineHome.plays(record.chatId, record.messageId),
        // The card draws its own pill of progress, under the name.
        progress = null,
        art = { OnHome { ContinueCardArt(record, item, Modifier.fillMaxSize()) } },
        endChipOnArt = record.remainingMs > 0,
        // The name under the picture, then Telegram's facts; none on the picture.
        titleText = lines.title,
        // The episode ("S2 E4") first, then where it came from and what the file is: Telegram's facts.
        subtitle = factsLine,
        // The History page's line: at once, with Undo. Undo runs on the process's scope, as the card
        // has left the page by the time it is pressed.
        extraMenu = { close ->
            TmMenuItem(text = { Text(s.browseRemoveFromHistory) }, onClick = {
                close()
                runHistoryEdit(com.tmplayer.platform.Background.scope, state, undoToast, toast, { s.browseRemovedFromHistory(it) }, s.browseUndo) { st, w ->
                    com.tmplayer.data.HistoryEdits.removeContinueCards(st, w, listOf(record))
                }
            })
        },
        onDetails = { refocus ->
            state.openDetail(DetailRequest(item = item, chatTitle = chatTitle, outsideChat = true, onClosed = refocus))
        },
        // A click or Enter on a card with a place to resume from plays at once (PL-2, 2026-11-15);
        // the right click menu still leads to the page by Details. One at the very end opens the page.
        onOpen = if (com.tmplayer.data.ResumeRules.canResume(record.positionMs, record.durationMs)) {
            { state.openPlayer(item, startFromBeginning = false) }
        } else null,
    )
}

/** A Watch later card: the one a chat's grid draws, so the pane offers Remove from Watch later. */
@Composable
internal fun LaterCell(
    state: ShellState,
    record: WatchLaterRecord,
    art: Map<String, MediaItem>,
    onLaterArtWanted: (WatchLaterRecord) -> Unit,
    /** A show saved whole (HX20): its page. */
    onOpenShow: (Series) -> Unit = {},
    /**
     * On a named list's page (HX43): Remove from list in the right click menu, in place of Watch
     * later's Remove. Null keeps Watch later's.
     */
    onRemove: (() -> Unit)? = null,
    /** False for a card that is not Watch later's (a named list's row on Home): no Remove at all. */
    laterLine: Boolean = true,
) {
    LaunchedEffect(record.key) { onLaterArtWanted(record) }
    LaunchedEffect(record.key) { state.noteChatTitle(record.chatId, record.chatTitle) }
    val item = art[record.key] ?: remember(record) { record.toMediaItem() }
    val show = remember(record) { record.stubSeries() }
    if (show == null) {
        val removeLine: (@Composable (close: () -> Unit) -> Unit)? = onRemove?.let { remove ->
            { close -> TmMenuItem(text = { Text(LocalStrings.current.listsRemove) }, onClick = { close(); remove() }) }
        }
        val offlineHome = com.tmplayer.ui.browse.LocalOfflineHome.current
        OnHome { MediaTile(state, item, record.chatTitle, outsideChat = true, extraMenu = removeLine, needsInternet = offlineHome.needsInternet(item)) }
        return
    }
    // A show saved whole: named as the show, its episode's picture on it, opening the show's page.
    Poster(
        state = state,
        nav = null,
        index = 0,
        item = item,
        chatTitle = record.chatTitle,
        progress = null,
        art = { OnHome { OnlineArt(item, Modifier.fillMaxSize()) { RecordArt(item) } } },
        subtitle = listOfNotNull(record.chatTitle.ifBlank { null }, LocalStrings.current.seriesShowLabel).joinToString("  ·  "),
        titleText = record.title,
        markToggle = false,
        fileMenu = false,
        onOpen = { onOpenShow(show) },
        extraMenu = { close ->
            TmMenuItem(text = { Text(LocalStrings.current.detailOpenDetails) }, onClick = { close(); onOpenShow(show) })
            if (onRemove != null) {
                TmMenuItem(text = { Text(LocalStrings.current.listsRemove) }, onClick = { close(); onRemove() })
            } else if (laterLine) {
                TmMenuItem(text = { Text(LocalStrings.current.detailWatchLaterRemove) }, onClick = {
                    close()
                    com.tmplayer.platform.Background.scope.launch { val _ = runCatching { state.watched.watchLater.remove(record) } }
                })
            }
        },
    )
}

/** A new episode of a show in progress, with the New badge on its art. */
@Composable
private fun NewEpisodeCell(state: ShellState, episode: NewEpisode, titles: Map<Long, String>) {
    val item = episode.item
    val chatTitle = titles[item.chatId].orEmpty()
    Poster(
        state = state,
        nav = null,
        index = 0,
        item = item,
        chatTitle = chatTitle,
        needsInternet = com.tmplayer.ui.browse.LocalOfflineHome.current.needsInternet(item),
        progress = null,
        badge = { NewBadge(compact = false) },
        art = { OnHome { OnlineArt(item, Modifier.fillMaxSize()) { RecordArt(item) } } },
        // Telegram's facts, as on every other row: the title already names the episode, and the
        // New badge on the art says it is new.
        subtitle = telegramFacts(chatTitle, item),
        onDetails = { refocus ->
            state.openDetail(DetailRequest(item = item, chatTitle = chatTitle, outsideChat = true, onClosed = refocus))
        },
    )
}

/** A starred chat's video or show, as a 2:3 [poster] or a 16:9 card. */
@Composable
private fun ShelfCell(
    state: ShellState,
    entry: ShelfEntry,
    poster: Boolean,
    chatTitle: (Long) -> String,
    onOpenSeries: (Series) -> Unit,
) {
    when (entry) {
        is ShelfEntry.File -> OnHome {
            MediaTile(
                state, entry.item, chatTitle(entry.item.chatId), outsideChat = true, poster = poster,
                needsInternet = com.tmplayer.ui.browse.LocalOfflineHome.current.needsInternet(entry.item),
            )
        }
        is ShelfEntry.Show -> SeriesPoster(entry.series, rememberSeriesWatch(state), onOpen = { onOpenSeries(entry.series) }, poster = poster, state = state)
    }
}

/** "Film Club  ·  1080p  ·  2.1 GB": where a video came from and what the file is. */
private fun telegramFacts(chatTitle: String, item: MediaItem): String =
    listOfNotNull(
        chatTitle.ifBlank { null },
        com.tmplayer.data.QualityRead.of(item),
        item.sizeBytes.takeIf { it > 0 }?.let { MediaMapper.formatSize(it) },
    ).joinToString("  ·  ")

private fun HomeRow.isLoaded(): Boolean = isLoaded

private fun HomeRow.title(s: com.tmplayer.i18n.Messages, titles: Map<Long, String>): String = when (this) {
    is HomeRow.Chat -> homeRowTitle(if (title.isBlank()) copy(title = titles[chatId].orEmpty()) else this, s)
    else -> homeRowTitle(this, s)
}

/** How many videos a row holds, as its "See all" says it; null when it cannot tell. */
private fun HomeRow.countLabel(s: com.tmplayer.i18n.Messages): String? {
    val count = when (this) {
        is HomeRow.Continue, is HomeRow.WatchLater, is HomeRow.Listed, is HomeRow.Chat, is HomeRow.FolderVideos, is HomeRow.MyChannels, is HomeRow.Folders, is HomeRow.Unwatched, is HomeRow.Releases -> total
        is HomeRow.NewEpisodes -> episodes.size
        is HomeRow.Recent -> entries.size
    }
    if (count <= 0) return null
    return if (totalAtLeast) s.homeSeeAllCountAtLeast(count) else s.homeSeeAllCount(count)
}

/**
 * The widths of Home's cards for a page [available] wide: whole cards across, as many as fit at
 * the size picked in the header ([ShellState.posterWidth]) or larger, so a wider window shows more
 * of them rather than larger ones. With [peek] a strip also shows a slice of the next card, which
 * says the row goes on.
 */
private data class CardSizes(val card: Dp, val wide: Dp, val poster: Dp, private val available: Dp) {
    /** Cells per line of a grid of cards [width] wide. */
    fun columnsFor(width: Dp): Int = (((available + CARD_GAP) / (width + CARD_GAP)).toInt()).coerceAtLeast(1)

    companion object {
        fun of(base: Dp, available: Dp, peek: Boolean = true, landscape: Boolean = false): CardSizes {
            fun fit(size: Dp): Dp {
                if (available <= 0.dp) return size
                val slice = if (peek) PEEK else 0f
                fun widthFor(count: Int): Dp = (available - CARD_GAP * (count - if (peek) 0 else 1)) / (count + slice)
                // As many as fit at the picked size, or one more a little smaller: whichever is nearer it.
                val fits = ((available + CARD_GAP) / (size + CARD_GAP) - slice).toInt().coerceAtLeast(1)
                return listOf(fits, fits + 1).map(::widthFor).minBy { (it - size).value.let(Math::abs) }.coerceAtLeast(size * 0.75f)
            }
            // Card shape set to Landscape: a poster card is as wide as any other.
            return CardSizes(fit(base), fit(base * CONTINUE_SHARE), fit(if (landscape) base else base * POSTER_SHARE), available)
        }
    }
}

/**
 * One horizontal strip of a row, lined up with the heading. A pointer over it shows round arrows
 * at its ends, which move it most of a page; a trackpad's sideways swipe, or Shift and the wheel,
 * scroll it, while the wheel alone still scrolls the page.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Strip(side: Dp, state: LazyListState? = null, content: LazyListScope.() -> Unit) {
    val strip = state ?: com.tmplayer.ui.components.rememberAheadListState()
    // Painted over the margins where the row stands on the plain page: no layer drawn again with every change.
    // Not in the big-screen mode, where the hero's picture runs under the first row.
    val ground = Tone.background.takeUnless { BigScreen.on }
    com.tmplayer.ui.components.KeepAtStart(strip)
    val scope = rememberCoroutineScope()
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(
        Modifier
            .hoverable(hover)
            .onPointerEvent(PointerEventType.Scroll, PointerEventPass.Initial) { event ->
                val change = event.changes.firstOrNull() ?: return@onPointerEvent
                val delta = change.scrollDelta
                val sideways = when {
                    delta.x != 0f -> delta.x
                    event.keyboardModifiers.isShiftPressed -> delta.y
                    else -> 0f
                }
                if (sideways == 0f) return@onPointerEvent
                val px = wheelPixels(if (rtl) -sideways else sideways, density)
                scope.launch { strip.scrollBy(px) }
                event.changes.forEach { it.consume() }
            },
    ) {
        // Cards scrolled past the margins fade out there rather than being cut off at the sidebar,
        // and a card the keyboard moves to stays inside them.
        WithinMargins(side, side + 8.dp) {
            LazyRow(
                modifier = Modifier.edgeFade(strip, side, side + 8.dp, ground = ground).remembersRemoteItem(),
                state = strip,
                contentPadding = PaddingValues(start = side, end = side + 8.dp, top = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(CARD_GAP),
                content = content,
            )
        }
        val shown by animateFloatAsState(if (hovered) 1f else 0f, Motion.standard(Motion.Fast), label = "stripArrows")
        if (shown > 0f) {
            val page = { strip.layoutInfo.viewportSize.width * PAGE_SHARE }
            if (strip.canScrollBackward) {
                StripArrow(TmIcons.ChevronLeft, LocalStrings.current.homeRowScrollBack, Modifier.align(Alignment.CenterStart).padding(start = 8.dp), shown) {
                    scope.launch { strip.animateScrollBy(-page(), Motion.standard(Motion.Slow)) }
                }
            }
            if (strip.canScrollForward) {
                StripArrow(TmIcons.ChevronRight, LocalStrings.current.homeRowScrollOn, Modifier.align(Alignment.CenterEnd).padding(end = 8.dp), shown) {
                    scope.launch { strip.animateScrollBy(page(), Motion.standard(Motion.Slow)) }
                }
            }
        }
    }
}

/** A round arrow over a strip's end. Pointer only, so the keyboard's way through a row stays card to card. */
@Composable
private fun StripArrow(icon: ImageVector, label: String, modifier: Modifier, alpha: Float, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    com.tmplayer.ui.components.IconTip(label, modifier) {
        Box(
            Modifier
                .size(STRIP_ARROW)
                .graphicsLayer { this.alpha = alpha }
                .focusProperties { canFocus = false }
                .pressScale(interactions)
                .clip(CircleShape)
                .background(if (hovered) Tone.surfaceHigh else Tone.surfaceHigh.copy(alpha = 0.88f))
                .border(1.dp, Tone.buttonEdge, CircleShape)
                .hoverable(interactions)
                .clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = label, tint = Tone.text, modifier = Modifier.size(26.dp))
        }
    }
}

/**
 * A starred chat's row or Recently added: films and shows as 2:3 posters in one strip, every
 * other video as a 16:9 card in a strip under it, each in the row's order, so a row never mixes
 * a tall card with a short one.
 */
@Composable
private fun ShelfStrips(
    state: ShellState,
    side: Dp,
    sizes: CardSizes,
    entries: List<ShelfEntry>,
    chatTitle: (Long) -> String,
    ordered: Boolean = false,
    /** Where the two strips' scroll is kept, for a row Home watches ([com.tmplayer.ui.browse.HomeReleasesHold]). */
    strips: StripStates? = null,
    onOpenSeries: (Series) -> Unit,
) {
    val (posters, videos) = remember(entries) { entries.partition(SeriesShelf::isPoster) }
    val order = remember(entries, ordered) { orderOf(entries, ordered) }
    if (posters.isNotEmpty()) Strip(side, strips?.posters) { shelf(state, posters, sizes.poster, poster = true, chatTitle, order, onOpenSeries) }
    if (videos.isNotEmpty()) Strip(side, strips?.videos) { shelf(state, videos, sizes.card, poster = false, chatTitle, order, onOpenSeries) }
}

/** A shelf row's two strips' scroll. */
private class StripStates(val posters: LazyListState, val videos: LazyListState) {
    /** Scrolled away from its start, or on the move. */
    fun moved(): Boolean = listOf(posters, videos).any { it.isScrollInProgress || it.firstVisibleItemIndex > 0 || it.firstVisibleItemScrollOffset > 0 }
}

@Composable
private fun rememberStripStates(): StripStates {
    val posters = com.tmplayer.ui.components.rememberAheadListState()
    val videos = com.tmplayer.ui.components.rememberAheadListState()
    return remember(posters, videos) { StripStates(posters, videos) }
}

/** Says in [pointer] and [keys] whether the pointer or the keyboard is on this row; a row that leaves says no. */
@Composable
private fun Modifier.watched(key: String, pointer: MutableMap<String, Boolean>, keys: MutableMap<String, Boolean>): Modifier {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    LaunchedEffect(hovered) { pointer[key] = hovered }
    androidx.compose.runtime.DisposableEffect(key) {
        onDispose {
            pointer.remove(key)
            keys.remove(key)
        }
    }
    return hoverable(hover).onFocusChanged { keys[key] = it.hasFocus }
}

/** "New row: ..." under New releases' heading, with Hide, which puts Home back as it was. */
@Composable
private fun ReleasesNoteLine(side: Dp, onHide: () -> Unit) {
    val s = LocalStrings.current
    Row(Modifier.fillMaxWidth().padding(horizontal = side), verticalAlignment = Alignment.CenterVertically) {
        Text(s.homeRowNewReleasesNote, style = MaterialTheme.typography.bodyMedium, color = Tone.muted, modifier = Modifier.weight(1f))
        TextButton(onClick = onHide) { Text(s.commonHide) }
    }
}

private fun LazyListScope.shelf(
    state: ShellState,
    entries: List<ShelfEntry>,
    width: Dp,
    poster: Boolean,
    chatTitle: (Long) -> String,
    order: List<com.tmplayer.data.MediaItem>,
    onOpenSeries: (Series) -> Unit,
) {
    items(entries, key = { it.key }, contentType = { if (poster) "poster-${it::class.simpleName}" else it::class }) { entry ->
        // A film's first bytes asked for while the pointer rests on its card (a show opens its page).
        Box(Modifier.width(width).warmUpOnIntent((entry as? ShelfEntry.File)?.item)) { Ordered(entry, order) { ShelfCell(state, entry, poster, chatTitle, onOpenSeries) } }
    }
}

/** Home's and History's tiles may wear the show's or the film's picture (see LocalOnlineArt); a chat's grid keeps frames. */
@Composable
internal fun OnHome(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalOnlineArt provides true, content = content)
}


/** A Continue watching card, a quarter wider than a card: it carries its name on the art. */
private const val CONTINUE_SHARE = 1.25f

/** The strip at the top the window is dragged by when there is no carousel. */
private val TOP_DRAG = 56.dp

/** The name's distance from the top of the carousel: level with the window's buttons. */
private val BRAND_TOP = 14.dp

/** The mark and "TMPlayer" over the carousel's picture or the top strip; the browser's Beta word is the nav bar's, on every page. Choose chats is on Chats and in Settings, not here. */
@Composable
private fun HomeBrand(modifier: Modifier = Modifier) {
    // The big-screen mode's bar signs the window at its end already.
    if (BigScreen.on) return
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        com.tmplayer.ui.components.BrandLockup(
            size = HOME_BRAND,
            layout = com.tmplayer.ui.components.BrandLayout.Row,
            badge = false,
        )
    }
}

/**
 * The lockup's size on Home: the shared desktop token ([com.tmplayer.ui.components.BrandSize.Desktop]),
 * a step above the bars' Small and under the 40 dp it was, which was too big (HX60).
 */
internal val HOME_BRAND = com.tmplayer.ui.components.BrandSize.Desktop

/** Between two cards in a strip or a grid. */
private val CARD_GAP = 16.dp

/** How much of the next card a strip shows past its whole ones. */
private const val PEEK = 0.3f

/** How much of a strip's width one of its arrows moves it. */
private const val PAGE_SHARE = 0.8f

/** A strip's arrow buttons. */
private val STRIP_ARROW = 44.dp



/**
 * "See all" at the end of a row's heading: muted words and a chevron with no fill. Hovered, focused
 * by the keyboard or pressed, they turn the accent and grow a little, and the keyboard's focus is
 * underlined as well.
 */
@Composable
private fun SeeAllLink(label: String, description: String, onClick: () -> Unit) {
    val interactions = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val focused by interactions.collectIsFocusedAsState()
    val pressed by interactions.collectIsPressedAsState()
    val lit = hovered || focused || pressed
    val still = com.tmplayer.ui.theme.Motion.reduced
    val scale by androidx.compose.animation.core.animateFloatAsState(
        when {
            still -> 1f
            pressed -> com.tmplayer.ui.theme.Motion.PressScale
            lit -> com.tmplayer.ui.theme.Motion.FocusScale
            else -> 1f
        },
        com.tmplayer.ui.theme.Motion.standard(com.tmplayer.ui.theme.Motion.Fast),
        label = "seeAllScale",
    )
    val ink by androidx.compose.animation.animateColorAsState(
        if (lit) Tone.accent else Tone.muted,
        com.tmplayer.ui.theme.Motion.standard(com.tmplayer.ui.theme.Motion.Fast),
        label = "seeAllInk",
    )
    val underline = focused && com.tmplayer.ui.theme.FocusVisibility.visible
    com.tmplayer.ui.components.IconTip(description, Modifier.offset(x = SEE_ALL_BLEED)) {
    Row(
        Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .pressScale(interactions, Micro.PillPressScale)
            .hoverable(interactions)
            .clickable(interactionSource = interactions, indication = null, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .pointerHoverIcon(androidx.compose.ui.input.pointer.PointerIcon.Hand)
            .padding(horizontal = 4.dp, vertical = 8.dp)
            .drawBehind {
                if (!underline) return@drawBehind
                val stroke = 2.dp.toPx()
                drawRect(ink, topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - stroke), size = androidx.compose.ui.geometry.Size(size.width, stroke))
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = ink, maxLines = 1)
        Icon(TmIcons.ChevronRight, contentDescription = null, tint = ink, modifier = Modifier.size(18.dp))
    }
    }
}

/** The link's own side padding, which it hangs out past the gutter so its text ends on it. */
private val SEE_ALL_BLEED = 4.dp

/**
 * Telegram has been slow for a few seconds ([HomeViewModel.stalled]): Home shows what it has, and
 * this line says why the rest is missing, with Refresh (user, 2026-10-26: "if it is stuck, after
 * few seconds show what is there and refresh").
 */
@Composable
private fun HomeStalledLine(side: androidx.compose.ui.unit.Dp, onRefresh: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = side),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(com.tmplayer.ui.components.SlowAnswer.MESSAGE, color = Tone.muted, style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = onRefresh) { Text(com.tmplayer.ui.components.SlowAnswer.RETRY) }
    }
}

/** True while [waiting], for [HOME_LIST_WAIT_MS] at most: a wait Home allows itself, not one it sits in. */
@Composable
private fun rememberBriefWait(waiting: Boolean): Boolean {
    var over by remember { mutableStateOf(false) }
    LaunchedEffect(waiting) {
        if (!waiting) return@LaunchedEffect
        kotlinx.coroutines.delay(HOME_LIST_WAIT_MS)
        over = true
    }
    return waiting && !over
}

/** How long Home waits for the chat list to name its starred chats before drawing without them. */
private const val HOME_LIST_WAIT_MS = 3_000L
