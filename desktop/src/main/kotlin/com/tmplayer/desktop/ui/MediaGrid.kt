package com.tmplayer.desktop.ui

import com.tmplayer.data.DetailAction
import com.tmplayer.data.DetailActions
import com.tmplayer.ui.components.CardNameRoom
import com.tmplayer.ui.components.MenuGap
import com.tmplayer.ui.components.TmMenuItem
import com.tmplayer.ui.components.movesList
import com.tmplayer.ui.browse.rememberLateShelf
import com.tmplayer.ui.browse.CalmPage
import com.tmplayer.data.heldIds
import androidx.compose.runtime.SideEffect
import com.tmplayer.data.logFailure
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.ui.components.ButtonGlyph
import com.tmplayer.ui.components.Micro
import com.tmplayer.ui.components.pressScale
import com.tmplayer.ui.components.fromSkeleton
import com.tmplayer.ui.components.ToastKind
import com.tmplayer.ui.browse.NeedsInternetCover
import com.tmplayer.ui.browse.continueCardTitle
import com.tmplayer.ui.browse.HistoryTab
import com.tmplayer.ui.browse.BrowseTab
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.tmplayer.i18n.L
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Focus
import com.tmplayer.data.DiskInfo
import com.tmplayer.desktop.DesktopPaths
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.border
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed as keyCtrl
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import com.tmplayer.ui.components.ScrollToTop
import com.tmplayer.ui.components.FastScroller
import com.tmplayer.ui.components.TmAlertDialog
import com.tmplayer.ui.components.TmDropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import com.tmplayer.ui.components.loadWhenShown
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.onSizeChanged
import com.tmplayer.ui.components.FloatingChrome
import com.tmplayer.ui.theme.FloatingTone
import com.tmplayer.ui.theme.floatingBorder
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.combinedClickable
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.ContentProtection
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaMapper
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.SettingsStore
import com.tmplayer.online.MetaNotice
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.data.SponsoredItem
import com.tmplayer.data.SponsoredReportOption
import com.tmplayer.data.SponsoredReportOutcome
import com.tmplayer.data.Td
import com.tmplayer.data.valueOrNull
import com.tmplayer.data.WatchPoint
import com.tmplayer.desktop.WatchedWords
import com.tmplayer.desktop.setWatchLater
import com.tmplayer.desktop.setWatched
import com.tmplayer.ui.components.WatchedBadge
import com.tmplayer.player.StreamStats
import com.tmplayer.ui.browse.MediaListViewModel
import com.tmplayer.ui.browse.topicMemory
import com.tmplayer.ui.components.MediaArt
import com.tmplayer.ui.online.OnlineArt
import com.tmplayer.ui.components.UiState
import com.tmplayer.ui.components.rememberToast
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import com.tmplayer.desktop.os.OpenExternal
import com.tmplayer.desktop.DownloadIndex
import com.tmplayer.ui.browse.CourseHeader
import com.tmplayer.ui.browse.rememberRecordItem
import com.tmplayer.ui.nav.BackHandler
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import java.io.File
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import androidx.compose.animation.animateColorAsState
import com.tmplayer.ui.theme.rememberMotion
import com.tmplayer.ui.theme.rememberFocusScale
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.ui.text.font.FontWeight
import com.tmplayer.data.MediaName
import com.tmplayer.data.SeriesShelf
import com.tmplayer.ui.components.GeneratedCover
import com.tmplayer.ui.components.ProgressLine
import com.tmplayer.ui.components.ProgressLineInset
import com.tmplayer.ui.components.TileBadge
import com.tmplayer.ui.components.TileBadgeInset
import com.tmplayer.ui.components.rememberCover
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Scrims
import com.tmplayer.ui.components.PosterArt
import com.tmplayer.ui.components.PressOutlinedButton
import com.tmplayer.ui.components.PressIconButton
import androidx.compose.material3.Button
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState

/**
 * One chat's videos as a grid of posters: the shared [MediaListViewModel] (paging, search, size
 * limits, sponsored messages), [GridCells.Adaptive] on the poster width the toolbar steps, a
 * scrollbar, and the next page fetched as the end comes into view.
 */
/** A grid's videos laid out and sorted, and the [items] they were made from. */
private class DesktopShelf(val items: List<com.tmplayer.data.MediaItem>, val entries: List<com.tmplayer.data.ShelfEntry>)

/** The grid's order: films and shows first, then every other video. */
private fun postersFirst(entries: List<com.tmplayer.data.ShelfEntry>): List<com.tmplayer.data.ShelfEntry> =
    entries.partition(com.tmplayer.data.SeriesShelf::isPoster).let { it.first + it.second }

/** The grid's key for [entry]'s card ([VideoGrid]). */
private fun cardKey(entry: com.tmplayer.data.ShelfEntry): Any = "media-" + when (entry) {
    is com.tmplayer.data.ShelfEntry.Show -> entry.series.cover.id
    is com.tmplayer.data.ShelfEntry.File -> entry.item.id
}

@Composable
fun MediaGridPage(state: ShellState, chat: ChatSummary) {
    val s = LocalStrings.current
    val toast = rememberToast()
    val minSize by state.settings.minSizeBytes.collectAsState(initial = null)
    val maxSize by state.settings.maxSizeBytes.collectAsState(initial = null)
    val min = minSize
    val max = maxSize
    // The chat's own bar at the foot takes the floating bar's place; the lists clear it.
    CompositionLocalProvider(com.tmplayer.ui.components.LocalBottomChrome provides ChatBarClearance) {
    Box(Modifier.fillMaxSize()) {
        // Whether this chat's grid was last films and shows, so its placeholders take the shape of
        // the cards about to arrive, poster or wide, when a topic or a refresh loads it again.
        var postersLast by remember(chat.id) { mutableStateOf(false) }
        // "Show them" on the row that says small videos are hidden lists them for this visit to
        // the chat; the stored switch is not changed, so the next visit hides them again (R1).
        var showAllThisVisit by remember(chat.id) { mutableStateOf(false) }
        if (min == null || max == null) {
            Column(Modifier.fillMaxSize()) {
                Spacer(Modifier.height(ChatTopClearance))
                VideoGridSkeleton(CHAT_POSTER_WIDTH, posters = false)
            }
            ChatTopChrome(state, chat)
            return@Box
        }
        val floor = if (showAllThisVisit) com.tmplayer.data.SizeFilter.FLOOR else min
        val model = rememberViewModel(Triple(chat.id, floor, max)) { MediaListViewModel(chat.id, floor, max, onSearched = { state.settings.addRecentSearch(it) }, downloadedIds = { DownloadIndex.presentIds(state.settings) }, topicMemory = state.settings.topicMemory()) }
        val ui by model.state.collectAsState()
        LaunchedEffect(state.playerUp) { if (state.playerUp) model.stopReading() }
        // What the listing does behind the grid on screen (WP-94): the foot says Updating, or the failure.
        val work by model.status.collectAsState()
        val workAsked by model.statusAsked.collectAsState()
        // Opened with the keyboard (Enter on a chat) or by a click: the first tile takes the focus
        // only for the keyboard, once content has arrived (LS-22). A click turns the ring off.
        val openedByKeyboard = remember(chat.id) { com.tmplayer.ui.theme.FocusVisibility.visible }
        var query by remember(chat.id) { mutableStateOf("") }
        var openSeries by remember(chat.id) { mutableStateOf<com.tmplayer.data.Series?>(null) }
        // Where the grid stood when a show was opened over it: the grid is gone while the show is
        // up, so closing the show would otherwise land back at the top of the chat.
        var gridReturn by remember(chat.id) { mutableStateOf<Pair<Int, Int>?>(null) }
        // A show's seasons and episodes take the page, as they do from Home; Close comes back here.
        openSeries?.let { shown ->
            SeriesPage(state, shown, rememberSeriesWatch(state), onClose = { openSeries = null }, outsideChat = false)
            return@Box
        }
        // The grid's keyboard focus, once the grid exists; the search field's Down arrow enters it.
        var gridNav by remember(chat.id) { mutableStateOf<KeyboardNav?>(null) }
        FocusFirstTileOnOpen(openedByKeyboard, gridNav, hasTiles = (ui as? UiState.Content)?.value?.items?.isNotEmpty() == true, key = chat.id)
        // Typing searches the chat once it rests (MediaListViewModel.type); Enter and a recent
        // search go at once.
        LaunchedEffect(model, query) { model.type(query) }
        val chatSearching by model.searching.collectAsState()
        LaunchedEffect(chat.id) { state.settings.rememberChatOpened(chat.id) }
        // This chat's own order, from the Sort menu in the header.
        val sort by remember(chat.id) { state.settings.videoSort(chat.id) }.collectAsState(initial = com.tmplayer.data.VideoSort.DEFAULT)
        val sortScope = rememberCoroutineScope()
        // The videos in the order shown, where it is not the chat's timeline: the player steps through it (GitHub 72).
        var shownOrder by remember(chat.id) { mutableStateOf(emptyList<com.tmplayer.data.MediaItem>()) }
        // Posters or detail rows, one setting for the device (the menu's Layout group).
        val layout by state.settings.videoLayout.collectAsState(initial = com.tmplayer.data.VideoLayout.DEFAULT)
        // Which of its videos are listed (see VideoFilter), remembered per chat beside the order.
        val filter by remember(chat.id) { state.settings.videoFilter(chat.id) }.collectAsState(initial = com.tmplayer.data.VideoFilter.DEFAULT)
        // And what a video is (U6): length, picture, HDR, subtitles, language, when added; per chat.
        val storedFacets by remember(chat.id) { state.settings.videoFacets(chat.id) }.collectAsState(initial = com.tmplayer.data.VideoFacets.NONE)
        val chatGenres = com.tmplayer.ui.browse.rememberChatGenres(chat.id)
        val facets = chatGenres.effective(storedFacets)
        // "Show them" over the grid: the filters set aside while this chat is open, kept for next time.
        var filterPaused by remember(chat.id) { mutableStateOf(false) }
        val clearFilter: () -> Unit = {
            filterPaused = false
            sortScope.launch { state.settings.clearVideoFilters(chat.id) }
        }
        val filtersOn = filter != com.tmplayer.data.VideoFilter.All || !facets.isDefault
        var gridLanguages by remember(chat.id) { mutableStateOf(emptyList<String>()) }
        var gridYears by remember(chat.id) { mutableStateOf(emptyList<Int>()) }
        // Small videos left out by "Hide small clips", said by the row that ends the grid. A
        // search ignores the floor, so it hides nothing.
        val sizeHidden by model.sizeHidden.collectAsState()
        val shownHidden = if (query.isBlank()) sizeHidden else 0
        // The count and length of what the grid holds (ChatTotals), a quiet line at its head; not while searching.
        val totalsList = (ui as? com.tmplayer.ui.components.UiState.Content)?.value
        val totalsLabel = com.tmplayer.ui.browse.rememberChatTotalsLabel(totalsList?.items, shownHidden, totalsList?.endReached ?: false, searching = query.isNotBlank())

        // The search folds into the bar at the foot: "/", Ctrl+F and the bar's magnifier open it.
        var searching by remember(chat.id) { mutableStateOf(false) }
        DisposableEffect(state, chat.id) {
            state.searchOpener = {
                searching = true
                val _ = runCatching { state.searchFocus.requestFocus() }
            }
            onDispose { state.searchOpener = null }
        }
        LaunchedEffect(searching) {
            if (!searching) return@LaunchedEffect
            androidx.compose.runtime.withFrameNanos { }
            val _ = runCatching { state.searchFocus.requestFocus() }
        }
        // F5 and Ctrl+R, the desktop's pull to refresh: Telegram has new posts since the listing ran.
        RegisterRefresh(state) { model.load() }
        val favourites by state.settings.favorites.collectAsState(initial = emptySet())
        val favourite = chat.id in favourites
        var sorting by remember(chat.id) { mutableStateOf(false) }
        val sortAnchor = com.tmplayer.ui.components.rememberPopoverAnchor()
        val recent by state.settings.recentSearches.collectAsState(initial = emptyList())
        val scope = rememberCoroutineScope()
        val recentUndoToast = com.tmplayer.ui.components.rememberActionToast()
        val chatBar: @Composable () -> Unit = {
            ChatBar(
                state = state,
                searching = searching,
                query = query,
                onQuery = { query = it },
                onSubmit = { model.search(it) },
                busy = chatSearching,
                onOpenSearch = { searching = true },
                onCloseSearch = {
                    query = ""
                    searching = false
                },
                onSearchDown = { gridNav?.focus(0) },
                recent = recent,
                onClearRecent = { clearRecentWithUndo(state.settings, recentUndoToast, s.searchRecentCleared, s.searchUndo) },
                onRemoveRecent = { entry -> scope.launch { state.settings.removeRecentSearch(entry) } },
                favourite = favourite,
                // The star says it, filled or not; a message about it would only repeat that.
                onToggleFavourite = { scope.launch { state.settings.toggleFavorite(chat.id) } },
                onSort = { sorting = true },
                // Play all again in the chat's bar (M11), one press from the chat.
                onPlayAll = (ui as? UiState.Content)?.value?.items?.firstOrNull()?.let { newest ->
                    {
                        val first = shownOrder.firstOrNull() ?: newest
                        com.tmplayer.data.SourceOrder.arm(first, shownOrder)
                        com.tmplayer.data.PlayAll.arm(com.tmplayer.data.PlayAll.Request(first.chatId, first.messageId, com.tmplayer.data.PlayAll.Mode.Chat))
                        state.openPlayer(first, startFromBeginning = false)
                    }
                },
                sortAnchor = sortAnchor,
                filtered = filtersOn,
            )
        }
        val topicBar by model.topics.collectAsState()
        // The note on where posters come from floats under Back and the chat's name, with them,
        // rather than scrolling up under them as the grid's first row; not while searching.
        val metaNotice = query.isBlank() && ui is UiState.Content && metaNoticeShown(state)
        var noticeHeight by remember { mutableStateOf(0.dp) }
        val noticeRoom = if (metaNotice) noticeHeight + NOTICE_GAP else 0.dp
        val density = androidx.compose.ui.platform.LocalDensity.current
        // With no topics over it, the grid starts at the top of the page and scrolls up under
        // Back and the chat's name, which float over it as on the phone.
        val underChrome = topicBar == null
        // A page can add no card (a search's, or one series folded into one): no reading on unasked.
        // A search, a topic or a filter is another list, with a cap of its own.
        val list = listOf(chat.id, query, topicBar?.selected ?: 0, filter, facets, filterPaused)
        val idle = com.tmplayer.ui.components.rememberIdleLoads(list, model::loadMore)
        Column(Modifier.fillMaxSize().movesList(idle)) {
        if (!underChrome || ui !is UiState.Content) Spacer(Modifier.height(ChatTopClearance))
        topicBar?.let { bar ->
            com.tmplayer.ui.browse.TopicTabs(bar, model::selectTopic, Modifier.padding(bottom = 12.dp), edge = pageMargin())
        }
        val landscapeCards = com.tmplayer.ui.components.LocalLandscapeCards.current
        val skeleton: @Composable () -> Unit = {
            VideoGridSkeleton(if (postersLast && !landscapeCards) CHAT_POSTER_WIDTH * POSTER_SHARE else CHAT_POSTER_WIDTH, posters = postersLast)
        }
        StateBox(
            ui,
            onRetry = { model.load() },
            onAction = { action ->
                // The same words across every chat: the palette opens on them over this chat.
                if (action == com.tmplayer.ui.components.StateAction.SearchAllChats) state.searchEverywhere(model.searchText) else model.act(action)
                if (action == com.tmplayer.ui.components.StateAction.ShowSmall) showAllThisVisit = true
            },
            skeleton = skeleton,
        ) { content ->
            // Back from a show over the grid, or else where this listing was left on the last
            // visit, so coming back to a chat finds the same pages at the same place.
            val restored = remember(model) { model.restoredScroll }
            val back = gridReturn ?: restored
            val grid = com.tmplayer.ui.components.rememberAheadGridState(back.first, back.second)
            LaunchedEffect(grid) { gridReturn = null }
            DisposableEffect(model, grid) {
                onDispose { model.rememberScroll(grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset) }
            }
            // The next page is asked for further down, once the filters have been applied.
            val ad = content.sponsored?.messages?.firstOrNull()
            // A show as one poster that opens its seasons, and copies of one film (720p, 1080p,
            // HEVC) as one poster with the rest a pick in its details. While searching, every
            // episode stands on its own so the one searched for can be found.
            val grouping = query.isBlank()
            // The viewer's corrections redraw the grid at once; the chat's own sort applies
            // except while searching, when the listing keeps the search's ranking.
            val corrections by com.tmplayer.data.VideoCorrections.state.collectAsState()
            val wholeParts by com.tmplayer.data.PieceHeads.wholeParts.collectAsState()
            val progress by state.settings.watchProgress.collectAsState(initial = emptyMap())
            val watchedList by state.watched.watched.collectAsState(initial = emptyMap())
            val shownSort = if (grouping) sort else com.tmplayer.data.VideoSort.DEFAULT
            val shownFilter = if (grouping && !filterPaused) filter else com.tmplayer.data.VideoFilter.All
            val shownFacets = if (grouping && !filterPaused) facets else com.tmplayer.data.VideoFacets.NONE
            val resumes by state.settings.continueWatching.collectAsState(initial = emptyList())
            val progressOf: (com.tmplayer.data.MediaItem) -> com.tmplayer.data.VideoSorting.Progress = { item ->
                val key = SettingsStore.progressKey(item.chatId, item.messageId)
                when {
                    key in watchedList -> com.tmplayer.data.VideoSorting.Progress.Watched
                    key in progress -> com.tmplayer.data.VideoSorting.Progress.InProgress
                    else -> com.tmplayer.data.VideoSorting.Progress.Untouched
                }
            }
            val touchTimes = remember(resumes, watchedList) { com.tmplayer.data.NewEpisodes.touchTimes(resumes, watchedList.values) }
            // Worked out off the main thread, as Android's is: grouping and sorting read every file name
            // through the name parser. Only which videos are started or watched counts, not how far,
            // so a saved position alone does not lay the listing out again.
            val startedKeys = progress.keys
            val watchedKeys = watchedList.keys
            val playedTimes = if (shownSort == com.tmplayer.data.VideoSort.LastPlayed) touchTimes else emptyMap()
            val calm = remember(chat.id) { CalmPage() }
            SideEffect {
                calm.grid = grid
                calm.covered = openSeries != null
            }
            val shelf = rememberLateShelf<DesktopShelf>(
                page = calm,
                inputs = listOf(content.items, grouping, corrections, shownSort, startedKeys, watchedKeys, playedTimes, wholeParts),
                items = content.items,
                cards = { postersFirst(it.entries) },
                keyOf = ::cardKey,
                playing = { state.nowPlaying != null },
                arrange = { withContext(Dispatchers.Default) {
                    val entries = if (grouping) {
                        com.tmplayer.data.SeriesShelf.arrange(content.items, corrections)
                    } else {
                        com.tmplayer.data.SeriesShelf.foldFilmCopies(content.items, corrections).map { com.tmplayer.data.ShelfEntry.File(it) }
                    }
                    DesktopShelf(content.items, com.tmplayer.data.VideoSorting.sort(entries, shownSort, progressOf, lastPlayed = { playedTimes[SettingsStore.progressKey(it.chatId, it.messageId)] }))
                } },
            )
            val laidOut = shelf ?: run {
                skeleton()
                return@StateBox
            }
            val sortedAll = laidOut.entries
            val noPosterStamp = com.tmplayer.ui.browse.DebugGridTools.stamp
            val screened = remember(sortedAll, shownFilter, shownFacets, progress, watchedList, chatGenres) {
                com.tmplayer.data.VideoFaceting.screen(
                    com.tmplayer.data.VideoFiltering.filter(sortedAll, shownFilter, progressOf),
                    shownFacets,
                    System.currentTimeMillis() / 1000,
                    chatGenres.bits,
                )
            }
            // Debug runs only: "No poster only" leaves out the tiles that already show a picture.
            val arranged = remember(screened, noPosterStamp) {
                com.tmplayer.ui.browse.DebugGridTools.screener()?.invoke(screened.shown) ?: screened.shown
            }
            // With a filter on, a grid too short to scroll pages by itself only a few times
            // ([com.tmplayer.data.VideoFaceting.mayAutoLoad]), never a whole chat of thousands.
            val autoFiltering = com.tmplayer.ui.browse.videoFiltersLabel(shownFilter, shownFacets, s) != null
            var autoPages by remember(chat.id, shownFilter, shownFacets) { mutableStateOf(0) }
            val shortGrid = arranged.size < AUTO_SCREENFUL
            LoadMoreNearEnd(
                grid,
                // Not while a newer page is still being laid out: the old listing is still as short.
                enabled = !content.endReached && !content.loadingMore && laidOut.items === content.items &&
                    com.tmplayer.data.VideoFaceting.mayAutoLoad(autoFiltering, arranged.size, AUTO_SCREENFUL, autoPages),
                idle = idle,
            ) {
                if (autoFiltering && shortGrid) autoPages++
                model.loadMore()
            }
            val keepLooking = autoFiltering && !content.endReached && autoPages >= com.tmplayer.data.VideoFaceting.AUTO_PAGES
            LaunchedEffect(sortedAll, grouping, facets.language, facets.year) {
                if (grouping) gridLanguages = com.tmplayer.data.VideoFaceting.languagesIn(sortedAll, keep = facets.language)
                if (grouping) gridYears = com.tmplayer.data.VideoFaceting.yearsIn(sortedAll, keep = facets.year)
            }
            // The newest listing of a chat the kids lock allows, for the name check in Settings.
            LaunchedEffect(content.items) { com.tmplayer.data.NameReport.remember(chat.id, content.items) }
            // Films and shows first as one block of 2:3 posters, then every other video, each in
            // the chat's own order, so tall and short cards meet in one row at most.
            val posters = remember(arranged) {
                arranged.filter(SeriesShelf::isPoster).mapTo(HashSet()) { it.key }
            }
            val cells = remember(arranged, posters) {
                (arranged.filter { it.key in posters } + arranged.filter { it.key !in posters })
                    .map { if (it is com.tmplayer.data.ShelfEntry.Show) it.series.cover else (it as com.tmplayer.data.ShelfEntry.File).item }
            }
            val own = com.tmplayer.data.SourceOrder.ownOrder(shownSort, query, shownFilter != com.tmplayer.data.VideoFilter.All || !shownFacets.isDefault)
            val order = remember(cells, arranged, own) {
                val covers = arranged.filterIsInstance<com.tmplayer.data.ShelfEntry.Show>().mapTo(HashSet()) { it.series.cover.id }
                if (own) cells.filter { it.id !in covers } else emptyList()
            }
            SideEffect { shownOrder = order }
            val posterIds = remember(arranged, posters) {
                arranged.filter { it.key in posters }.mapTo(HashSet()) {
                    if (it is com.tmplayer.data.ShelfEntry.Show) it.series.cover.id else (it as com.tmplayer.data.ShelfEntry.File).item.id
                }
            }
            // A chat or a topic that is one course of lessons says how far through it the viewer
            // is, over the posters; not while searching, when the listing is what was searched for.
            val watch = rememberSeriesWatch(state)
            // Off the main thread, as the shelf is: it reads every name through the lesson parser,
            // and runs again whenever anything is watched.
            // Until it has answered the placeholders stay up: the course card arriving after the
            // posters would push them all down a row.
            val courseRead by produceState<Computed<com.tmplayer.data.CourseProgress?>?>(null, content.items, watch, grouping) {
                value = Computed(if (grouping) withContext(Dispatchers.Default) { watch.course(content.items) } else null)
            }
            LaunchedEffect(posterIds) { postersLast = posterIds.isNotEmpty() }
            val read = courseRead ?: run {
                skeleton()
                return@StateBox
            }
            val course = read.value
            // Each cell's entry, for the fast scroller's bubble in the chat's order.
            val entryByKey: Map<Any, com.tmplayer.data.ShelfEntry> = remember(arranged) {
                arranged.associateBy {
                    "media-" + if (it is com.tmplayer.data.ShelfEntry.Show) it.series.cover.id else (it as com.tmplayer.data.ShelfEntry.File).item.id
                }
            }
            val shows = remember(arranged) {
                arranged.filterIsInstance<com.tmplayer.data.ShelfEntry.Show>().associate { it.series.cover.id to it.series }
            }
            // An order other than Newest is of the videos loaded so far while older pages remain.
            val sortedLoaded = com.tmplayer.data.VideoSorting.sortsLoadedOnly(shownSort, content.endReached)
            // A filter in force says what it hid, with Show them and Clear filter; when it hides
            // everything loaded, the empty state with Clear filters takes the grid's place.
            val filterLabel = com.tmplayer.ui.browse.videoFiltersLabel(shownFilter, shownFacets, s)
            val hidesAll = filterLabel != null && arranged.isEmpty() && sortedAll.isNotEmpty()
            val filterNote = (filterLabel != null && !hidesAll && (screened.hidden > 0 || sortedAll.size > arranged.size)) ||
                (filterPaused && filtersOn && grouping)
            if (hidesAll) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        StateBox(
                            UiState.Empty(s.gridFilterHidesAll(sortedAll.size, filterLabel.orEmpty()), com.tmplayer.ui.components.StateAction.ClearFilters),
                            onRetry = {},
                            onAction = { clearFilter() },
                            skeleton = skeleton,
                        ) { _: Unit -> }
                        if (keepLooking) TextButton(onClick = { autoPages = 0; model.loadMore() }) { Text(s.commonKeepLooking) }
                    }
                    // No grid to carry the bar: it stands on its own, so Sort is still in reach.
                    Box(Modifier.align(Alignment.BottomCenter)) { chatBar() }
                }
                return@StateBox
            }
            // Self-destructing videos are left out (only Telegram opens them), said in a quiet line.
            val selfDestructing by model.selfDestructing.collectAsState()
            val selfDestructNote = query.isBlank() && selfDestructing > 0
            MetaInviteDialog(state)
            VideoGrid(
                state = state,
                items = cells,
                order = order,
                allRead = content.endReached,
                series = shows,
                onOpenSeries = {
                    gridReturn = grid.firstVisibleItemIndex to grid.firstVisibleItemScrollOffset
                    openSeries = it
                },
                posters = posterIds,
                layout = layout,
                chatTitle = chat.title,
                grid = grid,
                page = calm,
                onNav = { gridNav = it },
                // Online metadata is on by default, so the first grid says once where posters come
                // from; not while searching, when the listing is what was searched for.
                header = if (ad == null && course == null && !sortedLoaded && !filterNote && !selfDestructNote && totalsLabel == null) null else {
                    {
                        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            totalsLabel?.let { com.tmplayer.ui.browse.ChatTotalsLine(it) }
                            if (filterNote) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    val hidden = sortedAll.size - arranged.size
                                    Text(
                                        if (filterPaused) s.gridFilterPaused else s.gridFilterHidden(hidden),
                                        color = Tone.muted,
                                    )
                                    if (filterPaused) {
                                        PressOutlinedButton(onClick = { filterPaused = false }) { Text(s.gridFilterAgain) }
                                    } else {
                                        if (hidden > 0) PressOutlinedButton(onClick = { filterPaused = true }) { Text(s.gridFilterShowThem) }
                                        if (keepLooking) PressOutlinedButton(onClick = { autoPages = 0; model.loadMore() }) { Text(s.commonKeepLooking) }
                                    }
                                    PressOutlinedButton(onClick = clearFilter) { Text(s.gridFilterClear) }
                                }
                            }
                            if (sortedLoaded) {
                                com.tmplayer.ui.components.DismissibleNote(com.tmplayer.data.CardIds.NOTE_SORT_LOADED, s.gridSortLoadedNote(content.items.size))
                            }
                            if (selfDestructNote) {
                                com.tmplayer.ui.components.DismissibleNote(com.tmplayer.data.CardIds.NOTE_SELF_DESTRUCT, s.gridSelfDestructingHidden(selfDestructing))
                            }
                            course?.let { CourseHeader(it, topicBar?.let { bar -> bar.nameOf(bar.selected) } ?: chat.title, onPlay = { item -> state.openPlayer(item, startFromBeginning = false) }) }
                            ad?.let { SponsoredCard(it, model) }
                        }
                    }
                },
                loadingMore = content.loadingMore,
                footerSlow = { SlowAnswerLine(content.items.size, onRetry = model::retryMore) },
                scrollLabel = { key -> entryByKey[key]?.let { com.tmplayer.ui.browse.ScrollLabels.video(it, shownSort, s) } },
                archives = content.archives,
                // Compressed files named like videos follow the videos, greyed with why (U10).
                footer = if (!content.moreFailed && content.archives.isEmpty() && content.searchNote == null && shownHidden == 0 && !workShown(work)) null else {
                    {
                        Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            // Updating while the kept grid is read again, "Up to date" after F5, or the failure
                            // with the time the grid was fresh, Try again and Send logs (WP-94).
                            if (workShown(work)) {
                                com.tmplayer.ui.components.WorkStatusLine(
                                    status = work,
                                    asked = workAsked || work is com.tmplayer.data.WorkStatus.Failed,
                                    onRetry = { model.load() },
                                    sendLogs = { SendLogsActions() },
                                )
                            }
                            // Small videos left out by "Hide small clips": said where the chat ends, with Show
                            // them. The number only once the whole chat has been read (R1).
                            if (shownHidden > 0) SmallHiddenFooter(shownHidden, exact = content.endReached) { showAllThisVisit = true }
                            // The last page failed: said, with Try again, not a listing that stops short.
                            if (content.moreFailed) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                                    Text(s.gridMoreFailed, color = Tone.muted)
                                    Spacer(Modifier.width(12.dp))
                                    PressOutlinedButton(onClick = model::retryMore) {
                                        ButtonGlyph(TmIcons.Refresh)
                                        Text(s.commonTryAgain)
                                    }
                                }
                            }
                            // A search that read only the newest part of the chat says so, with Keep looking.
                            val note = content.searchNote
                            if (note != null && !content.loadingMore) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                                    Text(note, color = Tone.muted)
                                    if (content.canSearchDeeper) {
                                        Spacer(Modifier.width(12.dp))
                                        PressOutlinedButton(onClick = model::searchDeeper) { Text(s.commonKeepLooking) }
                                    }
                                }
                            }
                            ArchiveList(content.archives, noVideos = content.items.isEmpty(), onExplain = { toast(it) })
                        }
                    }
                },
                topPadding = (if (underChrome) ChatTopClearance else 8.dp) + noticeRoom,
                posterWidth = CHAT_POSTER_WIDTH,
                bottomBar = chatBar,
            )
        }
        }
        ChatTopChrome(state, chat)
        if (metaNotice) {
            MetaNoticeCard(
                state,
                Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 16.dp, end = 16.dp, top = ChatTopClearance - 4.dp)
                    .widthIn(max = NOTICE_WIDTH)
                    .onSizeChanged { noticeHeight = with(density) { it.height.toDp() } },
            )
        }
        // While there is no grid to carry it (loading, empty, an error), the bar stands on its own.
        if (ui !is UiState.Content) Box(Modifier.align(Alignment.BottomCenter)) { chatBar() }
        Box(Modifier.align(Alignment.BottomCenter)) { com.tmplayer.ui.browse.WholeChatLine(model) }
        val loadedForRandom = (ui as? UiState.Content)?.value?.items.orEmpty()
        val watchedForRandom by state.watched.watched.collectAsState(initial = emptyMap())
        // The order and the Show filter in one card, as on the phone.
        com.tmplayer.ui.browse.VideoMenuPopover(
            open = sorting,
            anchor = sortAnchor,
            state = com.tmplayer.ui.browse.VideoMenuState(
                sort = sort,
                filter = filter,
                layout = layout,
                genres = chatGenres.offered,
                onReadAll = (ui as? UiState.Content)?.value?.takeIf { !it.endReached && query.isBlank() }?.let {
                    {
                        sorting = false
                        model.readAll()
                    }
                },
                onLayout = { picked ->
                    sorting = false
                    if (picked != layout) sortScope.launch { runCatchingCancellable { state.settings.setVideoLayout(picked) } }
                },
                onSort = { picked ->
                    sorting = false
                    if (picked != sort) sortScope.launch { state.settings.setVideoSort(chat.id, picked) }
                },
                // A filter keeps the menu open, the grid changing behind it; a sort closes it (M11).
                onFilter = { picked ->
                    filterPaused = false
                    if (picked != filter) sortScope.launch { state.settings.setVideoFilter(chat.id, picked) }
                },
                // Play all (WP-32) and Shuffle (WP-87), as on the phone: the first listed video, then the chat's order
                // a page at a time, or a seeded order drawn from the loaded videos and extended by pages.
                onPlayAll = loadedForRandom.firstOrNull()?.let { newest ->
                    {
                        val first = shownOrder.firstOrNull() ?: newest
                        com.tmplayer.data.SourceOrder.arm(first, shownOrder)
                        sorting = false
                        com.tmplayer.data.PlayAll.arm(com.tmplayer.data.PlayAll.Request(first.chatId, first.messageId, com.tmplayer.data.PlayAll.Mode.Chat))
                        state.openPlayer(first, startFromBeginning = false)
                    }
                },
                onShuffle = loadedForRandom.takeIf { it.size > 1 }?.let { loaded ->
                    {
                        sorting = false
                        val seed = com.tmplayer.data.PlayAll.newSeed(System.nanoTime())
                        com.tmplayer.data.PlayAll.shuffleFirst(seed, loaded)?.let { first ->
                            com.tmplayer.data.PlayAll.arm(com.tmplayer.data.PlayAll.Request(first.chatId, first.messageId, com.tmplayer.data.PlayAll.Mode.ChatShuffle, seed))
                            state.openPlayer(first, startFromBeginning = false)
                        }
                    }
                },
                // One of the videos loaded so far, never a whole chat fetched for it (PlayRandom).
                onPlayRandom = loadedForRandom.takeIf { it.isNotEmpty() }?.let { loaded ->
                    {
                        sorting = false
                        com.tmplayer.data.PlayRandom.next(
                            scope = com.tmplayer.data.PlayRandom.chatScope(chat.id, topicBar?.selected ?: 0),
                            items = loaded,
                            id = { it.id },
                            watched = { SettingsStore.progressKey(it.chatId, it.messageId) in watchedForRandom },
                        )?.let { state.openPlayer(it, startFromBeginning = false) }
                    }
                },
                facets = facets,
                languages = gridLanguages,
                years = gridYears,
                onFacets = { picked ->
                    filterPaused = false
                    if (picked != facets) sortScope.launch { state.settings.setVideoFacets(chat.id, picked) }
                },
                // The switch reads what is applied now, and stays in the card when pressed.
                hideSmall = com.tmplayer.data.SizeFilter.hidesSmallClips(floor),
                onHideSmall = { on ->
                    if (on && showAllThisVisit && com.tmplayer.data.SizeFilter.hidesSmallClips(min)) {
                        showAllThisVisit = false
                    } else {
                        showAllThisVisit = false
                        sortScope.launch { runCatchingCancellable { state.settings.setHideSmallClips(on) }.onFailure { toast(com.tmplayer.data.Failures.humanise(it)) } }
                    }
                },
                customLimits = if (com.tmplayer.data.SizeFilter.hasCustomLimits(min, max)) com.tmplayer.data.SizeFilter.describe(min, max) else null,
                onResetLimits = {
                    showAllThisVisit = false
                    sortScope.launch { runCatchingCancellable { state.settings.resetSizeLimits() }.onFailure { toast(com.tmplayer.data.Failures.humanise(it)) } }
                },
            ),
            onDismiss = { sorting = false },
        )
    }
    }
}

/**
 * What ends a chat's grid when "Hide small clips" left videos out (R1): "3 small videos hidden" and
 * Show them. The number only when [exact], once the whole chat has been read; before that the row
 * says "Some small videos are hidden". Tab reaches the button, as it reaches the footer's others.
 */
@Composable
internal fun SmallHiddenFooter(count: Int, exact: Boolean, onShow: () -> Unit) {
    val s = LocalStrings.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Text(if (exact) s.gridSmallHidden(count) else s.gridSmallHiddenSome, color = Tone.muted)
        Spacer(Modifier.width(12.dp))
        PressOutlinedButton(onClick = onShow) { Text(s.gridFilterShowThem) }
    }
}

/**
 * A chat's posters in an adaptive grid with a scrollbar, the arrow keys of [KeyboardNav] over
 * them, an optional full width [header] (the sponsored message) and a spinner row while the next
 * page loads. Split from [MediaGridPage] so the UI tests can drive it without TDLib.
 */
@Composable
internal fun VideoGrid(
    state: ShellState,
    items: List<MediaItem>,
    chatTitle: String,
    grid: LazyGridState = com.tmplayer.ui.components.rememberAheadGridState(),
    onNav: (KeyboardNav) -> Unit = {},
    header: (@Composable () -> Unit)? = null,
    loadingMore: Boolean = false,
    /** Shows by the id of their cover, the item standing in for each in [items]. */
    series: Map<String, com.tmplayer.data.Series> = emptyMap(),
    onOpenSeries: (com.tmplayer.data.Series) -> Unit = {},
    /** A video's own mark for its poster's top end corner, a "New" say, or null for none. */
    badge: (MediaItem) -> (@Composable () -> Unit)? = { null },
    /**
     * The ids of the cells drawn as 2:3 posters, films and shows. With any, every cell takes a
     * poster's width (about three quarters of [ShellState.posterWidth]), so the arrow keys still
     * move one column at a time; the videos after the posters are then smaller 16:9 cards.
     */
    posters: Set<String> = emptySet(),
    /** Posters (the grid) or one detail row per video ([com.tmplayer.data.VideoLayout.Details]). */
    layout: com.tmplayer.data.VideoLayout = com.tmplayer.data.VideoLayout.DEFAULT,
    /** Room over the first row: more where the page's own buttons float over the grid's top. */
    topPadding: Dp = 8.dp,
    /** The width a tile asks for; a chat's page draws its posters larger than the other grids. */
    posterWidth: Dp = state.posterWidth,
    /** The page's own bar at the foot, which a selection's bar takes the place of while it is up. */
    bottomBar: (@Composable () -> Unit)? = null,
    /** Full width under the last cell: a failed page's Try again, the chat's archives. */
    footer: (@Composable () -> Unit)? = null,
    /** Under the next page's spinner once it runs long: [SlowAnswerLine] with its Try again. */
    footerSlow: (@Composable () -> Unit)? = null,
    /** The fast scroller's bubble for a cell's key (`media-<id>`), or null for none. */
    scrollLabel: ((Any) -> String?)? = null,
    /** The chat's archives under the cells, which a selection says it cannot pick ([com.tmplayer.data.SelectionMix]). */
    archives: List<com.tmplayer.data.ArchiveFile> = emptyList(),
    /** The page as the viewer has it, told of presses, keys and ticks, for late matches. */
    page: CalmPage? = null,
    /** False while a chat is not read to its start: its show cards then count a floor. */
    allRead: Boolean = true,
    /** The list's own order for the player ([armsSourceOrder]); empty where it is the chat's. */
    order: List<MediaItem> = emptyList(),
) {
    val watch = if (series.isEmpty()) null else rememberSeriesWatch(state)
    // Every file on its own, episodes included: a chat lists what was posted, one by one.
    val cells by rememberUpdatedState(items)
    val currentOrder by rememberUpdatedState(order)
    val headerItems by rememberUpdatedState(if (header != null) 1 else 0)
    val nav = rememberKeyboardNav(remember(grid) { GridSurface(grid, { headerItems }, { cells.size }) })
    LaunchedEffect(nav) { onNav(nav) }
    val history by state.settings.downloadHistory.collectAsState(initial = emptyList())
    val index = remember(history) { history.associateBy { "${it.chatId}:${it.messageId}" } }
    val selection = remember(grid) { GridSelection(copiesAt = { cells.getOrNull(it)?.heldIds().orEmpty().toList() }) { cells.getOrNull(it)?.id } }
    SideEffect { page?.selecting = { selection.active } }
    BackHandler(enabled = selection.active) { selection.clear() }
    // Ctrl+A picks every video the chat lets anyone keep, as Select all in the bar does.
    val pickable = { cells.filter { it.canBeSaved }.map { it.id } }
    val rows = layout == com.tmplayer.data.VideoLayout.Details
    val landscapeCards = com.tmplayer.ui.components.LocalLandscapeCards.current
    BoxWithConstraints(Modifier.fillMaxSize().selectAllKey({ pickable().isNotEmpty() }) { selection.selectAll(pickable()) }) {
      CompositionLocalProvider(LocalGridSelection provides selection, LocalDownloadIndex provides index) {
        LazyVerticalGrid(
            columns = when {
                // Rows: as many 460 dp columns as fit, at most three, so a wide window never stretches a story line.
                rows -> GridCells.Fixed(detailRowColumns(maxWidth - pageMargin() * 2))
                posters.isEmpty() || landscapeCards -> GridCells.Adaptive(posterWidth)
                else -> GridCells.Adaptive(posterWidth * POSTER_SHARE)
            },
            state = grid,
            // On the page's margin, as the heading and the chips are; the end keeps room for the scrollbar.
            contentPadding = PaddingValues(
                start = pageMargin(),
                end = pageMargin() + 8.dp,
                top = topPadding,
                bottom = 24.dp + com.tmplayer.ui.components.LocalBottomChrome.current,
            ),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier.fillMaxSize().then(page?.watch ?: Modifier).fromSkeleton().navKeys(nav) { cells.size }.remembersRemoteItem(),
        ) {
            if (header != null) {
                item(key = "sponsored", span = { GridItemSpan(maxLineSpan) }) { header() }
            }
            itemsIndexed(items, key = { _, it -> "media-${it.id}" }) { index, item ->
                val show = series[item.id]
                // A new order (a sort, a correction) moves the cards to their places.
                Box(Modifier.animateItem().armsSourceOrder(item) { currentOrder }) {
                    if (show != null && watch != null) {
                        SeriesPoster(show, watch, onOpen = { onOpenSeries(show) }, nav = nav, index = index, poster = item.id in posters, state = state, outsideChat = false, rows = rows, allRead = allRead)
                    } else {
                        MediaTile(state, item, chatTitle, nav, index, badge = badge(item), poster = item.id in posters, rows = rows)
                    }
                }
            }
            if (loadingMore) {
                item(key = "more", span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        MoreCardsSkeleton(posters.isNotEmpty())
                        footerSlow?.invoke()
                    }
                }
            }
            if (footer != null) {
                item(key = "footer", span = { GridItemSpan(maxLineSpan) }) { footer() }
            }
        }
      }
        // The selection bar takes the bottom centre while it is up.
        if (!selection.active) ScrollToTop(grid)
        // The hold to scroll handle on a long chat, its bubble saying where in the chat's order the
        // grid is; a short one keeps the scrollbar.
        FastScroller(grid, label = scrollLabel) {
            VerticalScrollbar(
                rememberScrollbarAdapter(grid),
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 4.dp),
            )
        }
        if (selection.active) {
            SelectionBar(state, selection, items, chatTitle, index, Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp), archives = archives, shows = series.values)
        } else if (bottomBar != null) {
            Box(Modifier.align(Alignment.BottomCenter)) { bottomBar() }
        }
    }
}

/** How many detail rows go across [width]: a row is never narrower than 460 dp, and three is the most. */
internal fun detailRowColumns(width: androidx.compose.ui.unit.Dp): Int = (((width + 16.dp) / (460.dp + 16.dp)).toInt()).coerceIn(1, 3)

/** Calls [loadMore] once the last few posters are on screen. */
@Composable
internal fun LoadMoreNearEnd(grid: LazyGridState, enabled: Boolean, idle: com.tmplayer.ui.components.IdleLoads? = null, loadMore: () -> Unit) =
    com.tmplayer.ui.components.LoadMoreAhead(grid, enabled, ahead = LOAD_AHEAD - 1, idle = idle, onLoadMore = loadMore)

/** Whether the grid's foot has a status to say: Updating, "Up to date" after a press, or a failure (WP-94). */
internal fun workShown(status: com.tmplayer.data.WorkStatus): Boolean =
    status is com.tmplayer.data.WorkStatus.Syncing || status is com.tmplayer.data.WorkStatus.Failed ||
        status is com.tmplayer.data.WorkStatus.Updated

/**
 * A chat opened with the keyboard (Enter on its row) puts focus on the first tile once the grid
 * has tiles, once per chat (LS-22): Tab no longer starts from the header. Opened with the mouse
 * ([byKeyboard] false) it leaves focus alone, and so does a grid with no tiles yet.
 */
@Composable
internal fun FocusFirstTileOnOpen(byKeyboard: Boolean, nav: KeyboardNav?, hasTiles: Boolean, key: Any) {
    var done by remember(key) { mutableStateOf(false) }
    LaunchedEffect(nav, hasTiles, byKeyboard) {
        if (done || !byKeyboard || nav == null || !hasTiles) return@LaunchedEffect
        done = true
        nav.focus(0)
    }
}

/** The toolbar's poster size step: smaller and larger, through [POSTER_STEPS]. */
@Composable
fun PosterSizeStep(state: ShellState) {
    val s = LocalStrings.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        TipIconButton(TmIcons.Grid, s.browseSmallerPosters, { state.stepPoster(-1) }, enabled = state.posterWidth != POSTER_STEPS.first())
        TipIconButton(TmIcons.Add, s.browseLargerPosters, { state.stepPoster(1) }, enabled = state.posterWidth != POSTER_STEPS.last())
    }
}

/**
 * History's Continue tab: what the viewer was part way through, newest first, as posters.
 * The records keep no artwork, so each card asks Telegram for its video as Home does
 * ([rememberRecordItem]) and wears the thumbnail, with the generated cover only without one.
 * [tabs] is History's tab row, drawn under the heading.
 */
@Composable
fun ContinuePage(state: ShellState, tabs: @Composable () -> Unit = {}) {
    val s = LocalStrings.current
    val stored by state.settings.continueWatching.collectAsState(initial = null)
    // The copies of one film or episode as one card, the one watched last, as on Home.
    val records = remember(stored, state.historySort) { stored?.let(com.tmplayer.data.HomeRows::foldCopies)?.let { historyOrder(state, it) { record -> record.toMediaItem() } } }
    val scope = rememberCoroutineScope()
    // Remove from history, one card, the ticked ones or all of them: at once, with Undo.
    val toast = rememberToast()
    val undoToast = com.tmplayer.ui.components.rememberActionToast()
    val removeCards: (List<ResumeRecord>) -> Unit = { cards ->
        runHistoryEdit(scope, state, undoToast, toast, { s.browseRemovedFromHistory(it) }, s.browseUndo) { st, w ->
            com.tmplayer.data.HistoryEdits.removeContinueCards(st, w, cards)
        }
    }
    val historyCards = historyCardCount(state)
    // Asked first (HX59); Undo still follows the answer.
    val clearAll = rememberClearAllConfirm(
        count = historyCards,
        title = s.browseClearHistoryTitle,
        message = s.browseClearHistoryMessage(historyCards),
        detail = s.browseClearHistoryDetail,
    ) {
        runHistoryEdit(scope, state, undoToast, toast, { s.browseHistoryCleared }, s.browseUndo) { st, w -> com.tmplayer.data.HistoryEdits.clear(st, w) }
    }
    // The cards in the grid's order (the day headings' order), by the id a poster is ticked by.
    val gridOrder = remember(records) { records?.let { list -> daySections(list, System.currentTimeMillis()) { it.updatedAt }.sections.flatMap { it.second } }.orEmpty() }
    val ids = remember(gridOrder) { gridOrder.map { "${it.chatId}:${it.messageId}" } }
    val currentIds by rememberUpdatedState(ids)
    val selection = remember { GridSelection(history = true) { currentIds.getOrNull(it) } }
    LaunchedEffect(ids) { if (ids.isEmpty()) selection.clear() else selection.keepOnly(ids.toSet()) }
    BackHandler(enabled = selection.active) { selection.clear() }
    val removeTicked: () -> Unit = {
        val cards = gridOrder.filter { selection.isSelected("${it.chatId}:${it.messageId}") }
        selection.clear()
        if (cards.isNotEmpty()) removeCards(cards)
    }
    Column(Modifier.fillMaxSize().historyKeys(selection, { currentIds }, removeTicked)) {
        PageHeader(
            BrowseTab.History.heading,
            HistoryTab.Continue.blurb,
            actions = {
                if (!records.isNullOrEmpty()) {
                    if (!selection.active) PressOutlinedButton(onClick = { selection.start() }) {
                        ButtonGlyph(TmIcons.Checklist)
                        Text(s.browseSelect)
                    }
                    PressOutlinedButton(onClick = clearAll) {
                        ButtonGlyph(TmIcons.Delete)
                        Text(s.browseClearHistory)
                    }
                }
            },
        )
        tabs()
        val list = records
        when {
            list == null -> VideoGridSkeleton(state.posterWidth * CONTINUE_WIDTH, posters = false, nameBelow = false)
            list.isEmpty() -> EmptyNote(HistoryTab.Continue.emptyIcon, s.continueEmpty, state.goToChatsLabel) { state.goToChats() }
            else -> {
                val grid = com.tmplayer.ui.components.rememberAheadGridState()
                val records by rememberUpdatedState(list)
                // Today, Yesterday and Earlier over the cards, by when each was last played.
                val days = remember(list) { daySections(list, System.currentTimeMillis()) { it.updatedAt } }
                val currentDays by rememberUpdatedState(days)
                val nav = rememberKeyboardNav(remember(grid) { SectionedGridSurface(grid) { currentDays.gridIndex } })
                Box(Modifier.fillMaxSize()) {
                  CompositionLocalProvider(LocalGridSelection provides selection) {
                    LazyVerticalGrid(
                        // A quarter wider than a poster: the card carries its title on the art.
                        columns = GridCells.Adaptive(state.posterWidth * CONTINUE_WIDTH),
                        state = grid,
                        contentPadding = PaddingValues(start = pageMargin(), end = pageMargin() + 8.dp, top = 8.dp, bottom = 24.dp + com.tmplayer.ui.components.LocalBottomChrome.current),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                        modifier = Modifier.fillMaxSize().navKeys(nav) { records.size }.remembersRemoteItem(),
                    ) {
                        daySectionItems(days, key = { "${it.chatId}:${it.messageId}" }) { index, record, _ ->
                            LaunchedEffect(record) { state.noteChatTitle(record.chatId, record.chatTitle) }
                            ContinueTile(
                                state, record, nav, index,
                                onMarkWatched = {
                                    // On the page's scope: marking takes the card off this page,
                                    // which is all the answer it needs.
                                    val item = record.toMediaItem()
                                    // Said with Undo, which puts the place back.
                                    runHistoryEdit(scope, state, undoToast, toast, { _ -> s.mainMarkedWatched(com.tmplayer.ui.browse.continueCardTitle(item, s.messages).ifBlank { item.title }) }, s.browseUndo) { st, w ->
                                        com.tmplayer.data.HistoryEdits.markWatched(st, w, item, record.chatTitle)
                                    }
                                },
                            ) {
                                removeCards(listOf(record))
                            }
                        }
                    }
                  }
                    if (selection.active) {
                        HistorySelectionBar(selection, ids, removeTicked, Modifier.align(Alignment.BottomCenter).padding(bottom = footClearance()))
                    } else {
                        ScrollToTop(grid)
                    }
                    // The hold to scroll handle on a long list, the scrollbar on a short one.
                    FastScroller(grid, label = days.scrollLabels({ "${it.chatId}:${it.messageId}" }, { it.title }, state.historySort == com.tmplayer.ui.browse.ChatSort.Name)) {
                        VerticalScrollbar(rememberScrollbarAdapter(grid), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                    }
                }
            }
        }
    }
}

/**
 * A video part way through, as a card a quarter wider than a poster: the art with the episode
 * ("S1 E3") and the title written on it over the tile's foot scrim, how long is left under it, and
 * the progress line at its foot. The art is Home's: the show's or the film's picture where
 * allowed, the video's thumbnail, and its [GeneratedCover] only when it has none.
 */
@Composable
private fun ContinueTile(
    state: ShellState,
    record: ResumeRecord,
    nav: KeyboardNav?,
    index: Int,
    onMarkWatched: () -> Unit,
    onForget: () -> Unit,
) {
    val s = LocalStrings.current
    // The video as Telegram describes it once it answers, for its thumbnail, as on Home.
    val item = rememberRecordItem(record.chatId, record.messageId, remember(record) { record.toMediaItem() })
    Poster(
        state = state,
        nav = nav,
        index = index,
        item = item,
        chatTitle = record.chatTitle,
        progress = record.fraction,
        art = { OnHome { ContinueArt(item) } },
        // The name under the art, as on every other card, and none on the picture.
        titleText = remember(item, s) { continueCardTitle(item, s) },
        subtitle = s.continueLeft(record.chatTitle, MediaMapper.formatDuration((record.remainingMs / 1000).toInt())),
        extraMenu = { close ->
            // Marking also forgets the position, so the card leaves this page with it.
            TmMenuItem(text = { Text(WatchedWords.markLabel(onList = false)) }, onClick = {
                close()
                onMarkWatched()
            })
            TmMenuItem(text = { Text(s.browseRemoveFromHistory) }, onClick = { close(); onForget() })
        },
        markToggle = false,
    )
}

/**
 * A continue card's art: the picture, or the cover with no name on it. The name is written under
 * the card ([continueCardTitle]), so it is not on the picture as well.
 */
@Composable
private fun ContinueArt(item: MediaItem) {
    val cover = rememberCover(item)
    com.tmplayer.ui.components.SensitiveShield(item) {
        OnlineArt(item, Modifier.fillMaxSize()) {
            MediaArt(item.miniThumbnail, item.thumbnailFileId, Modifier.fillMaxSize(), thumbnailKey = item.thumbnailKey) {
                GeneratedCover(cover, Modifier.fillMaxSize(), showTitle = false)
            }
        }
    }
}

/**
 * The art of a saved record's poster (Watched, Watch later): the thumbnail when the item carries
 * one, else the video's [GeneratedCover], rather than a play mark on a grey square.
 */
@Composable
internal fun RecordArt(item: MediaItem) {
    com.tmplayer.ui.components.SensitiveShield(item) {
        MediaArt(item.miniThumbnail, item.thumbnailFileId, Modifier.fillMaxSize(), cover = rememberCover(item), showCoverTitle = false)
    }
}

/** A video in a chat's grid. */
@Composable
internal fun MediaTile(
    state: ShellState,
    item: MediaItem,
    chatTitle: String,
    nav: KeyboardNav? = null,
    index: Int = 0,
    /** On Home or in the search across chats, where the pane offers to go to the chat. */
    outsideChat: Boolean = false,
    /** The caller's own mark for the art's top end corner, a "New" say. */
    badge: (@Composable () -> Unit)? = null,
    /** A film's 2:3 poster card ([SeriesShelf.isFilm]); the caller says, as only it knows the grid. */
    poster: Boolean = false,
    /** The caller's own lines at the right click menu's foot: a named list's Remove from list (HX43). */
    extraMenu: (@Composable (close: () -> Unit) -> Unit)? = null,
    /** Offline Home (R4): see [Poster]. */
    needsInternet: Boolean = false,
    /** The Details layout: a row of poster, facts, story and Play instead of the poster card. */
    rows: Boolean = false,
) {
    val s = LocalStrings.current
    // The grid's selection, when there is one, so the pane can start one with this poster.
    val selection = LocalGridSelection.current?.takeIf { item.canBeSaved || it.history }
    val progress by state.settings.watchProgress.collectAsState(initial = emptyMap())
    val key = SettingsStore.progressKey(item.chatId, item.messageId)
    val point: WatchPoint? = progress[key]
    val watched by state.watched.watched.collectAsState(initial = emptyMap())
    // A split film is watched once its last piece is.
    val finished = SettingsStore.progressKey(item.watchedBy.chatId, item.watchedBy.messageId) in watched
    Poster(
        state = state,
        nav = nav,
        index = index,
        item = item,
        chatTitle = chatTitle,
        // Only a saved place draws the line; a finished video says so with its tick.
        progress = point?.fraction,
        finished = finished,
        badge = badge,
        poster = poster,
        extraMenu = extraMenu,
        needsInternet = needsInternet,
        rows = rows,
        point = point,
        onDetails = { refocus ->
            state.openDetail(
                DetailRequest(
                    item = item,
                    chatTitle = chatTitle,
                    outsideChat = outsideChat,
                    selectThis = selection?.let { picking -> { if (!picking.isTicked(item)) picking.toggle(index) } },
                    onClosed = refocus,
                ),
            )
        },
        art = {
            val meta = com.tmplayer.ui.online.rememberMeta(item, showOnly = true)
            val own = com.tmplayer.ui.browse.rememberOwnPosterUrl(item)
            val landscape = poster && com.tmplayer.ui.components.LocalLandscapeCards.current
            Box(Modifier.fillMaxSize()) {
                com.tmplayer.ui.components.SensitiveShield(item) {
                    if (landscape) {
                        com.tmplayer.ui.components.LandscapeArt(meta, own, item.miniThumbnail, item.thumbnailFileId, rememberCover(item), Modifier.fillMaxSize(), thumbnailKey = item.thumbnailKey)
                    } else if (poster) {
                        PosterArt(item.miniThumbnail, item.thumbnailFileId, rememberCover(item), own ?: meta?.posterUrl, Modifier.fillMaxSize(), showCoverTitle = false, thumbnailKey = item.thumbnailKey)
                    } else {
                        // On Home, the show's or the film's own picture over the frame once a match arrives.
                        com.tmplayer.ui.online.OnlineArt(item, Modifier.fillMaxSize()) {
                            MediaArt(item.miniThumbnail, item.thumbnailFileId, Modifier.fillMaxSize(), cover = rememberCover(item), showCoverTitle = false, thumbnailKey = item.thumbnailKey)
                        }
                    }
                }
                if (landscape) {
                    val covered = com.tmplayer.ui.components.SensitiveGate.hidden(item)
                    com.tmplayer.ui.components.LandscapeMark(remember(item) { SeriesShelf.posterTitle(item) }, meta.takeUnless { covered }, Modifier.fillMaxSize())
                }
                // The title's one score at the bottom end, only when it is already on the device;
                // clear of the progress line on the art's foot.
                com.tmplayer.ui.online.CardScore(meta, Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = if (point?.fraction != null) 14.dp else 8.dp))
            }
        },
        subtitle = buildString {
            // A poster leads with the film's year and leaves the quality to the chip on its art.
            if (poster) (item.titleYear ?: item.parsedName.year)?.let { append(it).append("  ·  ") }
            if (!poster && item.durationSec > 0) append(MediaMapper.formatDuration(item.durationSec)).append("  ·  ")
            val copies = com.tmplayer.data.VideoCopies.versionCount(item)
            append(if (copies > 1) s.detailVersions(copies) else com.tmplayer.data.SplitPieces.sizeFact(item, MediaMapper.formatSize(item.sizeBytes)))
            if (!poster) com.tmplayer.data.QualityRead.of(item)?.let { append("  ·  ").append(it) }
            if (WatchedWords.showsWatched(point?.fraction, finished)) append("  ·  ").append(s.watchedBadge)
        },
    )
}

/**
 * The poster every grid draws: art at 16:9 with no panel round it, a progress line on its foot, a
 * line of name and a line of facts under it. The pointer lifts it by [Motion.HoverScale] and fades
 * in Play and the overflow; a right click (Ctrl+click on macOS) opens the overflow's menu, the
 * desktop's hold menu, never the page. The line of facts goes from muted to the full text colour while lifted.
 *
 * One badge in the art's top start corner at most: selected, else the download (kept, coming, or
 * cached), else the watched tick. [badge] is the caller's own for the top end corner, which the
 * overflow button takes over while the poster is lifted.
 *
 * From the keyboard ([nav], B2.1): focus draws a ring and lifts it like a hover, the arrows move
 * between posters, Enter, Space or P plays, and the context menu key or Shift+F10 opens the
 * same menu.
 *
 * With [ShellState.detailFirst] on (the default, as on the phone and the television) a click and
 * Enter open the video's detail pane instead, which has Play on it; a double click, Space, P and
 * the Play button shown on hover still play at once.
 */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun Poster(
    state: ShellState,
    nav: KeyboardNav?,
    index: Int,
    item: MediaItem,
    chatTitle: String,
    progress: Float?,
    art: @Composable () -> Unit,
    subtitle: String,
    extraMenu: (@Composable (close: () -> Unit) -> Unit)? = null,
    /** On the Watched list, or marked watched: the tick, when no other badge has the corner. */
    finished: Boolean = false,
    /** False for a card that writes its title on the art itself, and keeps only [subtitle] under it. */
    titleBelow: Boolean = true,
    /** The name under the art in place of the file's own, for a card that knows better (Continue watching's "S1 E3  ·  Show"). */
    titleText: String? = null,
    badge: (@Composable () -> Unit)? = null,
    /** A film's 2:3 poster card rather than a video's 16:9 one, named without its year. */
    poster: Boolean = false,
    /** Whether the menu offers "Mark as watched" or "Mark as unwatched" by [finished]. */
    markToggle: Boolean = true,
    /** The menu's play, download and link lines; off for a page whose [extraMenu] is the menu. */
    fileMenu: Boolean = true,
    /**
     * The video's page, for a card that knows more about it than [DetailRequest] by itself: what I
     * and the menu's Details line open. Handed a way to put focus back on this poster when it closes.
     */
    onDetails: ((refocus: () -> Unit) -> Unit)? = null,
    /** What a click, Enter and Play do in place of playing or the pane: a saved show's page (HX20). */
    onOpen: (() -> Unit)? = null,
    /** Offline Home (R4): cannot play with no line, so it is dimmed and a press opens its page, which says so. */
    needsInternet: Boolean = false,
    /** The Details layout ([com.tmplayer.ui.browse.DetailListRow]): the same behaviour, drawn as a row with its facts and a Play button. */
    rows: Boolean = false,
    /** Where playback stopped, for the row's words; [progress] is its fraction. */
    point: WatchPoint? = null,
    /** The art draws its own chip at the top end (Continue's time left): the part mark moves to the start corner. */
    endChipOnArt: Boolean = false,
) {
    // Card shape set to Landscape: a poster card is 16:9 and wears its name on the art.
    val onArt = poster && com.tmplayer.ui.components.LocalLandscapeCards.current
    val s = LocalStrings.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    // The lift and Play answer the pointer at once (a 300 ms wait read as a slow app, user,
    // 2026-10-27); only the stream's warm-up waits for the pointer to stay, so one passing over
    // on its way somewhere else starts no download.
    val lifted = hovered
    LaunchedEffect(hovered) {
        if (hovered) {
            delay(HOVER_INTENT_MS)
            state.warmStream(item)
        }
    }
    var hasFocus by remember { mutableStateOf(false) }
    // The ring, the lift and the Play button are the keyboard's: back from the detail pane or a
    // menu the poster has focus again, and after a click that must not look like a hover stuck on.
    val focused = hasFocus && com.tmplayer.ui.theme.FocusVisibility.visible
    // The keyboard's lift is the focus one; the mouse's is smaller (IX-1).
    val scale by rememberFocusScale(lifted || focused, if (focused) Motion.FocusScale else Motion.HoverScale, "posterScale")
    val shown = rememberMotion()
    val ink by animateColorAsState(
        targetValue = if (lifted || focused) Tone.text else Tone.muted,
        animationSpec = Motion.enter(Motion.Role.Fade, shown),
    )
    var menu by remember { mutableStateOf(false) }
    val requester = remember { FocusRequester() }
    // A video its chat will not let anyone keep cannot be picked for Download selected.
    val selection = LocalGridSelection.current?.takeIf { item.canBeSaved || it.history }
    // Set by a Ctrl or Shift press just before the click it belongs to, so that click picks the
    // poster instead of playing it.
    var picking by remember { mutableStateOf(false) }
    // On a History page in select mode a plain click ticks the card, as a tap does on the phone.
    // Once anything is picked a click, Enter or Space picks too, as the phone's tap does: the
    // keyboard has no other way to add the next one.
    val ticksOnClick = selection != null && selection.active
    val play: () -> Unit = {
        if (picking && selection != null) {
            picking = false
        } else if (ticksOnClick) {
            selection?.toggle(index)
        } else if (needsInternet) {
            state.openDetail(DetailRequest(item = item, chatTitle = chatTitle, outsideChat = true, onClosed = { val _ = runCatching { requester.requestFocus() } }))
        } else {
            if (onOpen != null) onOpen() else state.openPlayer(item, startFromBeginning = false)
        }
    }
    // This poster's own entry only, as the phone's tile reads it: the map changes with every
    // download's progress, and reading all of it recomposed every poster on the page each time.
    val downloads = OfflineDownloads.active.collectAsState()
    val downloadNow by remember(item.fileId) { androidx.compose.runtime.derivedStateOf { downloads.value[item.fileId] } }
    val download = downloadNow
    val record = LocalDownloadIndex.current[item.id]
    val selected = selection?.isTicked(item) == true
    val details: (() -> Unit)? = onDetails?.let { open -> { open { val _ = runCatching { requester.requestFocus() } } } }
    // A click's and Enter's: the detail pane first, by Settings; a page that keeps the menu for
    // its own lines (Continue watching, Watched) still opens the pane here.
    val page: () -> Unit = details ?: {
        state.openDetail(DetailRequest(item = item, chatTitle = chatTitle, outsideChat = true, onClosed = { val _ = runCatching { requester.requestFocus() } }))
    }
    val detailFirst = state.detailFirst
    val open: () -> Unit = {
        if (needsInternet && !(picking && selection != null) && !ticksOnClick) play() else if (onOpen != null && !(picking && selection != null) && !ticksOnClick) onOpen() else if (detailFirst && !(picking && selection != null) && !ticksOnClick) page() else play()
    }
    // An 18+ video: a click or Enter reveals it first, the next opens it (LG7). Ticking a selection is not opening.
    val click: () -> Unit = {
        if (picking && selection != null) open() else com.tmplayer.ui.components.SensitiveGate.openOrReveal(item, open)
    }
    // A right click, the context menu key and More: the menu, whatever a click does.
    val openMenu: () -> Unit = { menu = true }

    // What a screen reader adds to the card (WP-50): the title and its line are the merged text of
    // the card, and this is the state after them: how far it was watched and what is true of it
    // (selected, downloading, kept, watched). The name stays as text, so the card is found by it.
    val spokenTitle = remember(item, poster, titleText) { titleText ?: if (poster) SeriesShelf.posterTitle(item) else SeriesShelf.tileTitle(item) }
    val spokenStage = when {
        selected -> s.browseBadgeSelected
        record != null -> s.downloadsDownloaded
        download != null -> when (download.stage) {
            OfflineDownloads.Stage.Running -> download.fraction?.let { s.formatter.percent(it.toDouble()) } ?: s.gridStageDownloading
            OfflineDownloads.Stage.Queued -> s.gridStageQueued
            OfflineDownloads.Stage.Paused -> s.gridStagePausedLong
            OfflineDownloads.Stage.Offline, OfflineDownloads.Stage.Yielding -> s.gridStageWaiting
            OfflineDownloads.Stage.NoWifi -> s.gridStageNoWifi
            OfflineDownloads.Stage.Moving -> s.gridStageMoving
            OfflineDownloads.Stage.Failed -> s.gridStageFailed
        }
        item.onDevice -> s.browseBadgeCached
        finished -> s.commonWatched
        else -> null
    }
    val spokenState = tileSpokenState(watchedPercentOf(progress)?.let { s.gridPercentWatched(percent = it) }, spokenStage)
    val speech: Modifier = Modifier.semantics {
        if (spokenState.isNotEmpty()) stateDescription = spokenState
        if (selection?.active == true) this.selected = selected
    }

    val behaviour = Modifier
            .hoverable(interaction)
            .onPointerEvent(PointerEventType.Press) { event ->
                val macContext = IS_MAC && event.keyboardModifiers.isCtrlPressed && event.buttons.isPrimaryPressed
                if (event.buttons.isSecondaryPressed || macContext) openMenu()
            }
            .onPointerEvent(PointerEventType.Press, PointerEventPass.Initial) { event ->
                if (selection == null || !event.buttons.isPrimaryPressed) return@onPointerEvent
                val mods = event.keyboardModifiers
                val toggle = if (IS_MAC) mods.isMetaPressed else mods.isCtrlPressed
                when {
                    mods.isShiftPressed -> {
                        picking = true
                        selection.extend(index)
                    }
                    toggle -> {
                        picking = true
                        selection.toggle(index)
                    }
                    else -> picking = false
                }
            }
            .then(if (nav != null) Modifier.navCell(nav, index, requester) else Modifier.focusRequester(requester))
            // hasFocus, not isFocused: Tab into the Play disc or the overflow button must not take the buttons away.
            .onFocusChanged { hasFocus = it.hasFocus }
            .onPreviewKeyEvent { event ->
                when {
                    GridNav.isMenuKey(event) -> {
                        openMenu()
                        true
                    }
                    // Ctrl+Space: this poster in or out of the selection, as Ctrl+click does.
                    selection != null && isToggleChord(event) -> {
                        selection.toggle(index)
                        true
                    }
                    // Enter or Space with a selection up adds or drops this one rather than playing it.
                    ticksOnClick && event.type == KeyEventType.KeyDown && event.key in TICK_KEYS && !event.keyCtrl &&
                        !event.isAltPressed && !event.isMetaPressed && !event.isShiftPressed -> {
                        selection?.toggle(index)
                        true
                    }
                    // I for "info", the detail pane, as the remote's info key opens it on a TV.
                    details != null && event.type == KeyEventType.KeyDown && event.key == Key.I && !event.keyCtrl &&
                        !event.isAltPressed && !event.isMetaPressed && !event.isShiftPressed -> {
                        details()
                        true
                    }
                    event.type == KeyEventType.KeyDown && event.key in PLAY_KEYS && !event.keyCtrl &&
                        !event.isAltPressed && !event.isMetaPressed && !event.isShiftPressed -> {
                        if (detailFirst && (event.key == Key.Enter || event.key == Key.NumPadEnter)) page() else play()
                        true
                    }
                    else -> false
                }
            }
            // No hover or press plate: the lift and the ring on the art are the feedback.
            .then(
                if (detailFirst) {
                    Modifier.pressScale(interaction, Micro.PillPressScale).combinedClickable(interactionSource = interaction, indication = null, role = Role.Button, onDoubleClick = play, onClick = click)
                } else {
                    Modifier.pressScale(interaction, Micro.PillPressScale).clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = play)
                },
            )
            .then(speech)
    if (rows) {
        // The row keeps every behaviour above (click, double click, keys, menu, selection) on its body;
        // the Play button is its own stop beside it. The ring and the hover fill are the row's feedback.
        val facts = com.tmplayer.ui.browse.rememberDetailRowFacts(item, spokenTitle, point, finished)
        val shape = RoundedCornerShape(com.tmplayer.ui.theme.Corner.Medium)
        val playPress = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        com.tmplayer.ui.browse.DetailListRow(
            facts = facts,
            art = { artModifier ->
                Box(artModifier) {
                    art()
                    if (needsInternet) NeedsInternetCover()
                    if (progress != null && progress > 0f) ProgressLine(progress, Modifier.align(Alignment.BottomCenter))
                    val corner = Modifier.align(Alignment.TopStart).padding(TileBadgeInset)
                    when {
                        selected -> TileBadge(s.browseBadgeSelected, corner, icon = TmIcons.CheckCircle)
                        record != null -> TileBadge(s.downloadsDownloaded, corner, icon = TmIcons.CheckCircle)
                        download != null -> TileBadge(s.gridStageDownloading, corner, icon = TmIcons.Download)
                        item.onDevice -> TileBadge(s.browseBadgeCached, corner, icon = TmIcons.Download)
                        finished -> WatchedBadge(corner)
                    }
                }
            },
            body = behaviour
                .background(if (lifted || focused) Tone.surfaceHigh else Color.Transparent)
                .then(if (focused || selected) Modifier.border(Focus.Ring, Tone.accent, shape) else Modifier),
            onPlay = if (needsInternet) null else ({ state.openPlayer(item, startFromBeginning = false) }),
            playModifier = Modifier.pressScale(playPress).clickable(interactionSource = playPress, indication = androidx.compose.foundation.LocalIndication.current, role = Role.Button, onClickLabel = s.playerPlay) { state.openPlayer(item, startFromBeginning = false) },
            large = true,
            selected = selected,
        )
        // The row's menu pop-up: the same as the card's.
        Box {
            TileMenu(state, item, chatTitle, expanded = menu, onDismiss = {
                menu = false
                if (hasFocus || nav?.current == index) { val _ = runCatching { requester.requestFocus() } }
            }, extra = extraMenu, watchedToggle = if (markToggle) finished else null, fileMenu = fileMenu, onDetails = page)
        }
        return
    }
    Column(
        behaviour,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier
                .padding(bottom = 4.dp)
                .fillMaxWidth()
                .aspectRatio(if (poster && !onArt) 2f / 3f else 16f / 9f)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(MaterialTheme.shapes.medium)
                .then(if (focused || selected) Modifier.border(Focus.Ring, Tone.accent, MaterialTheme.shapes.medium) else Modifier),
        ) {
            art()
            if (needsInternet) NeedsInternetCover()
            if (progress != null && progress > 0f) {
                ProgressLine(progress, Modifier.align(Alignment.BottomCenter))
            }
            val corner = Modifier.align(Alignment.TopStart).padding(TileBadgeInset)
            when {
                selected -> TileBadge(s.browseBadgeSelected, corner, icon = TmIcons.CheckCircle)
                record != null -> TileBadge(s.downloadsDownloaded, corner, icon = TmIcons.CheckCircle)
                // Every stage the queue can be in, as the phone's tiles say it: a failed download
                // shows on its tile in red rather than looking like nothing was asked for.
                download != null -> TileBadge(
                    when (download.stage) {
                        OfflineDownloads.Stage.Running -> download.fraction?.let { s.formatter.percent(it.toDouble()) } ?: s.gridStageDownloading
                        OfflineDownloads.Stage.Queued -> s.gridStageQueued
                        OfflineDownloads.Stage.Paused -> s.gridStagePausedLong
                        OfflineDownloads.Stage.Offline, OfflineDownloads.Stage.Yielding -> s.gridStageWaiting
                        OfflineDownloads.Stage.NoWifi -> s.gridStageNoWifi
                        OfflineDownloads.Stage.Moving -> s.gridStageMoving
                        OfflineDownloads.Stage.Failed -> s.gridStageFailed
                    },
                    corner,
                    icon = TmIcons.Download,
                    fill = if (download.stage == OfflineDownloads.Stage.Failed) Tone.danger.copy(alpha = 0.92f) else com.tmplayer.ui.components.TileBadgeFill,
                )
                item.onDevice -> TileBadge(s.browseBadgeCached, corner, icon = TmIcons.Download)
                finished -> WatchedBadge(corner)
            }
            val showing = lifted || menu || focused
            // History's tick box: on hover, and on every card once select mode is on. A click on it
            // ticks the card without opening anything; Ctrl and Shift clicks still pick as anywhere.
            if (selection != null && (showing || selection.active)) {
                TickBox(selected, Modifier.align(Alignment.TopStart).padding(TileBadgeInset)) { selection.toggle(index) }
            }
            // The top end corner: the caller's mark, else on a poster the resolution (720p and up, FormatFacts.tileTag).
            val quality = remember(item.width, item.height, item.fileName, item.title) { com.tmplayer.data.FormatFacts.tileTag(item) }
            // A video cut into parts says how many, a lone ZIP or RAR its kind; a poster leaves a whole video's count out (Archives.tileBadge).
            val partMark = remember(item.fileName, item.pieces, item.parts, poster) { com.tmplayer.data.Archives.tileBadge(item, poster) }
            if (!showing) when {
                badge != null -> Box(Modifier.align(Alignment.TopEnd).padding(TileBadgeInset)) { badge() }
                // Beside the art's own end chip it goes to the start corner, or is left out when a download mark holds that.
                partMark != null && endChipOnArt -> if (!(selected || record != null || download != null || item.onDevice || finished)) {
                    TileBadge(partMark, Modifier.align(Alignment.TopStart).padding(TileBadgeInset))
                }
                partMark != null -> TileBadge(partMark, Modifier.align(Alignment.TopEnd).padding(TileBadgeInset))
                // Only on its own: two chips across a narrow poster would meet in the middle.
                poster && quality != null && !selected && record == null && download == null && !item.onDevice && !finished -> com.tmplayer.ui.components.FormatBadge(quality, Modifier.align(Alignment.TopEnd).padding(TileBadgeInset), onArt = true)
            }
            // Play and More fade in under the pointer, and out again (IX-1).
            androidx.compose.animation.AnimatedVisibility(
                visible = showing,
                modifier = Modifier.matchParentSize(),
                enter = fadeIn(Motion.enter(Motion.Role.Small, shown)),
                exit = fadeOut(Motion.leave(Motion.Role.Small, shown)),
            ) {
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)))
                    // The tooltip wraps the whole disc: inside it the glyph sat in a top-left Box and the
                    // Play drew 2 dp up and left of the circle's middle.
                    // Offline and not on this device (R4): no Play disc, the press opens the page that says why.
                    // None while choosing either: a click in the middle of a poster ticks it.
                    if (!needsInternet && !ticksOnClick) Box(Modifier.align(Alignment.Center)) {
                        BarTooltip(s.playerPlay, null) {
                            Surface(
                                onClick = { state.openPlayer(item, startFromBeginning = false) },
                                shape = CircleShape,
                                color = Tone.accent,
                                modifier = Modifier.size(48.dp),
                            ) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Icon(TmIcons.PlaySolid, contentDescription = s.playerPlay, tint = Tone.onAccent, modifier = Modifier.size(24.dp))
                                }
                            }
                        }
                    }
                    Box(Modifier.align(Alignment.TopEnd)) {
                        BarTooltip(s.commonMore, null) {
                            PressIconButton(onClick = { openMenu() }) {
                                Icon(TmIcons.MoreVert, contentDescription = s.commonMore, tint = Color.White)
                            }
                        }
                    }
                }
            }
            Box(Modifier.align(Alignment.TopEnd)) {
                TileMenu(state, item, chatTitle, expanded = menu, onDismiss = {
                    menu = false
                    // Back to the poster, so the arrows carry on from where the menu was opened.
                    if (hasFocus || nav?.current == index) { val _ = runCatching { requester.requestFocus() } }
                }, extra = extraMenu, watchedToggle = if (markToggle) finished else null, fileMenu = fileMenu, onDetails = page)
            }
        }
        // The name cleaned of its release tags, a film of several copies by the film's own name
        // (see SeriesShelf.tileTitle); the detail pane keeps the whole file name.
        val nameRoom = remember { CardNameRoom() }
        if (titleBelow && !onArt) {
            val title = spokenTitle
            if (poster) {
                Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, modifier = with(nameRoom) { Modifier.nameBox() }, onTextLayout = nameRoom::read)
            } else {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Text(
            com.tmplayer.ui.components.factsLine(subtitle),
            modifier = with(nameRoom) { Modifier.underName() },
            style = if (poster) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        // Debug runs with "No poster only" on: the parsed title and why there is no poster.
        com.tmplayer.ui.browse.DebugPosterCaption(item)
    }
}

/** "Download (12.3 GB free)", or the bare label while the disk has not answered. */
internal fun withFree(label: String, freeBytes: Long): String =
    DiskInfo.freeLabel(freeBytes)?.let { L.commonWithDetail(label, it) } ?: label

/**
 * Play, Play from start, the one download entry for where the video is (Download when it is on
 * Telegram only, Save to Downloads when it is cached, Downloading while it is queued, In Downloads
 * and Remove from Downloads once it is kept), Open in another app for a whole file, Copy link.
 */
@Composable
internal fun TileMenu(
    state: ShellState,
    item: MediaItem,
    chatTitle: String,
    expanded: Boolean,
    onDismiss: () -> Unit,
    extra: (@Composable (close: () -> Unit) -> Unit)?,
    /** Null leaves the mark line out; otherwise whether the video is on the Watched list. */
    watchedToggle: Boolean? = null,
    fileMenu: Boolean = true,
    /** Opens the video's page, the hold menu's Details line; null leaves it out. */
    onDetails: (() -> Unit)? = null,
) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    val toast = rememberToast()
    val undoToast = com.tmplayer.ui.components.rememberActionToast()
    val downloads = OfflineDownloads.active.collectAsState()
    val record = LocalDownloadIndex.current[item.id]
    // This video's own entry only: the queue changes every second, whichever video is coming down.
    val row = com.tmplayer.ui.components.rememberFromDownloads(downloads, item.fileId) { it[item.fileId] }.value
    val title = chatTitle.ifBlank { state.chatTitleOf(item.chatId) }
    val laterKeys by state.watched.watchLater.keys.collectAsState(initial = emptySet())
    val later = SettingsStore.progressKey(item.chatId, item.messageId) in laterKeys
    // Measured each time the menu opens, off the UI thread, for the "x GB free" on the download line.
    val free by produceState(0L, expanded) {
        if (expanded) value = withContext(Dispatchers.IO) { DiskInfo.of(DesktopPaths.profileDownloadsDir).freeBytes }
    }

    // Held here rather than in the menu, which is gone by the time the prompt is answered.
    var confirmingRemove by remember { mutableStateOf<ResumeRecord?>(null) }
    val stopDownload = rememberStopDownload { OfflineDownloads.cancel(state.downloads, it.fileId) }
    confirmingRemove?.let { doomed ->
        ConfirmDialog(
            title = s.gridRemoveDownloadTitle,
            message = com.tmplayer.ui.browse.removeDownloadMessage(item, s),
            confirmLabel = s.commonRemove,
            onDismiss = { confirmingRemove = null },
            onConfirm = {
                confirmingRemove = null
                scope.launch {
                    if (DownloadIndex.delete(state.settings, doomed, byUser = true)) {
                        toast(s.downloadsRemoved(item.title))
                    } else {
                        toast(s.downloadsInUse)
                    }
                }
            },
        )
    }

    TmDropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
      if (!fileMenu) {
        extra?.invoke(onDismiss)
      } else {
        // A gap where the held menu's group changes (DetailActions.heldGroup); the lines above the
        // first are about playing.
        var group = DetailActions.heldGroup(DetailAction.Play)
        @Composable
        fun startGroupOf(action: DetailAction) {
            val next = DetailActions.heldGroup(action)
            if (next != group) MenuGap()
            group = next
        }
        TmMenuItem(text = { Text(s.playerPlay) }, onClick = { onDismiss(); state.openPlayer(item, startFromBeginning = false) })
        TmMenuItem(text = { Text(s.playerPlayFromStart) }, onClick = { onDismiss(); state.openPlayer(item, startFromBeginning = true) })
        if (onDetails != null) TmMenuItem(text = { Text(s.detailOpenDetails) }, onClick = { onDismiss(); onDetails() })
        startGroupOf(DetailAction.AddWatchLater)
        // Beside the play lines, because it is about watching rather than about the file. Marking
        // also forgets the saved position, so the video leaves Continue watching with it.
        if (watchedToggle != null) {
            TmMenuItem(text = { Text(WatchedWords.markLabel(watchedToggle)) }, onClick = {
                onDismiss()
                val mark = !watchedToggle
                if (mark) {
                    // Marking forgets the place, so it is said with Undo, which puts it back.
                    runHistoryEdit(scope, state, undoToast, toast, { _ -> s.mainMarkedWatched(com.tmplayer.ui.browse.continueCardTitle(item, s.messages).ifBlank { item.title }) }, s.browseUndo) { st, w ->
                        com.tmplayer.data.HistoryEdits.markWatched(st, w, item, title)
                    }
                } else {
                    // Not said: the tick on the card shows it.
                    scope.launch { val _ = runCatching { setWatched(state.watched, state.settings, item, title, false) } }
                }
            })
        }
        // Nothing is copied, so this stays for a chat that restricts saving.
        TmMenuItem(text = { Text(if (later) s.detailWatchLaterRemove else s.detailWatchLaterAdd) }, onClick = {
            onDismiss()
            scope.launch {
                val _ = runCatchingCancellable { setWatchLater(state.watched, item, title, add = !later) }.logFailure("MediaGrid", "setWatchLater")
                toast(if (later) s.detailWatchLaterRemoved(item.title) else s.detailWatchLaterAdded(item.title))
            }
        })
        // One of the viewer's named lists (HX43): a name, never a copy, so a restricted chat keeps it too.
        com.tmplayer.ui.browse.LocalListPicker.current?.let { pick ->
            TmMenuItem(text = { Text(s.listsAddTo) }, onClick = {
                onDismiss()
                pick(com.tmplayer.data.WatchLaterRecord.of(item, title, System.currentTimeMillis()))
            })
        }
        when {
            record != null -> {
                TmMenuItem(text = { Text(s.downloadsInDownloads) }, onClick = { onDismiss(); state.go(Destination.Downloads) })
                TmMenuItem(text = { Text(s.downloadsRemove) }, onClick = {
                    onDismiss()
                    confirmingRemove = record
                })
            }
            row != null && row.busy -> {
                TmMenuItem(text = { Text(s.downloadsDownloadingEllipsis) }, onClick = { onDismiss(); state.go(Destination.Downloads) })
                TmMenuItem(text = { Text(s.downloadsCancel) }, onClick = {
                    onDismiss()
                    stopDownload(row)
                })
            }
            // A chat with "restrict saving content" lets its videos be watched and nothing more,
            // so neither a download nor, below, a hand off to another app is offered.
            !item.canBeSaved -> Unit
            item.onDevice -> TmMenuItem(text = { Text(withFree(s.downloadsSave, free)) }, onClick = {
                onDismiss()
                // Not said: the card shows the queue's state, and the Downloads button its count.
                OfflineDownloads.start(state.downloads, item, title)
            })
            else -> TmMenuItem(text = { Text(withFree(s.downloadsDownload, free)) }, onClick = {
                onDismiss()
                OfflineDownloads.start(state.downloads, item, title)
            })
        }
        if (state.external.external) {
            startGroupOf(DetailAction.PlayInTmPlayer)
            TmMenuItem(text = { Text(s.externalPlayInTmplayer) }, onClick = {
                onDismiss()
                state.openPlayer(item, startFromBeginning = false, here = true)
            })
        }
        if (item.canBeSaved && (!state.external.sandboxed || record != null || item.onDevice)) {
            startGroupOf(DetailAction.OpenElsewhere)
            TmMenuItem(text = { Text(s.commonOpenElsewhere) }, onClick = {
                onDismiss()
                state.external.openWith(item, chatTitle)
            })
        }
        // A link is a copy too (DetailActions.keepsACopy): a restricted chat's video offers none, as its page.
        if (item.canBeSaved) {
            startGroupOf(DetailAction.CopyLink)
            TmMenuItem(text = { Text(s.commonCopyLink) }, onClick = {
                onDismiss()
                scope.launch {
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
            })
        }
        if (extra != null) startGroupOf(DetailAction.RemoveFromHistory)
        extra?.invoke(onDismiss)
      }
    }
}

/** Telegram's sponsored message for a channel, shown above its videos as the phone shows it. */
@Composable
private fun SponsoredCard(ad: SponsoredItem, model: MediaListViewModel) {
    val s = LocalStrings.current
    val toast = rememberToast()
    var reportOptions by remember(ad.messageId) { mutableStateOf<Pair<String, List<SponsoredReportOption>>?>(null) }

    fun report(item: SponsoredItem, optionId: ByteArray) {
        model.reportSponsored(
            item = item,
            optionId = optionId,
            onResult = { outcome ->
                when (outcome) {
                    is SponsoredReportOutcome.Options -> reportOptions = outcome.title to outcome.options
                    SponsoredReportOutcome.Reported -> toast(L.sponsoredReported)
                    SponsoredReportOutcome.AdsHidden -> toast(L.sponsoredHidden)
                    SponsoredReportOutcome.PremiumRequired -> toast(L.sponsoredPremiumRequired)
                    SponsoredReportOutcome.Unavailable -> toast(L.sponsoredUnavailable)
                }
            },
            onFailure = toast,
        )
    }

    // Viewed only once the whole card has been on screen, as on the phone (Telegram: shown messages only).
    Surface(
        shape = MaterialTheme.shapes.large,
        color = Tone.surface,
        modifier = Modifier.fillMaxWidth().seenOnce(ad.messageId) { model.markSponsoredViewed(ad.messageId) },
    ) {
        Row(
            Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (ad.miniThumbnail != null || ad.thumbnailFileId > 0) {
                MediaArt(ad.miniThumbnail, ad.thumbnailFileId, Modifier.width(SPONSORED_ART).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.small)) {}
            }
            Column(Modifier.weight(1f)) {
                Text(ad.label.ifBlank { s.sponsoredLabel }, style = MaterialTheme.typography.labelMedium, color = Tone.muted)
                Text(ad.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(ad.text, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (ad.sponsorUrl.isNotBlank()) {
                PressOutlinedButton(onClick = {
                    model.clickSponsored(ad, media = false, onSuccess = {
                        OpenExternal.browse(ad.sponsorUrl)
                    }, onFailure = toast)
                }) { Text(ad.buttonText.ifBlank { s.commonOpen }) }
            }
            if (ad.canBeReported) {
                TextButton(onClick = { report(ad, byteArrayOf()) }) { Text(s.sponsoredReport, color = Tone.muted) }
            }
        }
    }

    // Telegram answers a first report with the reasons it accepts; the chosen one is sent back
    // the same way, and may itself be answered with a narrower list.
    reportOptions?.let { (title, options) ->
        TmAlertDialog(
            onDismissRequest = { reportOptions = null },
            title = { Text(title.ifBlank { s.sponsoredReportWhy }) },
            text = {
                Column {
                    options.forEach { option ->
                        TextButton(
                            onClick = {
                                reportOptions = null
                                report(ad, option.id)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(option.text, modifier = Modifier.fillMaxWidth()) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { reportOptions = null }) { Text(s.commonCancel) } },
        )
    }
}

/** Whether the grid's note on online metadata is due: lookups on and the note not put away. */
@Composable
private fun metaNoticeShown(state: ShellState): Boolean {
    val online = OnlineMetadata.current ?: return false
    val meta by online.settings.collectAsState()
    // True until the store answers, so the note never flashes up for somebody who put it away.
    val dismissed by state.settings.onlineMetaNoticeDismissed.collectAsState(initial = true)
    return MetaNotice.shouldShow(meta.enabled, dismissed)
}

/**
 * The one-time invite for a viewer whose online metadata is off from an older version, when off
 * was the default (see [MetaNotice.shouldInvite]), the phone's and television's OnlineMetaInvite.
 * Not over the setup after sign in. Not now, Escape or a click outside all
 * answer it, and it is never asked again.
 */
@Composable
internal fun MetaInviteDialog(state: ShellState) {
    val online = OnlineMetadata.current ?: return
    val meta by online.settings.collectAsState()
    // Seen until the stores answer, so it never flashes up for somebody who already answered.
    val seen by state.settings.onlineMetaInviteSeen.collectAsState(initial = true)
    val settingUp by state.settings.setupPending.collectAsState(initial = true)
    var answered by remember { mutableStateOf(false) }
    if (answered || settingUp || !MetaNotice.shouldInvite(meta, seen)) return
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    fun answer(turnOn: Boolean) {
        answered = true
        if (turnOn) online.setEnabled(true)
        scope.launch { val _ = runCatchingCancellable { state.settings.markOnlineMetaInviteSeen(turnedOn = turnOn) }.logFailure("MediaGrid", "markOnlineMetaInviteSeen") }
    }
    TmAlertDialog(
        onDismissRequest = { answer(turnOn = false) },
        icon = { Icon(TmIcons.Image, contentDescription = null, tint = Tone.accent) },
        title = { Text(s.metadataInviteTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(s.metadataInviteBody)
                com.tmplayer.ui.components.ServiceBadgeRow(
                    listOf(
                        com.tmplayer.ui.components.Service.Tmdb,
                        com.tmplayer.ui.components.Service.TvMaze,
                        com.tmplayer.ui.components.Service.AniList,
                    ),
                )
            }
        },
        confirmButton = { TextButton(onClick = { answer(turnOn = true) }) { Text(s.metadataInviteTurnOn) } },
        dismissButton = { TextButton(onClick = { answer(turnOn = false) }) { Text(s.metadataInviteNotNow) } },
    )
}

/**
 * The grid's one-time note on online metadata, the phone's and television's OnlineMetaNotice:
 * posters and overviews are looked up by each video's cleaned title, and nothing else is sent.
 * Keep puts it away; Turn off switches lookups off as Settings, Online metadata does, puts it away
 * and says where to turn them back on.
 */
@Composable
internal fun MetaNoticeCard(state: ShellState, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    val toast = rememberToast()
    val scope = rememberCoroutineScope()
    fun dismiss() {
        scope.launch { val _ = runCatchingCancellable { state.settings.setOnlineMetaNoticeDismissed() }.logFailure("MediaGrid", "setOnlineMetaNoticeDismissed") }
    }
    // The floating chrome's own look (its shadow, fill and edge), as it floats over the posters.
    val shape = RoundedCornerShape(NOTICE_CORNER)
    Box(
        modifier
            .shadow(FloatingChrome.Shadow, shape)
            .clip(shape)
            .background(FloatingTone.menu)
            .border(floatingBorder(), shape),
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(TmIcons.Image, contentDescription = null, tint = Tone.accent, modifier = Modifier.size(20.dp))
            Text(s.gridMetaNotice, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                OnlineMetadata.current?.setEnabled(false)
                dismiss()
                toast(s.gridMetaNoticeTurnedOff)
            }) { Text(s.gridMetaNoticeTurnOff) }
            TextButton(onClick = { dismiss() }) { Text(s.gridMetaNoticeKeep) }
        }
    }
}

private val PLAY_KEYS = setOf(Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.P)

/** The keys that tick a poster while a selection is up, instead of playing it. */
private val TICK_KEYS = setOf(Key.Enter, Key.NumPadEnter, Key.Spacebar)
// From OsInfo rather than os.name, which the browser build has no answer for: a Mac browser
// gets Cmd+click and Ctrl+click as the Mac app does.
internal val IS_MAC: Boolean get() = com.tmplayer.desktop.os.OsInfo.isMac
private const val HOVER_INTENT_MS = 300L
private const val LOAD_AHEAD = 8

/** Posters a filtered grid lists before it counts as long enough to scroll ([com.tmplayer.data.VideoFaceting.mayAutoLoad]). */
private const val AUTO_SCREENFUL = 12

/**
 * The width a tile asks for on a chat's page: a step larger than the other grids' default, since
 * the page is the posters alone, with no size buttons of its own.
 */
internal val CHAT_POSTER_WIDTH = POSTER_STEPS[2]

/** The posters note's widest, its gap to the first row and its corners. */
private val NOTICE_WIDTH = 760.dp
private val NOTICE_GAP = 12.dp
private val NOTICE_CORNER = 20.dp

/** A film or show poster's width, as a share of the toolbar's poster size step. */
internal const val POSTER_SHARE = 0.75f


/** How much wider a Continue watching card is than a poster. */
private const val CONTINUE_WIDTH = 1.25f

/** A sponsored message's picture: 16:9 like every other, about the height its three lines take. */
private val SPONSORED_ART = 112.dp

/** A value worked out off the main thread, so "not answered yet" and "answered null" differ. */
private class Computed<T>(val value: T)


/**
 * A chat's compressed files under its videos ([com.tmplayer.data.Archives]): what TMPlayer met
 * among the chat's documents and cannot play, each with why, so a chat of ZIPs does not read as
 * an empty one. A click says the reason again as a message.
 */
@Composable
internal fun ArchiveList(archives: List<com.tmplayer.data.ArchiveFile>, noVideos: Boolean, onExplain: (String) -> Unit) {
    if (archives.isEmpty()) return
    val s = LocalStrings.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (noVideos) Text(s.browseNoPlayableVideos, style = MaterialTheme.typography.titleMedium)
        Text(s.gridArchivesHeading(archives.size), color = Tone.muted, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(4.dp))
        archives.forEach { file ->
            val size = file.sizeBytes.takeIf { it > 0 }?.let { s.messages.formatter.bytes(it) }
            androidx.compose.material3.Surface(
                onClick = { onExplain(file.reason) },
                shape = MaterialTheme.shapes.medium,
                color = Tone.surface,
                modifier = Modifier.fillMaxWidth().alpha(0.78f),
            ) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(TmIcons.Archive, contentDescription = null, tint = Tone.muted, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(file.fileName.ifBlank { com.tmplayer.data.Archives.label(file.kind) }, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text(file.reason, color = Tone.muted, style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(listOfNotNull(com.tmplayer.data.Archives.badge(file.fileName) ?: com.tmplayer.data.Archives.label(file.kind), size).joinToString(" · "), color = Tone.muted, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
