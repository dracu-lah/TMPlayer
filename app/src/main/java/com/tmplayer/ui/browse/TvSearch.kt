package com.tmplayer.ui.browse

import com.tmplayer.ui.components.focusLineInside
import com.tmplayer.ui.components.lookalikeRing
import com.tmplayer.ui.components.movesList
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.foundation.focusGroup
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.data.AllChatsSearch
import com.tmplayer.data.ChatBrief
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.GlobalSearch
import com.tmplayer.data.KidsLock
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ResultGroup
import com.tmplayer.data.SearchChatType
import com.tmplayer.data.SearchFilters
import com.tmplayer.data.SearchKind
import com.tmplayer.data.SearchQuality
import com.tmplayer.data.SearchSort
import com.tmplayer.data.logFailure
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.ui.components.Micro
import com.tmplayer.ui.components.SlowAnswerNotice
import com.tmplayer.ui.components.StepList
import com.tmplayer.ui.components.TvKeyboard
import com.tmplayer.ui.components.TvSearchField
import com.tmplayer.ui.components.WithinMargins
import com.tmplayer.ui.components.bottomFade
import com.tmplayer.ui.components.dropStaleArrowRepeats
import com.tmplayer.ui.components.edgeFade
import com.tmplayer.ui.components.glideJumps
import com.tmplayer.ui.components.holdKeys
import com.tmplayer.ui.components.holdable
import com.tmplayer.ui.components.keepTopInSight
import com.tmplayer.ui.components.pageKeys
import com.tmplayer.ui.components.pageTile
import com.tmplayer.ui.components.pressScale
import com.tmplayer.ui.components.softVerticalEdges
import com.tmplayer.ui.components.rememberVoiceSearch
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.Tv
import com.tmplayer.ui.theme.focusScale
import com.tmplayer.ui.theme.focusStrokeWidth
import com.tmplayer.ui.theme.rememberFocusScale
import com.tmplayer.ui.theme.rememberReducedMotion
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The television's search across every chat (CP73), the page the rail's Search opens and the
 * remote's search key goes to.
 *
 * Laid out for a remote: the microphone first and focused, since speaking is the quick way to
 * type on a television (on Fire TV, where dictation belongs to the keyboard, it opens the keyboard
 * instead), then the field, which opens the system keyboard on OK. Before anything is typed the
 * row under them offers the recent searches, or failing those, titles from the starred chats'
 * newest videos; once results are in it holds the filters. Then the chats whose names match, as
 * avatar cards, and the videos three across as posters, each one card however many chats it was
 * posted in. They all scroll as one list, which brings a focused poster in whole. While the remote
 * is on a poster a strip over the list's foot says more about it, and the poster stands above the
 * strip; with no card focused the results run to the screen's safe edge (SR-1).
 */
@Composable
internal fun TvSearchScreen(
    state: GlobalSearchState,
    text: String,
    onText: (String) -> Unit,
    onSubmit: (String) -> Unit,
    chats: List<ChatSummary>,
    favourites: Set<Long>,
    /** Hidden while the kids lock is on, and while searches are not remembered. */
    recentSearches: List<String>,
    /** Titles of the starred chats' newest videos, offered before anything is typed. */
    suggestions: List<String>,
    progress: (MediaItem) -> Float?,
    onOpenChat: (ChatSummary) -> Unit,
    onOpenGroup: (ResultGroup) -> Unit,
    /** Long OK on a film: plays it, from its saved point when it has one. */
    onPlayGroup: (ResultGroup) -> Unit = {},
    /** Held OK or Menu on a result: its menu, never a video starting. */
    onHoldGroup: (ResultGroup) -> Unit = {},
    onFilters: (SearchFilters) -> Unit,
    onSort: (SearchSort) -> Unit,
    onLoadMore: () -> Unit,
    /** The Try again pill after a page failed to load. */
    onRetryMore: () -> Unit = {},
    onRetry: () -> Unit,
    /** "Search my other chats" (HX62): the same words over the chats that were not added, once. */
    onSearchOthers: () -> Unit = {},
    /** The Folder pill's choice, and "Search the rest of" the folder. */
    onFolder: (Int?) -> Unit = {},
    onSearchFolderRest: () -> Unit = {},
    /** The picker, for "Add more chats" when nothing was found in the added ones. */
    onAddChats: () -> Unit = { com.tmplayer.ui.browse.AddChatsRequest.ask() },
    /** The poster a result's page was opened from, which the remote goes back to when the page closes. */
    tileReturn: TileReturn = rememberTileReturn(),
    /** A result's page is up over the list (the shell's page, or a show's episodes). */
    pageOpen: Boolean = false,
    /** Whose Telegram this is, for the picture beside the clock every rail page carries. */
    account: com.tmplayer.data.Account? = null,
    /** A topic found by its name: its chat, opened on it ([openOnTopic]). */
    onOpenTopic: (com.tmplayer.data.TopicHit) -> Unit = {},
    /** The topics' own Try again ([GlobalSearchViewModel.retryTopics]). */
    onRetryTopics: () -> Unit = {},
    /** "Where to watch" for a title not in the viewer's chats (HX41), its close, and the titles' Try again. */
    onWhereToWatch: (com.tmplayer.online.PosterChoice) -> Unit = {},
    onCloseWhereToWatch: () -> Unit = {},
    onRetryTitles: () -> Unit = {},
    /** Videos started or watched ([SeriesWatch.seen]). */
    seen: Set<String> = emptySet(),
    /** Plays one of the viewer's own videos from the chips or the pick. */
    onPlayVideo: (MediaItem) -> Unit = {},
    libraryBrowse: LibraryBrowse = remember { LibraryBrowse() },
) {
    val s = LocalStrings.current
    val reduced = rememberReducedMotion() || Motion.reduced
    // The title pill Where to watch was opened from, which the remote goes back to when it closes.
    val titleFocus = remember { HashMap<String, FocusRequester>() }
    var watchFrom by remember { mutableStateOf<String?>(null) }
    val watchOpen = state.watching != null
    LaunchedEffect(watchOpen) {
        val from = watchFrom
        if (!watchOpen && from != null) {
            withFrameNanos { }
            val _ = runCatching { titleFocus[from]?.requestFocus() }
            watchFrom = null
        }
    }
    var keyboardRequests by remember { mutableIntStateOf(0) }
    val voice = rememberVoiceSearch(
        s.browseVoicePromptChat,
        onKeyboard = { keyboardRequests++ },
        onResult = { heard -> onText(heard); onSubmit(heard) },
    )
    // The system keyboard is up (OK on the field, the Keyboard key or the voice fallback): the
    // page's own keys step aside so a box that reports like a phone never shows two keyboards, and
    // the remote returns to them when it closes (Back).
    var systemKeyboardUp by remember { mutableStateOf(false) }
    var remoteOnKeys by remember { mutableStateOf(false) }
    val micFocus = remember { FocusRequester() }
    val fieldFocus = remember { FocusRequester() }
    val firstKey = remember { FocusRequester() }
    // "Look up titles again" pressed: its row stays while TMDB is asked, so the remote is not left
    // on nothing, and once the answer is in the remote goes somewhere on purpose: the first title,
    // the pill again if it failed again, else the field.
    val titleRetryFocus = remember { FocusRequester() }
    var titleRetrying by remember { mutableStateOf(false) }
    val titlesNow = state.titleHits
    val grid = com.tmplayer.ui.components.rememberAheadGridState()
    LaunchedEffect(state.titleLookup, titlesNow.isEmpty()) {
        if (!titleRetrying || state.titleLookup == TitleLookup.Looking) return@LaunchedEffect
        titleRetrying = false
        withFrameNanos { }
        val first = titlesNow.firstOrNull()?.title?.onlineKey?.let { titleFocus[it] }
        // The field may be scrolled out of the list (the first row of cards kept in sight while
        // the remote was on the keys), where it cannot take the remote: the list goes to its top first.
        if (first == null && state.titleLookup != TitleLookup.Unavailable && grid.firstVisibleItemIndex > 0) {
            grid.scrollToItem(0)
            withFrameNanos { }
        }
        val landed = runCatching {
            when {
                state.titleLookup == TitleLookup.Unavailable -> titleRetryFocus.requestFocus()
                first != null -> first.requestFocus()
                else -> fieldFocus.requestFocus()
            }
        }.isSuccess
        // A pill not laid out yet: the field, never nowhere.
        if (!landed) { val _ = runCatching { fieldFocus.requestFocus() } }
    }
    // Clear: the words and the sort go at once, and the remote returns to the field. The filters
    // are this device's and stay, said by the Clear filters pill.
    val clear: () -> Unit = {
        onText("")
        onSort(SearchSort.BestMatch)
        // From a poster the field may be scrolled out of sight. The grid keeps the row just left
        // composed, so it would still take the remote and nothing on screen would be lit: it gets
        // the remote only while it is shown, else the keys do, and the list goes to its top.
        val fieldShown = grid.layoutInfo.visibleItemsInfo.any { it.key == "field" }
        if (!fieldShown || !runCatching { fieldFocus.requestFocus() }.getOrDefault(false)) {
            val _ = runCatching { firstKey.requestFocus() }
        }
    }
    val landing = rememberResultLanding(state, text, grid, sections = resultSections(state))
    // A pill that searches goes as its search starts, and a focused node that goes leaves the
    // window to hand the remote to the top bar. So the remote leaves it first: to the field, or to
    // the keys while the field is scrolled away, and on to the first result once there is one.
    val pick: (() -> Unit) -> Unit = { search ->
        val fieldShown = grid.layoutInfo.visibleItemsInfo.any { it.key == "field" }
        if (!fieldShown || !runCatching { fieldFocus.requestFocus() }.getOrDefault(false)) {
            val _ = runCatching { firstKey.requestFocus() }
        }
        landing.pending = true
        search()
    }
    var wasSystemKeyboard by remember { mutableStateOf(false) }
    LaunchedEffect(systemKeyboardUp) {
        if (systemKeyboardUp) remoteOnKeys = false
        if (wasSystemKeyboard && !systemKeyboardUp) {
            withFrameNanos { }
            val _ = runCatching { firstKey.requestFocus() }
        }
        wasSystemKeyboard = systemKeyboardUp
    }
    // Back with words in the field clears them first; the next Back leaves as it always did.
    com.tmplayer.ui.nav.BackHandler(enabled = text.isNotEmpty(), onBack = clear)
    // A frame first: the field is an item of the results' list now, composed as the list is laid out.
    LaunchedEffect(Unit) {
        withFrameNanos { }
        val _ = runCatching { if (voice != null) micFocus.requestFocus() else firstKey.requestFocus() }
    }

    // The viewer's own chats only (HX62): no username is looked up on Telegram.
    val chatMatches = remember(chats, text, favourites) {
        if (text.isBlank()) GlobalSearch.recentChats(chats, favourites, limit = 10)
        else GlobalSearch.localChats(chats, text, favourites).take(10)
    }
    // A typed post or invite link (CP79), as a pill beside the field.
    val offer = rememberLinkOffer(text)
    val briefs = remember(state.chats, chats) { state.chats + chats.associate { it.id to ChatBrief.of(it) } }
    var focusedGroup by remember { mutableStateOf<ResultGroup?>(null) }
    // The next page well before the last row, asked again after one that added nothing.
    val idle = com.tmplayer.ui.components.rememberIdleLoads(state.idleList, onLoadMore)
    val rest = resultSections(state).rest
    val focusedAt = rest.indexOfFirst { it.key == focusedGroup?.key }
    com.tmplayer.ui.components.LoadMoreAgain(
        idle,
        wanted = focusedAt >= 0 && focusedAt >= rest.size - COLUMNS * 2 && !state.loadingMore && !state.endReached && !state.moreFailed,
        place = focusedGroup?.key,
        size = rest.size,
    )
    // The results a Page or Channel key can land on (WP-12), by their lazy item key.
    val pageTiles = com.tmplayer.ui.components.rememberPageTiles()
    // Back from a result's page the remote lands on the poster it was opened from, as in a chat's
    // grid: results arriving meanwhile must not leave it on the field (Mi TV, 2026-10-23). A poster
    // scrolled out of the list comes back through its index, which follows the header items.
    ReturnToTile(tileReturn, pageOpen) { key ->
        val at = state.shown.indexOfFirst { it.key == key }
        if (at < 0) return@ReturnToTile false
        val tail = (if (state.loadingMore) 1 else 0) + (if (state.moreFailed && !state.loadingMore) 1 else 0)
        val head = grid.layoutInfo.totalItemsCount - state.shown.size - tail
        if (head < 0) return@ReturnToTile false
        grid.scrollToItem(head + at)
        true
    }

    // The field, the pills, the chats and the results scroll as one list, with the details strip
    // fixed under it. They used to be a header over a grid of whatever height was left, which on
    // a television (960 by 540 dp at 1080p and at 720p alike) was less than one poster: the row
    // the remote was on stood cut in half above the strip. Now moving down into the results
    // scrolls the header away, and up from the first row brings it back.
    val shown = state.shown
    val sections = resultSections(state)
    val allowedChats by com.tmplayer.data.ChatGate.browsing.collectAsState()
    val kidsLocked = com.tmplayer.data.ChatGate.allowed.collectAsState().value != null
    // Read again as Home and the chats list more videos: a search opened before they loaded fills in.
    val knownVersion by com.tmplayer.online.KnownMedia.version.collectAsState()
    val knownSnapshot = remember(allowedChats, knownVersion) { com.tmplayer.online.KnownMedia.all() }
    val browse = remember(knownSnapshot, allowedChats) {
        com.tmplayer.data.SearchSuggestions.browseRows(knownSnapshot, allowedChats)
    }
    val matchedPlaceholderTitles = remember(knownSnapshot, allowedChats) {
        matchedPlaceholderTitles(knownSnapshot, allowedChats)
    }
    val tvContext = androidx.compose.ui.platform.LocalContext.current
    val talkBackOn = remember(tvContext) {
        val am = tvContext.getSystemService(android.content.Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager
        am?.isTouchExplorationEnabled == true
    }
    val placeholder = rememberRotatingSearchPlaceholder(
        defaultHint = s.searchFieldHint,
        matchedTitles = matchedPlaceholderTitles,
        staticOnly = reduced || talkBackOn || kidsLocked || recentSearches.isEmpty(),
    )
    val library = rememberLibraryView(seen, libraryBrowse)
    com.tmplayer.ui.nav.BackHandler(enabled = library.narrowed && text.isEmpty()) { val _ = library.browse.back() }
    var filtersExpanded by remember { mutableStateOf(false) }
    var foldersExpanded by remember { mutableStateOf(false) }
    val pills = recentSearches.take(GlobalSearch.RECENT_SHOWN).ifEmpty { suggestions }
    val showFilters = state.folder != null || text.isNotBlank() &&
        (state.groups.isNotEmpty() || !state.filters.isDefault || state.sort != SearchSort.BestMatch)
    val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    // The states every result tile reads, collected once for the page rather than per tile.
    val tileShared = com.tmplayer.ui.components.rememberTileShared()
    // Whether the remote is on the keyboard beside the list: the list only scrolls by itself then.
    // Not "out of the list": a pill that goes (Look up titles again answered) leaves the remote on
    // nothing for a frame, and scrolling then took the field it was handed to out of the list.
    // The rows over the posters (titles, the chats being read, the count) come in after the first
    // cards: on a television they pushed the cards under the details strip for seconds, and the
    // cards looked gone (Mi TV, 2026-12-07). The first row of posters stays in sight instead.
    val cardTail = (if (state.loadingMore) 1 else 0) + (if (state.moreFailed && !state.loadingMore) 1 else 0)
    KeepCardsInSight(
        grid = grid,
        cards = if (text.isBlank()) 0 else shown.size,
        tail = cardTail,
        enabled = remoteOnKeys && !pageOpen,
    )
    androidx.compose.runtime.CompositionLocalProvider(com.tmplayer.ui.components.LocalTileShared provides tileShared) {
    Row(Modifier.fillMaxSize().padding(start = TV_START, bottom = Tv.SafeV).then(landing.untilKey)) {
        // The keyboard is a column of its own beside the results, not the system's keyboard over
        // them: half the screen was lost to it on a television, and the results it was typing for
        // could not be seen (user, 2026-11-23). The results fill in here as each letter lands.
        Box(Modifier.width(KEYBOARD_WIDTH).padding(top = 4.dp)) {
            if (!systemKeyboardUp) {
                TvKeyboard(
                    text = text,
                    onText = onText,
                    onSearch = { onSubmit(text) },
                    modifier = Modifier.fillMaxWidth().onFocusChanged { remoteOnKeys = it.hasFocus },
                    firstKey = firstKey,
                    // Another script or voice typing: the system keyboard, as OK on the field opens it.
                    onSystemKeyboard = { keyboardRequests++ },
                )
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(start = 24.dp - Tv.FocusClearance)) {
        // The strip lies over the list's foot rather than under it, so the list never changes size
        // (nothing jumps) and with no card focused the results run to the safe edge.
        Box(
            Modifier.weight(1f).fillMaxWidth()
                // Down from the last row stays where it is: the focus search found the keyboard beside
                // the list next, which is reached by Left or Up.
                .focusProperties { onExit = { if (requestedFocusDirection == FocusDirection.Down) cancelFocusChange() } }
                .focusGroup(),
        ) {
        WholeCardInView(grid, foot = STRIP) {
            StepList(grid) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(COLUMNS),
                    state = grid,
                    modifier = Modifier.fillMaxSize().glideJumps(horizontal = false).keepTopInSight(grid).dropStaleArrowRepeats()
                        .pageKeys(grid, pageTiles)
                        .movesList(idle)
                        .testTag("search-results")
                        // Melts into the page while more follows, never a hard line through a card, and at
                        // the top once scrolled. The focused item stands [CARD_CLEARANCE] in: never faded.
                        .bottomFade({ grid.canScrollForward }, CARD_CLEARANCE, Tone.background)
                        .softVerticalEdges(Tone.background, CARD_CLEARANCE, atTop = { grid.canScrollBackward }),
                    // Under the top bar, which names the page and carries the clock, the field leads.
                    // Room under the last row for the strip it is scrolled clear of.
                    contentPadding = PaddingValues(start = Tv.FocusClearance, end = Tv.SafeH, top = 4.dp, bottom = STRIP + CARD_CLEARANCE),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    item(span = full, key = "field") {
                        Row(
                            // The row reaches as far as it did over the old grid, past the results' margin.
                            Modifier.bleedEnd(Tv.SafeH - Tv.FocusClearance).testTag("search-field-row"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            if (voice != null) MicOrb(onClick = voice, modifier = Modifier.focusRequester(micFocus))
                            TvSearchField(
                                value = text,
                                onValueChange = onText,
                                placeholder = placeholder,
                                modifier = Modifier.weight(1f).focusRequester(fieldFocus),
                                onSubmit = { onSubmit(text) },
                                editRequests = keyboardRequests,
                                onEditingChange = { systemKeyboardUp = it },
                            )
                            if (text.isNotEmpty()) {
                                com.tmplayer.ui.components.IconTip(s.browseClearSearch) {
                                    com.tmplayer.ui.components.ClearButton(s.browseClearSearch, target = 56.dp, disc = 40.dp, onClick = clear)
                                }
                            }
                            offer?.let { found -> TvPill(found.label, TmIcons.Send) { LinkRequests.ask(found.link) } }
                        }
                    }

                    // Recent searches, else suggestions, before typing; the filters after.
                    if (text.isBlank() && pills.isNotEmpty()) {
                        item(span = full, key = "pills") {
                            Column(Modifier.rowBleed()) {
                                Text(
                                    if (recentSearches.isNotEmpty()) s.browseRecentSearches else s.searchSuggestions,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = Tone.muted,
                                    modifier = Modifier.padding(start = Tv.FocusClearance),
                                )
                                Spacer(Modifier.height(8.dp))
                                StepList { stepState ->
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = ROW_PADDING, state = stepState) {
                                        items(pills, key = { it }) { pill ->
                                            TvPill(pill, if (recentSearches.isNotEmpty()) TmIcons.History else TmIcons.Search, plain = true) {
                                                pick { onText(pill); onSubmit(pill) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (text.isBlank() && library.offered) tvLibrary(library, full, onPlayVideo)
                    // Names the viewer already has that answer the words (SRCH): local, instant, one
                    // row under the field, OK searches it. Never focused by itself as they change.
                    if (text.isNotBlank() && state.suggestions.isNotEmpty()) {
                        item(span = full, key = "suggestions") {
                            StepList { stepState ->
                                LazyRow(
                                    Modifier.rowBleed().semantics { contentDescription = s.searchSuggested },
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    contentPadding = ROW_PADDING,
                                    state = stepState,
                                ) {
                                    items(state.suggestions, key = { it }) { name ->
                                        TvPill(name, TmIcons.Search, plain = true, modifier = Modifier.testTag("search-suggestion")) {
                                            pick { onText(name); onSubmit(name) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (showFilters) {
                        val sheetCount = state.filters.sheetCount(state.sort)
                        item(span = full, key = "filters") {
                            StepList { stepState ->
                                LazyRow(
                                    Modifier.rowBleed(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    contentPadding = ROW_PADDING,
                                    state = stepState,
                                ) {
                                    // Clear filters first while one is on (SRCH): remembered on this TV, so
                                    // never a filter hiding results without a pill that says so.
                                    if (!state.filters.isDefault || state.sort != SearchSort.BestMatch) {
                                        item(key = "clear") {
                                            TvPill(s.searchClearFilters, TmIcons.Close, modifier = Modifier.testTag("search-clear-filters")) {
                                                onFilters(SearchFilters())
                                                if (state.sort != SearchSort.BestMatch) onSort(SearchSort.BestMatch)
                                            }
                                        }
                                    }
                                    // Top kind tabs: All, Shows, Films, Videos, Chats (T3.51).
                                    items(SearchKind.entries, key = { "kind-${it.name}" }) { kind ->
                                        TvPill(kind.label, null, chosen = state.filters.kind == kind, modifier = Modifier.testTag("search-kind-${kind.name}")) {
                                            onFilters(state.filters.copy(kind = kind))
                                        }
                                    }
                                    // Rest in Filters with an active-filter count badge (T3.51).
                                    item(key = "filters-toggle") {
                                        TvPill(
                                            label = if (sheetCount > 0) s.searchFiltersCount(sheetCount) else s.searchFilters,
                                            icon = TmIcons.FilterHorizontal,
                                            chosen = filtersExpanded || sheetCount > 0,
                                            modifier = Modifier.testTag("search-filters-button"),
                                        ) { filtersExpanded = !filtersExpanded }
                                    }
                                    val folder = state.folder
                                    if (folder != null || state.folders.isNotEmpty()) {
                                        item(key = "folder") {
                                            TvPill(
                                                label = folder?.title ?: s.searchFolder,
                                                icon = if (folder == null) TmIcons.Folder else TmIcons.Close,
                                                chosen = folder != null || foldersExpanded,
                                                modifier = Modifier.testTag("search-folder"),
                                            ) { if (folder != null) onFolder(null) else foldersExpanded = !foldersExpanded }
                                        }
                                    }
                                }
                            }
                        }
                        if (foldersExpanded && state.folder == null) {
                            item(span = full, key = "folders-sheet") {
                                StepList { stepState ->
                                    LazyRow(
                                        Modifier.rowBleed(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        contentPadding = ROW_PADDING,
                                        state = stepState,
                                    ) {
                                        items(state.folders, key = { it.id }) { choice ->
                                            TvPill(choice.title, TmIcons.Folder) { foldersExpanded = false; onFolder(choice.id) }
                                        }
                                    }
                                }
                            }
                        }
                        if (filtersExpanded) {
                            item(span = full, key = "filters-sheet") {
                                StepList { stepState ->
                                    LazyRow(
                                        Modifier.rowBleed(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        contentPadding = ROW_PADDING,
                                        state = stepState,
                                    ) {
                                        items(SearchChatType.entries, key = { it.name }) { type ->
                                            TvPill(type.label, null, chosen = state.filters.chatType == type) { onFilters(state.filters.copy(chatType = type)) }
                                        }
                                        item(key = "quality") {
                                            TvPill(state.filters.quality.label, TmIcons.FilterHorizontal, chosen = state.filters.quality != SearchQuality.Any) {
                                                val next = SearchQuality.entries[(state.filters.quality.ordinal + 1) % SearchQuality.entries.size]
                                                onFilters(state.filters.copy(quality = next))
                                            }
                                        }
                                        item(key = "sort") {
                                            TvPill(state.sort.label, TmIcons.Sort, chosen = state.sort != SearchSort.BestMatch) {
                                                onSort(SearchSort.entries[(state.sort.ordinal + 1) % SearchSort.entries.size])
                                            }
                                        }
                                        item(key = "small") {
                                            TvPill(s.searchFilterHideSmall, null, chosen = state.filters.hideSmall) { onFilters(state.filters.copy(hideSmall = !state.filters.hideSmall)) }
                                        }
                                        item(key = "archived") {
                                            TvPill(s.searchFilterIncludeArchived, TmIcons.Archive, chosen = state.filters.includeArchived) {
                                                onFilters(state.filters.copy(includeArchived = !state.filters.includeArchived))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Said under the filters across the full column width so matching chat cards below
                    // never push the note down into the details strip's clip edge (T2.7).
                    if (text.isNotBlank() && state.everyChatNote) {
                        item(span = full, key = "every-chat-note") {
                            Text(
                                s.searchEveryChatNote,
                                style = MaterialTheme.typography.bodyLarge,
                                color = Tone.muted,
                                modifier = Modifier
                                    .bleedEnd(Tv.SafeH - Tv.FocusClearance)
                                    .fillMaxWidth()
                                    .testTag("search-every-chat-note"),
                            )
                        }
                    }

                    if (chatMatches.isNotEmpty()) {
                        item(span = full, key = "chats") {
                            StepList { stepState ->
                                LazyRow(
                                    Modifier.rowBleed(),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    contentPadding = ROW_PADDING,
                                    state = stepState,
                                ) {
                                    items(chatMatches, key = { it.id }) { chat -> ChatCard(chat, reduced) { onOpenChat(chat) } }
                                }
                            }
                        }
                    }

                    // Topics found by their names (U14): one row of pills under the chats, each
                    // "Chat > Topic"; Left and Right walk it, OK opens the chat on that topic.
                    if (text.isNotBlank() && (state.topics.isNotEmpty() || state.topicsError != null)) {
                        item(span = full, key = "topics") {
                            Column(Modifier.rowBleed(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(s.searchTopicsHeading, style = MaterialTheme.typography.titleSmall, color = Tone.muted, modifier = Modifier.padding(start = Tv.FocusClearance))
                                state.topicsError?.let { failed ->
                                    Row(Modifier.padding(start = Tv.FocusClearance), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Text(s.searchTopicsFailed(failed), style = MaterialTheme.typography.bodyLarge, color = Tone.muted, modifier = Modifier.weight(1f, fill = false))
                                        TvPill(s.commonTryAgain, TmIcons.Refresh, onClick = onRetryTopics)
                                        com.tmplayer.ui.settings.SendLogsButton()
                                    }
                                }
                                if (state.topics.isNotEmpty()) {
                                    StepList { stepState ->
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = ROW_PADDING, state = stepState) {
                                            items(state.topics, key = { it.key }) { hit ->
                                                TvPill(
                                                    if (hit.topic.hasVideos) topicHitLabel(hit, s) else "${topicHitLabel(hit, s)}, ${s.searchTopicNoVideos}",
                                                    if (hit.topic.isClosed) TmIcons.Lock else if (hit.topic.isPinned) TmIcons.Pin else TmIcons.ChatsMany,
                                                    plain = !hit.topic.hasVideos,
                                                ) { onOpenTopic(hit) }
                                            }
                                        }
                                    }
                                }
                                if (state.topicsPartial && !state.topicsSearching) {
                                    Text(s.searchTopicsPartial(com.tmplayer.data.TopicSearch.CHATS_PER_SEARCH), style = MaterialTheme.typography.bodyMedium, color = Tone.muted, modifier = Modifier.padding(start = Tv.FocusClearance))
                                }
                            }
                        }
                    }

                    // Any film or show the words name (HX41): one row of pills, each a title and what
                    // the viewer has of it. OK on one with copies opens its best card; on one not in the
                    // chats, Where to watch, whose panel also holds the search of the other chats.
                    val titleHits = state.titleHits
                    val retryRow = state.titleLookup == TitleLookup.Unavailable || (titleRetrying && state.titleLookup == TitleLookup.Looking)
                    if (text.isNotBlank() && (titleHits.isNotEmpty() || retryRow)) {
                        item(span = full, key = "titles") {
                            Column(Modifier.rowBleed(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    if (titleHits.isEmpty()) s.searchTitlesHeading else titlesHeading(titleHits.size),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = Tone.muted,
                                    modifier = Modifier.padding(start = Tv.FocusClearance).semantics { heading() },
                                )
                                if (retryRow) {
                                    Row(Modifier.padding(start = Tv.FocusClearance), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Text(s.searchTitlesUnavailable, style = MaterialTheme.typography.bodyLarge, color = Tone.muted, modifier = Modifier.weight(1f, fill = false))
                                        TvPill(
                                            s.searchTitlesRetry,
                                            TmIcons.Refresh,
                                            modifier = Modifier.focusRequester(titleRetryFocus).testTag("titles-retry"),
                                        ) {
                                            if (!titleRetrying) {
                                                titleRetrying = true
                                                onRetryTitles()
                                            }
                                        }
                                    }
                                }
                                if (titleHits.isNotEmpty()) {
                                    StepList { stepState ->
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = ROW_PADDING, state = stepState) {
                                            items(titleHits, key = { it.title.onlineKey }) { hit ->
                                                val key = hit.title.onlineKey
                                                val focus = titleFocus.getOrPut(key) { FocusRequester() }
                                                TvPill(
                                                    "${titleName(hit.title)}, ${titleHitStatus(hit, state.checkOf(hit))}",
                                                    if (titleMissing(hit, state.checkOf(hit))) TmIcons.SearchRemove else if (hit.notInChats) TmIcons.Search else TmIcons.Play,
                                                    plain = hit.notInChats,
                                                    modifier = Modifier.focusRequester(focus).testTag("title-$key"),
                                                ) {
                                                    val best = hit.best
                                                    if (best != null) {
                                                        onOpenGroup(best)
                                                    } else {
                                                        watchFrom = key
                                                        onWhereToWatch(hit.title)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    searchStatus(state)?.let { status ->
                        item(span = full, key = "status") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                // Chats streamed one by one: a thin still bar over the posters already
                                // listed (no spinner, nothing that sweeps on a stick), never focusable,
                                // so the remote stays where it is while cards come in.
                                val fraction = searchProgressFraction(state)
                                if (fraction != null && shown.isNotEmpty()) {
                                    androidx.compose.material3.LinearProgressIndicator(
                                        progress = { fraction },
                                        modifier = Modifier.fillMaxWidth().height(3.dp),
                                        drawStopIndicator = {},
                                    )
                                }
                                Row(
                                    Modifier.semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Text(rememberThrottled(status, immediate = !state.busy) ?: status, style = MaterialTheme.typography.bodyLarge, color = Tone.muted)
                                    if (searchRetryable(state)) TvPill(s.commonTryAgain, TmIcons.Refresh, onClick = onRetry)
                                }
                            }
                        }
                    }

                    // The count line, the way to the chats that were not added, and Add more chats when
                    // nothing was added (HX62): one row over the posters that wraps at large font.
                    if (text.isNotBlank()) {
                        val count = searchCountLine(state)
                        if (count != null || state.everyChatNote || state.folderRest) {
                            item(span = full, key = "count") {
                                @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                                androidx.compose.foundation.layout.FlowRow(
                                    modifier = Modifier
                                        .bleedEnd(Tv.SafeH - Tv.FocusClearance)
                                        .fillMaxWidth()
                                        .testTag("search-count-row"),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    itemVerticalAlignment = Alignment.CenterVertically,
                                ) {
                                    // The pill leads the row, over the first poster, so Up from the posters lands on it.
                                    if (state.canSearchOthers) {
                                        TvPill(s.searchOtherChats, TmIcons.Search, modifier = Modifier.testTag("search-other-chats")) { pick(onSearchOthers) }
                                    }
                                    state.folder?.takeIf { state.folderRest }?.let { folder ->
                                        TvPill(s.searchFolderRest(folder.title), TmIcons.Search, modifier = Modifier.testTag("search-folder-rest"), onClick = onSearchFolderRest)
                                    }
                                    if (state.everyChatNote) {
                                        TvPill(s.pickerAddMore, TmIcons.PersonAdd, onClick = onAddChats)
                                    }
                                    if (count != null) {
                                        Text(
                                            rememberThrottled(count, immediate = !state.busy) ?: count,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = Tone.muted,
                                            modifier = Modifier.testTag("search-count").semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    when {
                        text.isBlank() -> {
                            tvBrowseRow("browse-recent", s.homeRowRecent, "search-browse-recent", browse.recentlyAdded, { "ra-${it.id}" }) { media ->
                                BrowseRecentCard(media, TV_BROWSE_CARD_WIDTH, progress(media) ?: 0f) { group ->
                                    com.tmplayer.data.SourceOrder.arm(media, browse.recentlyAdded)
                                    onOpenGroup(group)
                                }
                            }
                            tvBrowseRow("browse-shows", s.gridFilterShows, "search-browse-shows", browse.shows, { "bs-${it.key}" }) { group ->
                                BrowseGroupCard(group, s.gridFilterShows, TV_BROWSE_CARD_WIDTH, onOpenGroup)
                            }
                            tvBrowseRow("browse-films", s.searchFilmsHeading, "search-browse-films", browse.films, { "bf-${it.key}" }) { group ->
                                BrowseGroupCard(group, s.searchFilmsHeading, TV_BROWSE_CARD_WIDTH, onOpenGroup, copies = group.fileCount)
                            }
                        }
                        state.tooShort -> Unit
                        state.filters.kind == SearchKind.Chats -> {
                            if (GlobalSearch.hasOtherKindResults(state.groups, state.filters, state.query, chatMatches.size)) {
                                item(span = full, key = "other-kinds") {
                                    TvOtherKinds { onFilters(state.filters.copy(kind = SearchKind.All)) }
                                }
                            }
                        }
                        // While later chats are still read after the first ones found nothing too: a
                        // row of placeholders, never an empty page with only "Still searching".
                        shown.isEmpty() && (state.searching || state.stillSearching) -> {
                            items(COLUMNS, key = { "skeleton$it" }) { SearchResultSkeleton(posterWidth = 140.dp) }
                            if (state.progress == null) {
                                item(span = full, key = "slow") {
                                    SlowAnswerNotice(key = state.query, onRetry = onRetry, modifier = Modifier.padding(top = 4.dp))
                                }
                            }
                        }
                        state.nothingFound -> item(span = full, key = "empty") {
                            Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                val hidden = state.hiddenBy
                                val otherKinds = GlobalSearch.hasOtherKindResults(state.groups, state.filters, state.query, chatMatches.size)
                                if (otherKinds) {
                                    TvOtherKinds { onFilters(state.filters.copy(kind = SearchKind.All)) }
                                }
                                if (hidden.isNotEmpty()) {
                                    hidden.forEach { Text(it.message(state), style = MaterialTheme.typography.titleMedium, color = Tone.text) }
                                    TvPill(s.searchClearFilters, TmIcons.Close) { onFilters(SearchFilters()) }
                                } else {
                                    // A pasted post link is answered by "Open this post"; its words tidy away to nothing, so no "Nothing found for ''" beside it.
                                    val linkOnly = GlobalSearch.isLinkOnly(text)
                                    if (!linkOnly) Text(state.nothingFoundTitle(s, otherKinds), style = MaterialTheme.typography.titleMedium, color = Tone.text)
                                    if (!linkOnly) Text(s.searchNoneDetail, style = MaterialTheme.typography.bodyLarge, color = Tone.muted)
                                    // Nothing in the chats the viewer chose: the way to choose more (HX62).
                                    if (state.noneAddedNote) Text(s.searchNoneAdded, style = MaterialTheme.typography.bodyLarge, color = Tone.muted)
                                    // One main way on, tinted, and the others plain text beside it (Raju pass 2, 4.7):
                                    // the order is unchanged, so the remote still walks them down in it.
                                    if (state.canSearchOthers) {
                                        TvPill(s.searchOtherChats, TmIcons.Search, chosen = true, modifier = Modifier.testTag("search-other-chats")) { pick(onSearchOthers) }
                                    }
                                    // With All chats on every chat counts: nothing to add, so no way to offer.
                                    if (state.canAddChats) {
                                        TvPill(s.pickerAddMore, TmIcons.PersonAdd, chosen = !state.canSearchOthers, plain = state.canSearchOthers, onClick = onAddChats)
                                    }
                                    AllChatsSearch.fallbackQuery(state.query.server)?.let { word ->
                                        TvPill(s.searchSearchFor(word), TmIcons.Search, plain = true) { pick { onText(word); onSubmit(word) } }
                                    }
                                }
                            }
                        }
                        else -> {
                            sections.best?.let { best ->
                                item(span = full, key = "best-${best.key}") {
                                    TopResultCard(
                                        group = best,
                                        chats = briefs,
                                        progress = progress,
                                        onClick = { onOpenGroup(best) },
                                        onPlay = { onPlayGroup(best) },
                                        modifier = Modifier.focusRequester(landing.first).holdKeys { onHoldGroup(best) }.onFocusChanged {
                                            if (it.hasFocus) focusedGroup = best else if (focusedGroup?.key == best.key) focusedGroup = null
                                        },
                                        // One grid row tall beside the keyboard, so the count and the
                                        // titles over it stay in the list (T3.49 on TV).
                                        sideBySide = true,
                                        // Back from its page lands on it, as on a poster (PL-7).
                                        artModifier = Modifier.pageTile(pageTiles, best.key).returnTile(tileReturn, best.key),
                                    )
                                }
                            }
                            items(sections.rest, key = { it.key }) { group ->
                                PosterCard(
                                    group = group,
                                    chats = briefs,
                                    fraction = group.copies.firstNotNullOfOrNull { progress(it) },
                                    reduced = reduced,
                                    tileReturn = tileReturn,
                                    pageTiles = pageTiles,
                                    onFocused = {
                                        focusedGroup = group
                                    },
                                    onBlurred = { if (focusedGroup?.key == group.key) focusedGroup = null },
                                    onClick = { onOpenGroup(group) },
                                    onHold = { onHoldGroup(group) },
                                    modifier = if (sections.best == null && group.key == sections.rest.firstOrNull()?.key) {
                                        Modifier.focusRequester(landing.first)
                                    } else {
                                        Modifier
                                    },
                                )
                            }
                            if (state.loadingMore) {
                                item(span = full, key = "more") {
                                    Text(s.gridLoadingMore, style = MaterialTheme.typography.bodyLarge, color = Tone.muted)
                                }
                            }
                            // The last page failed: said under the grid, with Try again for the remote.
                            if (state.moreFailed && !state.loadingMore) {
                                item(span = full, key = "more-failed") {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Text(s.gridMoreFailed, style = MaterialTheme.typography.bodyLarge, color = Tone.muted)
                                        TvPill(s.commonTryAgain, TmIcons.Refresh, onClick = onRetryMore)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        // Only while a card holds the remote; a fixed height, the one the card stands clear of.
        focusedGroup?.takeIf { g -> shown.any { it.key == g.key } }?.let { group ->
            DetailsStrip(group, briefs, Modifier.align(Alignment.BottomCenter))
        }
        }
        }
    }
    }
    // Windows of their own: this page's column leaves no room for anything drawn after the row above.
    TvLibraryChipSheet(library)
    LibraryPick(library, { id -> briefs[id]?.title.orEmpty() }, onPlayVideo)
    // Where to watch (HX41), in the television's own panel: focus starts on Close, and the other
    // button is the honest way on: search the chats not added this once, else choose more chats,
    // or try again when TMDB could not be reached.
    state.watching?.let { (title, answer) ->
        val retry = answer == com.tmplayer.online.WhereToWatch.Unavailable
        com.tmplayer.ui.components.TvConfirm(
            title = s.searchWhereToWatch,
            message = titleName(title),
            confirmLabel = when {
                retry -> s.commonTryAgain
                state.canSearchOthers -> s.searchOtherChats
                else -> s.pickerAddMore
            },
            onConfirm = {
                when {
                    retry -> onWhereToWatch(title)
                    state.canSearchOthers -> { onCloseWhereToWatch(); onSearchOthers() }
                    else -> { onCloseWhereToWatch(); onAddChats() }
                }
            },
            onDismiss = onCloseWhereToWatch,
            cancelLabel = s.commonClose,
            destructive = false,
            icon = TmIcons.Info,
            extra = {
                if (state.lookingFor(title)) Text(s.searchLookingInChats, style = MaterialTheme.typography.bodyLarge, color = Tone.muted)
                WhereToWatchLines(answer)
            },
        )
    }
}

/** "Other kinds have results" with the one pill back to All (T3.53). */
@Composable
private fun TvOtherKinds(onShowAll: () -> Unit) {
    val s = LocalStrings.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(s.searchOtherKinds, style = MaterialTheme.typography.bodyLarge, color = Tone.muted)
        TvPill(s.searchShowAllKinds, null, chosen = true, modifier = Modifier.testTag("search-show-all-kinds"), onClick = onShowAll)
    }
}

/** One of the idle search's sideways rows (T3.52) under its heading, across the grid; nothing when [entries] is empty. */
private fun <T> LazyGridScope.tvBrowseRow(
    key: String,
    heading: String,
    tag: String,
    entries: List<T>,
    entryKey: (T) -> Any,
    card: @Composable (T) -> Unit,
) {
    if (entries.isEmpty()) return
    item(span = { GridItemSpan(maxLineSpan) }, key = key) {
        Column(Modifier.rowBleed()) {
            Text(heading, style = MaterialTheme.typography.titleSmall, color = Tone.muted, modifier = Modifier.padding(start = Tv.FocusClearance))
            WithinMargins(Tv.FocusClearance, Tv.SafeH) {
                StepList { stepState ->
                    LazyRow(
                        Modifier.testTag(tag).edgeFade(stepState, Tv.FocusClearance, Tv.SafeH, ground = Tone.background),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        // Room above and below too: a grown card is never cut by its own row.
                        contentPadding = CARD_ROW_PADDING,
                        state = stepState,
                    ) {
                        items(entries, key = entryKey) { card(it) }
                    }
                }
            }
        }
    }
}

/** A sideways row's own room round its cards: the focus clearance before the first, the margin after the last. */
private val ROW_PADDING = PaddingValues(start = Tv.FocusClearance, end = Tv.SafeH)

private val CARD_ROW_PADDING =
    PaddingValues(start = Tv.FocusClearance, top = Tv.FocusClearance, end = Tv.SafeH, bottom = Tv.FocusClearance)

/** The television's card width in the idle search's rows. */
private val TV_BROWSE_CARD_WIDTH = 240.dp

/**
 * Lays a row out [extra] wider than the cell it is in, the extra on the end side, so a row in the
 * results' list keeps the reach it had before the list took a margin for its posters. The list
 * draws into its own padding, so nothing is cut.
 */
private fun Modifier.bleedEnd(extra: Dp): Modifier = bleed(0.dp, extra)

/**
 * A sideways row in the list, reaching past the list's padding on both sides so its first card has
 * [Tv.FocusClearance] to grow into (its own [ROW_PADDING] puts it back where it stood).
 */
private fun Modifier.rowBleed(): Modifier = bleed(Tv.FocusClearance, Tv.SafeH)

private fun Modifier.bleed(start: Dp, extra: Dp): Modifier = layout { measurable, constraints ->
    if (!constraints.hasBoundedWidth) {
        val placeable = measurable.measure(constraints)
        return@layout layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
    }
    val before = start.roundToPx()
    val more = before + extra.roundToPx()
    val placeable = measurable.measure(
        constraints.copy(minWidth = constraints.minWidth + more, maxWidth = constraints.maxWidth + more),
    )
    layout(constraints.maxWidth, placeable.height) { placeable.placeRelative(-before, 0) }
}

/**
 * Where the results' list scrolls for the remote: a poster already wholly in view moves nothing,
 * and one that is not comes in just far enough to show all of it, its focus ring and its grown
 * size included ([CARD_CLEARANCE]), at the top or the foot of the list. The television's own rule
 * stands every focused item a third of the way down, which with the details strip over the
 * list's [foot] is where a poster's foot was cut. A poster taller than the list (a very large font) is
 * shown from its top. Rows inside the list (the pills, the chats) ask with their width and keep
 * the platform's rule.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WholeCardInView(grid: LazyGridState, foot: Dp, content: @Composable () -> Unit) {
    val platform = LocalBringIntoViewSpec.current
    val clearance = with(LocalDensity.current) { CARD_CLEARANCE.toPx() }
    val under = with(LocalDensity.current) { foot.toPx() }
    val spec = remember(grid, platform, clearance, under) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val viewport = grid.layoutInfo.viewportSize.height.toFloat()
                if (viewport <= 0f || containerSize != viewport) {
                    return platform.calculateScrollDistance(offset, size, containerSize)
                }
                return WholeInView.distance(offset, size, containerSize - under, clearance)
            }
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

/** [WholeCardInView]'s arithmetic, apart from composition so a test can ask it directly. */
internal object WholeInView {
    /**
     * How far to scroll (positive is down the list) so an item at [offset] of [size] stands wholly
     * in a list of [container] with [clearance] above and below it: nothing when it already does.
     */
    fun distance(offset: Float, size: Float, container: Float, clearance: Float): Float {
        val top = offset - clearance
        val foot = offset + size + clearance
        return when {
            top >= 0f && foot <= container -> 0f
            // Taller than the list, or above it: its top at the list's top.
            foot - top > container || top < 0f -> top
            // Below the list: its foot at the list's foot.
            else -> foot - container
        }
    }
}

/**
 * While [enabled] (the remote is on the keyboard, not in the list) and [cards] posters are
 * listed, the list scrolls the least that shows the first row of them whole: rows that come in
 * over the posters later (the titles, "Searching your chats", the count) push the header up
 * instead of the posters out of sight. With nothing listed it goes back to its top, so the field
 * and the pills show again. [tail] counts the list's items after the posters.
 */
@Composable
private fun KeepCardsInSight(grid: LazyGridState, cards: Int, tail: Int, enabled: Boolean) {
    val clearance = with(LocalDensity.current) { CARD_CLEARANCE.toPx() }
    val cardsNow by androidx.compose.runtime.rememberUpdatedState(cards)
    val tailNow by androidx.compose.runtime.rememberUpdatedState(tail)
    LaunchedEffect(grid, enabled, cards > 0) {
        if (!enabled) return@LaunchedEffect
        if (cards == 0) {
            if (grid.firstVisibleItemIndex > 0 || grid.firstVisibleItemScrollOffset > 0) grid.scrollToItem(0)
            return@LaunchedEffect
        }
        androidx.compose.runtime.snapshotFlow {
            val info = grid.layoutInfo
            val first = info.totalItemsCount - cardsNow - tailNow
            if (first < 0 || cardsNow == 0) return@snapshotFlow 0f
            val card = info.visibleItemsInfo.firstOrNull { it.index == first }
            val last = info.visibleItemsInfo.lastOrNull()
            CardsInSight.distance(
                cardTop = card?.offset?.y?.toFloat(),
                cardHeight = card?.size?.height?.toFloat(),
                lastFoot = last?.let { (it.offset.y + it.size.height).toFloat() },
                lastBefore = last != null && last.index < first,
                viewportStart = info.viewportStartOffset.toFloat(),
                viewportEnd = info.viewportEndOffset.toFloat(),
                gap = info.mainAxisItemSpacing.toFloat(),
                clearance = clearance,
            )
        }.collect { distance ->
            if (distance > 0.5f) {
                val _ = grid.scrollBy(distance)
            }
        }
    }
}

/** [KeepCardsInSight]'s arithmetic, apart from composition so a test can ask it directly. */
internal object CardsInSight {
    /**
     * How far down to scroll so the first row of posters, at [cardTop] and [cardHeight] (null when
     * it is not laid out), stands whole above [viewportEnd] with [clearance] for its focus ring,
     * never further than its top reaching [viewportStart]. A row not laid out yet and below the
     * last item laid out ([lastBefore], whose foot is [lastFoot]) is first brought just into
     * the list: the next layout says exactly how far. 0 when nothing needs to move.
     */
    fun distance(
        cardTop: Float?,
        cardHeight: Float?,
        lastFoot: Float?,
        lastBefore: Boolean,
        viewportStart: Float,
        viewportEnd: Float,
        gap: Float,
        clearance: Float,
    ): Float {
        if (viewportEnd <= viewportStart) return 0f
        if (cardTop == null || cardHeight == null) {
            if (!lastBefore || lastFoot == null) return 0f
            return (lastFoot + gap + 1f - viewportEnd).coerceAtLeast(0f)
        }
        val over = cardTop + cardHeight + clearance - viewportEnd
        if (over <= 0f) return 0f
        return over.coerceAtMost((cardTop - viewportStart).coerceAtLeast(0f))
    }
}

/** The remote on its way to the first result of a search a pill asked for ([rememberResultLanding]). */
private class ResultLanding {
    var pending by mutableStateOf(false)
    val first = FocusRequester()

    /** Any key press is the viewer moving: from then on the remote is theirs. */
    val untilKey = Modifier.onPreviewKeyEvent {
        if (it.type == KeyEventType.KeyDown) pending = false
        false
    }
}

/**
 * Takes the remote to the first result while [ResultLanding.pending], and after it again if a later
 * answer puts another card first or draws this one as the top card: its node goes with the move.
 */
@Composable
private fun rememberResultLanding(state: GlobalSearchState, text: String, grid: LazyGridState, sections: ResultSections): ResultLanding {
    val landing = remember { ResultLanding() }
    val first = sections.best?.key ?: sections.rest.firstOrNull()?.key
    val strip = with(LocalDensity.current) { STRIP.toPx() }
    val clearance = with(LocalDensity.current) { CARD_CLEARANCE.toPx() }
    val answered = !state.searching && !state.settling && state.query == GlobalSearch.parse(text)
    LaunchedEffect(landing.pending, first, sections.best != null, answered) {
        if (!landing.pending || !answered || first == null) return@LaunchedEffect
        // A frame first: the card is composed as the list is laid out.
        withFrameNanos { }
        val _ = runCatching { landing.first.requestFocus() }
        // Rows that come in over the card later (the titles, the count) push it under the details
        // strip, and nothing asks for it to be brought back while it keeps the remote (round 22).
        val key = if (sections.best != null) "best-$first" else first
        androidx.compose.runtime.snapshotFlow {
            val info = grid.layoutInfo
            val card = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return@snapshotFlow 0f
            CardsInSight.distance(
                cardTop = card.offset.y.toFloat(),
                cardHeight = card.size.height.toFloat(),
                lastFoot = null,
                lastBefore = false,
                viewportStart = info.viewportStartOffset.toFloat(),
                viewportEnd = info.viewportEndOffset - strip,
                gap = 0f,
                clearance = clearance,
            )
        }.collect { distance ->
            if (distance > 0.5f) {
                val _ = grid.scrollBy(distance)
            }
        }
    }
    return landing
}

/** The microphone, round and large: the first thing focused, since speaking is the quick way to type here. */
@Composable
private fun MicOrb(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    // The focus fill every other control on a television takes, not the accent: in daylight the
    // accent is a dark blue that made this the one control lit differently from the rest.
    val fill by animateColorAsState(if (focused) Tone.focusFill else Tone.surfaceHigh, Motion.standard(Motion.Fast), label = "micOrb")
    com.tmplayer.ui.components.IconTip(s.browseSearchByVoice, modifier, side = com.tmplayer.ui.components.TipSide.Below) {
        Box(
            Modifier
                .size(64.dp)
                .pressScale(interactions)
                .clip(CircleShape)
                .background(fill)
                .clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(TmIcons.Mic, contentDescription = s.browseSearchByVoice, tint = if (focused) Tone.onFocusFill else Tone.text, modifier = Modifier.size(30.dp))
        }
    }
}

/**
 * A round pill a remote can land on: a recent search, a suggestion, a filter. [chosen] fills it with
 * the accent; [plain] (the recent searches and suggestions) is words and an icon with no box until
 * the remote is on it, as the phone draws them.
 */
@Composable
internal fun TvPill(label: String, icon: ImageVector?, chosen: Boolean = false, plain: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val fill by animateColorAsState(
        when {
            focused -> Tone.focusFill
            chosen -> Tone.selectedFill
            plain -> Color.Transparent
            else -> Tone.surfaceHigh
        },
        Motion.standard(Motion.Fast),
        label = "tvPill",
    )
    val ink = when {
        focused -> Tone.onFocusFill
        chosen -> Tone.onSelected
        else -> Tone.text
    }
    // Monochrome draws the focus fill like the chosen one, so the pill under the remote gets a line too.
    val lookalike = lookalikeRing()
    // The pill the remote lands on grows as every control does on a television (one scale, FocusStyle), so nothing draws past its bounds.
    val lessMotion = rememberReducedMotion() || Motion.reduced
    val scale by rememberFocusScale(focused && !lessMotion, focusScale, "tvPillScale")
    Row(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .height(48.dp)
            .pressScale(interactions, Micro.PillPressScale)
            .clip(CircleShape)
            .background(fill)
            .focusLineInside(CircleShape, if (focused) lookalike else Color.Unspecified)
            .clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onClick)
            // A filter that is on says so to a screen reader, not by its fill alone (WP-90).
            .semantics { if (chosen && !plain) selected = true }
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = if (plain && !focused) Tone.muted else ink, modifier = Modifier.size(20.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A chat as a card: its picture large, its name under it. */
@Composable
private fun ChatCard(chat: ChatSummary, reduced: Boolean, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val scale by rememberFocusScale(focused && !reduced, focusScale, "chatCard")
    Column(
        Modifier
            .width(112.dp)
            .pressScale(interactions, Micro.PillPressScale)
            .clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ChatAvatar(
            ChatBrief.of(chat),
            80.dp,
            Modifier
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .border(if (focused) focusStrokeWidth(3.dp) else 0.dp, if (focused) Tone.accent else Color.Transparent, CircleShape),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            chat.title,
            style = MaterialTheme.typography.bodyMedium,
            color = if (focused) Tone.text else Tone.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** One result as a 2:3 poster, with the chats it is in stacked over its foot and its copies counted in a corner. */
@Composable
private fun PosterCard(
    group: ResultGroup,
    chats: Map<Long, ChatBrief>,
    fraction: Float?,
    reduced: Boolean,
    tileReturn: TileReturn,
    pageTiles: com.tmplayer.ui.components.PageTiles,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onHold: () -> Unit,
    onBlurred: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val scale by rememberFocusScale(focused && !reduced, focusScale, "poster")
    val item = remember(group) { group.asItem() }
    val title = remember(group) { GlobalSearch.titleOf(group) }
    Box(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .pressScale(interactions, Micro.PillPressScale)
            .clip(RoundedCornerShape(12.dp))
            .border(if (focused) focusStrokeWidth(3.dp) else 0.dp, if (focused) Tone.accent else Color.Transparent, RoundedCornerShape(12.dp))
            .pageTile(pageTiles, group.key)
            .returnTile(tileReturn, group.key)
            .onFocusChanged { if (it.isFocused) onFocused() else onBlurred() }
            .semantics { contentDescription = title }
            .holdable(interactionSource = interactions, onClick = { com.tmplayer.ui.components.SensitiveGate.openOrReveal(item, onClick) }, onHold = onHold),
    ) {
        ResultPoster(item, Modifier.fillMaxWidth(), fraction)
        // Files, as the page counts its versions: the same file in two chats is one.
        val files = remember(group.copies) { group.fileCount }
        if (files > 1 && !group.isShow) CopiesChip(files, Modifier.align(Alignment.TopEnd).padding(6.dp), onArt = true)
        AvatarStack(
            group.chatIds,
            chats,
            Modifier.align(Alignment.BottomStart).padding(8.dp).clip(CircleShape).background(Tone.scrim).padding(4.dp),
            size = 22.dp,
        )
    }
}

/** What the remote is on, said in full under the grid: the whole title, its facts, the chats it is in. */
@Composable
private fun DetailsStrip(group: ResultGroup, chats: Map<Long, ChatBrief>, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    Column(
        modifier.fillMaxWidth().height(STRIP).background(Tone.background).testTag(SEARCH_STRIP_TAG)
            .padding(start = Tv.FocusClearance, top = 12.dp, end = Tv.SafeH),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(GlobalSearch.titleOf(group), style = MaterialTheme.typography.titleLarge, color = Tone.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(resultFacts(group), style = MaterialTheme.typography.bodyLarge, color = Tone.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val names = group.chatIds.mapNotNull { chats[it]?.title }.joinToString(", ") { "⁨$it⁩" }
        if (names.isNotEmpty()) {
            Text(s.searchInChats(names), style = MaterialTheme.typography.bodyMedium, color = Tone.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Two 16:9 cards across beside the keyboard (T3.50). */
private const val COLUMNS = 2

/** The keyboard's column: six keys of about 40 dp across, with their gaps. */
private val KEYBOARD_WIDTH = 288.dp

internal const val SEARCH_STRIP_TAG = "search-strip"

/** The details strip's height: what a focused card stands clear of at the list's foot. */
private val STRIP = 96.dp

/** Room kept round a focused poster as the list brings it in: its grown size and its focus ring. */
private val CARD_CLEARANCE = 16.dp

/**
 * [TvSearchScreen] with what it needs gathered: the model's state, the recent searches (none
 * while the kids lock is on or searches are not kept), the suggestions from the starred chats'
 * newest videos on Home, and what opening a result does: checked first, since a video may have
 * been deleted or its chat left since the search, then the show's page or the video's.
 */
@Composable
internal fun TvSearchPage(
    search: GlobalSearchViewModel,
    state: GlobalSearchState,
    chats: List<ChatSummary>,
    favourites: Set<Long>,
    homeRows: List<com.tmplayer.data.HomeRow>,
    watch: SeriesWatch,
    onOpenChat: (ChatSummary) -> Unit,
    onOpenMedia: (MediaItem, String) -> Unit,
    onPlayMedia: (MediaItem, String) -> Unit,
    onMessage: (String) -> Unit,
    /** Download season on a show opened from Search; null where downloads are handled elsewhere. */
    onDownloadSeason: ((SeasonDownloadRequest) -> Unit)?,
    /** A video's page is up over the search (the shell's detail page). */
    pageOpen: Boolean = false,
    account: com.tmplayer.data.Account? = null,
) {
    val s = LocalStrings.current
    val tileReturn = rememberTileReturn()
    val context = androidx.compose.ui.platform.LocalContext.current
    val settings = remember(context) { com.tmplayer.data.SettingsStore(context) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var text by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(state.query.text) }
    // Words and sort start fresh after two minutes away or a restore into a new process. The
    // filters stay: they are this device's (SRCH), with a Clear filters pill while one is on.
    SearchFreshness {
        text = ""
        search.setSort(com.tmplayer.data.SearchSort.BestMatch)
    }
    LaunchedEffect(search) {
        val kept = runCatchingCancellable { settings.searchFilters.first() }.getOrNull()
        if (kept != null && search.state.value.filters.isDefault) search.restoreFilters(kept)
        search.onFiltersChanged = { chosen -> scope.launch { val _ = runCatchingCancellable { settings.setSearchFilters(chosen) }.logFailure("TvSearch", "settings.setSearchFilters") } }
    }
    LaunchedEffect(text) { search.type(text) }
    val recent by remember(settings) { settings.recentSearches }.collectAsState(initial = emptyList())
    val keeps by remember(settings) { settings.rememberSearches }.collectAsState(initial = true)
    val allowed by com.tmplayer.data.ChatGate.allowed.collectAsState()
    LaunchedEffect(recent, allowed, keeps) { search.recentSearches = if (allowed != null || !keeps) emptyList() else recent }
    val suggestions = remember(homeRows, favourites) {
        homeRows.filterIsInstance<com.tmplayer.data.HomeRow.Chat>()
            .filter { it.chatId in favourites }
            .flatMap { row -> row.entries.mapNotNull { (it as? com.tmplayer.data.ShelfEntry.File)?.item } }
            .sortedByDescending { it.date }
            .map { com.tmplayer.data.SeriesShelf.posterTitle(it) }
            .filter { it.isNotBlank() }
            .distinct()
            .take(GlobalSearch.RECENT_SHOWN)
    }
    var opened by remember { mutableStateOf<Pair<com.tmplayer.data.Series, String>?>(null) }
    var held by remember { mutableStateOf<ResultGroup?>(null) }
    val titleOf: (Long) -> String = { id -> state.chats[id]?.title ?: chats.firstOrNull { it.id == id }?.title.orEmpty() }
    // Which groups the search by topic name may ask, in the chat list's order (U14).
    LaunchedEffect(chats) { search.chatList = chats }
    val topicMemory = remember(settings) { settings.topicMemory() }

    TvSearchScreen(
        state = state,
        text = text,
        onText = { text = it },
        onSubmit = { search.submit(it) },
        // The kids lock on the idle page too: only the chats a child may open.
        chats = chats.filter { KidsLock.allows(allowed, it.id) },
        favourites = favourites,
        recentSearches = if (allowed != null || !keeps) emptyList() else recent,
        suggestions = if (allowed != null) emptyList() else suggestions,
        progress = { item -> watch.point(item)?.fraction },
        onOpenChat = { chat -> search.remember(); onOpenChat(chat) },
        onOpenGroup = { group ->
            scope.launch {
                search.openResult(group, group.lead, GlobalSearch.titleOf(group), onGone = { onMessage(s.searchNoLongerThere) }) { group, _ ->
                    search.remember()
                    // Only once it opens: a result that turned out gone leaves nothing to come back to.
                    tileReturn.open(group.key)
                    val series = if (group.isShow) {
                        com.tmplayer.data.SeriesShelf.arrange(group.copies).firstNotNullOfOrNull { (it as? com.tmplayer.data.ShelfEntry.Show)?.series }
                    } else {
                        null
                    }
                    if (series != null) opened = series to titleOf(group.lead.chatId) else onOpenMedia(group.asItem(), titleOf(group.lead.chatId))
                }
            }
        },
        onPlayGroup = { group ->
            scope.launch {
                val copy = group.copies.firstOrNull { (watch.point(it)?.fraction ?: 0f) > 0f } ?: group.lead
                search.openResult(group, copy, GlobalSearch.titleOf(group), onGone = { onMessage(s.searchNoLongerThere) }) { _, copy ->
                    search.remember()
                    onPlayMedia(copy, titleOf(copy.chatId))
                }
            }
        },
        onHoldGroup = { held = it; search.resolveCard(it) },
        onFilters = search::setFilters,
        onSort = search::setSort,
        onLoadMore = search::loadMore,
        onRetryMore = search::retryMore,
        onRetry = search::retry,
        onSearchOthers = search::searchOtherChats,
        onFolder = search::setFolder,
        onSearchFolderRest = search::searchFolderRest,
        seen = watch.seen,
        onPlayVideo = { onPlayMedia(it, titleOf(it.chatId)) },
        tileReturn = tileReturn,
        pageOpen = pageOpen || opened != null,
        account = account,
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
        onWhereToWatch = search::openWhereToWatch,
        onCloseWhereToWatch = search::closeWhereToWatch,
        onRetryTitles = search::retryTitles,
    )
    held?.let { picked ->
        // As the list has it now: a video looked up since the hold has its file.
        val group = state.shown.firstOrNull { it.key == picked.key } ?: picked
        ResultMenu(
            group = group,
            watch = watch,
            titleOf = titleOf,
            onPlay = { onPlayMedia(it, titleOf(it.chatId)) },
            onDetails = { onOpenMedia(it, titleOf(it.chatId)) },
            onOpenShow = { opened = it to titleOf(group.lead.chatId) },
            onMessage = onMessage,
            onDismiss = { held = null },
        )
    }
    opened?.let { (series, chatTitle) ->
        SeriesOpened(
            series = series, watch = watch, onPlay = { onPlayMedia(it, chatTitle) }, onDismiss = { opened = null }, onDownload = onDownloadSeason, chatTitle = chatTitle,
            onOpenChat = chats.firstOrNull { it.id == series.cover.chatId }?.let { chat -> { opened = null; search.remember(); onOpenChat(chat) } },
        )
    }
}

/** The chips, "Pick one for me" and, while a chip is on, the videos they leave. */
private fun androidx.compose.foundation.lazy.grid.LazyGridScope.tvLibrary(
    view: LibraryView,
    full: LazyGridItemSpanScope.() -> GridItemSpan,
    onOpen: (MediaItem) -> Unit,
) {
    val browse = view.browse
    item(span = full, key = "library-chips") {
        val s = LocalStrings.current
        val scope = rememberCoroutineScope()
        Column(Modifier.rowBleed(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LibraryChips(
                view.result, browse.query, { browse.query = it }, browse.menu, contentPadding = ROW_PADDING,
                face = { label, selected, modifier, onClick -> TvPill(label, null, chosen = selected, modifier = modifier, onClick = onClick) },
                trailing = {
                    TvPill(s.libraryPick, TmIcons.Dice, modifier = Modifier.testTag("library-pick")) { scope.launch { browse.pickOne(view.seen, false) } }
                },
            )
            if (view.narrowed) LibraryNotes(view.result, view.postersOn)
            if (view.narrowed && view.result.cards == 0) Text(s.libraryNone, style = MaterialTheme.typography.bodyMedium, color = Tone.muted)
        }
    }
    if (!view.narrowed) return
    items(view.cards, key = { "library-" + it.first.entry.id }) { (hit, item) ->
        com.tmplayer.ui.components.WideTitleCard(
            title = item.parsedName.title.ifBlank { item.title },
            onClick = { onOpen(item) },
            video = item,
            modifier = Modifier.fillMaxWidth().testTag("library-card-${hit.entry.id}"),
        )
    }
}
