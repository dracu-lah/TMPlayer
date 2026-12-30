package com.tmplayer.desktop.ui

import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusGroup
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.ui.components.fromSkeleton
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.size
import com.tmplayer.ui.components.edgeFade
import com.tmplayer.ui.browse.ChatFilter
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import com.tmplayer.desktop.os.OsInfo
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Focus
import com.tmplayer.ui.theme.FocusVisibility
import com.tmplayer.ui.components.ScrollToTop
import com.tmplayer.ui.components.FastScroller
import com.tmplayer.ui.components.TmDropdownMenu
import com.tmplayer.ui.components.TmFilterChip
import com.tmplayer.ui.components.UiState
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tmplayer.data.ChatSummary
import com.tmplayer.ui.browse.BrowseSection
import com.tmplayer.ui.browse.BrowseTab
import com.tmplayer.ui.browse.ChatListViewModel
import com.tmplayer.ui.browse.isSelected
import com.tmplayer.ui.components.rememberToast
import com.tmplayer.ui.theme.Avatar
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.launch

/**
 * The chat list: the shared [ChatListViewModel], the Chats filter chips (the order, then All, the
 * viewer's Telegram folders, Unread, Channels, Groups, People and Archived, the same
 * [com.tmplayer.ui.browse.chatPageChips] as the phone and the TV),
 * and a search that ranks with the same fuzzy matcher. In a narrow window, which has no side bar,
 * a second row above picks Chats, Saved Messages or a folder. With [favouritesOnly] it is the
 * Favourites page: the starred chats and no chips.
 */
@Composable
fun ChatsPage(
    state: ShellState,
    model: ChatListViewModel,
    favouritesOnly: Boolean,
) {
    val s = LocalStrings.current
    val ui by model.state.collectAsState()
    // The chat list's order is kept live while this page is seen, not under the player.
    androidx.compose.runtime.DisposableEffect(state.playerUp) {
        val gone = if (state.playerUp) null else com.tmplayer.ui.browse.ChatOrderWatch.show()
        onDispose { gone?.invoke() }
    }
    val favourites by state.settings.favorites.collectAsState(initial = emptySet())
    // "All chats" on (HX86): the row menu offers turning it off where Remove would be.
    val addedChoice by com.tmplayer.data.AddedChats.choice.collectAsState()
    var query by rememberSaveable(favouritesOnly) { mutableStateOf("") }
    val toast = rememberToast()
    val undoToast = com.tmplayer.ui.components.rememberActionToast()
    val scope = rememberCoroutineScope()
    val listState = if (favouritesOnly) androidx.compose.foundation.lazy.rememberLazyListState() else state.chatListState
    val gridState = if (favouritesOnly) androidx.compose.foundation.lazy.grid.rememberLazyGridState() else state.chatGridState
    val surface = remember(listState, gridState) { SwitchingSurface(ListSurface(listState), GridSurface(gridState, { 0 }, { Int.MAX_VALUE })) }
    val nav = rememberKeyboardNav(surface)
    // Back from a chat, the keyboard carries on from that chat's row rather than from nowhere.
    var refocus by remember { mutableStateOf(state.takeChatToRefocus()) }

    // The folder chip chosen, while Telegram still has that folder; its members are read while it shows.
    val folders by com.tmplayer.data.Td.folders.collectAsState()
    val layout by remember(state) { state.settings.homeLayout }.collectAsState(initial = com.tmplayer.data.HomeLayout())
    val marks = com.tmplayer.ui.components.rememberFolderMarks(remember(folders) { com.tmplayer.ui.browse.chipFolders(folders) }, layout.folderMarks)
    val folderStatus by model.folderStatus.collectAsState()
    val chatFolder = if (favouritesOnly) null else com.tmplayer.ui.browse.ChatPageChoice(folder = state.chatFolder).folderIn(folders.filterNot { it.id in com.tmplayer.ui.browse.HiddenFolders.ids })
    com.tmplayer.ui.browse.ChatPageFolderReads(chatFolder != null, folders.map { it.id }) { wanted ->
        if (wanted) model.wantFolders(com.tmplayer.ui.browse.FolderReader.ChatsPage) else model.unwantFolders(com.tmplayer.ui.browse.FolderReader.ChatsPage)
    }

    // Home, History and Favourites have pages of their own.
    val section = if (favouritesOnly) {
        BrowseSection.of(BrowseTab.Favorites)
    } else {
        state.chatSection
    }

    // F5, Ctrl+R and the account menu's Refresh are one asked refresh (WP-40): a second press while it
    // runs is ignored, a flood wait is the line's countdown, and the line over the page's foot says it
    // runs or ended (LS-20).
    val refreshing by model.refreshing.collectAsState()
    val asked = com.tmplayer.ui.components.rememberAskedRefresh(refreshing)
    val refreshChats: () -> Unit = {
        asked.ask {
            val waiting = model.refreshUnlessRateLimited()
            if (waiting > 0) toast(s.chatsRefreshWait(waiting))
        }
    }
    // A show found under the Chats search, its page over the list.
    var openSeries by remember { mutableStateOf<com.tmplayer.data.Series?>(null) }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        // From 900 dp the folders stand down the side, and the chips keep the order and the filters.
        val hiddenFolders = com.tmplayer.ui.browse.HiddenFolders.ids
        val railFolders = remember(folders, hiddenFolders) { com.tmplayer.ui.browse.chipFolders(folders, hiddenFolders) }
        val sideList = !favouritesOnly && railFolders.isNotEmpty() && folderWide()
        // The chat list keeps itself live on its own (HX44): titles, photos, order, unread counts,
        // mutes and a newly appeared chat all arrive through TDLib's own updates. F5 and Ctrl+R
        // refresh it anyway, as Home's do, for anyone who reaches for them.
        RegisterRefresh(state, refreshChats)
        // The page's name alone, at the start like every other page's: the chips under it
        // already say which slice of the list this is, and a line under the name said it again.
        PageHeader(
            title = if (favouritesOnly) s.navFavourites else section.heading,
            actions = {
                // Add or remove chats in one click; not while the setup or the gate is up.
                if (state.chooseChatsAllowed) {
                    com.tmplayer.ui.components.ChooseChatsButton(
                        size = CHOOSE_CHATS_SIZE,
                        shortcut = CHOOSE_CHATS_SHORTCUT,
                        onClick = { state.chooseChats() },
                    )
                }
                SearchField(
                    query = query,
                    onQuery = { query = it },
                    // On the Chats page the words find videos too (CH-1); Favourites lists chats alone.
                    placeholder = if (favouritesOnly) s.chatsSearch else s.searchAllChats,
                    focus = state.searchFocus,
                    modifier = Modifier.widthIn(min = 160.dp, max = 280.dp),
                    onDown = { nav.focus(0) },
                )
            },
        )
        Row(Modifier.fillMaxWidth().weight(1f)) {
        if (sideList) {
            val listed = (ui as? UiState.Content)?.value?.chatsFor(BrowseSection.of(BrowseTab.Chats)).orEmpty()
            val counts = remember(listed) { listed.flatMap { it.folderIds }.groupingBy { it }.eachCount() }
            FolderSideList(
                railFolders,
                marks,
                counts,
                selected = chatFolder,
                onAll = {
                    state.chatFilter = ChatFilter.All
                    state.chatFolder = null
                    state.showChats(BrowseSection.of(BrowseTab.Chats))
                },
                onFolder = { state.showFolderChats(it) },
            )
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
        if (!favouritesOnly) {
            ChoiceChips(
                buildList {
                    if (section.isChats) {
                        val sort = state.chatSort
                        add(
                            Choice("sort", sort.label, sort.icon, selected = false, description = s.browseSortBy(sort.label)) {
                                state.chatSort = sort.toggled
                            },
                        )
                    }
                    // All chats, the viewer's Telegram folders, then TMPlayer's own filters.
                    com.tmplayer.ui.browse.chatPageChips(folders).filterNot {
                        sideList && (it is com.tmplayer.ui.browse.ChatPageChip.Folder || it.choice.filter == ChatFilter.All)
                    }.forEach { chip ->
                        add(
                            Choice(
                                chip.key,
                                chip.label,
                                chip.icon,
                                chip.isSelected(section.isChats, state.chatFilter, chatFolder),
                                mark = (chip as? com.tmplayer.ui.browse.ChatPageChip.Folder)?.let { marks[it.folder.id] },
                            ) {
                                state.chatFilter = chip.choice.filter
                                state.chatFolder = chip.choice.folder
                                state.showChats(BrowseSection.of(BrowseTab.Chats))
                            },
                        )
                    }
                },
            )
        }
        folders.firstOrNull { it.id == chatFolder }?.let { folder ->
            FolderVideosLine(folder.title, marks[folder.id], { state.showFolder(folder.id) }, Modifier.padding(horizontal = pageMargin(), vertical = 4.dp))
        }
        StateBox(ui, onRetry = { model.retry() }, onAction = { action -> action.runOnChatsList { model.load() } }, skeleton = { ChatListSkeleton() }) { data ->
            LaunchedEffect(data.chats) { state.noteChatTitles(data.chats) }
            val filter = state.chatFilter
            val sort = state.chatSort
            val visible = com.tmplayer.ui.browse.rememberFilteredChats(data.chatsFor(section), section, favourites, query, filter, sort, chatFolder)
            val videos = if (favouritesOnly) emptyList() else desktopChatsVideoRows(state, query, filter, data.chats, onOpenSeries = { openSeries = it }, folder = chatFolder)
            if (visible.isEmpty() && videos.isEmpty()) {
                val folderRead = chatFolder?.let { folderStatus.read(it) }
                val noneAdded = com.tmplayer.ui.browse.rememberFolderNoneAdded(chatFolder)
                val next = com.tmplayer.ui.browse.emptyTabNext(section, query, filter, folderRead = folderRead, noneAdded = noneAdded != null)
                val addFolder = rememberGatedFolderAdd(state.settings, toast)
                // Older chats never read may hold what Unread and Archived look for: no final word yet.
                val paging = model.paging.collectAsState().value
                val unsure = com.tmplayer.ui.browse.emptyTabUnsure(section, query, filter, null, folderRead, paging)
                if (videos.isEmpty() && unsure == com.tmplayer.ui.browse.EmptyTabUnsure.Older) {
                    EmptyNote(
                        icon = com.tmplayer.ui.browse.emptyTabIcon(section, query, filter),
                        text = s.browseEmptyOlder,
                        actionLabel = s.browseMoreChats,
                        onAction = { model.loadMoreChats() },
                    )
                } else if (videos.isEmpty() && unsure == com.tmplayer.ui.browse.EmptyTabUnsure.Loading) {
                    EmptyNote(icon = com.tmplayer.ui.browse.emptyTabIcon(section, query, filter), text = s.browseLoadingChats, actionLabel = null, onAction = {})
                } else EmptyNote(
                    icon = when {
                        favouritesOnly && query.isBlank() -> TmIcons.StarOutline
                        else -> com.tmplayer.ui.browse.emptyTabIcon(section, query, filter, folder = folderRead != null)
                    },
                    text = when {
                        query.isNotBlank() -> s.chatsNoMatch(query)
                        favouritesOnly -> s.chatsFavouritesEmpty
                        next == com.tmplayer.ui.browse.EmptyTabNext.AddFolder && noneAdded != null ->
                            s.browseFolderNoneAdded(name = noneAdded.name, count = noneAdded.members.size) + "\n" + s.browseFolderNoneAddedBlurb
                        folderRead == com.tmplayer.ui.browse.FolderRead.Loading -> s.browseFolderLoading
                        folderRead == com.tmplayer.ui.browse.FolderRead.NotLoaded -> s.browseFolderNotLoaded
                        folderRead != null -> s.browseEmptyFolder
                        section.isChats && filter != ChatFilter.All -> s.chatsSectionEmpty(filter.label)
                        else -> s.chatsSectionEmpty(section.label)
                    },
                    // One decision for the three platforms: Search all chats for a search, Go to
                    // Chats for Favourites, Unread, Archived and Saved (emptyTabNext).
                    actionLabel = when (next) {
                        com.tmplayer.ui.browse.EmptyTabNext.SearchAllChats -> s.searchAllChats
                        com.tmplayer.ui.browse.EmptyTabNext.ReadFoldersAgain -> s.commonTryAgain
                        com.tmplayer.ui.browse.EmptyTabNext.GoToChats -> state.goToChatsLabel
                        com.tmplayer.ui.browse.EmptyTabNext.AddFolder -> s.browseAddFolder
                        com.tmplayer.ui.browse.EmptyTabNext.None -> null
                    },
                    secondLabel = if (next == com.tmplayer.ui.browse.EmptyTabNext.AddFolder) s.pickerChooseChats else null,
                    onSecondAction = { com.tmplayer.ui.browse.AddChatsRequest.ask() },
                    onAction = {
                        when (next) {
                            com.tmplayer.ui.browse.EmptyTabNext.SearchAllChats -> state.searchEverywhere(query)
                            com.tmplayer.ui.browse.EmptyTabNext.ReadFoldersAgain -> model.retryFolders()
                            com.tmplayer.ui.browse.EmptyTabNext.AddFolder ->
                                noneAdded?.let(addFolder)
                            else -> {
                                state.chatFilter = ChatFilter.All
                                state.chatFolder = null
                                state.goToChats()
                            }
                        }
                    },
                )
            } else {
                LaunchedEffect(Unit) {
                    val back = refocus ?: return@LaunchedEffect
                    refocus = null
                    nav.focus(visible.indexOfFirst { it.id == back })
                }
                ChatList(
                    foot = videos,
                    chats = visible,
                    favourites = favourites,
                    listState = listState,
                    gridState = gridState,
                    surface = surface,
                    byName = sort == com.tmplayer.ui.browse.ChatSort.Name,
                    paging = model.paging.collectAsState().value,
                    onMoreChats = model::loadMoreChats,
                    nav = nav,
                    onOpen = state::openChat,
                    onStar = { chat -> scope.launch { state.settings.toggleFavorite(chat.id) } },
                    actions = ChatRowActions(
                        allChatsOn = !com.tmplayer.data.AddedChats.removable(addedChoice),
                        settings = state.settings,
                        onTurnOffAll = {
                            val whole = model.wholeList()
                            scope.launch {
                                runCatchingCancellable { state.settings.turnOffAllChats(model.everything.value, whole) }
                                    .onFailure { System.err.println("Chats: turning off All chats failed: $it") }
                            }
                        },
                        onHide = { chat ->
                            // "Remove from TMPlayer": unticked in Add chats, the one list of which
                            // chats show (AddedChats.removing). Gone from the list is the answer; no
                            // toast (user, 2026-10-22). The whole list, before the kids lock, so
                            // under "every chat" the rest of it becomes the choice.
                            val everything = model.everything.value.map { com.tmplayer.data.AddedChat(it.id, it.title) }
                            scope.launch {
                                runCatching { state.settings.removeChat(chat.id, everything) }
                                    .onFailure { System.err.println("Chats: removing a chat failed: $it") }
                            }
                        },
                    ),
                )
            }
        }
        }
        }
    }
    openSeries?.let { series -> SeriesPage(state, series, rememberSeriesWatch(state), onClose = { openSeries = null }) }
    com.tmplayer.ui.components.AskedRefreshLine(
        status = asked.status,
        onRetry = refreshChats,
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp),
    )
    }
}

/** One chip in a [ChoiceChips] row. */
@androidx.compose.runtime.Immutable
internal class Choice(
    val key: String,
    val label: String,
    val icon: ImageVector,
    val selected: Boolean,
    /** What a screen reader says instead of [label], when the label alone is unclear. */
    val description: String? = null,
    /** A Telegram folder's mark, drawn in [icon]'s place. */
    val mark: com.tmplayer.data.FolderMark? = null,
    val onClick: () -> Unit,
)

/**
 * A row of chips under a page's heading: the Chats filters and order, History's two tabs, and in
 * a narrow window the chat sections. Scrolls sideways when the window is too narrow for all of it.
 * [inset] is the room before the first chip: the page margin, or less inside a list that already
 * stands in from the page's edge (Downloads), so the chips start under its headings.
 */
@Composable
internal fun ChoiceChips(choices: List<Choice>, inset: androidx.compose.ui.unit.Dp = pageMargin()) {
    val row = androidx.compose.foundation.lazy.rememberLazyListState()
    LazyRow(
        // The chips that do not fit fade out over the margin, so a cut chip reads as "more this way".
        Modifier.fillMaxWidth().padding(bottom = 4.dp).edgeFade(row, inset, inset, ground = Tone.background),
        state = row,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = inset),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(choices, key = { it.key }) { choice ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // A pick cross-fades the chip into its chosen colours rather than switching them,
                // and the chip gives a little under the press, as on the phone.
                val scheme = MaterialTheme.colorScheme
                val ink by androidx.compose.animation.animateColorAsState(
                    if (choice.selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                    com.tmplayer.ui.theme.Motion.standard(com.tmplayer.ui.theme.Motion.Fast),
                    label = "chipInk",
                )
                val glyph by androidx.compose.animation.animateColorAsState(
                    if (choice.selected) scheme.onSecondaryContainer else scheme.primary,
                    com.tmplayer.ui.theme.Motion.standard(com.tmplayer.ui.theme.Motion.Fast),
                    label = "chipIcon",
                )
                TmFilterChip(
                    selected = choice.selected,
                    onClick = choice.onClick,
                    label = { Text(choice.label, maxLines = 1) },
                    // The chosen chip's glyph fills in with a drop, as the bar's do.
                    leadingIcon = {
                        if (choice.mark != null) {
                            com.tmplayer.ui.components.FolderMarkTile(choice.mark, 20.dp)
                        } else {
                            com.tmplayer.ui.components.SelectableIcon(choice.icon, selected = choice.selected, tint = glyph, size = 18.dp)
                        }
                    },
                    colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
                        containerColor = androidx.compose.ui.graphics.Color.Transparent,
                        selectedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                        labelColor = ink,
                        selectedLabelColor = ink,
                        iconColor = glyph,
                        selectedLeadingIconColor = glyph,
                    ),
                    modifier = Modifier.then(
                        choice.description?.let { words -> Modifier.semantics { contentDescription = words } } ?: Modifier,
                    ),
                )
                // The order is a different kind of control from the filters after it.
                if (choice.key == "sort") Box(Modifier.width(1.dp).height(24.dp).background(Tone.outline))
            }
        }
    }
}

/** The pad for what [gate] holds, in a window of its own. */
@Composable
internal fun KidsPinDialog(gate: com.tmplayer.ui.lock.KidsPinGate, settings: SettingsStore) {
    if (gate.asking) {
        androidx.compose.ui.window.Dialog(onDismissRequest = gate::drop) {
            com.tmplayer.ui.lock.KidsPinPad(gate, settings, Modifier.width(380.dp).height(600.dp).background(Tone.background))
        }
    }
}

/** "Add folder", behind the gate for chat changes. */
@Composable
internal fun rememberGatedFolderAdd(
    settings: SettingsStore,
    say: (String) -> Unit,
    add: (com.tmplayer.ui.browse.FolderNoneAdded) -> Unit = { com.tmplayer.ui.browse.addWholeFolder(settings, it, say) },
): (com.tmplayer.ui.browse.FolderNoneAdded) -> Unit {
    val gate = com.tmplayer.ui.lock.rememberKidsPinGate(settings, chats = com.tmplayer.data.ChatsUnlock.unlocked)
    KidsPinDialog(gate, settings)
    return { folder -> gate.run { add(folder) } }
}

/**
 * What a chat row can do besides open and star (HX30: nothing here changes the chat in Telegram
 * itself any more; pinning, muting, archiving and marking read all stayed there).
 */
internal class ChatRowActions(
    /** "Remove from TMPlayer": unticks the chat in Add chats ([com.tmplayer.data.AddedChats.removing]); null leaves the entry out. */
    val onHide: ((ChatSummary) -> Unit)? = null,
    /**
     * "Turn off All chats", which takes Remove's place while that switch is on (HX86): every chat is
     * shown by choice, so none is carved out of it. Null leaves the entry out.
     */
    val onTurnOffAll: (() -> Unit)? = null,
    /** "All chats" is on: H and the menu turn it off ([onTurnOffAll]) instead of removing ([onHide]). */
    val allChatsOn: Boolean = false,
    /** Where the PIN is asked before [onHide] or [onTurnOffAll] runs; without it they do not run under the kids lock. */
    val settings: SettingsStore? = null,
) {
    /** These actions with what changes which chats show waiting on [gate]. */
    fun behind(gate: com.tmplayer.ui.lock.KidsPinGate) = ChatRowActions(
        onHide = onHide?.let { hide -> { chat -> gate.run { hide(chat) } } },
        onTurnOffAll = onTurnOffAll?.let { off -> { gate.run(off) } },
        allChatsOn = allChatsOn,
        settings = settings,
    )
}

/**
 * The rows themselves, with a scrollbar and the keyboard of [KeyboardNav]: Up and Down a row,
 * Home and End, Page Up and Page Down, Enter opens, S stars, H hides, P pins, M mutes, A archives, R marks
 * read, and the menu key or Shift+F10 opens the row's menu (as a right click does). Split from
 * [ChatsPage] so the UI tests can drive it without TDLib.
 */
@Composable
internal fun ChatList(
    chats: List<ChatSummary>,
    favourites: Set<Long>,
    listState: LazyListState,
    nav: KeyboardNav,
    onOpen: (ChatSummary) -> Unit,
    onStar: (ChatSummary) -> Unit,
    actions: ChatRowActions = ChatRowActions(),
    /** Listed by name: the fast scroller's bubble gives the letter. */
    byName: Boolean = false,
    /** Whether Telegram may hold older chats than were read, and whether they are on their way. */
    paging: com.tmplayer.ui.browse.ChatPaging = com.tmplayer.ui.browse.ChatPaging(),
    /** Reads the next chats, as the list's end comes near. */
    onMoreChats: () -> Unit = {},
    /** The wide window's grid, and the surface the keyboard follows between it and the list. */
    gridState: androidx.compose.foundation.lazy.grid.LazyGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState(),
    surface: SwitchingSurface = remember(listState, gridState) { SwitchingSurface(ListSurface(listState), GridSurface(gridState, { 0 }, { Int.MAX_VALUE })) },
    /** Full width lines under the last chat: the videos of the Chats search (CH-1). */
    foot: List<com.tmplayer.ui.browse.FootRow> = emptyList(),
) {
    val more = paging.more && !paging.loading && paging.failure == null
    val pinGate = com.tmplayer.ui.lock.rememberKidsPinGate(actions.settings, chats = com.tmplayer.data.ChatsUnlock.unlocked)
    val guarded = remember(actions) { actions.behind(pinGate) }
    val pinSettings = actions.settings
    if (pinSettings != null) KidsPinDialog(pinGate, pinSettings)
    // A narrow window keeps the rows. A wide one has room for two or more columns of cards, so the
    // page fills its width instead of leaving the right of every row empty (user, 2026-10-27).
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth - pageMargin() * 2 >= ChatCardMin * 2 + ChatCardGap
        SideEffect { surface.wide = wide }
        val footer: @Composable () -> Unit = {
            com.tmplayer.ui.components.PageFoot(paging.loading, paging.failure, onMoreChats, Modifier.padding(horizontal = ChatRowInset)) {
                MoreChatsSkeleton()
            }
        }
        val count by rememberUpdatedState(chats.size)
        val byId = remember(chats) { chats.associateBy { it.id } }
        // The videos under the chats (CH-1): Down from the last row goes on into them, Up comes back.
        val footKeys = remember(foot) { foot.map { it.key }.filter { it.startsWith("videos-") && it != "videos-heading" && it != "videos-status" } }
        val footFocus = remember { mutableMapOf<String, FocusRequester>() }
        var footAt by remember { mutableStateOf<String?>(null) }
        var footPending by remember { mutableStateOf<String?>(null) }
        val scope = rememberCoroutineScope()
        fun toFoot(key: String) {
            footPending = key
            // The chats, then the footer while it is there, then the foot's lines.
            val item = count + (if (paging.loading || paging.failure != null) 1 else 0) + foot.indexOfFirst { it.key == key }
            val shown = if (wide) gridState.layoutInfo.visibleItemsInfo.any { it.index == item } else listState.layoutInfo.visibleItemsInfo.any { it.index == item }
            if (!shown) scope.launch { if (wide) gridState.scrollToItem(item) else listState.scrollToItem(item) }
        }
        val footArrows = Modifier.onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown || event.isCtrlPressed || event.isAltPressed || event.isMetaPressed || event.isShiftPressed) {
                return@onPreviewKeyEvent false
            }
            val at = footKeys.indexOf(footAt)
            val down = event.key == Key.DirectionDown
            val up = event.key == Key.DirectionUp
            val columns = surface.columns().coerceAtLeast(1)
            when {
                down && at >= 0 -> footKeys.getOrNull(at + 1)?.let { toFoot(it) }
                up && at > 0 -> toFoot(footKeys[at - 1])
                up && at == 0 -> nav.focus(count - 1)
                down && footKeys.isNotEmpty() && nav.current >= 0 && nav.current / columns == (count - 1) / columns -> toFoot(footKeys.first())
                else -> return@onPreviewKeyEvent false
            }
            true
        }
        // With no chat matching, the search field's Down lands on the first video.
        LaunchedEffect(nav.pending, footKeys) {
            if (count == 0 && nav.pending == 0 && footKeys.isNotEmpty()) {
                nav.pending = null
                toFoot(footKeys.first())
            }
        }
        val footLine: @Composable (com.tmplayer.ui.browse.FootRow) -> Unit = { row ->
            if (row.key !in footKeys) {
                row.content()
            } else {
                val focus = footFocus.getOrPut(row.key) { FocusRequester() }
                LaunchedEffect(footPending) {
                    if (footPending != row.key) return@LaunchedEffect
                    val _ = runCatching { focus.requestFocus() }
                    footPending = null
                }
                Box(
                    Modifier
                        .focusRequester(focus)
                        .onFocusChanged { if (it.hasFocus) footAt = row.key else if (footAt == row.key) footAt = null }
                        .focusGroup(),
                ) { row.content() }
            }
        }
        val label: ((Any) -> String?)? = if (byName) ({ key -> byId[key]?.let { com.tmplayer.ui.browse.ScrollLabels.letter(it.title) } }) else null
        if (wide) {
            com.tmplayer.ui.components.LoadMoreAhead(gridState, more, onLoadMore = onMoreChats)
            LazyVerticalGrid(
                columns = GridCells.Adaptive(ChatCardMin),
                state = gridState,
                modifier = Modifier.fillMaxSize().fromSkeleton().padding(end = 12.dp).then(footArrows).navKeys(nav) { count }.remembersRemoteItem(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = pageMargin(),
                    end = pageMargin(),
                    top = 8.dp,
                    bottom = 8.dp + com.tmplayer.ui.components.LocalBottomChrome.current,
                ),
                horizontalArrangement = Arrangement.spacedBy(ChatCardGap),
                verticalArrangement = Arrangement.spacedBy(ChatCardGap),
            ) {
                itemsIndexed(chats, key = { _, it -> it.id }) { index, chat ->
                    ChatRow(
                        chat = chat,
                        favourite = chat.id in favourites,
                        modifier = Modifier.animateItem().navCell(nav, index),
                        onOpen = { onOpen(chat) },
                        onStar = { onStar(chat) },
                        actions = guarded,
                        card = true,
                    )
                }
                if (paging.loading || paging.failure != null) {
                    item(key = "more-chats", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }, contentType = "more-chats") { footer() }
                }
                foot.forEach { row -> item(key = row.key, span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }, contentType = "foot") { footLine(row) } }
            }
            ScrollToTop(gridState)
            FastScroller(gridState, label = label) {
                VerticalScrollbar(rememberScrollbarAdapter(gridState), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        } else {
            // Telegram's older chats read as the end of the list comes near, a screen ahead.
            com.tmplayer.ui.components.LoadMoreAhead(listState, more, onLoadMore = onMoreChats)
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().fromSkeleton().padding(end = 12.dp).then(footArrows).navKeys(nav) { count }.remembersRemoteItem(),
                // The row's own 12 dp inset plus this is the page margin, so the avatars line up with
                // the heading and the chips above them. The rows sit 2 dp apart, so a hovered row and
                // the focused one beside it never run into one block.
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = pageMargin() - ChatRowInset,
                    end = pageMargin() - ChatRowInset,
                    top = 8.dp,
                    // Clear of the floating bar, so the last chat can be scrolled out from under it.
                    bottom = 8.dp + com.tmplayer.ui.components.LocalBottomChrome.current,
                ),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                itemsIndexed(chats, key = { _, it -> it.id }) { index, chat ->
                    ChatRow(
                        chat = chat,
                        favourite = chat.id in favourites,
                        // A chat that moves (pinned, a new post) slides to its place rather than jumping.
                        modifier = Modifier.animateItem().navCell(nav, index),
                        onOpen = { onOpen(chat) },
                        onStar = { onStar(chat) },
                        actions = guarded,
                    )
                }
                if (paging.loading || paging.failure != null) {
                    item(key = "more-chats", contentType = "more-chats") { footer() }
                }
                foot.forEach { row -> item(key = row.key, contentType = "foot") { footLine(row) } }
            }
            ScrollToTop(listState)
            // The hold to scroll handle on a long list (the letter in its bubble when listed by name),
            // the scrollbar on a short one.
            FastScroller(listState, label = label) {
                VerticalScrollbar(rememberScrollbarAdapter(listState), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
internal fun ChatRow(
    chat: ChatSummary,
    favourite: Boolean,
    onOpen: () -> Unit,
    onStar: () -> Unit,
    modifier: Modifier = Modifier,
    actions: ChatRowActions = ChatRowActions(),
    /** A cell of a wide window's grid: the same row, as wide as its column rather than capped. */
    card: Boolean = false,
) {
    val s = LocalStrings.current
    var hasFocus by remember { mutableStateOf(false) }
    // Drawn for the keyboard only: a click opens the chat, and coming back to a ringed row read
    // as a row still selected.
    val focused = hasFocus && FocusVisibility.visible
    var menu by remember { mutableStateOf(false) }
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    // A row the pointer or the keyboard rests on is likely the next chat opened: its first page is
    // fetched behind, so the grid opens with it ([com.tmplayer.data.PageQueries]).
    LaunchedEffect(chat.id, hovered || hasFocus) {
        if (!hovered && !hasFocus) return@LaunchedEffect
        kotlinx.coroutines.delay(com.tmplayer.data.PageQueries.PREFETCH_DWELL_MS)
        com.tmplayer.data.PageQueries.prefetchChat(chat.id)
    }
    // No card at rest: the row is the avatar and the words on the page's ground. Under the pointer
    // or the keyboard it lifts onto the step above, and the keyboard's row also takes the ring.
    val fill = when {
        focused -> Tone.surfaceHigh
        hovered -> Tone.surface
        else -> Color.Transparent
    }
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (card) Modifier else Modifier.widthIn(max = 960.dp))
            .clip(MaterialTheme.shapes.medium)
            .background(fill)
            .hoverable(hover)
            .then(if (focused) Modifier.border(Focus.Edge, Tone.accent, MaterialTheme.shapes.medium) else Modifier)
            .onPointerEvent(PointerEventType.Press) { event ->
                val macContext = CHATS_ON_MAC && event.keyboardModifiers.isCtrlPressed && event.buttons.isPrimaryPressed
                if (event.buttons.isSecondaryPressed || macContext) menu = true
            }
            .then(modifier)
            .onFocusChanged { hasFocus = it.isFocused }
            .onPreviewKeyEvent { event ->
                // Enter opens (the click). The letters are the row's menu, one key each.
                if (GridNav.isMenuKey(event)) {
                    menu = true
                    return@onPreviewKeyEvent true
                }
                if (event.type != KeyEventType.KeyDown || event.isCtrlPressed || event.isMetaPressed ||
                    event.isAltPressed || event.isShiftPressed
                ) {
                    return@onPreviewKeyEvent false
                }
                when (event.key) {
                    Key.S -> onStar()
                    Key.H -> (if (actions.allChatsOn) actions.onTurnOffAll?.invoke() else actions.onHide?.invoke(chat)) ?: return@onPreviewKeyEvent false
                    else -> return@onPreviewKeyEvent false
                }
                true
            }
            // no-press: desktop row: hover and ripple are the recipe
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(horizontal = ChatRowInset, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ChatAvatar(chat.miniThumbnail, chat.photoFileId, chat.title, Avatar.Compact + 8.dp)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    chat.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                // After the name, so a pinned chat's name starts on the same edge as every other's.
                if (chat.isPinned) Icon(TmIcons.Pin, contentDescription = s.chatsPinnedLabel, tint = Tone.muted, modifier = Modifier.size(14.dp))
            }
            Text(chat.kind.label, style = MaterialTheme.typography.bodySmall, color = Tone.muted)
        }
        TipIconButton(
            if (favourite) TmIcons.Star else TmIcons.StarOutline,
            if (favourite) s.chatsUnfavourite else s.chatsFavourite,
            onStar,
            shortcut = "S",
            tint = if (favourite) Tone.caution else Tone.muted,
        )
        Box {
            ChatRowMenu(chat, favourite, menu, onDismiss = { menu = false }, onOpen, onStar, actions)
        }
    }
}

/**
 * The row's menu, the phone's long press menu with the key for each entry beside it. Nothing
 * here changes the chat in Telegram (HX30): the star and hide stay private to this computer.
 */
@Composable
private fun ChatRowMenu(
    chat: ChatSummary,
    favourite: Boolean,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onStar: () -> Unit,
    actions: ChatRowActions,
) {
    val s = LocalStrings.current
    @Composable
    fun entry(label: String, key: String?, icon: ImageVector, detail: String? = null, action: () -> Unit) {
        DropdownMenuItem(
            text = {
                if (detail == null) {
                    Text(label)
                } else {
                    Column(Modifier.widthIn(max = 280.dp).padding(vertical = 6.dp)) {
                        Text(label)
                        Text(detail, color = Tone.muted, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            leadingIcon = { Icon(icon, contentDescription = null) },
            trailingIcon = key?.let { { Text(it, color = Tone.muted, style = MaterialTheme.typography.labelMedium) } },
            onClick = {
                onDismiss()
                action()
            },
        )
    }
    TmDropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        entry(s.commonOpen, s.keysEnter, TmIcons.Folder, action = onOpen)
        entry(
            if (favourite) s.chatsUnfavourite else s.chatsFavourite,
            "S",
            if (favourite) TmIcons.Star else TmIcons.StarOutline,
            action = onStar,
        )
        // Private to this computer too: the chat leaves TMPlayer's lists, never Telegram.
        if (!actions.allChatsOn) {
            actions.onHide?.let { hide -> entry(s.browseRemoveChat, "H", TmIcons.VisibilityOff, s.browseRemoveChatDetailChosen) { hide(chat) } }
        } else {
            actions.onTurnOffAll?.let { off -> entry(s.browseTurnOffAllChats, "H", TmIcons.VisibilityOff) { off() } }
        }
    }
}

/** How far a chat row's avatar sits in from the row's own edge. */
internal val ChatRowInset = 12.dp

/** The narrowest a chat card gets in the wide layout, and the gap between cards. */
private val ChatCardMin = 340.dp
private val ChatCardGap = 12.dp

private val CHATS_ON_MAC: Boolean get() = OsInfo.isMac
