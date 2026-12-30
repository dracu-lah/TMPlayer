package com.tmplayer.ui.browse

import com.tmplayer.ui.components.movesList
import androidx.compose.foundation.layout.asPaddingValues
import com.tmplayer.ui.components.TmButtonGlyph
import com.tmplayer.ui.components.skeletonSemantics
import com.tmplayer.ui.components.FastScroller
import com.tmplayer.ui.components.bottomFade
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.components.rememberLessMotion
import com.tmplayer.ui.components.pressScale
import com.tmplayer.ui.components.Micro
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.material3.ripple
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.togetherWith
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import com.tmplayer.ui.components.showTimed
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tmplayer.data.AllChatsSearch
import com.tmplayer.data.ChatBrief
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.GlobalSearch
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ResultGroup
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.SearchFilters
import com.tmplayer.data.SearchSort
import com.tmplayer.data.TopicHit
import androidx.compose.ui.graphics.graphicsLayer
import com.tmplayer.ui.components.Spinner
import com.tmplayer.ui.components.secondaryPress
import com.tmplayer.ui.components.holdable
import com.tmplayer.ui.components.TmButton
import com.tmplayer.ui.components.TmSecondaryButton
import com.tmplayer.ui.components.TmSwitch
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.nav.BackHandler
import com.tmplayer.ui.theme.FloatingTone
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.floatingBorder
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.tmplayer.ui.components.SlowAnswerNotice
import com.tmplayer.ui.components.PressIconButton

/** Under this height the idle search shows nothing over the field. */
private val IDLE_LIST_MIN = 120.dp

/**
 * The phone's search across every chat (CP73): a page of its own over the browser, its field
 * docked at the bottom above the keyboard where the bar's magnifier was. It has no close button of
 * its own: Back clears the words while there are any and closes the page on an empty field.
 *
 * Before anything is typed it offers the way back to things: recent chats (starred first), recent
 * searches (fill one in with the arrow, take one off with its cross or a hold, clear them all with
 * a few seconds to undo), and up to three videos to carry on with. Typing lists at once the chats
 * whose names match and the videos this device already knows, then Telegram's answer once the
 * typing settles ([GlobalSearchViewModel]). Each video is one card however many chats it was
 * posted in; a tap opens it as a video's tile does.
 *
 * Back closes the keyboard first (the system does that), then the filter sheet, then clears the
 * words, then closes the search.
 * There is no swipe down to close: the page is a list, and a list is swiped.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun PhoneSearchScreen(
    state: GlobalSearchState,
    text: TextFieldValue,
    onText: (TextFieldValue) -> Unit,
    onSubmit: () -> Unit,
    onClose: () -> Unit,
    /** Goes on the field, which the bar's magnifier grows into. */
    fieldModifier: Modifier,
    chats: List<ChatSummary>,
    favourites: Set<Long>,
    /** Hidden while the kids lock is on, and while searches are not remembered. */
    recentSearches: List<String>,
    continueWatching: List<ResumeRecord>,
    continueArt: (ResumeRecord) -> MediaItem,
    progress: (MediaItem) -> Float?,
    onOpenChat: (ChatSummary) -> Unit,
    /** A topic found by its name: its chat, opened on it ([openOnTopic]). */
    onOpenTopic: (TopicHit) -> Unit = {},
    /** The topics' own Try again ([GlobalSearchViewModel.retryTopics]). */
    onRetryTopics: () -> Unit = {},
    onOpenGroup: (ResultGroup) -> Unit,
    /** Plays (resumes) one copy of a result that has progress, without opening its page. */
    onPlayCopy: (ResultGroup, MediaItem) -> Unit = { _, _ -> },
    onResume: (ResumeRecord) -> Unit,
    onFilters: (SearchFilters) -> Unit,
    onSort: (SearchSort) -> Unit,
    onLoadMore: () -> Unit,
    /** The Try again row after a page failed to load. */
    onRetryMore: () -> Unit = {},
    onRetry: () -> Unit,
    /** "Search my other chats" (HX62): the same words over the chats that were not added, once. */
    onSearchOthers: () -> Unit = {},
    /** The Folder chip's choice, and "Search the rest of" the folder. */
    onFolder: (Int?) -> Unit = {},
    /** The Unread or Archived chip's cross ([GlobalSearchViewModel.clearChip]). */
    onClearChip: () -> Unit = {},
    onSearchFolderRest: () -> Unit = {},
    /** "Where to watch" for a title not in the viewer's chats (HX41), and its close. */
    onWhereToWatch: (com.tmplayer.online.PosterChoice) -> Unit = {},
    onCloseWhereToWatch: () -> Unit = {},
    /** The titles' own Try again ([GlobalSearchViewModel.retryTitles]). */
    onRetryTitles: () -> Unit = {},
    onRemoveRecent: (String) -> Unit,
    /** Clears them all and hands back what was there, for the Undo. */
    onClearRecent: () -> List<String>,
    onRestoreRecent: (List<String>) -> Unit,
    onVoice: (() -> Unit)?,
    listState: LazyListState,
    /** A show held, or one ticked video's dots: its menu (UX-B). */
    onResultMenu: (ResultGroup) -> Unit = {},
    picks: VideoPicks = remember { VideoPicks() },
    /** Videos started or watched ([SeriesWatch.seen]). */
    seen: Set<String> = emptySet(),
    /** Plays one of the viewer's own videos from the chips or the pick. */
    onPlayVideo: (MediaItem) -> Unit = {},
    /** A held idle card or Continue watching line: Home's menu for a video, and for a show. */
    onHoldVideo: (MediaItem) -> Unit = {},
    onHoldShow: (ResultGroup) -> Unit = {},
) {
    com.tmplayer.PerfPage("search")
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var allChats by rememberSaveable(state.query.text) { mutableStateOf(false) }
    var allTopics by rememberSaveable(state.query.text) { mutableStateOf(false) }
    // New words are a new list: nothing ticked is carried over.
    LaunchedEffect(state.query.text) { picks.clear() }

    // Clearing the box empties the results and the sort at once, back to the recent searches, with
    // the cursor in the field and the keyboard up. The filters are this device's and stay (SRCH),
    // said by the Clear filters chip. Back does the same while there is text, and closes the page
    // only on an empty field (there is no separate close button).
    val clear: (Boolean) -> Unit = { keyboardUp ->
        onText(TextFieldValue(""))
        onSort(SearchSort.BestMatch)
        if (keyboardUp) {
            val _ = runCatching { focus.requestFocus() }
            keyboard?.show()
        }
    }
    // Back is how a viewer leaves, and the keyboard is already down when Back reaches the page (the
    // system closes it first), so clearing by Back must not raise it again: that made a typed
    // search take four Backs to leave (Raju 4.8). The cross is a tap in the field, so it keeps it.
    BackHandler { if (text.text.isNotEmpty()) clear(false) else onClose() }

    // The keyboard comes up once the field has finished growing out of the magnifier. Asked for at
    // once, it rose during the growth, and the field chased a spot the keyboard kept moving.
    val entered = LocalSearchEntered.current
    LaunchedEffect(Unit) {
        snapshotFlow { entered() }.first { it }
        val _ = runCatching { focus.requestFocus() }
    }

    val query = text.text
    val library = rememberLibraryView(seen)
    BackHandler(enabled = library.narrowed && query.isEmpty()) { val _ = library.browse.back() }
    val chatType = state.filters.chatType
    val includeArchived = state.filters.includeArchived
    val only = state.onlyChats
    val filteredChats = remember(chats, chatType, includeArchived, only) {
        chats.filter { (only == null || it.id in only) && matchesSearchChatFilters(it, chatType, includeArchived) }
    }
    // A narrowed answer can hold nothing of the chip's chats in its first pages, and no card is
    // then on screen to ask for the next: look a little further before saying there is nothing.
    if (state.chip != null && state.shown.isEmpty() && state.groups.isNotEmpty() && state.groups.size < NARROWED_LOOK) {
        LaunchedEffect(state.groups.size) { onLoadMore() }
    }
    val idle = com.tmplayer.ui.components.rememberIdleLoads(state.idleList, onLoadMore)
    // Every chat's name matched off the main thread, the last answer kept up meanwhile, so the
    // field never waits for it between letters.
    var localChats by remember { mutableStateOf(emptyList<ChatSummary>()) }
    LaunchedEffect(filteredChats, query, favourites) {
        localChats = if (query.isBlank()) emptyList() else withContext(Dispatchers.Default) { GlobalSearch.localChats(filteredChats, query, favourites) }
    }
    // The viewer's own chats only (HX62): no username is looked up on Telegram.
    val chatMatches = localChats
    // A pasted post or invite link (CP79).
    val offer = rememberLinkOffer(query)
    val recentChats = remember(chats, filteredChats, state.chatsFirst, chatType, includeArchived, favourites) {
        val pool = if (state.chatsFirst || chatType != com.tmplayer.data.SearchChatType.All || !includeArchived) filteredChats else chats
        GlobalSearch.recentChats(pool, favourites)
    }
    val briefs = remember(state.chats, chats) { state.chats + chats.associate { it.id to ChatBrief.of(it) } }
    val titleOf: (Long) -> String = { id -> briefs[id]?.title.orEmpty() }
    val allowedChats by com.tmplayer.data.ChatGate.browsing.collectAsState()
    val kidsLocked = com.tmplayer.data.ChatGate.allowed.collectAsState().value != null
    // Read again as Home and the chats list more videos: a search opened before they loaded fills in.
    val knownVersion by com.tmplayer.online.KnownMedia.version.collectAsState()
    // The idle page's rows are read off the main thread: thousands of names, read while the page
    // was built, stood the app still on every opening. The last answer is up at once meanwhile.
    val corrections by com.tmplayer.data.VideoCorrections.state.collectAsState()
    val idleKey = IdleRowsKey(
        known = knownVersion,
        chats = allowedChats,
        kids = com.tmplayer.data.ChatGate.allowed.collectAsState().value,
        account = com.tmplayer.data.Accounts.stamp,
        corrections = corrections,
    )
    var idleRows by remember { mutableStateOf(IdleRows.shownFor(idleKey)) }
    LaunchedEffect(idleKey) {
        idleRows = IdleRows.shownFor(idleKey)
        idleRows = IdleRows.read(idleKey)
    }
    // Asked again here, so an answer of another lock or profile is not drawn even for one frame.
    val idleShown = idleRows?.takeIf { it.key.sameViewer(idleKey) }
    val browse = idleShown?.rows ?: com.tmplayer.data.SearchSuggestions.BrowseRows()
    val matchedPlaceholderTitles = idleShown?.titles.orEmpty()
    val context = androidx.compose.ui.platform.LocalContext.current
    val talkBackOn = remember(context) {
        val am = context.getSystemService(android.content.Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager
        am?.isTouchExplorationEnabled == true
    }
    val placeholder = rememberRotatingSearchPlaceholder(
        defaultHint = s.searchFieldHint,
        matchedTitles = matchedPlaceholderTitles,
        staticOnly = rememberLessMotion() || talkBackOn || kidsLocked || recentSearches.isEmpty(),
    )

    val emptyListState = androidx.compose.foundation.lazy.rememberLazyListState()
    val activeList = if (query.isBlank()) emptyListState else listState
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().background(Tone.background)) {
        // A tablet's or an open foldable's results and field stand in a centred column (U17); zero on a phone.
        val gutter = com.tmplayer.ui.components.largePaneGutter(maxWidth)
        val tabletGrid = maxWidth >= 600.dp
        // On its side the stacked card ran off the screen: its picture alone is taller than the room.
        val bestBeside = if (maxWidth > maxHeight) maxHeight * 0.4f else androidx.compose.ui.unit.Dp.Unspecified
        Column(Modifier.fillMaxSize().imePadding()) {
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().bottomFade({ activeList.canScrollForward }, 20.dp, Tone.background)) {
            // With the keyboard up on a phone on its side only a cut heading fits over the field.
            if (query.isBlank() && maxHeight >= IDLE_LIST_MIN) {
                LazyColumn(
                    state = emptyListState,
                    modifier = Modifier.fillMaxSize().testTag("phone-search-empty"),
                    contentPadding = PaddingValues(start = gutter, end = gutter, bottom = 8.dp),
                ) {
                    item(key = "empty-top", contentType = "empty-top") {
                        Spacer(Modifier.windowInsetsPadding(WindowInsets.statusBars).height(8.dp))
                    }
                    libraryChipsItem(library)
                    emptySearch(
                        chats = if (library.narrowed) emptyList() else recentChats,
                        recent = recentSearches.take(GlobalSearch.RECENT_SHOWN),
                        continueWatching = if (library.narrowed) emptyList() else continueWatching.take(CONTINUE_SHOWN),
                        continueArt = continueArt,
                        browse = if (library.narrowed) com.tmplayer.data.SearchSuggestions.browseRows(emptyList(), allowedChats) else browse,
                        progress = progress,
                        onOpenChat = onOpenChat,
                        onOpenGroup = { keyboard?.hide(); onOpenGroup(it) },
                        onPick = { picked ->
                            onText(TextFieldValue(picked, TextRange(picked.length)))
                            onSubmit()
                        },
                        onFill = { picked -> onText(TextFieldValue("$picked ", TextRange(picked.length + 1))) },
                        onRemove = onRemoveRecent,
                        onClearAll = {
                            val before = onClearRecent()
                            scope.launch {
                                val answer = snackbar.showTimed(s.searchRecentCleared, actionLabel = s.searchUndo)
                                if (answer == SnackbarResult.ActionPerformed) onRestoreRecent(before)
                            }
                        },
                        onResume = onResume,
                        onHoldVideo = { keyboard?.hide(); onHoldVideo(it) },
                        onHoldShow = { keyboard?.hide(); onHoldShow(it) },
                    )
                    libraryResultItems(library, if (tabletGrid) 3 else 2, onPlayVideo)
                }
            } else if (query.isNotBlank()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().movesList(idle).testTag("phone-search-results"),
                    contentPadding = PaddingValues(start = gutter, end = gutter, bottom = 8.dp),
                ) {
                    item(key = "res-top", contentType = "res-top") {
                        Spacer(Modifier.windowInsetsPadding(WindowInsets.statusBars).height(8.dp))
                    }
                    offer?.let { found ->
                        item(key = "res-link-offer", contentType = "res-link-offer") {
                            com.tmplayer.ui.components.ChoiceLine(found.label, detail = found.detail, icon = TmIcons.Send) {
                                keyboard?.hide()
                                onClose()
                                LinkRequests.ask(found.link)
                            }
                        }
                    }
                    results(
                        state = state,
                        chatMatches = chatMatches,
                        allChats = allChats,
                        onShowAllChats = { allChats = true },
                        allTopics = allTopics,
                        onShowAllTopics = { allTopics = true },
                        onOpenTopic = { keyboard?.hide(); onOpenTopic(it) },
                        onRetryTopics = onRetryTopics,
                        briefs = briefs,
                        progress = progress,
                        onOpenChat = onOpenChat,
                        onOpenGroup = { keyboard?.hide(); onOpenGroup(it) },
                        onPlayCopy = { group, copy -> keyboard?.hide(); onPlayCopy(group, copy) },
                        onRetry = onRetry,
                        onRetryMore = onRetryMore,
                        onClearFilters = { onFilters(SearchFilters()) },
                        onShowAllKinds = { onFilters(state.filters.copy(kind = com.tmplayer.data.SearchKind.All)) },
                        onSearchOthers = onSearchOthers,
                        onSearchFolderRest = onSearchFolderRest,
                        onWhereToWatch = { keyboard?.hide(); onWhereToWatch(it) },
                        onRetryTitles = onRetryTitles,
                        onAddChats = { keyboard?.hide(); onClose(); com.tmplayer.ui.browse.AddChatsRequest.ask() },
                        onSearchWord = { word -> onText(TextFieldValue(word, TextRange(word.length))); onSubmit() },
                        linkOnly = GlobalSearch.isLinkOnly(query),
                        tabletGrid = tabletGrid,
                        bestBeside = bestBeside,
                        picking = ResultPicking(picks, progress, { briefs[it]?.title.orEmpty() }, onResultMenu),
                    )
                }
                // A long run of results is one hold away from its end.
                FastScroller(listState)
            }
            }
            state.watching?.let { (title, answer) ->
                WhereToWatchDialog(
                    title = title,
                    answer = answer,
                    looking = state.lookingFor(title),
                    canSearchOthers = state.canSearchOthers,
                    onSearchOthers = onSearchOthers,
                    onRetry = { onWhereToWatch(title) },
                    onClose = onCloseWhereToWatch,
                )
            }

            // Over the field, in the thumb's reach: names the viewer already has that answer the
            // words (SRCH), then the filters once there is something to filter, or a filter is on.
            if (query.isNotBlank()) {
                SuggestionsRow(
                    state.suggestions,
                    onPick = { picked -> onText(TextFieldValue(picked, TextRange(picked.length))); keyboard?.hide(); onSubmit() },
                    modifier = Modifier.padding(top = 6.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp + gutter),
                )
            }
            if (state.folder != null || state.chatsFirst || (query.isNotBlank() && (state.groups.isNotEmpty() || !state.filters.isDefault || state.sort != SearchSort.BestMatch))) {
                SearchFilterChips(
                    filters = state.filters,
                    sort = state.sort,
                    onFilters = onFilters,
                    onSort = onSort,
                    modifier = Modifier.padding(top = 6.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp + gutter),
                    chatsFirst = state.chatsFirst,
                    folder = state.folder,
                    folders = state.folders,
                    onFolder = onFolder,
                    chip = state.chip,
                    onClearChip = onClearChip,
                )
            }

            // While videos are ticked the bar takes the field's place, where the thumb is.
            if (picks.on) {
                keyboard?.hide()
                VideoPickBar(
                    picks = picks,
                    all = state.groups.filterNot { it.isShow }.associate { it.key to ResultPicking(picks, progress, { id -> briefs[id]?.title.orEmpty() }, onResultMenu).picked(it) },
                    onMore = { state.groups.firstOrNull { it.key in picks.picked }?.let(onResultMenu) },
                    onMessage = { said -> scope.launch { snackbar.showTimed(said) } },
                )
            } else Row(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp + gutter, end = 16.dp + gutter, top = 8.dp, bottom = BAR_MARGIN),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SearchField(
                    text = text,
                    // Opened from Chats it says what it searches there (CH-1).
                    placeholder = if (state.chatsFirst) s.searchAllChats else placeholder,
                    onText = onText,
                    onSubmit = { keyboard?.hide(); onSubmit() },
                    onVoice = onVoice,
                    onClear = { clear(true) },
                    modifier = Modifier.weight(1f).then(fieldModifier).focusRequester(focus),
                )
            }
        }
        SearchStatusShade()
        LibraryOverlays(library, titleOf, onPlayVideo)
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).imePadding().navigationBarsPadding().padding(bottom = BAR_HEIGHT + BAR_MARGIN + BAR_GAP))
    }

    // The next page well before the end, the way a chat's grid pages.
    com.tmplayer.ui.components.LoadMoreAhead(
        listState,
        enabled = state.groups.isNotEmpty() && !state.loadingMore && !state.endReached && !state.moreFailed,
        ahead = PAGE_LEAD - 1,
        idle = idle,
        onLoadMore = onLoadMore,
    )

}

/** What the idle page's rows were read from: another of any of these is another answer. */
internal data class IdleRowsKey(
    val known: Int,
    val chats: Set<Long>?,
    val kids: Set<Long>?,
    val account: com.tmplayer.data.AccountStamp,
    val corrections: Map<String, com.tmplayer.data.VideoCorrection>,
) {
    /** Whether an answer for [other] may be drawn here: only the list of known videos moved. */
    fun sameViewer(other: IdleRowsKey): Boolean =
        chats == other.chats && kids == other.kids && account == other.account && corrections == other.corrections
}

internal class IdleRowsAnswer(
    val key: IdleRowsKey,
    val rows: com.tmplayer.data.SearchSuggestions.BrowseRows,
    val titles: List<String>,
)

/**
 * The idle search page's rows and the placeholder's titles, kept between openings. The rows are
 * read once for one [IdleRowsKey]. A change of the kids lock, the allowed chats or the profile
 * drops the kept answer as soon as it is asked for.
 */
internal object IdleRows {
    @androidx.annotation.VisibleForTesting
    var dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Default

    /** How many times the rows were read, for the tests. */
    @androidx.annotation.VisibleForTesting
    @Volatile
    var reads = 0

    @Volatile
    private var last: IdleRowsAnswer? = null

    fun shownFor(key: IdleRowsKey): IdleRowsAnswer? {
        if (last?.key?.sameViewer(key) == false) last = null
        return last
    }

    suspend fun read(key: IdleRowsKey): IdleRowsAnswer {
        val kept = last
        val answer = withContext(dispatcher) {
            val known = com.tmplayer.online.KnownMedia.all()
            val rows = if (kept != null && kept.key == key) {
                kept.rows
            } else {
                reads++
                com.tmplayer.data.SearchSuggestions.browseRows(known, key.chats)
            }
            // The titles are looked up again each time: posters found since the last opening count.
            IdleRowsAnswer(key, rows, matchedPlaceholderTitles(known, key.chats))
        }
        last = answer
        return answer
    }

    @androidx.annotation.VisibleForTesting
    fun forget() {
        last = null
        reads = 0
        dispatcher = Dispatchers.Default
    }
}

/** Results scroll up under the status bar, and this keeps its words readable over them. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.SearchStatusShade() {
    com.tmplayer.ui.components.StatusBarShade(WindowInsets.statusBars.asPaddingValues().calculateTopPadding(), Modifier.align(Alignment.TopCenter))
}

/** The field: a rounded pill with the magnifier, the text, and Clear while there is text or the microphone while there is none. */
@Composable
private fun SearchField(
    text: TextFieldValue,
    placeholder: String,
    onText: (TextFieldValue) -> Unit,
    onSubmit: () -> Unit,
    onVoice: (() -> Unit)?,
    onClear: () -> Unit,
    modifier: Modifier,
) {
    val s = LocalStrings.current
    // While the field has the keyboard its edge and its magnifier take the accent, softly, so the
    // eye finds where the typing goes.
    var focused by remember { mutableStateOf(false) }
    val edge by animateColorAsState(
        if (focused) Tone.accent.copy(alpha = 0.6f) else Color.Transparent,
        Motion.standard(Motion.Fast),
        label = "searchEdge",
    )
    val glass by animateColorAsState(if (focused) Tone.accent else Tone.muted, Motion.standard(Motion.Fast), label = "searchGlass")
    Row(
        modifier
            .onFocusChanged { focused = it.hasFocus }
            .height(BAR_HEIGHT)
            .shadow(BAR_SHADOW, CircleShape)
            .clip(CircleShape)
            .background(FloatingTone.menu)
            .border(floatingBorder(), CircleShape)
            .border(1.5.dp, edge, CircleShape)
            // Clear and the microphone draw a 40 dp circle in a 48 dp target: 8 dp here puts it
            // 12 dp from the round end, as from the top and bottom of the 64 dp pill.
            .padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(TmIcons.Search, contentDescription = null, tint = glass, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(10.dp))
        BasicTextField(
            value = text,
            onValueChange = onText,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = Tone.text),
            cursorBrush = SolidColor(Tone.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (text.text.isEmpty()) {
                        Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = Tone.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    inner()
                }
            },
        )
        // Clear grows in as the first letter is typed and the microphone comes back as the last
        // goes, one turning into the other rather than blinking.
        val end = when {
            text.text.isNotEmpty() -> FieldEnd.Clear
            onVoice != null -> FieldEnd.Voice
            else -> FieldEnd.None
        }
        val still = rememberLessMotion()
        AnimatedContent(
            targetState = end,
            transitionSpec = {
                if (still) {
                    fadeIn(Motion.standard(Motion.Fast)) togetherWith fadeOut(Motion.standard(Motion.Fast))
                } else {
                    (fadeIn(Motion.standard(Motion.Fast)) + scaleIn(Micro.release(), initialScale = 0.5f)) togetherWith
                        (fadeOut(Motion.standard(Motion.Fast)) + scaleOut(Motion.standard(Motion.Fast), targetScale = 0.5f))
                }
            },
            label = "searchFieldEnd",
        ) { shown ->
            when (shown) {
                FieldEnd.Clear -> com.tmplayer.ui.components.IconTip(s.browseClearSearch) {
                    com.tmplayer.ui.components.ClearButton(s.browseClearSearch, onClick = onClear)
                }
                FieldEnd.Voice -> com.tmplayer.ui.components.IconTip(s.browseSearchByVoice) {
                    PressIconButton(onClick = { onVoice?.invoke() }) {
                        Icon(TmIcons.Mic, contentDescription = s.browseSearchByVoice, tint = Tone.muted)
                    }
                }
                FieldEnd.None -> Unit
            }
        }
    }
}

/** What sits at the field's end: Clear while there is text, else the microphone where there is one. */
private enum class FieldEnd { Clear, Voice, None }

/** What an empty search offers (T3.52): recent chats, recent searches, Continue watching, Recently added, Shows and Films. */
@OptIn(ExperimentalFoundationApi::class)
private fun androidx.compose.foundation.lazy.LazyListScope.emptySearch(
    chats: List<ChatSummary>,
    recent: List<String>,
    continueWatching: List<ResumeRecord>,
    continueArt: (ResumeRecord) -> MediaItem,
    browse: com.tmplayer.data.SearchSuggestions.BrowseRows,
    progress: (MediaItem) -> Float?,
    onOpenChat: (ChatSummary) -> Unit,
    onOpenGroup: (ResultGroup) -> Unit,
    onPick: (String) -> Unit,
    onFill: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClearAll: () -> Unit,
    onResume: (ResumeRecord) -> Unit,
    onHoldVideo: (MediaItem) -> Unit,
    onHoldShow: (ResultGroup) -> Unit,
) {
    if (chats.isNotEmpty()) {
        item(key = "empty-chats-h", contentType = "empty-heading") { Heading(LocalStrings.current.searchChatsHeading) }
        item(key = "empty-chats", contentType = "empty-chats-row") {
            // The label grows with the font, and wraps to two lines before it is cut: at twice the font a
            // fixed 64 dp left "Wee..." and "Harb..." for names (phone audit, 2026-11-25).
            val labelWidth = (64f * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceIn(1f, 1.75f)).dp
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(chats, key = { it.id }) { chat ->
                    val chatPress = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                    Column(
                        Modifier.pressScale(chatPress, Micro.PillPressScale).width(labelWidth).clip(RoundedCornerShape(12.dp)).clickable(interactionSource = chatPress, indication = androidx.compose.foundation.LocalIndication.current) { onOpenChat(chat) }.padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        ChatAvatar(ChatBrief.of(chat), 56.dp)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            chat.title, style = MaterialTheme.typography.labelSmall, color = Tone.text, maxLines = 2,
                            overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
    if (recent.isNotEmpty()) {
        item(key = "empty-recent-h", contentType = "empty-recent-h") {
            val s = LocalStrings.current
            Row(
                Modifier
                    .then(if (com.tmplayer.ui.theme.Motion.reduced) Modifier else Modifier.animateItem())
                    .fillMaxWidth()
                    .padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) { Heading(s.browseRecentSearches) }
                TextButton(onClick = onClearAll) { Text(s.searchClearRecent) }
            }
        }
        items(recent, key = { "empty-r-$it" }, contentType = { "empty-recent" }) { entry ->
            val s = LocalStrings.current
            Row(
                Modifier
                    // A search taken off folds away and the rest close up; one added fades in.
                    .then(if (com.tmplayer.ui.theme.Motion.reduced) Modifier else Modifier.animateItem())
                    .fillMaxWidth()
                    .secondaryPress { onRemove(entry) }
                    // no-press: touch row: the ripple is the recipe
                    .combinedClickable(onClick = { onPick(entry) }, onLongClick = { onRemove(entry) })
                    .padding(start = 16.dp, end = 4.dp)
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(TmIcons.History, contentDescription = null, tint = Tone.muted, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(16.dp))
                Text(entry, style = MaterialTheme.typography.bodyLarge, color = Tone.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                com.tmplayer.ui.components.IconTip(s.searchFillIn(entry)) {
                    PressIconButton(onClick = { onFill(entry) }) {
                        Icon(TmIcons.ArrowUpLeft, contentDescription = s.searchFillIn(entry), tint = Tone.muted, modifier = Modifier.size(20.dp))
                    }
                }
                com.tmplayer.ui.components.IconTip(s.searchRemoveRecent(entry)) {
                    PressIconButton(onClick = { onRemove(entry) }) {
                        Icon(TmIcons.Close, contentDescription = s.searchRemoveRecent(entry), tint = Tone.muted, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
    if (continueWatching.isNotEmpty()) {
        item(key = "empty-continue-h", contentType = "empty-heading") { Heading(LocalStrings.current.homeRowContinue) }
        items(continueWatching, key = { "empty-c-${it.chatId}_${it.messageId}" }, contentType = { "empty-continue" }) { record ->
            val item = continueArt(record)
            Row(
                // no-press: touch row: the ripple is the recipe
                Modifier.fillMaxWidth().holdable(
                    remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    onClick = { com.tmplayer.ui.components.SensitiveGate.openOrReveal(item) { onResume(record) } },
                    onHold = { onHoldVideo(item) },
                ).padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ResultPoster(item, Modifier.width(88.dp), fraction = record.fraction())
                Column(Modifier.weight(1f)) {
                    // The name Home's tiles use, not the file's with its dots and handle (Raju 4.6).
                    Text(continueTitle(record), style = MaterialTheme.typography.titleSmall, color = Tone.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (record.chatTitle.isNotBlank()) {
                        Text(record.chatTitle, style = MaterialTheme.typography.bodySmall, color = Tone.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
    browseRow("empty-recent-added", { LocalStrings.current.homeRowRecent }, "search-browse-recent", browse.recentlyAdded, { "ra-${it.id}" }) { media ->
        BrowseRecentCard(media, BROWSE_CARD_WIDTH, progress(media) ?: 0f, onLongClick = { onHoldVideo(media) }) { group ->
            com.tmplayer.data.SourceOrder.arm(media, browse.recentlyAdded)
            onOpenGroup(group)
        }
    }
    browseRow("empty-shows", { LocalStrings.current.gridFilterShows }, "search-browse-shows", browse.shows, { "bs-${it.key}" }) { group ->
        BrowseGroupCard(group, LocalStrings.current.gridFilterShows, BROWSE_CARD_WIDTH, onOpenGroup, onLongClick = { onHoldShow(group) })
    }
    browseRow("empty-films", { LocalStrings.current.searchFilmsHeading }, "search-browse-films", browse.films, { "bf-${it.key}" }) { group ->
        BrowseGroupCard(group, LocalStrings.current.searchFilmsHeading, BROWSE_CARD_WIDTH, onOpenGroup, copies = group.fileCount, onLongClick = { onHoldVideo(group.heldCopy(progress)) })
    }
}

/** One of the idle search's sideways rows (T3.52) under its heading; nothing at all when [entries] is empty. */
private fun <T> androidx.compose.foundation.lazy.LazyListScope.browseRow(
    key: String,
    heading: @Composable () -> String,
    tag: String,
    entries: List<T>,
    entryKey: (T) -> Any,
    card: @Composable (T) -> Unit,
) {
    if (entries.isEmpty()) return
    item(key = "$key-h", contentType = "empty-heading") { Heading(heading()) }
    item(key = key, contentType = "empty-browse-row") {
        LazyRow(
            Modifier.testTag(tag),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(entries, key = entryKey) { card(it) }
        }
    }
}

/** The phone's card width in the idle search's rows. */
private val BROWSE_CARD_WIDTH = 210.dp

/** A show or a film from the viewer's chats in the idle search's rows (T3.52), on the phone and the TV. */
@Composable
internal fun BrowseGroupCard(group: ResultGroup, kindChip: String, width: androidx.compose.ui.unit.Dp, onOpen: (ResultGroup) -> Unit, copies: Int = 1, onLongClick: (() -> Unit)? = null) {
    val item = remember(group) { group.asItem() }
    SearchBrowseCard(
        item = item,
        title = GlobalSearch.titleOf(group),
        onClick = { onOpen(group) },
        width = width,
        showOnly = group.isShow,
        kindChip = kindChip,
        copies = copies,
        onLongClick = onLongClick,
    )
}

/** A recently added video in the idle search's rows, named as Home's tiles name it. */
@Composable
internal fun BrowseRecentCard(media: MediaItem, width: androidx.compose.ui.unit.Dp, progress: Float, onLongClick: (() -> Unit)? = null, onOpen: (ResultGroup) -> Unit) {
    // The copies are no part of a video's equality, so one found later is asked for by their count.
    val group = remember(media, media.versions.size) { ResultGroup("video:${media.id}", listOf(media)) }
    SearchBrowseCard(
        item = media,
        // Named by its own file: a card of several copies would lose an episode's number.
        title = com.tmplayer.data.SeriesShelf.tileTitle(media.copy(versions = emptyList())).ifBlank { media.title },
        onClick = { onOpen(group) },
        width = width,
        progress = progress,
        onLongClick = onLongClick,
    )
}

/** What a Continue watching line calls the video: the tile's name ([SeriesShelf.tileTitle]), the stored title when that reads blank. */
internal fun continueTitle(record: ResumeRecord): String =
    com.tmplayer.data.SeriesShelf.tileTitle(record.toMediaItem()).ifBlank { record.title }

internal fun matchesSearchChatFilters(
    chat: ChatSummary,
    chatType: com.tmplayer.data.SearchChatType,
    includeArchived: Boolean,
): Boolean {
    if (!includeArchived && chat.isArchived) return false
    return when (chatType) {
        com.tmplayer.data.SearchChatType.All -> true
        com.tmplayer.data.SearchChatType.Channels -> chat.kind == com.tmplayer.data.ChatKind.Channel
        com.tmplayer.data.SearchChatType.Groups -> chat.kind == com.tmplayer.data.ChatKind.Group
        com.tmplayer.data.SearchChatType.People ->
            chat.kind == com.tmplayer.data.ChatKind.Direct || chat.kind == com.tmplayer.data.ChatKind.Saved
    }
}

private fun ResumeRecord.fraction(): Float? =
    if (durationMs <= 0) null else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)

/** What a search with text lists: matching chats, then the videos, then how the search is going. */
private fun androidx.compose.foundation.lazy.LazyListScope.results(
    state: GlobalSearchState,
    chatMatches: List<ChatSummary>,
    allChats: Boolean,
    onShowAllChats: () -> Unit,
    allTopics: Boolean,
    onShowAllTopics: () -> Unit,
    onOpenTopic: (TopicHit) -> Unit,
    onRetryTopics: () -> Unit,
    briefs: Map<Long, ChatBrief>,
    progress: (MediaItem) -> Float?,
    onOpenChat: (ChatSummary) -> Unit,
    onOpenGroup: (ResultGroup) -> Unit,
    onPlayCopy: (ResultGroup, MediaItem) -> Unit,
    onRetry: () -> Unit,
    onRetryMore: () -> Unit,
    onClearFilters: () -> Unit,
    onShowAllKinds: () -> Unit = onClearFilters,
    onSearchOthers: () -> Unit,
    onAddChats: () -> Unit,
    onSearchWord: (String) -> Unit,
    onSearchFolderRest: () -> Unit = {},
    onWhereToWatch: (com.tmplayer.online.PosterChoice) -> Unit = {},
    onRetryTitles: () -> Unit = {},
    /** The box holds a pasted post or invite link: its answer is the offer above, not "Nothing found for ''". */
    linkOnly: Boolean = false,
    picking: ResultPicking? = null,
    /** Tablet or open foldable: adaptive 2-column grid of 16:9 result cards (T3.50). */
    tabletGrid: Boolean = false,
    /** A screen wider than tall: the best match's picture this high at most, facts and Play beside it. */
    bestBeside: androidx.compose.ui.unit.Dp = androidx.compose.ui.unit.Dp.Unspecified,
) {
    // Results first (SRCH): the best match over everything, then the chats, topics and titles,
    // then the rest of the videos, which page on at the foot of the list. Opened from the Chats
    // page ([GlobalSearchState.chatsFirst]), the Chats group leads instead.
    val sections = resultSections(state)
    fun bestGroup() {
        sections.best?.let { best ->
            item(key = "res-best-h", contentType = "res-group-header") { ResultGroupHeader(LocalStrings.current.searchSortBest) }
            item(key = "res-best-${best.key}", contentType = "res-top-card") {
                TickedCard(picking?.ticked(best), row = false) {
                    TopResultCard(
                        group = best,
                        chats = briefs,
                        progress = progress,
                        onClick = { if (picking != null) picking.click(best) { onOpenGroup(best) } else onOpenGroup(best) },
                        onPlay = { onPlayCopy(best, best.lead) },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        onHold = picking?.let { { it.hold(best) } },
                        sideBySide = bestBeside != androidx.compose.ui.unit.Dp.Unspecified,
                        artMaxHeight = bestBeside,
                    )
                }
            }
        }
    }
    fun chatsGroup() {
        if (chatMatches.isNotEmpty()) {
            item(key = "res-chats-h", contentType = "res-heading") { Heading(LocalStrings.current.searchChatsHeading) }
            val shown = if (allChats || state.chatsFirst) chatMatches else chatMatches.take(GlobalSearch.CHAT_PREVIEW)
            items(shown, key = { "res-chat-${it.id}" }, contentType = { "res-chat" }) { chat ->
                Row(
                    // no-press: touch row: the ripple is the recipe
                    Modifier.fillMaxWidth().clickable { onOpenChat(chat) }.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    ChatAvatar(ChatBrief.of(chat), 40.dp)
                    Text(chat.title, style = MaterialTheme.typography.bodyLarge, color = Tone.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
            }
            if (!allChats && !state.chatsFirst && chatMatches.size > GlobalSearch.CHAT_PREVIEW) {
                item(key = "res-chats-all", contentType = "res-chats-all") {
                    TextButton(onClick = onShowAllChats, modifier = Modifier.padding(start = 8.dp)) {
                        Text(LocalStrings.current.searchShowAllChats(chatMatches.size))
                    }
                }
            }
        }
    }
    if (state.chatsFirst) {
        chatsGroup()
        bestGroup()
    } else {
        bestGroup()
        chatsGroup()
    }
    val only = state.onlyChats
    topicResults(if (only == null) state else state.copy(topics = state.topics.filter { it.chatId in only }), allTopics, onShowAllTopics, briefs, onOpenTopic, onRetryTopics)
    titleResults(state, briefs, onOpenGroup, onWhereToWatch, onRetryTitles)
    item(key = "res-videos-h", contentType = "res-group-header") {
        ResultGroupHeader(if (state.shown.isEmpty()) LocalStrings.current.searchVideosHeading else videosHeading(sections.rest.size), busy = state.busy)
    }
    searchStatus(state)?.let { status ->
        item(key = "res-status", contentType = "res-status") {
            Column(Modifier.semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }) {
                // Chats streamed one by one: a thin bar over the cards that are already listed, no
                // spinner over them; the line's words change at most once a second.
                val fraction = searchProgressFraction(state)
                if (fraction != null && state.shown.isNotEmpty()) {
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(2.dp),
                        drawStopIndicator = {},
                    )
                }
                Note(rememberThrottled(status, immediate = !state.busy) ?: status, spinner = state.progress == null && (state.stillSearching || state.floodWait > 0)) {
                    // Offline too: the search runs again on its own once back, and this is the way
                    // to ask sooner, so the line is never one with nothing to press.
                    if (searchRetryable(state)) TmSecondaryButton(onClick = onRetry) {
                        TmButtonGlyph(TmIcons.Refresh)
                        Text(LocalStrings.current.commonTryAgain)
                    }
                }
            }
        }
    }
    // What the search covered: said once, with the way to choose chats (HX62) and, over the
    // added chats, the one-off button for the others.
    if (state.everyChatNote) {
        item(key = "res-every-chat", contentType = "res-note") {
            Note(LocalStrings.current.searchEveryChatNote) {
                TmSecondaryButton(onClick = onAddChats) {
                    TmButtonGlyph(TmIcons.PersonAdd)
                    Text(LocalStrings.current.pickerAddMore)
                }
            }
        }
    }
    val shown = state.shown
    searchCountLine(state)?.let { count ->
        item(key = "res-count", contentType = "res-count") {
            // A row that wraps: at twice the font "4 videos in 3 chats" was split into "video" and "s in 3 chats"
            // by the button beside it (phone audit, 2026-11-25); the button goes under the line when there is no room.
            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
            androidx.compose.foundation.layout.FlowRow(
                // Room under the line before the first card, with or without the button beside it.
                Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.Center,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                // The count as chats stream in, told to a screen reader once a second at most.
                Text(
                    rememberThrottled(count, immediate = !state.busy) ?: count,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Tone.muted,
                    modifier = Modifier.semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite },
                )
                if (state.canSearchOthers) {
                    TextButton(onClick = onSearchOthers) { Text(LocalStrings.current.searchOtherChats) }
                }
                state.folder?.takeIf { state.folderRest }?.let { folder ->
                    TextButton(onClick = onSearchFolderRest) { Text(LocalStrings.current.searchFolderRest(folder.title)) }
                }
            }
        }
    }
    when {
        // While the typing settles too, rather than a heading over nothing until Telegram is asked,
        // and while later chats are still read after the first ones found nothing: never an empty
        // page that only says "Still searching" (2026-12-06).
        shown.isEmpty() && state.busy -> {
            items(SKELETONS, key = { "res-sk-$it" }, contentType = { "res-skeleton" }) {
                SearchResultSkeleton(Modifier.padding(horizontal = 8.dp))
            }
            // A first page that will not come: Telegram is slow, with Retry, after the usual wait.
            // Not while chats are counted off one by one: the count says it is moving.
            if ((state.searching || state.stillSearching) && state.progress == null) {
                item(key = "res-slow", contentType = "res-slow") { SlowAnswerNotice(key = state.query, onRetry = onRetry, modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp)) }
            }
        }
        state.tooShort -> Unit
        state.filters.kind == com.tmplayer.data.SearchKind.Chats -> {
            if (GlobalSearch.hasOtherKindResults(state.groups, state.filters, state.query, chatMatches.size)) {
                item(key = "res-other-kinds", contentType = "res-other-kinds") { OtherKindsHint(onShowAllKinds) }
            }
        }
        state.nothingFound -> item(key = "res-none", contentType = "res-none") {
            val s = LocalStrings.current
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val hidden = state.hiddenBy
                val otherKinds = GlobalSearch.hasOtherKindResults(state.groups, state.filters, state.query, chatMatches.size)
                com.tmplayer.ui.components.EmptyArt(
                    if (hidden.isNotEmpty()) TmIcons.FilterHorizontal else TmIcons.SearchRemove,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
                if (otherKinds) {
                    OtherKindsHint(onShowAllKinds)
                }
                val chip = state.chip
                if (hidden.isEmpty() && chip != null && state.groups.isNotEmpty()) {
                    // Videos were found, none of them in the chip's chats.
                    Text(com.tmplayer.i18n.L.searchHiddenByType(chip.label), style = MaterialTheme.typography.bodyLarge, color = Tone.text, textAlign = TextAlign.Center)
                    TmSecondaryButton(onClick = onClearFilters) {
                        TmButtonGlyph(TmIcons.Close)
                        Text(s.searchClearFilters)
                    }
                } else if (hidden.isNotEmpty()) {
                    hidden.forEach { Text(it.message(state), style = MaterialTheme.typography.bodyLarge, color = Tone.text, textAlign = TextAlign.Center) }
                    TmSecondaryButton(onClick = onClearFilters) {
                        TmButtonGlyph(TmIcons.Close)
                        Text(s.searchClearFilters)
                    }
                } else {
                    // A pasted post link is answered by "Open this post" above; its words tidy away to nothing, so no "Nothing found for ''" beside it.
                    if (!linkOnly) Text(state.nothingFoundTitle(s, otherKinds), style = MaterialTheme.typography.titleMedium, color = Tone.text, textAlign = TextAlign.Center)
                    if (!linkOnly) Text(s.searchNoneDetail, style = MaterialTheme.typography.bodyMedium, color = Tone.muted, textAlign = TextAlign.Center)
                    // Nothing in the chats the viewer chose: the way to choose more (HX62), and the
                    // one-off look at the others, rather than a dead end.
                    if (state.noneAddedNote) {
                        Text(s.searchNoneAdded, style = MaterialTheme.typography.bodyMedium, color = Tone.muted, textAlign = TextAlign.Center)
                    }
                    // One main way on and the rest as text links (Raju pass 2, 4.7): two pills with
                    // similar words side by side left the viewer weighing them.
                    state.folder?.takeIf { state.folderRest }?.let { folder ->
                        TextButton(onClick = onSearchFolderRest) { Text(s.searchFolderRest(folder.title)) }
                    }
                    EmptySearchWays(
                        canSearchOthers = state.canSearchOthers,
                        canAddChats = state.canAddChats,
                        word = AllChatsSearch.fallbackQuery(state.query.server),
                        onSearchOthers = onSearchOthers,
                        onAddChats = onAddChats,
                        onSearchWord = onSearchWord,
                    )
                }
            }
        }
        tabletGrid -> {
            val rows = sections.rest.chunked(2)
            items(rows, key = { row -> "res-row-${row.first().key}" }, contentType = { "res-card-grid" }) { pair ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (group in pair) {
                        Box(Modifier.weight(1f)) {
                            ResultCardRow(group, briefs, progress, onOpenGroup, onPlayCopy, animate = false, picking = picking)
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        else -> items(sections.rest, key = { "res-card-${it.key}" }, contentType = { "res-card" }) { group ->
            ResultCardRow(group, briefs, progress, onOpenGroup, onPlayCopy, animate = shown.size <= ANIMATED_RESULTS_MAX, picking = picking)
        }
    }
    if (state.loadingMore) item(key = "res-more", contentType = "res-note") {
        com.tmplayer.ui.components.DetailRowSkeleton(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).skeletonSemantics(LocalStrings.current.gridLoadingMore))
    }
    // The last page failed: said where the spinner was, with Try again, rather than the list
    // quietly stopping short (the chat grid's row, MediaGridScreen).
    if (state.moreFailed && !state.loadingMore) {
        item(key = "res-more-failed", contentType = "res-note") {
            Note(LocalStrings.current.gridMoreFailed) {
                TmSecondaryButton(onClick = onRetryMore) {
                    TmButtonGlyph(TmIcons.Refresh)
                    Text(LocalStrings.current.commonTryAgain)
                }
            }
        }
    }
}

/**
 * The Titles group (HX41): the films and shows TMDB names for the words, each with the copies the
 * viewer has. A tap on one with copies opens its best card, whose lead is the recommended copy;
 * one "Not in your chats" says so and offers Where to watch, whose sheet also holds the one-off
 * search of the other chats. Nothing shows with lookups off or no key: the videos are the answer.
 */
/** One result card on the phone: a tap opens it, Resume plays a film with progress. */
@Composable
private fun androidx.compose.foundation.lazy.LazyItemScope.ResultCardRow(
    group: ResultGroup,
    briefs: Map<Long, ChatBrief>,
    progress: (MediaItem) -> Float?,
    onOpenGroup: (ResultGroup) -> Unit,
    onPlayCopy: (ResultGroup, MediaItem) -> Unit,
    animate: Boolean,
    picking: ResultPicking? = null,
) {
    TickedCard(picking?.ticked(group), row = true) { SearchResultCard(
        group = group,
        chats = briefs,
        progress = progress,
        // Results fade in as they arrive without placement travel or ghost fade-out: sliding
        // placement carried cards over "Still searching..." and "From your recent chats" as rows
        // arrived above them (T2.10, I15).
        modifier = Modifier
            .then(if (animate && !com.tmplayer.ui.theme.Motion.reduced) Modifier.animateItem(placementSpec = null, fadeOutSpec = null) else Modifier)
            .padding(horizontal = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            // no-press: touch row: the ripple is the recipe
            .combinedClickable(onLongClick = picking?.let { { it.hold(group) } }) {
                val open = { com.tmplayer.ui.components.SensitiveGate.openOrReveal(group.asItem()) { onOpenGroup(group) } }
                if (picking != null) picking.click(group, open) else open()
            },
        // A film with progress resumes from its card; a show's page picks its episode.
        trailing = if (group.isShow) null else {
            val copy = group.copies.firstOrNull { (progress(it) ?: 0f) > 0f }
            if (copy == null) null else {
                {
                    val s = LocalStrings.current
                    TextButton(onClick = { onPlayCopy(group, copy) }) {
                        Icon(TmIcons.Play, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(s.commonResume)
                    }
                }
            }
        },
    ) }
}

private fun androidx.compose.foundation.lazy.LazyListScope.titleResults(
    state: GlobalSearchState,
    briefs: Map<Long, ChatBrief>,
    onOpenGroup: (ResultGroup) -> Unit,
    onWhereToWatch: (com.tmplayer.online.PosterChoice) -> Unit,
    onRetryTitles: () -> Unit,
) {
    val hits = state.titleHits
    if (hits.isEmpty() && state.titleLookup != TitleLookup.Unavailable) return
    item(key = "res-titles-h", contentType = "res-group-header") { ResultGroupHeader(if (hits.isEmpty()) LocalStrings.current.searchTitlesHeading else titlesHeading(hits.size)) }
    if (state.titleLookup == TitleLookup.Unavailable) {
        item(key = "res-titles-failed", contentType = "res-note") {
            Note(LocalStrings.current.searchTitlesUnavailable) {
                TmSecondaryButton(onClick = onRetryTitles) {
                    TmButtonGlyph(TmIcons.Refresh)
                    Text(LocalStrings.current.searchTitlesRetry)
                }
            }
        }
    }
    if (hits.isNotEmpty()) {
        item(key = "res-titles-row", contentType = "res-titles-row") {
            SearchTitlesRow(
                hits = hits,
                chats = briefs,
                check = state::checkOf,
                onPick = { hit ->
                    val best = hit.best
                    if (best != null) onOpenGroup(best) else onWhereToWatch(hit.title)
                },
            )
        }
    }
}

/**
 * The Topics group (U14): "Chat > Topic" rows, a few at first and the rest behind Show all, a
 * topic with no videos dimmed and saying so, pinned and closed ones marked. While Telegram is asked
 * a quiet spinner line; when every group refused, the reason with Try again and Send logs; when
 * the budget stopped short of every group, a line saying which were searched.
 */
private fun androidx.compose.foundation.lazy.LazyListScope.topicResults(
    state: GlobalSearchState,
    allTopics: Boolean,
    onShowAllTopics: () -> Unit,
    briefs: Map<Long, ChatBrief>,
    onOpenTopic: (TopicHit) -> Unit,
    onRetryTopics: () -> Unit,
) {
    val hits = state.topics
    val failed = state.topicsError
    if (hits.isEmpty() && failed == null) return
    item(key = "res-topics-h", contentType = "res-heading") { Heading(LocalStrings.current.searchTopicsHeading) }
    val shown = if (allTopics) hits else hits.take(TOPIC_PREVIEW)
    items(shown, key = { "res-topic-${it.key}" }, contentType = { "res-topic" }) { hit -> TopicRow(hit, briefs[hit.chatId]) { onOpenTopic(hit) } }
    if (!allTopics && hits.size > TOPIC_PREVIEW) {
        item(key = "res-topics-all", contentType = "res-topics-all") {
            TextButton(onClick = onShowAllTopics, modifier = Modifier.padding(start = 8.dp)) {
                Text(LocalStrings.current.searchShowAllTopics(hits.size))
            }
        }
    }
    when {
        failed != null -> item(key = "res-topics-failed", contentType = "res-note") { TopicsFailed(failed, onRetryTopics) }
        state.topicsSearching -> item(key = "res-topics-busy", contentType = "res-note") { Note(LocalStrings.current.searchStillSearching, spinner = true) }
        state.topicsPartial -> item(key = "res-topics-partial", contentType = "res-note") {
            Note(LocalStrings.current.searchTopicsPartial(com.tmplayer.data.TopicSearch.CHATS_PER_SEARCH))
        }
    }
}

/** Why every group refused the topic search: the reason, Try again and Send logs, which wrap at a large font. */
@Composable
internal fun TopicsFailed(failed: String, onRetry: () -> Unit) {
    val s = LocalStrings.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(s.searchTopicsFailed(failed), style = MaterialTheme.typography.bodyMedium, color = Tone.muted)
        // Wraps at a large font: Retry and Send logs side by side ran off a narrow phone.
        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TmSecondaryButton(onClick = onRetry) {
                TmButtonGlyph(TmIcons.Refresh)
                Text(s.commonTryAgain)
            }
            com.tmplayer.ui.settings.SendLogsButton()
        }
    }
}

/** One topic found by its name: the chat's picture, "Chat > Topic", and why it may not be worth a tap. */
@Composable
private fun TopicRow(hit: TopicHit, chat: ChatBrief?, onClick: () -> Unit) {
    val s = LocalStrings.current
    val empty = !hit.topic.hasVideos
    Row(
        // no-press: touch row: the ripple is the recipe
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(40.dp).graphicsLayer { alpha = if (empty) 0.5f else 1f }, contentAlignment = Alignment.Center) {
            if (chat != null) ChatAvatar(chat, 40.dp) else Icon(TmIcons.ChatsMany, contentDescription = null, tint = Tone.muted)
        }
        Column(Modifier.weight(1f)) {
            Text(
                topicHitLabel(hit, s),
                style = MaterialTheme.typography.bodyLarge,
                color = if (empty) Tone.muted else Tone.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (empty) Text(s.searchTopicNoVideos, style = MaterialTheme.typography.bodySmall, color = Tone.muted, maxLines = 1)
        }
        if (hit.topic.isPinned) Icon(TmIcons.Pin, contentDescription = s.gridTopicPinned, tint = Tone.muted, modifier = Modifier.size(18.dp))
        if (hit.topic.isClosed) Icon(TmIcons.Lock, contentDescription = s.gridTopicClosed, tint = Tone.muted, modifier = Modifier.size(18.dp))
    }
}

/**
 * A switch and its words as one line that toggles. Toggleable, not clickable: a screen reader then
 * says on or off, which a plain click with a state-less [Switch] inside it never did. A floor of
 * 56 dp rather than a fixed height, so a label that wraps at a large font is not cut.
 */
@Composable
internal fun SwitchLine(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val tick = com.tmplayer.ui.components.rememberToggleTick()
    Row(
        Modifier
            .fillMaxWidth()
            // no-press: touch row: the ripple is the recipe
            .toggleable(value = on, role = Role.Switch) { tick(it); onChange(it) }
            .padding(horizontal = 16.dp)
            .heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = Tone.text, modifier = Modifier.weight(1f))
        TmSwitch(checked = on, onCheckedChange = null)
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = Tone.muted, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp))
}

@Composable
private fun Note(text: String, spinner: Boolean = false, action: (@Composable () -> Unit)? = null) {
    // At a large font the words and the button no longer fit side by side: the words get the
    // whole width and the button sits under them, at the end.
    val stacked = action != null && LocalDensity.current.fontScale > 1.15f
    if (stacked) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (spinner) Spinner(size = 18.dp, strokeWidth = 2.dp)
                Text(text, style = MaterialTheme.typography.bodyMedium, color = Tone.muted, modifier = Modifier.weight(1f))
            }
            action?.invoke()
        }
        return
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (spinner) Spinner(size = 18.dp, strokeWidth = 2.dp)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Tone.muted, modifier = Modifier.weight(1f, fill = false))
        action?.invoke()
    }
}

/** Topics listed before Show all: the group is a way into a chat, not a second results list. */
private const val TOPIC_PREVIEW = 4

/** Videos to carry on with on an empty search: three is a glance, more is History. */
private const val CONTINUE_SHOWN = 3

private const val PAGE_LEAD = 6

/** The longest list of results that slides to a new order rather than being redrawn in it. */
private const val ANIMATED_RESULTS_MAX = 300

private val SKELETONS = List(5) { it }

/**
 * What a search that found nothing offers: the other chats when only the added ones were searched,
 * then Add chats, then the word it could try instead. The first is the page's one primary button, the others text links at least 48 dp tall.
 */
@Composable
internal fun EmptySearchWays(
    canSearchOthers: Boolean,
    word: String?,
    onSearchOthers: () -> Unit,
    onAddChats: () -> Unit,
    onSearchWord: (String) -> Unit,
    /** False with All chats on: every chat counts, so there is nothing to add. */
    canAddChats: Boolean = true,
) {
    val s = LocalStrings.current
    val ways = buildList {
        if (canSearchOthers) add(s.searchOtherChats to onSearchOthers)
        if (canAddChats) add(s.pickerAddMore to onAddChats)
        word?.let { add(s.searchSearchFor(it) to { onSearchWord(it) }) }
    }
    ways.forEachIndexed { index, (label, go) ->
        if (index == 0) {
            TmButton(onClick = go) { Text(label) }
        } else {
            TextButton(onClick = go, modifier = Modifier.heightIn(min = 48.dp)) { Text(label) }
        }
    }
}
