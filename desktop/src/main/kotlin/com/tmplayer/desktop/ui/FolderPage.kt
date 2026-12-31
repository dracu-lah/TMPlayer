package com.tmplayer.desktop.ui

import com.tmplayer.ui.browse.rememberLateShelf
import com.tmplayer.ui.browse.CalmPage
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.ChatSearch
import com.tmplayer.data.FolderBook
import com.tmplayer.data.FolderBooks
import com.tmplayer.data.FolderFeed
import com.tmplayer.data.FolderMark
import com.tmplayer.data.FolderMarkChoice
import com.tmplayer.data.HomeLayout
import com.tmplayer.data.HomeOrder
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.Series
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.VideoCorrection
import com.tmplayer.data.VideoLayout
import com.tmplayer.ui.browse.ChatFilter
import com.tmplayer.ui.browse.ChatListViewModel
import com.tmplayer.ui.browse.FolderIconDialog
import com.tmplayer.ui.browse.FolderOrder
import com.tmplayer.ui.browse.FolderPage
import com.tmplayer.ui.browse.FolderReader
import com.tmplayer.ui.browse.FolderViewModel
import com.tmplayer.ui.browse.ResultGroupHeader
import com.tmplayer.ui.browse.SeriesWatch
import com.tmplayer.ui.browse.TdFolderSource
import com.tmplayer.ui.browse.chipFolders
import com.tmplayer.ui.browse.chipLabel
import com.tmplayer.ui.browse.rememberRecordItem
import com.tmplayer.ui.components.EmptyArt
import com.tmplayer.ui.components.FolderMarkTile
import com.tmplayer.ui.components.MediaGridSkeletonRow
import com.tmplayer.ui.components.PageFoot
import com.tmplayer.ui.components.PressButton
import com.tmplayer.ui.components.PressIconButton
import com.tmplayer.ui.components.PressOutlinedButton
import com.tmplayer.ui.components.ScrollToTop
import com.tmplayer.ui.components.TmDropdownMenu
import com.tmplayer.ui.components.TmFilterChip
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.nav.BackHandler
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** From this window width the Chats page lists the folders down its side and the folder page keeps its search field in the head. */
internal val FOLDER_WIDE: Dp = 900.dp

internal val FOLDER_SIDE_WIDTH = 240.dp
private val SIDE_ROW = 44.dp

private val FOLDER_GAP = 14.dp

/** The most cards in Continue watching and in a chat's row. */
private const val ROW_TILES = 10

/** A row is read once it has stood on screen this long, so a scroll past it asks for nothing. */
private const val ROW_DWELL_MS = 250L

@Composable
internal fun folderWide(): Boolean {
    val window = LocalWindowInfo.current.containerSize
    return with(LocalDensity.current) { window.width.toDp() } >= FOLDER_WIDE
}

/** The folder page's model, held by the shell so that opening a chat over the page reads nothing again. */
@Composable
internal fun rememberFolderModel(state: ShellState, folderId: Int): FolderViewModel =
    rememberViewModel(folderId to com.tmplayer.data.Accounts.stamp) {
        FolderViewModel(
            folderId,
            TdFolderSource(combine(state.settings.minSizeBytes, state.settings.maxSizeBytes) { min, max -> min to max }),
        )
    }

/**
 * A Telegram folder's page on the desktop (folders plan, section 4): the phone's content and order
 * in a window's layout. It closes itself when the folder is deleted or the profile changes.
 */
@Composable
internal fun FolderRoute(state: ShellState, chats: ChatListViewModel, model: FolderViewModel) {
    val page by model.state.collectAsState()
    DisposableEffect(chats) {
        chats.wantFolders(FolderReader.FolderPage)
        onDispose { chats.unwantFolders(FolderReader.FolderPage) }
    }
    LaunchedEffect(model) { model.reopened() }
    LaunchedEffect(page.gone) { if (page.gone) state.closeFolder() }
    // The line back: what failed is asked again.
    val offline = com.tmplayer.ui.browse.LocalOfflineHome.current.offline
    LaunchedEffect(offline) { if (!offline && page.failure != null) model.loadMore() }
    RegisterRefresh(state) { model.refresh() }
    BackHandler(enabled = state.openChat == null) { state.closeFolder() }

    val book by FolderBooks.book.collectAsState()
    val layout by remember(state) { state.settings.homeLayout }.collectAsState(initial = HomeLayout())
    val choices = layout.folderMarks
    val folders = remember(book) { chipFolders(book.folders.map { it.info }) }
    val marks = com.tmplayer.ui.components.rememberFolderMarks(folders, choices)
    val folder = page.folder
    val history by state.settings.continueWatching.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var choosingIcon by remember { mutableStateOf(false) }
    var hiding by remember { mutableStateOf(false) }
    val guard = com.tmplayer.ui.browse.rememberKidsGuard(state.settings)
    val toast = com.tmplayer.ui.components.rememberActionToast()
    val say = com.tmplayer.ui.components.rememberToast()
    if (hiding && folder != null) {
        com.tmplayer.ui.browse.FolderHidden(state.settings, folder.id, folder.title, toast, onUndone = { hiding = false }) {
            hiding = false
            state.closeFolder()
        }
    }
    LaunchedEffect(page.names) { page.names.forEach { (id, name) -> state.noteChatTitle(id, name) } }

    FolderView(
        state = state,
        page = page,
        mark = folder?.let { marks[it.id] },
        watch = rememberSeriesWatch(state),
        continuing = history,
        onHome = folder != null && folder.id in layout.folders && HomeOrder.folderKey(folder.id) !in layout.off,
        offline = offline,
        actions = FolderPageActions(
            back = state::closeFolder,
            more = model::loadMore,
            order = model::setOrder,
            unwatched = model::setUnwatched,
            chatShown = model::wantChat,
            openChats = if (state.chatsInBar) ({ folder?.let { state.showFolderChats(it.id) } }) else null,
            chooseChats = { state.chooseChats() },
            changeIcon = { guard { choosingIcon = true } },
            setOnHome = { on -> guard { folder?.let { scope.launch { state.settings.setHomeFolder(it.id, on) } } } },
            openHere = { guard { folder?.let { scope.launch { state.settings.setOpenOn(it.id) } } } },
            hide = { guard { hiding = true } },
            addFolder = rememberGatedFolderAdd(state.settings, say),
        ),
    )

    if (choosingIcon && folder != null) {
        val choice = choices[folder.id] ?: FolderMarkChoice()
        fun save(next: FolderMarkChoice) {
            scope.launch { state.settings.setFolderMark(folder.id, next) }
        }
        marks[folder.id]?.let { mark ->
            FolderIconDialog(
                title = folder.title,
                mark = mark,
                onGlyph = { save(choice.copy(glyph = it)) },
                onHue = { save(choice.copy(hue = it)) },
                onAutomatic = { save(FolderMarkChoice()) },
                onDismiss = { choosingIcon = false },
            )
        }
    }
}

/** What a press on the folder page asks for. */
internal class FolderPageActions(
    val back: () -> Unit,
    val more: () -> Unit,
    val order: (FolderOrder) -> Unit,
    val unwatched: (Boolean) -> Unit,
    val chatShown: (Long) -> Unit,
    /** Chats on this folder. */
    val openChats: (() -> Unit)?,
    val chooseChats: () -> Unit,
    val changeIcon: () -> Unit,
    val setOnHome: (Boolean) -> Unit,
    val openHere: () -> Unit = {},
    val hide: () -> Unit = {},
    /** "Add folder", offered when none of the folder's chats is added. */
    val addFolder: (com.tmplayer.ui.browse.FolderNoneAdded) -> Unit = {},
)

/**
 * The page itself, drawn from its state alone apart from what every video tile reads from [state].
 * The field in the head narrows the videos already read by name; "Search all chats" goes on from it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FolderView(
    state: ShellState,
    page: FolderPage,
    mark: FolderMark?,
    watch: SeriesWatch,
    continuing: List<ResumeRecord>,
    onHome: Boolean,
    offline: Boolean,
    actions: FolderPageActions,
    wide: Boolean = folderWide(),
) {
    val s = LocalStrings.current
    var query by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    val margin = pageMargin()
    val grid = com.tmplayer.ui.components.rememberAheadGridState()
    // The chat grid's arrangement, off the UI thread; the last one stays up meanwhile. Searching, every file stands alone.
    val corrections by com.tmplayer.data.VideoCorrections.state.collectAsState()
    val calm = remember(page.folder?.id) { CalmPage() }
    SideEffect {
        calm.grid = grid
    }
    // By chat, each chat is its own list on screen, and a search ranks its own: those join at the next arranging.
    val arranged = rememberLateShelf<FolderShelf>(
        page = calm,
        inputs = listOf(page.found, page.unwatched, query, corrections),
        items = page.found,
        cards = { it.entries },
        arrange = {
            val found = page.found
            val unwatched = page.unwatched
            val asked = query
            withContext(Dispatchers.Default) {
                val matched = if (asked.isBlank()) found else found.filter { ChatSearch.matches(it, asked) }
                val entries = FolderFeed.shelf(matched, asked.isBlank(), corrections, unwatched) { watch.finished(it) }
                FolderShelf(found, unwatched, asked, entries)
            }
        },
        also = watch,
        late = page.order != FolderOrder.ByChat && query.isBlank(),
        acrossChats = true,
        playing = { state.nowPlaying != null },
    )
    // False while the list on screen is of an older read: it is neither "nothing left" nor a reason to read on.
    val current = arranged?.let { it.found == page.found && it.unwatched == page.unwatched && it.query == query } == true
    val shelf = arranged?.entries.orEmpty()
    val waiting = page.loading || (shelf.isEmpty() && !current && page.found.isNotEmpty())
    var openSeries by remember(page.folder?.id) { mutableStateOf<Series?>(null) }
    SideEffect { calm.covered = openSeries != null }
    // Posters or detail rows, the device's Layout setting, as on a chat's page.
    val layout by remember(state) { state.settings.videoLayout }.collectAsState(initial = VideoLayout.DEFAULT)
    val rows = layout == VideoLayout.Details
    val byChat = page.order == FolderOrder.ByChat
    val records = remember(continuing, page.chats, query) {
        val here = page.chats.toHashSet()
        if (query.isNotBlank()) emptyList() else continuing.filter { it.chatId in here }.take(ROW_TILES)
    }
    val title = { chatId: Long -> page.names[chatId].orEmpty() }
    val empty = !page.loading && page.videos.isEmpty() && page.failure == null && !page.missed
    // Empty because none of the folder's chats is added: said so, with the way to add them.
    val noneAdded = com.tmplayer.ui.browse.rememberFolderNoneAdded(page.folder?.id)?.takeIf { empty }
    val headerItems = if (records.isEmpty()) 0 else 1
    val cellCount = if (byChat || waiting) 0 else shelf.size
    val nav = rememberKeyboardNav(remember(grid, headerItems, cellCount) { GridSurface(grid, { headerItems }, { cellCount }) })
    if (!byChat) {
        com.tmplayer.ui.components.LoadMoreAhead(grid, enabled = current && page.more && !page.loading && !page.loadingMore) { actions.more() }
    }

    val search: @Composable (Modifier) -> Unit = { modifier ->
        SearchField(
            query = query,
            onQuery = { query = it },
            placeholder = s.foldersSearch,
            focus = state.searchFocus,
            modifier = modifier,
            onDown = { nav.focus(0) },
        )
    }

    // A show's seasons and episodes take the page, as they do from a chat; Close comes back here.
    openSeries?.let { shown ->
        SeriesPage(state, shown, watch, onClose = { openSeries = null })
        return
    }

    Column(Modifier.fillMaxSize()) {
        PageHeader(
            title = page.folder?.title.orEmpty(),
            leading = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val interactions = remember { MutableInteractionSource() }
                    BarTooltip(s.commonBack, "Esc", below = true) {
                        PressIconButton(onClick = actions.back, interactionSource = interactions, modifier = Modifier.keyboardRing(interactions, CircleShape)) {
                            Icon(TmIcons.ArrowBack, contentDescription = s.commonBack)
                        }
                    }
                    if (mark != null) FolderMarkTile(mark, 56.dp)
                }
            },
            actions = {
                if (wide) search(Modifier.width(280.dp))
                PressOutlinedButton(onClick = { actions.setOnHome(!onHome) }) {
                    if (onHome) Icon(TmIcons.Check, contentDescription = null, modifier = Modifier.padding(end = 6.dp).size(18.dp))
                    Text(if (onHome) s.listsOnHome else s.foldersAddToHome, maxLines = 1)
                }
                Box {
                    TipIconButton(TmIcons.MoreVert, s.commonMore, onClick = { menu = true })
                    TmDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        @Composable
                        fun entry(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, action: () -> Unit) {
                            DropdownMenuItem(
                                text = { Text(label) },
                                leadingIcon = { Icon(icon, contentDescription = null) },
                                onClick = {
                                    menu = false
                                    action()
                                },
                            )
                        }
                        page.playNewest(watch.finished)?.let { newest ->
                            entry(s.foldersPlayNewest, TmIcons.Play) { state.openPlayer(newest, startFromBeginning = false) }
                        }
                        entry(if (onHome) s.listsOnHome else s.foldersAddToHome, TmIcons.Home) { actions.setOnHome(!onHome) }
                        entry(s.pickerChooseChats, TmIcons.Chats, actions.chooseChats)
                        entry(s.foldersOpenHere, TmIcons.Home, actions.openHere)
                        entry(s.foldersHide, TmIcons.VisibilityOff, actions.hide)
                        entry(s.foldersChangeIcon, TmIcons.Palette, actions.changeIcon)
                    }
                }
            },
        )
        FlowRow(
            Modifier.fillMaxWidth().padding(start = margin, end = margin, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            if (!empty) {
                PressButton(
                    onClick = { page.playNewest(watch.finished)?.let { state.openPlayer(it, startFromBeginning = false) } },
                    modifier = Modifier.height(SIDE_ROW),
                ) {
                    Icon(TmIcons.Play, contentDescription = null, modifier = Modifier.padding(end = 6.dp).size(18.dp))
                    Text(s.foldersPlayNewest, maxLines = 1)
                }
            }
            actions.openChats?.let { openChats ->
                PressOutlinedButton(onClick = openChats, modifier = Modifier.height(SIDE_ROW)) {
                    Text(s.browseChatsCount(page.chats.size), maxLines = 1)
                }
            }
            if (!empty) {
                TmFilterChip(
                    selected = byChat,
                    onClick = { actions.order(if (byChat) FolderOrder.Newest else FolderOrder.ByChat) },
                    label = { Text(if (byChat) s.foldersByChat else s.gridSortNewest, maxLines = 1) },
                    leadingIcon = { Icon(TmIcons.Sort, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.height(SIDE_ROW),
                )
                TmFilterChip(
                    selected = page.unwatched,
                    onClick = { actions.unwatched(!page.unwatched) },
                    label = { Text(s.gridFilterUnwatched, maxLines = 1) },
                    modifier = Modifier.height(SIDE_ROW),
                )
            }
        }
        if (!wide) search(Modifier.fillMaxWidth().padding(start = margin, end = margin, bottom = 12.dp))
        if (offline) {
            Text(
                s.gridOfflineRefresh,
                style = MaterialTheme.typography.bodyMedium,
                color = Tone.muted,
                modifier = Modifier.padding(start = margin, end = margin, bottom = 8.dp),
            )
        }

        BoxWithConstraints(Modifier.fillMaxSize()) {
            // As many across as a chat's grid has.
            val cell = if (com.tmplayer.ui.components.LocalLandscapeCards.current) CHAT_POSTER_WIDTH else CHAT_POSTER_WIDTH * POSTER_SHARE
            val columns = if (rows) {
                detailRowColumns(maxWidth - margin * 2)
            } else {
                (((maxWidth - margin * 2 + FOLDER_GAP) / (cell + FOLDER_GAP)).toInt()).coerceAtLeast(1)
            }
            val tileWidth = (maxWidth - margin * 2 - FOLDER_GAP * (columns - 1)) / columns
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = grid,
                modifier = Modifier.fillMaxSize().then(calm.watch).navKeys(nav) { cellCount }.remembersRemoteItem(),
                contentPadding = PaddingValues(
                    start = margin,
                    end = margin,
                    top = 4.dp,
                    bottom = 24.dp + com.tmplayer.ui.components.LocalBottomChrome.current,
                ),
                horizontalArrangement = Arrangement.spacedBy(FOLDER_GAP),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                if (records.isNotEmpty()) full("continue") { ContinueRow(state, records, title) }
                when {
                    waiting -> full("loading") {
                        Column(verticalArrangement = Arrangement.spacedBy(FOLDER_GAP)) {
                            repeat(3) { MediaGridSkeletonRow(columns, FOLDER_GAP, dense = false) }
                        }
                    }
                    noneAdded != null -> full("empty") {
                        FolderNote(
                            TmIcons.Video,
                            s.browseFolderNoneAdded(name = noneAdded.name, count = noneAdded.members.size) + "\n" + s.browseFolderNoneAddedBlurb,
                            s.browseAddFolder,
                            second = s.pickerChooseChats,
                            onSecond = actions.chooseChats,
                        ) { actions.addFolder(noneAdded) }
                    }
                    empty -> full("empty") { FolderNote(TmIcons.Video, s.foldersNoVideos) }
                    byChat -> page.chats.forEach { chatId ->
                        full("chat-$chatId") {
                            ChatVideosRow(state, chatId, title(chatId), page, watch, query, columns, tileWidth, corrections, { openSeries = it }, actions.chatShown)
                        }
                    }
                    current && shelf.isEmpty() && query.isNotBlank() -> full("nomatch") {
                        FolderNote(TmIcons.Search, s.chatsNoMatch(query), s.searchAllChats) { state.searchEverywhere(query) }
                    }
                    current && shelf.isEmpty() && page.failure == null && !page.missed -> full("filtered") {
                        FolderNote(TmIcons.Video, s.gridFilterHidesAll(page.videos.size, s.gridFilterUnwatched), s.searchClearFilters) { actions.unwatched(false) }
                    }
                    else -> items(shelf.size, key = { shelf[it].key }) { index ->
                        Box(Modifier.animateItem()) {
                            FolderTile(state, shelf[index], watch, title, { openSeries = it }, nav, index, rows)
                        }
                    }
                }
                if (!byChat && !page.loading && (page.loadingMore || page.failure != null)) {
                    full("foot") {
                        PageFoot(page.loadingMore, page.failure, onRetry = actions.more) { MediaGridSkeletonRow(columns, FOLDER_GAP, dense = false) }
                    }
                }
                if (page.missed) full("missed") { FolderLine(s.chatsSomeNotLoaded) }
                if (page.failure == null && page.full) full("older") { FolderLine(s.foldersOlderInChats) }
                if (page.chats.size >= FolderBook.MAX_MEMBERS) full("cut") { FolderLine(s.foldersNewestFrom(page.chats.size)) }
            }
            ScrollToTop(grid)
            VerticalScrollbar(rememberScrollbarAdapter(grid), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 4.dp))
        }
    }
}

private fun LazyGridScope.full(key: String, content: @Composable () -> Unit) =
    item(key = key, span = { GridItemSpan(maxLineSpan) }, contentType = key.substringBefore('-')) { content() }

@Composable
private fun FolderLine(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = Tone.muted)

/** An empty state inside the grid: [EmptyNote]'s picture and words, at its own height. */
@Composable
private fun FolderNote(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    action: String? = null,
    second: String? = null,
    onSecond: () -> Unit = {},
    onAction: () -> Unit = {},
) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        EmptyArt(icon)
        Text(text, color = Tone.muted, textAlign = TextAlign.Center)
        if (action != null) TextButton(onClick = onAction) { Text(action) }
        if (second != null) TextButton(onClick = onSecond) { Text(second) }
    }
}

@Composable
private fun ContinueRow(state: ShellState, records: List<ResumeRecord>, title: (Long) -> String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ResultGroupHeader(LocalStrings.current.homeRowContinue)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(FOLDER_GAP)) {
            items(records, key = { "${it.chatId}_${it.messageId}" }) { record ->
                val key = SettingsStore.progressKey(record.chatId, record.messageId)
                // Telegram's own picture once it answers, as on History.
                val item = rememberRecordItem(record.chatId, record.messageId, remember(record) { record.toMediaItem() })
                Box(Modifier.width(CONTINUE_WIDTH)) {
                    ContinueCell(state, record, mapOf(key to item), mapOf(record.chatId to title(record.chatId)), onArtWanted = {})
                }
            }
        }
    }
}

private val CONTINUE_WIDTH = 260.dp

/** [entries] and the read, filter and search they were arranged from. */
private class FolderShelf(val found: List<MediaItem>, val unwatched: Boolean, val query: String, val entries: List<ShelfEntry>)

/** A tile of the shelf, drawn as a chat's grid draws it: a show's poster or a video's. */
@Composable
private fun FolderTile(
    state: ShellState,
    entry: ShelfEntry,
    watch: SeriesWatch,
    title: (Long) -> String,
    onOpenSeries: (Series) -> Unit,
    nav: KeyboardNav? = null,
    index: Int = 0,
    rows: Boolean = false,
) {
    when (entry) {
        is ShelfEntry.Show -> SeriesPoster(entry.series, watch, onOpen = { onOpenSeries(entry.series) }, nav = nav, index = index, poster = true, state = state, rows = rows)
        is ShelfEntry.File -> MediaTile(state, entry.item, title(entry.item.chatId), nav, index, outsideChat = true, poster = true, rows = rows)
    }
}

/** One chat's newest, read when the row is seen. */
@Composable
private fun ChatVideosRow(
    state: ShellState,
    chatId: Long,
    name: String,
    page: FolderPage,
    watch: SeriesWatch,
    query: String,
    columns: Int,
    tileWidth: Dp,
    corrections: Map<String, VideoCorrection>,
    onOpenSeries: (Series) -> Unit,
    onShown: (Long) -> Unit,
) {
    val videos = page.chatFound[chatId]
    LaunchedEffect(chatId, videos == null) {
        if (videos != null) return@LaunchedEffect
        kotlinx.coroutines.delay(ROW_DWELL_MS)
        onShown(chatId)
    }
    val tiles by produceState<List<ShelfEntry>?>(null, videos, page.unwatched, watch, query, corrections) {
        val unwatched = page.unwatched
        value = videos?.let { all ->
            withContext(Dispatchers.Default) {
                val matched = if (query.isBlank()) all else all.filter { ChatSearch.matches(it, query) }
                FolderFeed.shelf(matched, query.isBlank(), corrections, unwatched) { watch.finished(it) }.take(ROW_TILES)
            }
        }
    }
    val shown = tiles
    if (shown != null && shown.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ResultGroupHeader(name)
        if (shown == null) {
            MediaGridSkeletonRow(columns, FOLDER_GAP, dense = false)
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(FOLDER_GAP)) {
                items(shown, key = { it.key }) { entry ->
                    Box(Modifier.width(tileWidth)) { FolderTile(state, entry, watch, { name }, onOpenSeries) }
                }
            }
        }
    }
}

/**
 * All chats and the viewer's folders down the side of the Chats page, each with how many of its
 * chats TMPlayer shows. A folder with none keeps no number.
 */
@Composable
internal fun FolderSideList(
    folders: List<ChatFolderSummary>,
    marks: Map<Int, FolderMark>,
    counts: Map<Int, Int>,
    selected: Int?,
    onAll: () -> Unit,
    onFolder: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    LazyColumn(
        modifier.width(FOLDER_SIDE_WIDTH).fillMaxHeight(),
        contentPadding = PaddingValues(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item(key = "all") {
            SideRow(ChatFilter.All.chipLabel, count = null, chosen = selected == null, onClick = onAll) {
                Icon(TmIcons.Chats, contentDescription = null, modifier = Modifier.size(20.dp))
            }
        }
        items(folders, key = { it.id }) { folder ->
            SideRow(folder.title, counts[folder.id]?.let { s.formatter.number(it) }, chosen = selected == folder.id, onClick = { onFolder(folder.id) }) {
                marks[folder.id]?.let { FolderMarkTile(it, 24.dp) }
            }
        }
    }
}

@Composable
private fun SideRow(label: String, count: String?, chosen: Boolean, onClick: () -> Unit, lead: @Composable () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val shape = MaterialTheme.shapes.small
    Row(
        Modifier
            .fillMaxWidth()
            .height(SIDE_ROW)
            .keyboardRing(interactions, shape)
            .clip(shape)
            .background(if (chosen) Tone.selectedFill else androidx.compose.ui.graphics.Color.Transparent)
            // no-press: desktop row: hover and ripple are the recipe
            .selectable(chosen, interactions, androidx.compose.foundation.LocalIndication.current, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val ink = if (chosen) Tone.onSelected else Tone.text
        CompositionLocalProvider(LocalContentColor provides ink) {
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { lead() }
        }
        Text(label, style = MaterialTheme.typography.bodyMedium, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (count != null) Text(count, style = MaterialTheme.typography.labelMedium, color = if (chosen) Tone.onSelected.copy(alpha = 0.8f) else Tone.muted)
    }
}

/** On a folder, the line over its chats that opens its videos. */
@Composable
internal fun FolderVideosLine(name: String, mark: FolderMark?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    val interactions = remember { MutableInteractionSource() }
    val shape = MaterialTheme.shapes.medium
    Row(
        modifier
            .fillMaxWidth()
            .widthIn(max = 960.dp)
            .heightIn(min = 64.dp)
            .keyboardRing(interactions, shape)
            .clip(shape)
            .background(Tone.surfaceHigh)
            // no-press: desktop row: hover and ripple are the recipe
            .clickable(interactions, androidx.compose.foundation.LocalIndication.current, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (mark != null) FolderMarkTile(mark, 40.dp)
        Text(
            s.foldersVideosIn(name),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(TmIcons.ChevronRight, contentDescription = null, tint = Tone.muted, modifier = Modifier.size(20.dp))
    }
}
