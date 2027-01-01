package com.tmplayer.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FolderMark
import com.tmplayer.data.FolderMarkChoice
import com.tmplayer.data.HomeOrder
import com.tmplayer.data.MediaFeedEntry
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.ShelfEntry
import com.tmplayer.ui.components.FolderMarkTile
import com.tmplayer.ui.components.MediaGridSkeleton
import com.tmplayer.ui.components.MediaGridSkeletonRow
import com.tmplayer.ui.components.MenuAction
import com.tmplayer.ui.components.PageFoot
import com.tmplayer.ui.components.PressIconButton
import com.tmplayer.ui.components.StepList
import com.tmplayer.ui.components.TileGrid
import com.tmplayer.ui.components.TvMenu
import com.tmplayer.ui.components.dropStaleArrowRepeats
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.components.of
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.Tv
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val FOLDER_PAGE_TAG = "folder-page"
const val FOLDER_PLAY_TAG = "folder-play"

/** What a press on the folder page asks of the app. */
internal class FolderActions(
    val back: () -> Unit,
    val play: (MediaItem, String) -> Unit,
    val resume: (ResumeRecord) -> Unit,
    /** A video held: its menu, the same as anywhere. */
    val hold: (MediaItem, String) -> Unit,
    /** Chats on this folder. */
    /** Null while the Chats tab is hidden: the chats are then not offered. */
    val openChats: (() -> Unit)?,
    val chooseChats: () -> Unit,
    val changeIcon: () -> Unit,
    /** Adds or removes the folder's row on Home; null where Home has no folder rows. */
    val setOnHome: ((Boolean) -> Unit)? = null,
    /** Search, as it is today: searching inside one folder comes with the search page's folder chip. */
    val search: () -> Unit = {},
    /** Download season and Download unwatched on a show's page; null leaves them out. */
    val downloadSeason: ((SeasonDownloadRequest, String) -> Unit)? = null,
    /** A show's "Go to the chat". */
    val chatOpener: ((Long) -> (() -> Unit)?) = { null },
    val openHere: () -> Unit = {},
    val hide: () -> Unit = {},
    /** "Add folder", offered when none of the folder's chats is added. */
    val addFolder: (FolderNoneAdded) -> Unit = {},
    /**
     * A card pressed: the video's page or the player, as "Open a video's page first" says. [play] is
     * for the presses that ask to play (Play newest, a row's Play button).
     */
    val open: (MediaItem, String) -> Unit = play,
)

/**
 * Asks the app to open a folder's page, from wherever a folder stands (as [AddChatsRequest] asks
 * for the picker).
 */
object FolderPageRequest {
    private val asked = MutableStateFlow<Int?>(null)
    val pending: StateFlow<Int?> = asked.asStateFlow()

    fun ask(folderId: Int) {
        asked.value = folderId
    }

    fun taken() {
        asked.value = null
    }
}

/**
 * The folder page as the app's route shows it: its model, the folder's mark, a held video's menu
 * and page, and Change icon. It closes itself when the folder is deleted or the profile changes.
 */
@Composable
internal fun FolderRoute(
    folderId: Int,
    viewModels: ViewModelStoreOwner,
    chatsViewModel: ChatListViewModel,
    settings: SettingsStore,
    watch: SeriesWatch,
    continuing: List<ResumeRecord>,
    continueArt: Map<String, MediaItem>,
    onArtWanted: (ResumeRecord) -> Unit,
    offline: Boolean,
    onBack: () -> Unit,
    onPlay: (MediaItem, String) -> Unit,
    onResume: (ResumeRecord) -> Unit,
    onSetWatched: (MediaItem, String, Boolean) -> Unit,
    onOpenChat: (ChatSummary) -> Unit,
    onOpenChats: (Int) -> Unit,
    onChooseChats: () -> Unit,
    onSearch: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val model: FolderViewModel = viewModel(
        viewModelStoreOwner = viewModels,
        key = "folder-$folderId-${com.tmplayer.data.Accounts.stamp}",
        factory = remember(folderId, settings) {
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = FolderViewModel(
                    folderId,
                    TdFolderSource(combine(settings.minSizeBytes, settings.maxSizeBytes) { min, max -> min to max }),
                ) as T
            }
        },
    )
    val page by model.state.collectAsState()
    DisposableEffect(chatsViewModel) {
        chatsViewModel.wantFolders(FolderReader.FolderPage)
        onDispose { chatsViewModel.unwantFolders(FolderReader.FolderPage) }
    }
    LaunchedEffect(model) { model.reopened() }
    LaunchedEffect(page.gone) { if (page.gone) onBack() }
    // The line back: what failed is asked again.
    LaunchedEffect(offline) { if (!offline && page.failure != null) model.loadMore() }

    val book by com.tmplayer.data.FolderBooks.book.collectAsState()
    val layout by settings.homeLayout.collectAsState(initial = null)
    val choices = layout?.folderMarks.orEmpty()
    val folders = remember(book) { chipFolders(book.folders.map { it.info }) }
    val marks = com.tmplayer.ui.components.rememberFolderMarks(folders, choices)
    val folder = page.folder
    val videoLayout by settings.videoLayout.collectAsState(initial = com.tmplayer.data.VideoLayout.DEFAULT)
    var choosingIcon by remember { mutableStateOf(false) }

    var held by remember { mutableStateOf<Pair<MediaItem, String>?>(null) }
    val details = rememberDetailBackStack<Pair<MediaItem, String>>(itemOf = { it.first }, labelOf = { it.second }, rebuild = { item, chat -> item to chat })
    val chats = (chatsViewModel.state.collectAsState().value as? com.tmplayer.ui.components.UiState.Content)?.value?.chats.orEmpty()

    var hiding by remember { mutableStateOf(false) }
    val detailFirst by settings.detailFirst.collectAsState(initial = true)
    val guard = com.tmplayer.ui.browse.rememberKidsGuard(settings)
    val hideToast = com.tmplayer.ui.components.rememberActionToast().takeIf { com.tmplayer.ui.components.isTouch() }
    if (hiding && folder != null) {
        com.tmplayer.ui.browse.FolderHidden(settings, folder.id, folder.title, hideToast, onUndone = { hiding = false }) {
            hiding = false
            onBack()
        }
    }

    FolderScreen(
        page = page,
        mark = folder?.let { marks.of(it, choices) },
        watch = watch,
        continuing = continuing,
        continueArt = continueArt,
        onArtWanted = onArtWanted,
        onHome = layout?.let { folderId in it.folders && HomeOrder.folderKey(folderId) !in it.off } == true,
        offline = offline,
        onMore = model::loadMore,
        onRetry = model::loadMore,
        onOrder = model::setOrder,
        onUnwatched = model::setUnwatched,
        onChatShown = model::wantChat,
        covered = held != null || details.top != null || choosingIcon,
        actions = FolderActions(
            back = onBack,
            play = onPlay,
            open = if (detailFirst) ({ item, chat -> details.open(item to chat) }) else onPlay,
            resume = onResume,
            hold = { item, chat -> held = item to chat },
            openChats = if (LocalChatsAccess.current.inBar) ({ onOpenChats(folderId) }) else null,
            chooseChats = onChooseChats,
            changeIcon = { guard { choosingIcon = true } },
            setOnHome = { on -> guard { scope.launch { settings.setHomeFolder(folderId, on) } } },
            openHere = { guard { scope.launch { settings.setOpenOn(folderId) } } },
            hide = { guard { hiding = true } },
            search = onSearch,
            downloadSeason = { request, chat ->
                scope.launch { queueSeason(context, SettingsStore(context), request, byPress = true) { chat }?.let(onMessage) }
            },
            chatOpener = { id -> chats.firstOrNull { it.id == id }?.let { chat -> { onOpenChat(chat) } } },
            addFolder = rememberGatedFolderAdd(settings, onMessage),
        ),
        rows = videoLayout == com.tmplayer.data.VideoLayout.Details,
    )

    fun download(item: MediaItem, chat: String) {
        scope.launch {
            queueDownloads(context, SettingsStore(context), listOf(item), byPress = true) { chat }?.let(onMessage)
        }
    }
    held?.let { (item, title) ->
        MediaDetailOpened(
            item = item,
            chatTitle = title,
            watched = watch.point(item),
            finished = watch.finished(item),
            onPlay = { onPlay(item, title) },
            onSetWatched = { onSetWatched(item, title, it) },
            onDownload = { download(item, title) },
            onOpenChat = chats.firstOrNull { it.id == item.chatId }?.let { chat -> { onOpenChat(chat) } },
            onDismiss = { held = null },
            asMenu = true,
            onOpenDetails = { details.open(item to title) },
        )
    }
    details.top?.let { entry ->
        val (item, title) = entry.page
        fun titled(other: MediaItem) = other to page.names[other.chatId].orEmpty()
        MediaDetailOpened(
            item = item,
            chatTitle = title,
            watched = watch.point(item),
            finished = watch.finished(item),
            onPlay = { onPlay(item, title) },
            onSetWatched = { onSetWatched(item, title, it) },
            onDownload = { download(item, title) },
            onOpenChat = chats.firstOrNull { it.id == item.chatId }?.let { chat -> { onOpenChat(chat) } },
            onDismiss = { details.clear() },
            onOpenItem = { other -> details.push(titled(other)) },
            onTurnTo = { other -> details.turn(titled(other)) },
            onBack = if (details.canGoBack) ({ details.back() }) else null,
            returnTo = entry.returnTo,
        )
    }

    if (choosingIcon && folder != null) {
        val choice = choices[folder.id] ?: FolderMarkChoice()
        fun save(next: FolderMarkChoice) {
            scope.launch { settings.setFolderMark(folder.id, next) }
        }
        FolderIconDialog(
            title = folder.title,
            mark = marks.of(folder, choices),
            onGlyph = { save(choice.copy(glyph = it)) },
            onHue = { save(choice.copy(hue = it)) },
            onAutomatic = { save(FolderMarkChoice()) },
            onDismiss = { choosingIcon = false },
        )
    }
}

/** A row is read once it has stood on screen this long, so a scroll past it asks for nothing. */
private const val ROW_DWELL_MS = 250L

/**
 * A folder's page on the phone and the television (folders plan, section 4). The phone's head
 * scrolls with the videos; the television's stays, one row of pills under the folder's name, the
 * remote starting on Play newest. The cards, skeletons and empty states are the grid's own.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalComposeUiApi::class)
@Composable
internal fun FolderScreen(
    page: FolderPage,
    mark: FolderMark?,
    watch: SeriesWatch,
    continuing: List<ResumeRecord>,
    continueArt: Map<String, MediaItem>,
    onArtWanted: (ResumeRecord) -> Unit,
    onHome: Boolean,
    offline: Boolean,
    onMore: () -> Unit,
    onRetry: () -> Unit,
    onOrder: (FolderOrder) -> Unit,
    onUnwatched: (Boolean) -> Unit,
    onChatShown: (Long) -> Unit,
    actions: FolderActions,
    /** True while a video's page or menu is up, so the remote comes back to its card after. */
    covered: Boolean = false,
    /** The Layout setting's Details rows instead of posters. */
    rows: Boolean = false,
) {
    val s = LocalStrings.current
    val touch = isTouch()
    val side = if (touch) 16.dp else Tv.SafeH
    // A television at a large text size: fewer, wider cards, so a name still has room on two lines.
    val largeText = !touch && LocalDensity.current.fontScale >= LARGE_TEXT
    val gap = if (touch) TileGrid.TouchGap else TileGrid.TvGap
    var menu by remember { mutableStateOf(false) }
    val tileReturn = rememberTileReturn()
    val grid = com.tmplayer.ui.components.rememberAheadGridState()
    // The chat grid's own arrangement, worked out off the main thread; the last one stays up meanwhile.
    val corrections by com.tmplayer.data.VideoCorrections.state.collectAsState()
    val memoKey = Long.MIN_VALUE + (page.folder?.id ?: 0)
    val calm = remember(memoKey) { CalmPage() }
    val arranged = rememberFolderShelf(memoKey, calm, tileReturn, page, watch, corrections)
    // False while the list on screen is of an older read: it is neither "nothing left" nor a reason to read on.
    val current = arranged?.let { it.found == page.found && it.unwatched == page.unwatched } == true
    val shelf = arranged?.shelved?.shelf.orEmpty()
    val feed = remember(shelf) { shelf.map { MediaFeedEntry.Media(it) } }
    val openSeries = rememberOpenSeries(memoKey) { key, chat ->
        shelf.firstNotNullOfOrNull { entry -> (entry as? ShelfEntry.Show)?.series?.takeIf { it.key == key && it.cover.chatId == chat } }
    }
    var heldSeries by remember(memoKey) { mutableStateOf<com.tmplayer.data.Series?>(null) }
    val byChat = page.order == FolderOrder.ByChat
    val records = remember(continuing, page.chats) {
        val here = page.chats.toHashSet()
        continuing.filter { it.chatId in here }.take(ROW_TILES)
    }
    val title = { chatId: Long -> page.names[chatId].orEmpty() }
    val playFocus = remember { FocusRequester() }
    val empty = !page.loading && page.videos.isEmpty() && page.failure == null && !page.missed
    val chatsFocus = remember { FocusRequester() }
    /** True once the remote has been on another pill: it is then not moved again. */
    var elsewhere by remember { mutableStateOf(false) }
    // Empty because none of the folder's chats is added: said so, with the way to add them.
    val noneAdded = rememberFolderNoneAdded(page.folder?.id)?.takeIf { empty }

    if (!touch) {
        // Play newest, and the chats when there is nothing to play: the button leaves with the videos.
        LaunchedEffect(empty, noneAdded != null) {
            // With no chat added the empty state's own button takes the remote.
            if (elsewhere || noneAdded != null) return@LaunchedEffect
            val target = if (empty) chatsFocus else playFocus
            repeat(10) {
                withFrameNanos { }
                if (runCatching { target.requestFocus() }.isSuccess) return@LaunchedEffect
            }
        }
    }
    ReturnToTile(tileReturn, pageOpen = covered || openSeries.series != null || heldSeries != null, ready = shelf.isNotEmpty()) { false }
    KeepCalm(calm, grid, covered = covered || openSeries.series != null || heldSeries != null)
    if (!byChat) {
        com.tmplayer.ui.components.LoadMoreAhead(grid, enabled = current && page.more && !page.loading && !page.loadingMore) { onMore() }
    }

    val playPill: @Composable () -> Unit = {
        Box(Modifier.focusRequester(playFocus).testTag(FOLDER_PLAY_TAG)) {
            PillButton(s.foldersPlayNewest, TmIcons.Play) {
                page.playNewest(watch.finished)?.let { actions.play(it, title(it.chatId)) }
            }
        }
    }
    val orderLabel = if (byChat) s.foldersByChat else s.gridSortNewest
    val flipOrder = { onOrder(if (byChat) FolderOrder.Newest else FolderOrder.ByChat) }
    val head: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (touch) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    PressIconButton(onClick = actions.back) { Icon(TmIcons.ArrowBack, contentDescription = s.commonBack, tint = Tone.text) }
                    Spacer(Modifier.weight(1f))
                    PressIconButton(onClick = actions.search) { Icon(TmIcons.Search, contentDescription = s.commonSearch, tint = Tone.text) }
                    PressIconButton(onClick = { menu = true }) { Icon(TmIcons.MoreVert, contentDescription = s.commonMore, tint = Tone.text) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (mark != null) FolderMarkTile(mark, if (touch) 56.dp else 48.dp)
                Column {
                    Text(
                        page.folder?.title.orEmpty(),
                        style = MaterialTheme.typography.headlineMedium.copy(fontSize = 28.sp, lineHeight = 34.sp),
                        fontWeight = FontWeight.SemiBold,
                        color = Tone.text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() },
                    )
                }
            }
            if (touch) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!empty) playPill()
                    actions.setOnHome?.let { set ->
                        CopyChip(if (onHome) s.listsOnHome else s.foldersAddToHome, chosen = onHome, onClick = { set(!onHome) })
                    }
                    actions.openChats?.let { CopyChip(s.browseChatsCount(page.chats.size), chosen = false, onClick = it) }
                    if (!empty) {
                        CopyChip(orderLabel, chosen = false, onClick = flipOrder)
                        CopyChip(s.gridFilterUnwatched, chosen = page.unwatched, onClick = { onUnwatched(!page.unwatched) })
                    }
                }
            } else {
                // One row the remote walks; Up from the videos comes back to the pill it left. It
                // scrolls where large text or a long language takes it past the screen's edge.
                Row(
                    Modifier.focusRestorer().focusGroup().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!empty) playPill()
                    actions.openChats?.let {
                        Box(Modifier.focusRequester(chatsFocus)) {
                            PillButton(s.browseChatsCount(page.chats.size), TmIcons.Chats, onClick = it)
                        }
                    }
                    // With no chats pill, the order's takes the remote on a page with nothing to play.
                    Box(if (actions.openChats == null) Modifier.focusRequester(chatsFocus) else Modifier) {
                        PillButton(orderLabel, TmIcons.Sort, onClick = flipOrder)
                    }
                    PillButton(s.gridFilterUnwatched, if (page.unwatched) TmIcons.Check else null) { onUnwatched(!page.unwatched) }
                    PillButton(s.commonSearch, TmIcons.Search, showLabel = false, onClick = actions.search)
                    PillButton(s.commonMore, TmIcons.MoreVert, showLabel = false) { menu = true }
                }
            }
            if (offline) Text(s.gridOfflineRefresh, style = MaterialTheme.typography.bodyMedium, color = Tone.muted)
        }
    }

    // A tile of the shelf: a show opens its page, a video plays, and a hold asks for the menu.
    val card: @Composable (ShelfEntry, Modifier, Boolean) -> Unit = { entry, modifier, detail ->
        val tile = modifier.returnTile(tileReturn, entry.key)
        if (entry is ShelfEntry.Show) {
            val series = entry.series
            val progress = remember(series, watch) { watch.progress(series) }
            val fresh = remember(series, watch) { watch.newEpisodes(series) > 0 }
            val open = {
                tileReturn.open(entry.key)
                openSeries.open(series)
            }
            val hold = {
                tileReturn.open(entry.key)
                heldSeries = series
            }
            if (detail) {
                SeriesDetailRow(
                    series = series,
                    progress = progress,
                    fresh = fresh,
                    onClick = open,
                    onPlay = progress.next?.let { next -> { val item = watch.pick(next, progress); actions.play(item, title(item.chatId)) } },
                    onFocused = {},
                    onLongClick = hold,
                    modifier = tile,
                )
            } else {
                SeriesCard(series = series, progress = progress, fresh = fresh, onClick = open, dense = touch, poster = true, onLongClick = hold, modifier = tile)
            }
        } else if (entry is ShelfEntry.File) {
            val item = entry.item
            val press = {
                tileReturn.open(entry.key)
                actions.open(item, title(item.chatId))
            }
            val play = {
                tileReturn.open(entry.key)
                actions.play(item, title(item.chatId))
            }
            val hold = {
                tileReturn.open(entry.key)
                actions.hold(item, title(item.chatId))
            }
            if (detail) {
                VideoDetailRow(
                    item = item,
                    watched = watch.point(item),
                    finished = watch.finished(item.watchedBy),
                    selected = null,
                    onClick = press,
                    onPlay = { play() },
                    onLongClick = hold,
                    onFocused = {},
                    modifier = tile,
                )
            } else {
                MediaCard(
                    item = item,
                    watched = watch.point(item),
                    finished = watch.finished(item.watchedBy),
                    onClick = press,
                    onLongClick = hold,
                    dense = touch || largeText,
                    poster = true,
                    modifier = tile,
                )
            }
        }
    }

    val continueRow: @Composable () -> Unit = {
        val width = com.tmplayer.ui.theme.CardSize.continueWidth(touch, com.tmplayer.ui.theme.LocalCoverSize.current)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ResultGroupHeader(s.homeRowContinue)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(gap)) {
                items(records, key = { "${it.chatId}_${it.messageId}" }) { record ->
                    val key = SettingsStore.progressKey(record.chatId, record.messageId)
                    LaunchedEffect(key) { onArtWanted(record) }
                    val item = continueArt[key] ?: remember(record) { record.toMediaItem() }
                    val strings = LocalStrings.current
                    val lines = remember(item, strings) { continueLines(item, strings) }
                    val facts = continueFactsLine(lines, record.chatTitle.ifEmpty { title(record.chatId) })
                    VideoTile(
                        title = lines.title,
                        onClick = { com.tmplayer.ui.components.SensitiveGate.openOrReveal(item) { actions.resume(record) } },
                        onLongClick = { actions.hold(item, record.chatTitle) },
                        modifier = Modifier.width(width),
                        meta = { ink -> TileCaption(facts, MaterialTheme.typography.labelMedium, ink) },
                    ) {
                        ContinueCardArt(record, item, Modifier.fillMaxSize())
                    }
                }
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Tone.background).testTag(FOLDER_PAGE_TAG)) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
                .padding(top = if (touch) 8.dp else 27.dp),
        ) {
            if (!touch) Box(Modifier.padding(horizontal = side)) { head() }
            StepList(grid) {
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                    // As many across as a chat's grid has.
                    val room = maxWidth - side * 2
                    val landscape = maxWidth > maxHeight
                    val cover = com.tmplayer.ui.theme.LocalCoverSize.current
                    val columns = when {
                        rows -> TileGrid.rowColumns(room, touch)
                        com.tmplayer.ui.components.LocalLandscapeCards.current -> TileGrid.wideColumns(room, touch, landscape, cover)
                        else -> TileGrid.posterColumns(room, touch, landscape, LocalDensity.current.fontScale, cover)
                    }
                    val waiting = page.loading || (shelf.isEmpty() && !current && page.found.isNotEmpty())
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        state = grid,
                        modifier = Modifier.fillMaxSize().then(calm.watch).dropStaleArrowRepeats(),
                        contentPadding = PaddingValues(
                            start = side,
                            end = side,
                            top = if (touch) 0.dp else gap,
                            bottom = if (touch) 24.dp else Tv.SafeV,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(gap),
                        verticalArrangement = Arrangement.spacedBy(if (touch) 16.dp else gap + Tv.FocusClearance),
                    ) {
                        if (touch) full("head") { head() }
                        if (records.isNotEmpty()) full("continue") { continueRow() }
                        when {
                            noneAdded != null -> full("empty") {
                                com.tmplayer.ui.components.BigEmpty(
                                    s.browseFolderNoneAdded(name = noneAdded.name, count = noneAdded.members.size) + "\n" + s.browseFolderNoneAddedBlurb,
                                    icon = TmIcons.Video,
                                    actionLabel = s.browseAddFolder,
                                    onAction = { actions.addFolder(noneAdded) },
                                    secondLabel = s.pickerChooseChats,
                                    onSecondAction = actions.chooseChats,
                                    takeFocus = !elsewhere,
                                    scrollable = false,
                                )
                            }
                            byChat -> page.chats.forEach { chatId ->
                                full("chat-$chatId") {
                                    ChatRow(chatId, title(chatId), page.chatFound[chatId], watch, page.unwatched, corrections, gap, columns, onChatShown, card)
                                }
                            }
                            waiting -> full("loading") {
                                Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                                    repeat(3) { MediaGridSkeletonRow(columns, gap, dense = touch) }
                                }
                            }
                            empty -> full("empty") {
                                com.tmplayer.ui.components.BigEmpty(s.foldersNoVideos, icon = TmIcons.Video, takeFocus = false)
                            }
                            current && shelf.isEmpty() && page.failure == null && !page.missed -> full("filtered") {
                                FilterHidesAll(
                                    message = s.gridFilterHidesAll(page.videos.size, s.gridFilterUnwatched),
                                    onClear = { onUnwatched(false) },
                                    onKeepLooking = null,
                                    takeFocus = false,
                                )
                            }
                            else -> shelfGrid(
                                feed = feed,
                                posterKeys = arranged?.shelved?.posterKeys.orEmpty(),
                                columns = columns,
                                posterColumns = columns,
                                wideColumns = columns,
                                animate = touch,
                            ) { entry -> if (entry is MediaFeedEntry.Media) card(entry.item, Modifier.fillMaxWidth(), rows) }
                        }
                        if (!byChat && !page.loading && (page.loadingMore || page.failure != null)) {
                            full("foot") {
                                PageFoot(page.loadingMore, page.failure, onRetry = onRetry) {
                                    MediaGridSkeletonRow(columns, gap, dense = touch)
                                }
                            }
                        }
                        if (page.missed) full("missed") { Note(s.chatsSomeNotLoaded) }
                        if (page.failure == null && page.full) full("older") { Note(s.foldersOlderInChats) }
                        if (page.chats.size >= com.tmplayer.data.FolderBook.MAX_MEMBERS) {
                            full("cut") { Note(s.foldersNewestFrom(page.chats.size)) }
                        }
                    }
                }
            }
        }
    }

    heldSeries?.let { series ->
        SeriesMenuOpened(
            series = series,
            watch = watch,
            chatTitle = title(series.cover.chatId),
            onOpen = { openSeries.open(series) },
            onDismiss = { heldSeries = null },
            onOpenChat = actions.chatOpener(series.cover.chatId),
        )
    }
    openSeries.series?.let { series ->
        val chat = title(series.cover.chatId)
        SeriesOpened(
            series = series,
            watch = watch,
            onPlay = { actions.play(it, title(it.chatId)) },
            onDismiss = { openSeries.open(null) },
            onLongClick = { actions.hold(it, title(it.chatId)) },
            onDownload = actions.downloadSeason?.let { download -> { request -> download(request, chat) } },
            chatTitle = chat,
            onOpenChat = actions.chatOpener(series.cover.chatId),
        )
    }

    if (menu) {
        val newest = page.playNewest(watch.finished)
        TvMenu(
            title = page.folder?.title.orEmpty(),
            subtitle = s.browseChatsCount(page.chats.size),
            onDismiss = { menu = false },
            actions = buildList {
                if (newest != null) add(MenuAction(s.foldersPlayNewest, TmIcons.Play) { menu = false; actions.play(newest, title(newest.chatId)) })
                actions.setOnHome?.let { set ->
                    add(MenuAction(if (onHome) s.listsOnHome else s.foldersAddToHome, TmIcons.Home) { menu = false; set(!onHome) })
                }
                add(MenuAction(s.pickerChooseChats, TmIcons.Chats) { menu = false; actions.chooseChats() })
                add(MenuAction(s.foldersOpenHere, TmIcons.Home) { menu = false; actions.openHere() })
                add(MenuAction(s.foldersHide, TmIcons.VisibilityOff) { menu = false; actions.hide() })
                add(MenuAction(s.foldersChangeIcon, TmIcons.Palette) { menu = false; actions.changeIcon() })
            },
        )
    }
}

private const val LARGE_TEXT = 1.5f

/** The most cards in Continue watching and in a chat's row. */
private const val ROW_TILES = 10

private fun LazyGridScope.full(key: String, content: @Composable () -> Unit) =
    item(key = key, span = { GridItemSpan(maxLineSpan) }, contentType = key.substringBefore('-')) { content() }

@Composable
private fun Note(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = Tone.muted)

/** [shelved] and the read and filter it was arranged from. */
private class FolderShelf(val found: List<MediaItem>, val unwatched: Boolean, val shelved: Shelved)

/**
 * The folder's shelf, the last one up meanwhile, joined again for a late match only where nothing
 * moves. By chat, each chat is its own list on screen: those join at the next arranging only.
 */
@Composable
private fun rememberFolderShelf(
    memoKey: Long,
    calm: CalmPage,
    tileReturn: TileReturn,
    page: FolderPage,
    watch: SeriesWatch,
    corrections: Map<String, com.tmplayer.data.VideoCorrection>,
): FolderShelf? {
    val wholeParts by com.tmplayer.data.PieceHeads.wholeParts.collectAsState()
    val found = page.found
    val unwatched = page.unwatched
    return rememberLateShelf(
        page = calm,
        inputs = listOf(found, unwatched, corrections, wholeParts),
        items = found,
        cards = { it.shelved.shelf },
        arrange = { FolderShelf(found, unwatched, withContext(Dispatchers.Default) { folderShelf(found, watch, unwatched, corrections) }) },
        also = watch,
        initialStamp = remember(memoKey) { ShelfMemo.stamp(memoKey) },
        initial = { keyed -> ShelfMemo.match(memoKey, keyed)?.let { FolderShelf(found, unwatched, it) } },
        keep = { keyed, shelf -> ShelfMemo.keep(memoKey, keyed, shelf.shelved, found.size) },
        late = page.order != FolderOrder.ByChat,
        acrossChats = true,
        tv = !isTouch(),
        focused = { tileReturn.focused },
        request = tileReturn::request,
        playing = { com.tmplayer.data.WatchCache.anyPlaying() },
    )
}

/** A chat grid's arrangement over a folder's videos; off the main thread, as it reads every name. */
private fun folderShelf(
    found: List<MediaItem>,
    watch: SeriesWatch,
    unwatched: Boolean,
    corrections: Map<String, com.tmplayer.data.VideoCorrection>,
): Shelved {
    val progress = HashMap<String, com.tmplayer.data.WatchPoint>()
    val watched = HashSet<String>()
    for (item in found) {
        val key = SettingsStore.progressKey(item.chatId, item.messageId)
        watch.point(item)?.let { progress[key] = it }
        if (watch.finished(item)) watched.add(key)
    }
    if (com.tmplayer.online.OnlineMetadata.current != null) found.forEach { it.metaQuery }
    return arrangeShelf(
        found, progress, grouping = true, watchedKeys = watched, corrections = corrections,
        filter = if (unwatched) com.tmplayer.data.VideoFilter.Unwatched else com.tmplayer.data.VideoFilter.All,
        acrossChats = true,
    )
}

/** One chat's newest, read when the row is seen. */
@Composable
private fun ChatRow(
    chatId: Long,
    name: String,
    videos: List<MediaItem>?,
    watch: SeriesWatch,
    unwatched: Boolean,
    corrections: Map<String, com.tmplayer.data.VideoCorrection>,
    gap: Dp,
    columns: Int,
    onShown: (Long) -> Unit,
    card: @Composable (ShelfEntry, Modifier, Boolean) -> Unit,
) {
    LaunchedEffect(chatId, videos == null) {
        if (videos != null) return@LaunchedEffect
        delay(ROW_DWELL_MS)
        onShown(chatId)
    }
    val tiles by produceState<List<ShelfEntry>?>(null, videos, unwatched, watch, corrections, com.tmplayer.data.PieceHeads.wholeParts.collectAsState().value) {
        value = videos?.let { all -> withContext(Dispatchers.Default) { folderShelf(all, watch, unwatched, corrections).shelf.take(ROW_TILES) } }
    }
    val shown = tiles
    if (shown != null && shown.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ResultGroupHeader(name)
        if (shown == null) {
            MediaGridSkeletonRow(columns, gap, dense = isTouch())
        } else {
            androidx.compose.foundation.layout.BoxWithConstraints {
                val width = (maxWidth - gap * (columns - 1)) / columns
                LazyRow(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    items(shown, key = { it.key }) { card(it, Modifier.width(width), false) }
                }
            }
        }
    }
}
