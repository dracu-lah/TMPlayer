package com.tmplayer.ui.browse

import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import com.tmplayer.data.logFailure
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.ui.components.TouchPullRefresh
import com.tmplayer.data.KidsLock
import com.tmplayer.data.WorkStatus
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Account
import com.tmplayer.data.ChatGate
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ResultGroup
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.SearchChatType
import com.tmplayer.data.SearchFilters
import com.tmplayer.data.SearchQuality
import com.tmplayer.data.SearchSort
import com.tmplayer.data.Series
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.WatchLaterRecord
import com.tmplayer.ui.components.rememberVoiceSearch
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.rememberReducedMotion
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * The phone's browser: [TouchBrowseShell] with the page for [tab], changing pages with a short
 * cross-fade and a nudge in the direction of travel, and the search page ([PhoneSearchScreen])
 * that the bar's magnifier opens. Home and Chats are one pager ([HomeChatsPager]): a sideways
 * swipe goes from one to the other, with the bar's highlight following it.
 *
 * The search's text, its filters, its order and its scroll position are kept across a rotation
 * and across the process being stopped behind another app: the text and the list by the saved
 * state, the filters written down beside them and handed back to the model.
 */
@Composable
internal fun PhoneBrowse(
    tab: BrowseSection,
    account: Account?,
    pane: @Composable (BrowseSection) -> Unit,
    /**
     * What pulling a page down does: refresh Home, or the chat list; null for a page with
     * nothing to fetch again. The same refresh is the account menu's Refresh row, F5 and Ctrl+R, and
     * the screen reader's "Refresh" action (WP-40); a lone floating button would read like a mistake.
     */
    refreshOf: (BrowseSection) -> (() -> Unit)? = { null },
    /** Whether that refresh is still fetching, so the spinner stays until it is done. */
    refreshingOf: (BrowseSection) -> Boolean = { false },
    /** What the page's asked refresh is doing, for the status line under the title ([AskedRefresh]). */
    refreshStatusOf: (BrowseSection) -> WorkStatus = { WorkStatus.Idle },
    countOf: (BrowseSection) -> Int,
    actions: (@Composable RowScope.() -> Unit)?,
    sections: List<BrowseSection>,
    /** The active filter chip on the Chats page, carried into search when opened from its top bar (T2.4). */
    chatFilter: ChatFilter = ChatFilter.All,
    /** The folder chip chosen there, carried the same way. */
    chatFolder: Int? = null,
    favourites: Set<Long>,
    downloadCount: Int,
    updateVersion: String?,
    onPickTab: (BrowseSection) -> Unit,
    onHistory: (HistoryTab) -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenSettings: () -> Unit,
    onUpdate: () -> Unit,
    search: GlobalSearchViewModel,
    chats: List<ChatSummary>,
    continueWatching: List<ResumeRecord>,
    watchLater: List<WatchLaterRecord>,
    homeArt: Map<String, MediaItem>,
    watch: SeriesWatch,
    onOpenChat: (ChatSummary) -> Unit,
    onOpenMedia: (MediaItem, String) -> Unit,
    onPlayMedia: (MediaItem, String) -> Unit,
    onResume: (ResumeRecord) -> Unit,
    onMessage: (String) -> Unit,
    /** Download season on a show opened from Search; null where downloads are handled elsewhere. */
    onDownloadSeason: ((SeasonDownloadRequest) -> Unit)?,
    /** Home's own menus, for a card held on the idle search page. */
    onHoldMedia: (MediaItem, String) -> Unit = { _, _ -> },
    onHoldShow: (Series, String) -> Unit = { _, _ -> },
) {
    val s = LocalStrings.current
    val context = LocalContext.current
    val settings = remember(context) { SettingsStore(context) }
    val scope = rememberCoroutineScope()
    val reduced = rememberReducedMotion() || Motion.reduced

    // Read only inside the search page's own lambda and in effects, so a letter typed or a page of
    // results redraws the search page, not the whole browser behind it.
    val searchState by search.state.collectAsState()
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var searchText by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var savedFilters by rememberSaveable { mutableStateOf("") }
    val searchList = rememberLazyListState()
    // Which Chats page the bar goes back to; its chip and folder are [ChatPageVisit]'s.
    var lastChats by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(tab) { if (tab.onChatsPage) lastChats = BrowseSection.encode(tab) }
    // The search starts fresh after the app was away for more than two minutes, and when this state
    // was restored into a new process ([SearchLifetime]); a rotation or a quick switch keeps it.
    // The filters stay: they are this device's (SRCH), with a Clear filters chip while one is on.
    SearchFreshness {
        searchOpen = false
        searchText = TextFieldValue()
        savedFilters = ""
        search.setChatsFirst(false)
        search.setSort(SearchSort.BestMatch)
        search.type("")
    }
    // Opened from a folder's page: the search keeps to that folder.
    LaunchedEffect(searchOpen) { if (searchOpen) FolderSearchAsk.take()?.let(search::setFolder) }
    // The filters this device kept, put back once, and kept again as they change.
    LaunchedEffect(search) {
        val kept = runCatchingCancellable { settings.searchFilters.first() }.getOrNull()
        if (kept != null && (search.state.value.filters.isDefault || search.state.value.chatsFirst)) search.restoreFilters(kept)
        search.onFiltersChanged = { chosen -> scope.launch { val _ = runCatchingCancellable { settings.setSearchFilters(chosen) }.logFailure("PhoneBrowse", "settings.setSearchFilters") } }
    }

    // Back after the process was stopped: the model is new, the saved filters are not.
    LaunchedEffect(Unit) {
        decodeFilters(savedFilters)?.let { saved ->
            if (searchState.filters.isDefault) search.restoreFilters(saved.persisted)
            if (searchState.sort == SearchSort.BestMatch) search.setSort(saved.sort)
            if (saved.chatsFirst) search.setChatsFirst(true, saved.scopedChatType)
        }
    }
    LaunchedEffect(Unit) {
        snapshotFlow {
            SavedSearchFilters(
                persisted = search.persistedFilters,
                sort = searchState.sort,
                chatsFirst = searchState.chatsFirst,
                scopedChatType = searchState.filters.chatType.takeIf { searchState.chatsFirst },
            )
        }.collect { saved -> savedFilters = encodeFilters(saved) }
    }
    LaunchedEffect(Unit) { snapshotFlow { searchText.text }.collect { search.type(it) } }
    // "Search all chats" from a chat whose listing matched nothing: the search page, on those words.
    val asked by SearchRequest.pending.collectAsState()
    LaunchedEffect(asked) {
        val text = SearchRequest.take() ?: return@LaunchedEffect
        com.tmplayer.data.ChatsUnlock.lock()
        search.setChatsFirst(false)
        searchText = TextFieldValue(text, TextRange(text.length))
        search.submit(text)
        searchOpen = true
    }

    // What the local half of the search matches besides the chat listings already seen.
    val downloads by remember(settings) { settings.downloadHistory }.collectAsState(initial = emptyList())
    LaunchedEffect(continueWatching, watchLater, downloads) {
        search.alsoKnown = (continueWatching + downloads).map { it.toMediaItem() } + watchLater.map { it.toMediaItem() }
    }
    // Which groups the search by topic name may ask, in the chat list's order (U14).
    LaunchedEffect(chats) { search.chatList = chats }
    val topicMemory = remember(settings) { settings.topicMemory() }
    val recent by remember(settings) { settings.recentSearches }.collectAsState(initial = emptyList())
    val allowed by ChatGate.allowed.collectAsState()
    val keepsSearches by remember(settings) { settings.rememberSearches }.collectAsState(initial = true)
    // The suggestions as you type read the recent searches too, never under the kids lock.
    LaunchedEffect(recent, allowed, keepsSearches) {
        search.recentSearches = if (allowed != null || !keepsSearches) emptyList() else recent
    }

    var searchSeries by remember { mutableStateOf<Pair<Series, String>?>(null) }
    val titleOf: (Long) -> String = { id -> searchState.chats[id]?.title ?: chats.firstOrNull { it.id == id }?.title.orEmpty() }
    val openGroup: (ResultGroup) -> Unit = { group ->
        scope.launch {
            // Deleted, or its chat left, since the search: say so, and the card goes. Answered at
            // once with the Starting pill, and given up on after two seconds (the page opens).
            search.openResult(group, group.lead, com.tmplayer.data.GlobalSearch.titleOf(group), onGone = { onMessage(s.searchNoLongerThere) }) { group, _ ->
                search.remember()
                val series = if (group.isShow) {
                    SeriesShelf.arrange(group.copies).firstNotNullOfOrNull { (it as? ShelfEntry.Show)?.series }
                } else {
                    null
                }
                if (series != null) {
                    searchSeries = series to titleOf(group.lead.chatId)
                } else {
                    onOpenMedia(group.asItem(), titleOf(group.lead.chatId))
                }
            }
        }
    }
    // Resume on a result with progress: the same still-there check and Starting pill as a tap,
    // then the shell's own play (which carries on from the saved point).
    val playCopy: (ResultGroup, MediaItem) -> Unit = { group, copy ->
        scope.launch {
            search.openResult(group, copy, com.tmplayer.data.GlobalSearch.titleOf(group), onGone = { onMessage(s.searchNoLongerThere) }) { _, copy ->
                search.remember()
                onPlayMedia(copy, titleOf(copy.chatId))
            }
        }
    }
    val voice = rememberVoiceSearch(s.browseVoicePromptChat) { heard ->
        searchText = TextFieldValue(heard, TextRange(heard.length))
        search.submit(heard)
    }

    // The Chats half of the Home and Chats pager: the page itself, or the one it was left on.
    val chatsSection = if (tab.onChatsPage) tab else chatsPageOf(lastChats)
    // The pager while it is on screen, for the bar's highlight to follow a swipe.
    val pagerRef = remember { mutableStateOf<PagerState?>(null) }
    val chatsOpen = LocalChatsAccess.current.open
    val barPosition: (() -> Float)? = if (swipePage(tab) != null) {
        remember(pagerRef, swipePage(tab)) {
            {
                val pager = pagerRef.value
                if (pager == null) (swipePage(tab) ?: 0).toFloat() else pager.currentPage + pager.currentPageOffsetFraction
            }
        }
    } else {
        null
    }

    // A show held in the results, or the one ticked video's dots.
    var resultMenu by remember { mutableStateOf<com.tmplayer.data.ResultGroup?>(null) }
    // The chats page's Unread and Archived chips narrow its search's videos, as on TV and desktop.
    LaunchedEffect(searchState.chip, chats) { search.setOnlyChats(searchState.chip?.let { com.tmplayer.ui.browse.chipChatsOf(it, chats) }) }
    val openSearch = {
        // The Search page ends a visit to Chats; the Chats page's own search is part of it.
        com.tmplayer.data.ChatsUnlock.lock()
        // Back with the last query, all of it selected, so typing replaces it and the arrow keeps it.
        // Global search from the bar clears any Chats-page scope.
        search.setChatsFirst(false)
        searchText = searchText.copy(selection = TextRange(0, searchText.text.length))
        searchOpen = true
    }
    val currentChatFilter by rememberUpdatedState(chatFilter)
    val currentChatFolder by rememberUpdatedState(chatFolder)
    val openChatsSearch = {
        search.setChatsFirst(true, searchChatTypeOf(currentChatFilter), currentChatFilter)
        currentChatFolder?.let(search::setFolder)
        searchText = searchText.copy(selection = TextRange(0, searchText.text.length))
        searchOpen = true
    }
    TouchBrowseShell(
        // The bar's own, for when no host above draws one (the screenshot fixture); in the app the
        // host's bar is the one on screen, with the same destinations.
        nav = TouchNav(
            account = account,
            favoriteCount = favourites.size,
            downloadCount = downloadCount,
            updateVersion = updateVersion,
            onHome = { onPickTab(BrowseSection.of(BrowseTab.Home)) },
            onChats = { onPickTab(chatsPageOf(lastChats)) },
            onSearch = openSearch,
            onSettings = onOpenSettings,
            onFavourites = { onPickTab(BrowseSection.of(BrowseTab.Favorites)) },
            onDownloads = onOpenDownloads,
            onHistory = onHistory,
            onUpdate = onUpdate,
        ),
        selected = tab,
        searchOpen = searchOpen,
        onOpenSearch = openSearch,
        onCloseSearch = { searchOpen = false; search.setFolder(null) },
        searchScreen = { field ->
            resultMenu?.let { held ->
                // As the list has it now: a video looked up since the hold has its file.
                val group = searchState.shown.firstOrNull { it.key == held.key } ?: held
                ResultMenu(
                    group = group,
                    watch = watch,
                    titleOf = { id -> searchState.chats[id]?.title ?: chats.firstOrNull { it.id == id }?.title.orEmpty() },
                    onPlay = { playCopy(group, it) },
                    onDetails = { openGroup(group) },
                    onOpenShow = { openGroup(group) },
                    onMessage = onMessage,
                    onDismiss = { resultMenu = null },
                )
            }
            PhoneSearchScreen(
                onResultMenu = { resultMenu = it; search.resolveCard(it) },
                state = searchState,
                text = searchText,
                onText = { searchText = it },
                onSubmit = { search.submit(searchText.text) },
                onClose = { searchOpen = false; search.setFolder(null) },
                fieldModifier = field,
                // The kids lock on the idle page too: its chats, starred chats and Continue watching
                // only from the chats a child may open, whatever the lists above hand in.
                chats = chats.filter { KidsLock.allows(allowed, it.id) },
                favourites = favourites,
                // A child's profile keeps no trail of what was looked for.
                recentSearches = if (allowed != null || !keepsSearches) emptyList() else recent,
                continueWatching = continueWatching.filter { KidsLock.allows(allowed, it.chatId) },
                continueArt = { record -> homeArt[SettingsStore.progressKey(record.chatId, record.messageId)] ?: record.toMediaItem() },
                progress = { item -> watch.point(item)?.fraction },
                onOpenChat = { chat -> search.remember(); onOpenChat(chat) },
                onOpenTopic = { hit ->
                    chats.firstOrNull { it.id == hit.chatId }?.let { chat ->
                        scope.launch {
                            openOnTopic(topicMemory, hit.chatId, hit.topic.id)
                            search.remember()
                            onOpenChat(chat)
                        }
                    }
                },
                onRetryTopics = search::retryTopics,
                onOpenGroup = openGroup,
                onPlayCopy = playCopy,
                seen = watch.seen,
                onPlayVideo = { onPlayMedia(it, titleOf(it.chatId)) },
                onResume = onResume,
                onHoldVideo = { onHoldMedia(it, titleOf(it.chatId)) },
                onHoldShow = { group ->
                    SeriesShelf.arrange(group.copies).firstNotNullOfOrNull { (it as? ShelfEntry.Show)?.series }
                        ?.let { onHoldShow(it, titleOf(group.lead.chatId)) }
                },
                onFilters = search::setFilters,
                onSort = search::setSort,
                onLoadMore = search::loadMore,
                onRetryMore = search::retryMore,
                onRetry = search::retry,
                onSearchOthers = search::searchOtherChats,
                onFolder = search::setFolder,
                onClearChip = search::clearChip,
                onSearchFolderRest = search::searchFolderRest,
                onWhereToWatch = search::openWhereToWatch,
                onCloseWhereToWatch = search::closeWhereToWatch,
                onRetryTitles = search::retryTitles,
                onRemoveRecent = { entry -> scope.launch { settings.removeRecentSearch(entry) } },
                onClearRecent = {
                    val before = recent
                    scope.launch { settings.clearRecentSearches() }
                    before
                },
                onRestoreRecent = { before -> scope.launch { settings.restoreRecentSearches(before) } },
                onVoice = voice,
                listState = searchList,
            )
        },
        actions = actions,
        barPosition = barPosition,
        // The account menu's Refresh row: what pulling this page down does (Home, the chat list).
        refresh = refreshOf(tab),
    ) {
        val order = remember(sections) { navGroups(sections).flatMap { it.entries }.filterIsInstance<NavEntry.Section>().map { it.section } }
        val shownMotion = com.tmplayer.ui.theme.rememberMotion()
        val moves = shownMotion == com.tmplayer.data.Effects.Full
        // Each page keeps its scroll while another is up: Home after History, opened by a row's See all.
        val kept = rememberSaveableStateHolder()
        AnimatedContent(
            targetState = tab,
            // Home and Chats are one pager, swiped between; leaving it for another page goes sideways too.
            contentKey = { if (swipePage(it) != null) SWIPE_PAGES else it.navSection },
            transitionSpec = {
                val from = order.indexOf(initialState.navSection)
                val to = order.indexOf(targetState.navSection)
                if (reduced || !moves) {
                    val role = Motion.Role.FadeLarge
                    fadeIn(Motion.enter(role, shownMotion)) togetherWith fadeOut(Motion.leave(role, shownMotion))
                } else {
                    // Beside: the whole width, one page leaving as the other comes, on the bar's spring.
                    val way = if (to >= from) 1 else -1
                    slideInHorizontally(Motion.highlight(shownMotion)) { width -> way * width } togetherWith
                        slideOutHorizontally(Motion.highlight(shownMotion)) { width -> -way * width }
                }
            },
            label = "phonePage",
        ) { page ->
            val frame: @Composable (BrowseSection) -> Unit = { section ->
                kept.SaveableStateProvider(BrowseSection.encode(section)) {
                    PhonePageFrame(
                        section = section,
                        count = if (section.onChatsPage) 0 else countOf(section),
                        refresh = refreshOf(section),
                        refreshing = refreshingOf(section),
                        refreshStatus = refreshStatusOf(section),
                        onSearch = if (section.onChatsPage) openChatsSearch else null,
                        pane = pane,
                    )
                }
            }
            if (swipePage(page) != null) {
                val slides = !reduced && moves
                HomeChatsPager(
                    entered = { !slides || wayInEnded() },
                    tab = tab,
                    chats = chatsSection,
                    chatsOpen = chatsOpen,
                    onSettle = { section -> if (section != tab) onPickTab(section) },
                    onState = { pagerRef.value = it },
                    page = frame,
                )
            } else {
                frame(page)
            }
        }
    }

    searchSeries?.let { (series, chatTitle) ->
        SeriesOpened(
            series = series,
            watch = watch,
            onPlay = { onPlayMedia(it, chatTitle) },
            onDismiss = { searchSeries = null },
            onDownload = onDownloadSeason,
            chatTitle = chatTitle,
            onOpenChat = chats.firstOrNull { it.id == series.cover.chatId }?.let { chat -> { searchSeries = null; search.remember(); onOpenChat(chat) } },
        )
    }
}

private data class SavedSearchFilters(
    val persisted: SearchFilters,
    val sort: SearchSort,
    val chatsFirst: Boolean,
    val scopedChatType: SearchChatType?,
)

/** The search's persisted filters, order and temporary Chats-page scope, written down for the saved state. */
private fun encodeFilters(saved: SavedSearchFilters): String = listOf(
    saved.persisted.chatType.name,
    saved.persisted.quality.name,
    saved.persisted.hideSmall,
    saved.persisted.includeArchived,
    saved.sort.name,
    saved.chatsFirst,
    saved.scopedChatType?.name.orEmpty(),
).joinToString(",")

private fun decodeFilters(raw: String): SavedSearchFilters? {
    val parts = raw.split(',')
    if (parts.size !in 5..7) return null
    return runCatching {
        val chatType = SearchChatType.valueOf(parts.getOrNull(0).orEmpty())
        val chatsFirst = parts.getOrNull(5)?.toBoolean() == true
        val scoped = parts.getOrNull(6)?.takeIf { it.isNotEmpty() }?.let(SearchChatType::valueOf)
        SavedSearchFilters(
            persisted = SearchFilters(
                chatType = chatType,
                quality = SearchQuality.valueOf(parts.getOrNull(1).orEmpty()),
                hideSmall = parts.getOrNull(2)?.toBoolean() == true,
                includeArchived = parts.getOrNull(3)?.toBoolean() != false,
            ),
            sort = SearchSort.valueOf(parts.getOrNull(4).orEmpty()),
            chatsFirst = chatsFirst,
            scopedChatType = if (chatsFirst) scoped ?: chatType else null,
        )
    }.getOrNull()
}

/**
 * Which page of the Home and Chats pager [section] is: 0 for Home, 1 for Chats or a folder, null for
 * neither. With the Chats page not [chatsOpen] there is no page 1.
 */
internal fun swipePage(section: BrowseSection, chatsOpen: Boolean = true): Int? = when {
    section.isHome -> HOME_PAGE
    section.onChatsPage && chatsOpen -> CHATS_PAGE
    else -> null
}

/** What page [page] of the pager shows: Home, or [chats], the Chats page. */
internal fun swipeSection(page: Int, chats: BrowseSection): BrowseSection =
    if (page == CHATS_PAGE) chats else BrowseSection.of(BrowseTab.Home)

/**
 * The Chats page to come back to: always Chats (a folder page an older build saved decodes to it,
 * since folders filter Add chats now, HX29).
 */
internal fun chatsPageOf(lastChats: String): BrowseSection =
    BrowseSection.decode(lastChats)?.takeIf { it.isChats } ?: BrowseSection.of(BrowseTab.Chats)

/** The pager between pages. */
private const val MOVING = -1

/**
 * Home and Chats side by side: a swipe from Home towards the end goes to Chats, and back the other
 * way. Settings is not a page of it: it opens from the picture's popover as a screen of its own,
 * so no swipe leads into it or out of it. A row that scrolls sideways inside a page (a Home shelf,
 * the chips) takes the swipe first; the page turns only once it can go no further, or when the
 * swipe starts outside it. Both pages stay composed, so each keeps its scroll.
 *
 * The bar's buttons turn the pager too ([tab] changing); a swipe that settles on the other page
 * makes it the browser's tab ([onSettle]). [onState] hands the pager up for the bar's highlight
 * to follow the swipe. [entered] is false while the pager's own way in still runs.
 */
@Composable
internal fun HomeChatsPager(
    tab: BrowseSection,
    chats: BrowseSection,
    chatsOpen: Boolean,
    onSettle: (BrowseSection) -> Unit,
    onState: (PagerState?) -> Unit,
    entered: () -> Boolean = { true },
    page: @Composable (BrowseSection) -> Unit,
) {
    val reduced = rememberReducedMotion() || Motion.reduced
    val shownMotion = com.tmplayer.ui.theme.rememberMotion()
    // Not saved: the tab says which page. A kept page came back after Downloads with the bar already
    // on another tab, and the Chats page, taken for the one on screen, held the pager there.
    val pages by rememberUpdatedState(if (chatsOpen) SWIPE_PAGE_COUNT else 1)
    val pager = remember { PagerState(currentPage = swipePage(tab) ?: HOME_PAGE) { pages } }
    DisposableEffect(pager) {
        onState(pager)
        onDispose { onState(null) }
    }
    val target = swipePage(tab)
    // True while the pager is on its way where the tab says, or the tab is not one of its pages.
    var turning by remember { mutableStateOf(false) }
    LaunchedEffect(target) {
        turning = target == null || target != pager.currentPage || pager.currentPageOffsetFraction != 0f
        if (target == null || !turning) return@LaunchedEffect
        try {
            // The page and the bar's pill go on one spring ([Motion.highlight]).
            if (reduced || shownMotion != com.tmplayer.data.Effects.Full) pager.scrollToPage(target) else pager.animateScrollToPage(target, animationSpec = Motion.highlight(shownMotion))
        } finally {
            // A finger taking the pager ends the turn; another tab starting the next one does not.
            if (isActive) turning = false
        }
    }
    // The page beside the one on screen is composed once the way in has ended, a frame later when
    // there is none: coming back from Settings or a chat the browser is built again, and building
    // Home and Chats at once, or one of them during the slide, stopped the motion. A swipe towards
    // it before then builds it at once.
    var beside by remember { mutableIntStateOf(0) }
    val wayIn by rememberUpdatedState(entered)
    LaunchedEffect(Unit) {
        withFrameNanos { }
        snapshotFlow { wayIn() || pager.isScrollInProgress }.first { it }
        beside = 1
    }
    val currentChats by rememberUpdatedState(chats)
    val settle by rememberUpdatedState(onSettle)
    LaunchedEffect(pager) {
        // Where it comes to rest, not the page it starts on, which is the tab already. A turn cut
        // short by the next tab rests nowhere: read then, it put the bar back on the page left.
        snapshotFlow { if (turning || pager.isScrollInProgress) MOVING else pager.currentPage }
            .drop(1)
            .collect { page -> if (page != MOVING) settle(swipeSection(page, currentChats)) }
    }
    HorizontalPager(
        state = pager,
        beyondViewportPageCount = beside,
        key = { it },
        modifier = Modifier.fillMaxSize(),
    ) { index ->
        // Only the page on screen may scroll something into view: the Chats page beside Home
        // bringing its chosen chip into view would turn the pager to it on launch.
        // Nor a page being scrolled away from: it would pull the pager back.
        val onScreen by remember(index) { derivedStateOf { pager.settledPage == index && pager.targetPage == index } }
        CompositionLocalProvider(LocalPageOnScreen provides onScreen) {
            page(swipeSection(index, chats))
        }
    }
}

/** Whether an [AnimatedContent] page has finished coming in. */
internal fun androidx.compose.animation.AnimatedContentScope.wayInEnded(): Boolean =
    transition.currentState == androidx.compose.animation.EnterExitState.Visible &&
        transition.targetState == androidx.compose.animation.EnterExitState.Visible

/**
 * Whether the page this is composed in is the one on screen. False for a page of the Home and
 * Chats pager kept composed beside the one showing, where a request to bring something into view
 * would scroll the pager itself.
 */
internal val LocalPageOnScreen = androidx.compose.runtime.compositionLocalOf { true }

/**
 * One page of the phone's browser under its title. Home, Favourites and History keep the title
 * that slides away with the list and back on the first pull down, with the count under it.
 * The Chats page has its name pinned, from the start as Settings has it: it and the chips under it stay put
 * while the chat list scrolls beneath them.
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun PhonePageFrame(
    section: BrowseSection,
    count: Int,
    refresh: (() -> Unit)?,
    /** Whether [refresh] is still fetching. */
    refreshing: Boolean = false,
    /** What the asked refresh is doing: the line's words ("Updating…", "Up to date", Telegram's wait). */
    refreshStatus: WorkStatus = WorkStatus.Idle,
    /** Opens search scoped to chats from the pinned Chats top bar (T2.4); null elsewhere. */
    onSearch: (() -> Unit)? = null,
    pane: @Composable (BrowseSection) -> Unit,
) {
    val s = LocalStrings.current
    val pinned = section.onChatsPage
    val scrollBehavior = if (pinned) TopAppBarDefaults.pinnedScrollBehavior() else TopAppBarDefaults.enterAlwaysScrollBehavior()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val titleStyle = MaterialTheme.typography.titleLarge
    val pillStyle = MaterialTheme.typography.labelLarge
    val windowWidthPx = LocalWindowInfo.current.containerSize.width
    var measuredWidthPx by remember { mutableIntStateOf(0) }
    val widthPx = if (measuredWidthPx > 0) measuredWidthPx else windowWidthPx
    val maxWidth = with(density) { widthPx.toDp() }
    val chooseChatsLabelled = remember(maxWidth, density, s.browseTabChats, s.pickerChooseChats, titleStyle, pillStyle, onSearch != null) {
        if (!pinned || density.fontScale > 1.15f) {
            false
        } else {
            val titleDp = with(density) { measurer.measure(s.browseTabChats, style = titleStyle, maxLines = 1).size.width.toDp() }
            val pillTextDp = with(density) { measurer.measure(s.pickerChooseChats, style = pillStyle, maxLines = 1).size.width.toDp() }
            val searchRoom = if (onSearch != null) 48.dp else 0.dp
            maxWidth >= titleDp + searchRoom + pillTextDp + ACCOUNT_ROOM + 92.dp
        }
    }
    Scaffold(
        // Home has no top bar to collapse: the behaviour's limit is never measured there, so it
        // would take every drag for itself and the page would not scroll.
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { if (it.width > 0 && it.width != measuredWidthPx) measuredWidthPx = it.width }
            .then(if (pinned || section.isHome) Modifier else Modifier.nestedScroll(scrollBehavior.nestedScrollConnection))
            // TalkBack and Switch Access have no pull: the page offers Refresh as an action of its own (WP-40).
            .then(
                if (refresh == null) {
                    Modifier
                } else {
                    Modifier.semantics {
                        customActions = listOf(CustomAccessibilityAction(s.commonRefresh) { refresh(); true })
                    }
                },
            ),
        topBar = {
            if (section.isHome) {
                // No title: Home's featured carousel is the top of the page.
            } else if (pinned) {
                // From the start, in the same bar and type as Settings' title.
                // Search before Choose chats, then the account picture's room at the end.
                TopAppBar(
                    title = { Text(s.browseTabChats, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    actions = {
                        if (onSearch != null) {
                            com.tmplayer.ui.components.IconTip(s.commonSearch) {
                                com.tmplayer.ui.components.PressIconButton(
                                    onClick = onSearch,
                                    modifier = Modifier.size(48.dp).testTag(CHATS_SEARCH_TAG),
                                ) {
                                    androidx.compose.material3.Icon(
                                        com.tmplayer.ui.icons.TmIcons.Search,
                                        contentDescription = s.commonSearch,
                                        tint = Tone.text,
                                    )
                                }
                            }
                        }
                        // The demo has no Telegram contacts to add (CP35).
                        if (!com.tmplayer.data.DataSandbox.active) com.tmplayer.ui.components.ChooseChatsButton(labelled = chooseChatsLabelled)
                        // The account's picture is the shell's, over this corner: its room, so nothing sits under it.
                        androidx.compose.foundation.layout.Spacer(Modifier.width(ACCOUNT_ROOM))
                    },
                )
            } else {
                TopAppBar(
                    scrollBehavior = scrollBehavior,
                    title = { Text(section.heading, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    actions = { androidx.compose.foundation.layout.Spacer(Modifier.width(ACCOUNT_ROOM)) },
                )
            }
        },
    ) { padding ->
        // Home runs up under the status bar, and is told how far (LocalUnderStatusBar). Every page
        // runs down under the floating bar and the navigation bar to the window's foot, as
        // Telegram's lists do; its lists end clear of both (BrowseScreen's insets).
        val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
        val framePadding = PaddingValues(
            start = padding.calculateStartPadding(direction),
            top = if (section.isHome) 0.dp else padding.calculateTopPadding(),
            end = padding.calculateEndPadding(direction),
        )
        // Never less than the status bar's own height, whatever the Scaffold reports for a frame (an
        // inset a closing sheet or dialog left unread, or one an ancestor consumed): the name and the
        // carousel's top must not be drawn under the clock and the system icons.
        val statusBar = with(androidx.compose.ui.platform.LocalDensity.current) {
            androidx.compose.foundation.layout.WindowInsets.statusBarsIgnoringVisibility.getTop(this).toDp()
        }
        val under = if (section.isHome) maxOf(padding.calculateTopPadding(), statusBar) else 0.dp
        // The page's count under the title, where a phone's app bar puts a subtitle.
        androidx.compose.runtime.CompositionLocalProvider(LocalUnderStatusBar provides under) {
        Box(Modifier.fillMaxSize().padding(framePadding)) {
        Column(Modifier.fillMaxSize()) {
            if (count > 0) {
                Text(
                    countLabel(section, count),
                    style = MaterialTheme.typography.bodySmall,
                    color = Tone.muted,
                    modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp),
                )
            }
            if (refresh == null) {
                pane(section)
            } else {
                // TDLib answers through the list's own flow, so the spinner is a short
                // acknowledgement rather than a wait on the fetch itself.
                var pulling by remember { mutableStateOf(false) }
                // Home says when its rows are back ([refreshingOf]): the spinner stays until then,
                // or for the short acknowledgement at least, and at most [PULL_HOLD_MS].
                val busy by androidx.compose.runtime.rememberUpdatedState(refreshing)
                LaunchedEffect(pulling) {
                    if (pulling) {
                        kotlinx.coroutines.delay(PULL_ACK_MS)
                        kotlinx.coroutines.withTimeoutOrNull(PULL_HOLD_MS) {
                            androidx.compose.runtime.snapshotFlow { busy }.first { done -> !done }
                        }
                        pulling = false
                    }
                }
                val pull = rememberPullToRefreshState()
                TouchPullRefresh(
                    isRefreshing = pulling,
                    onRefresh = { pulling = true; refresh() },
                    modifier = Modifier.fillMaxSize(),
                    state = pull,
                    // On Home the spinner comes down below the status bar, not under it.
                    indicator = {
                        PullToRefreshDefaults.Indicator(
                            state = pull,
                            isRefreshing = pulling,
                            modifier = Modifier.align(androidx.compose.ui.Alignment.TopCenter).padding(top = under),
                        )
                    },
                ) { pane(section) }
            }
        }
        // The asked refresh's line floats over the page's top, so it never pushes a row; its own
        // container keeps it legible over Home's carousel (WP-40, LS-02). On Home it stands below the
        // row that holds the name and the account's picture, centred, so it never meets either; on a
        // page with a title bar the page already starts under it. Kept composed while Idle so the
        // "Up to date" badge can fade out (it draws nothing then).
        if (refresh != null) {
            val retry = androidx.compose.runtime.rememberUpdatedState(refresh)
            Box(
                Modifier
                    .align(androidx.compose.ui.Alignment.TopCenter)
                    .padding(top = refreshLineTop(under), start = 16.dp, end = 16.dp)
                    .testTag(REFRESH_LINE_TAG),
            ) {
                com.tmplayer.ui.components.AskedRefreshLine(
                    status = refreshStatus,
                    onRetry = { retry.value() },
                    sendLogs = { com.tmplayer.ui.settings.SendLogsButton() },
                )
            }
        }
        }
        }
    }
}

/** The test tag of the Chats top bar's search button. */
internal const val CHATS_SEARCH_TAG = "chats-top-search"

/**
 * How far the asked refresh's line stands from the top of the page's frame: on Home ([under] is the
 * status bar) below the header row of the name and the account's picture ([HOME_HEADER_ROW]) and a
 * gap; on a page with a title bar, a gap under that bar.
 */
internal fun refreshLineTop(under: androidx.compose.ui.unit.Dp): androidx.compose.ui.unit.Dp =
    if (under > 0.dp) under + HOME_HEADER_ROW + 8.dp else 8.dp

/** The top row of a phone's Home under the status bar: the account's picture (8 dp, its 48 dp target) and the name. */
internal val HOME_HEADER_ROW = 56.dp

/** The test tag of the box that holds the asked refresh's line over a page. */
internal const val REFRESH_LINE_TAG = "refresh-line"

/**
 * How far a page without a title (Home on a phone, whose featured carousel is its top) runs up
 * under the status bar: the bar's height there, zero on every other page.
 */
internal val LocalUnderStatusBar = androidx.compose.runtime.compositionLocalOf { 0.dp }

private const val HOME_PAGE = 0
private const val CHATS_PAGE = 1
private const val SWIPE_PAGE_COUNT = 2

/** The content key of the Home and Chats pager, which a swipe between them does not change. */
private const val SWIPE_PAGES = "home-chats"

/** How long the pull's spinner stays after a pull, as the acknowledgement of it. */
private const val PULL_ACK_MS = 900L

/** The longest the spinner waits on a refresh that says it is still fetching. */
private const val PULL_HOLD_MS = 8_000L

/** The room the shell's account picture takes at the top end of a page's title bar (its 48 dp target and the margin round it). */
internal val ACCOUNT_ROOM = 60.dp
