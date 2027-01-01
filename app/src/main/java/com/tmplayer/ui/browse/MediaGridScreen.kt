package com.tmplayer.ui.browse

import androidx.compose.runtime.SideEffect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.tmplayer.data.heldIds
import com.tmplayer.ui.components.TmButtonGlyph
import com.tmplayer.ui.openWeb
import com.tmplayer.ui.theme.DOT_SEPARATOR
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.ui.components.origin
import com.tmplayer.ui.components.rememberPressSink
import com.tmplayer.ui.components.Micro
import com.tmplayer.ui.components.tvPressScale
import com.tmplayer.ui.components.pressScale
import com.tmplayer.ui.components.StepList
import com.tmplayer.ui.components.fromSkeleton
import com.tmplayer.ui.theme.rememberFocusScale
import com.tmplayer.ui.components.glideJumps
import com.tmplayer.ui.components.IndeterminateSpinner
import com.tmplayer.ui.components.tvHeaderEdge
import com.tmplayer.ui.theme.focusScale
import com.tmplayer.ui.theme.focusEdge
import com.tmplayer.ui.components.COMPACT_THUMB_LARGE
import com.tmplayer.ui.components.COMPACT_THUMB_TOUCH
import com.tmplayer.ui.components.DurationBadge
import com.tmplayer.ui.components.RowMoreButton
import com.tmplayer.ui.components.MenuAction
import com.tmplayer.ui.components.compactRowMeta
import com.tmplayer.ui.components.keepTopInSight
import com.tmplayer.ui.components.BackdropSource
import com.tmplayer.ui.components.LocalBackdrop
import com.tmplayer.ui.components.frosted
import com.tmplayer.ui.components.rememberBackdrop
import com.tmplayer.ui.components.dropStaleArrowRepeats
import com.tmplayer.ui.components.tvPillSlot
import androidx.compose.ui.zIndex
import android.Manifest
import android.app.Activity
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon as M3Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme as M3MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text as M3Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import com.tmplayer.ui.components.TouchPullRefresh
import com.tmplayer.ui.components.secondaryPress
import com.tmplayer.ui.components.pickPress
import com.tmplayer.ui.browse.LocalTicked
import com.tmplayer.ui.browse.PickArt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tmplayer.data.SizeFilter
import com.tmplayer.data.AndroidPaths
import com.tmplayer.data.CacheShelf
import com.tmplayer.data.DiskInfo
import com.tmplayer.data.DiskSpace
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.components.FloatingBackButton
import com.tmplayer.ui.components.FloatingBarIcon
import com.tmplayer.ui.components.PopoverAnchor
import com.tmplayer.ui.components.StarIcon
import com.tmplayer.ui.components.rememberPopoverAnchor
import com.tmplayer.ui.components.FloatingChrome
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.draw.shadow
import com.tmplayer.ui.theme.floatingBorder
import com.tmplayer.ui.theme.FloatingTone
import com.tmplayer.ui.components.LocalBottomChrome
import com.tmplayer.ui.components.StickyActionBar
import com.tmplayer.ui.components.rememberCompactChrome
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.withFrameNanos
import com.tmplayer.data.LocalDownloads
import com.tmplayer.data.MediaFeedEntry
import com.tmplayer.data.MediaItem
import com.tmplayer.ui.components.warmUpOnIntent
import com.tmplayer.data.MediaMapper
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.Series
import com.tmplayer.data.SeriesProgress
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.SponsoredItem
import com.tmplayer.data.SponsoredReportOption
import com.tmplayer.data.SponsoredReportOutcome
import com.tmplayer.data.Td
import com.tmplayer.data.WatchPoint
import com.tmplayer.data.WatchedRecord
import com.tmplayer.data.cancel
import com.tmplayer.data.isSponsoredBlockShown
import com.tmplayer.data.placeSponsored
import com.tmplayer.ui.components.CardNameRoom
import com.tmplayer.data.start
import com.tmplayer.ui.components.ChoiceLine
import com.tmplayer.ui.components.ChoiceList
import com.tmplayer.ui.components.ChoiceSheet
import com.tmplayer.ui.components.ConnectionNotice
import com.tmplayer.ui.components.BackToTop
import com.tmplayer.ui.components.ScrollToTop
import com.tmplayer.ui.components.pageKeys
import com.tmplayer.ui.components.pageTile
import com.tmplayer.ui.components.FastScroller
import com.tmplayer.ui.components.FocusOnOpen
import com.tmplayer.ui.components.MediaGridSkeleton
import com.tmplayer.ui.components.MediaPreview
import com.tmplayer.ui.components.Spinner
import com.tmplayer.ui.components.SlowAnswerNotice
import com.tmplayer.ui.components.TmButton
import com.tmplayer.ui.components.StateScaffold
import com.tmplayer.ui.components.UiState
import com.tmplayer.ui.components.TvConfirm
import com.tmplayer.ui.components.TvSearchField
import com.tmplayer.ui.components.WatchedBadge
import com.tmplayer.ui.components.holdable
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.components.pressable
import com.tmplayer.ui.components.rememberVoiceSearch
import com.tmplayer.ui.update.rememberOutsideLink
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.nav.BackHandler
import com.tmplayer.ui.theme.Caution
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.IconSize
import com.tmplayer.ui.theme.Focus
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.Tv
import com.tmplayer.ui.theme.focusRing
import com.tmplayer.ui.theme.focusDrawn
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.indication
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import com.tmplayer.ui.components.ProgressLine
import com.tmplayer.ui.components.ProgressLineInset
import com.tmplayer.ui.components.TileBadge
import com.tmplayer.ui.components.TileBadgeFill
import com.tmplayer.ui.components.TileBadgeInset
import com.tmplayer.ui.components.TileGrid
import com.tmplayer.ui.components.rememberCover
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.rememberReducedMotion
import com.tmplayer.ui.components.PosterArt
import com.tmplayer.ui.components.PressButton
import com.tmplayer.ui.components.PressTonalButton
import com.tmplayer.ui.components.PressIconButton
import com.tmplayer.data.MediaName
import androidx.compose.ui.text.font.FontWeight

/** A store that lives exactly as long as one media screen, so its view models are released with it. */
private class MediaScreenStore : ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()
}

/**
 * The shelves last laid out for the few chats opened most recently, with what each was laid out
 * from. A chat opened again from the page cache ([com.tmplayer.data.PageQueries]) usually lists
 * the very same videos, and then its first frame is the shelf itself, not the skeleton. Touched on
 * the main thread only.
 */
internal object ShelfMemo {
    /** Chats kept, sized from the device at start ([com.tmplayer.data.MemoryBudget.keptShelves]). */
    @Volatile
    var chats = 6

    /** A shelf laid out from more videos than this is not kept ([com.tmplayer.data.MemoryBudget.shelfItems]). */
    @Volatile
    var maxItems = Int.MAX_VALUE

    @Volatile
    private var kept = LinkedHashMap<Long, Pair<List<Any?>, Shelved>>()

    fun match(chatId: Long, inputs: List<Any?>): Shelved? = kept[chatId]?.takeIf { it.first == inputs }?.second

    /** The late matches' stamp the kept shelf was laid out with, the last of its inputs; 0 for none. */
    fun stamp(chatId: Long): Int = kept[chatId]?.first?.lastOrNull() as? Int ?: 0

    /** [items] is how many videos the shelf was laid out from: a long one on a small heap is not kept. */
    fun keep(chatId: Long, inputs: List<Any?>, shelf: Shelved, items: Int) {
        val next = LinkedHashMap(kept)
        next.remove(chatId)
        if (items <= maxItems) next[chatId] = inputs to shelf
        while (next.size > chats.coerceAtLeast(0)) next.remove(next.keys.first())
        kept = next
    }

    /** Lets every kept shelf go: memory is short ([com.tmplayer.App.onTrimMemory]). */
    fun clear() {
        kept = LinkedHashMap()
    }
}

/** The chat's shelf, arranged again for a late match only where nothing on screen moves. */
@Composable
private fun rememberChatShelf(
    chatId: Long,
    calm: CalmPage,
    tileReturn: TileReturn,
    inputs: List<Any?>,
    items: List<MediaItem>,
    arrange: () -> Shelved,
): Shelved? = rememberLateShelf(
    page = calm,
    inputs = inputs,
    items = items,
    cards = { it.shelf },
    arrange = { withContext(Dispatchers.Default) { arrange() } },
    initialStamp = remember(chatId) { ShelfMemo.stamp(chatId) },
    initial = { ShelfMemo.match(chatId, it) },
    keep = { keyed, shelf -> ShelfMemo.keep(chatId, keyed, shelf, items.size) },
    tv = !isTouch(),
    focused = { tileReturn.focused },
    request = tileReturn::request,
    playing = { com.tmplayer.data.WatchCache.anyPlaying() },
)

/** Whether [card] holds a ticked file, itself or a copy folded into it. */
internal fun Map<String, MediaItem>.ticks(card: MediaItem): Boolean = card.heldIds().any { it in this }

/**
 * [card] ticked, or unticked with every ticked copy, piece and part inside it. What is ticked stays the very files
 * ticked: a video that later folds into another card is still itself here.
 */
internal fun Map<String, MediaItem>.toggled(card: MediaItem): Map<String, MediaItem> =
    if (ticks(card)) this - card.heldIds() else this + (card.id to card)

/** Tells [calm] where the listing is scrolled and whether something is over it. */
@Composable
internal fun KeepCalm(calm: CalmPage, grid: androidx.compose.foundation.lazy.grid.LazyGridState, covered: Boolean) {
    SideEffect {
        calm.grid = grid
        calm.covered = covered
    }
}

@Suppress("UNCHECKED_CAST")
private class MediaListViewModelFactory(
    private val chatId: Long,
    private val minSize: Long,
    private val maxSize: Long,
    private val settings: SettingsStore,
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
        // The download index, so a downloaded video's tile says Downloaded rather than Cached.
        MediaListViewModel(
            chatId,
            minSize,
            maxSize,
            onSearched = { settings.addRecentSearch(it) },
            downloadedIds = { LocalDownloads.presentIds(settings) },
            topicMemory = settings.topicMemory(),
        ) as T
}

/** What a chat's Back button says, where it does not go to the chats ([chatBackLabel]); null says it does. */
val LocalChatBackLabel = androidx.compose.runtime.compositionLocalOf<String?> { null }

/** Back from a chat goes to the tab it was opened from: the button names it. */
internal fun chatBackLabel(s: com.tmplayer.i18n.Messages, from: BrowseSection?): String = when (if (from == null) BrowseTab.Home else (from as? BrowseSection.Tab)?.tab) {
    BrowseTab.Home -> s.browseTabHome
    BrowseTab.Chats, BrowseTab.Favorites -> s.gridBackToChats
    else -> s.commonBack
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaGridScreen(
    chatId: Long,
    chatTitle: String,
    chatPhotoFileId: Int,
    chatMiniThumbnail: ByteArray?,
    isFavorite: Boolean,
    minSizeBytes: Long,
    maxSizeBytes: Long,
    watchProgress: Map<String, WatchPoint>,
    /**
     * The Watched list keyed like [watchProgress], for the tick on a finished video's tile. Empty
     * by default, which draws every tile as it was before the list existed.
     */
    watchedVideos: Map<String, WatchedRecord> = emptyMap(),
    /**
     * When each video was last watched, keyed like [watchProgress] (see
     * [com.tmplayer.data.NewEpisodes.touchTimes]), for the "New" badge on a show's tile.
     */
    touchTimes: Map<String, Long> = emptyMap(),
    /** "Mark as watched" (true) or "Mark as unwatched" (false) from a tile's menu. */
    onSetWatched: (MediaItem, Boolean) -> Unit = { _, _ -> },
    /** "Mark as watched" (true) or "Mark as unwatched" (false) for every ticked video, after one confirm (GitHub 59). */
    onSetManyWatched: (List<MediaItem>, Boolean) -> Unit = { _, _ -> },
    onToggleFavorite: () -> Unit,
    /** Leaving the chat. On a phone this is the app bar's arrow as well as the hardware key. */
    onBack: () -> Unit = {},
    onPlay: (MediaItem) -> Unit,
    telegramConnected: Boolean,
    offline: Boolean,
    onOfflineAction: (String) -> Unit,
    connectionNotice: ConnectionNotice,
) {
    val s = LocalStrings.current
    val context = LocalContext.current
    // A phone has neither overscan to clear nor a fixed width to plan a grid against, so both of
    // those figures are asked for again below rather than assumed.
    val touch = !FormFactor.isTv(context)
    val lessMotion = rememberReducedMotion() || Motion.reduced
    // On a tablet the heading, the topic tabs, the selection bar and the tiles share one edge, inside
    // [com.tmplayer.ui.components.LargeScreen.GridMax] (WP-44): the chat list and Downloads stand in a column,
    // and a grid that ran to 16 dp on a 1280 dp window looked like another app beside them.
    val window = androidx.compose.ui.platform.LocalConfiguration.current
    val edge = if (touch) {
        TOUCH_EDGE + com.tmplayer.ui.components.LargeScreen.gridGutter(window.screenWidthDp.dp, window.screenHeightDp.dp, TOUCH_EDGE)
    } else {
        Tv.SafeH
    }
    // The limits are part of the key: changing them in Settings has to rebuild the listing,
    // not leave a stale one filtered by the old bounds. Scoped to this screen rather than to the
    // activity, so a session's chats do not each leave behind an item list full of minithumbnail
    // byte arrays. The cost is one re-listing when a chat is reopened.
    // "Show them" on the row that says small videos are hidden lists them for this visit to the
    // chat: the stored switch is not changed, so the next visit hides them again (R1).
    var showAllThisVisit by remember(chatId) { mutableStateOf(false) }
    val floor = if (showAllThisVisit) SizeFilter.FLOOR else minSizeBytes
    val owner = remember(chatId, floor, maxSizeBytes) { MediaScreenStore() }
    DisposableEffect(owner) { onDispose { owner.viewModelStore.clear() } }
    val viewModel: MediaListViewModel = viewModel(
        viewModelStoreOwner = owner,
        key = "media-$chatId-$floor-$maxSizeBytes",
        factory = MediaListViewModelFactory(chatId, floor, maxSizeBytes, SettingsStore(context)),
    )
    // A download leaving the queue has usually just landed in Downloads, so the tiles are asked
    // again: the badge on it moves from the queue's figure to Downloaded.
    val queueSize by remember { OfflineDownloads.active.map { it.size }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(initialValue = 0)
    LaunchedEffect(queueSize) { viewModel.refreshLocalAvailability() }
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Leaving the app, the player's own screen included, stops the reading of a whole chat.
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { viewModel.stopReading() }
    com.tmplayer.PerfReady("media", state is com.tmplayer.ui.components.UiState.Content)
    // What the listing does behind the grid on screen (WP-94): Updating while a kept grid is
    // read again, and the failure, with the time it was fresh, when that did not work. Read here,
    // above the listing, because the header's Refresh pill and the pill over the grid both show it.
    val work by viewModel.status.collectAsStateWithLifecycle()
    val workAsked by viewModel.statusAsked.collectAsStateWithLifecycle()
    val topicBar by viewModel.topics.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    var query by remember { mutableStateOf("") }
    val recentStore = remember(context) { SettingsStore(context) }
    val recentSearches by recentStore.recentSearches.collectAsStateWithLifecycle(initialValue = emptyList())
    val recentScope = rememberCoroutineScope()
    val clearRecent: () -> Unit = { recentScope.launch { recentStore.clearRecentSearches() } }
    // This chat's order (see VideoSort), and the viewer's corrections, which regroup and rename.
    val sort by remember(chatId) { recentStore.videoSort(chatId) }.collectAsStateWithLifecycle(initialValue = com.tmplayer.data.VideoSort.DEFAULT)
    // Posters or detail rows, one setting for the device (Sort and filter menu, Layout).
    val layout by recentStore.videoLayout.collectAsStateWithLifecycle(initialValue = com.tmplayer.data.VideoLayout.DEFAULT)
    val rows = layout == com.tmplayer.data.VideoLayout.Details
    val corrections by com.tmplayer.data.VideoCorrections.state.collectAsStateWithLifecycle()
    // A part read as a whole video regroups its card ([com.tmplayer.data.PieceHeads]).
    val wholeParts by com.tmplayer.data.PieceHeads.wholeParts.collectAsStateWithLifecycle()
    var sorting by remember { mutableStateOf(false) }
    // Which of the chat's videos are listed (see VideoFilter), remembered per chat beside its order.
    val filter by remember(chatId) { recentStore.videoFilter(chatId) }.collectAsStateWithLifecycle(initialValue = com.tmplayer.data.VideoFilter.DEFAULT)
    // And what a video is (U6): length, picture, HDR, subtitles, language, when added; per chat.
    val storedFacets by remember(chatId) { recentStore.videoFacets(chatId) }.collectAsStateWithLifecycle(initialValue = com.tmplayer.data.VideoFacets.NONE)
    val chatGenres = com.tmplayer.ui.browse.rememberChatGenres(chatId)
    val facets = chatGenres.effective(storedFacets)
    // "Show them" over the grid: the filters set aside while this chat is open, kept for next time.
    var filterPaused by remember(chatId) { mutableStateOf(false) }
    val clearFilter: () -> Unit = {
        filterPaused = false
        recentScope.launch { recentStore.clearVideoFilters(chatId) }
    }
    val filtersOn = filter != com.tmplayer.data.VideoFilter.All || !facets.isDefault
    var gridLanguages by remember(chatId) { mutableStateOf(emptyList<String>()) }
    var gridYears by remember(chatId) { mutableStateOf(emptyList<Int>()) }
    // One menu for the order, the Show filter and the one size switch ("Hide small clips"), the
    // same groups on every device.
    // What "Select all" and "Play random" mean, which is every video the listing has fetched so far. The bar lives
    // above the listing and cannot see inside it, so the loaded page is passed out to here.
    var listedItems by remember(chatId) { mutableStateOf<List<MediaItem>>(emptyList()) }
    var shelfShown by remember(chatId) { mutableStateOf<List<ShelfEntry>>(emptyList()) }
    // The grid's own order, where it is not the chat's timeline: the player steps through it (GitHub 72).
    fun shownOrder(): List<MediaItem> = if (com.tmplayer.data.SourceOrder.ownOrder(sort, query, filtersOn)) {
        shelfShown.filterIsInstance<ShelfEntry.File>().map { it.item }
    } else {
        emptyList()
    }
    val playListed: (MediaItem) -> Unit = { item ->
        com.tmplayer.data.SourceOrder.arm(item, shownOrder())
        onPlay(item)
    }
    val menu = VideoMenuState(
        sort = sort,
        filter = filter,
        layout = layout,
        onLayout = { picked ->
            sorting = false
            if (picked != layout) recentScope.launch { val _ = runCatchingCancellable { recentStore.setVideoLayout(picked) } }
        },
        onSort = { picked ->
            sorting = false
            if (picked != sort) recentScope.launch { recentStore.setVideoSort(chatId, picked) }
        },
        // A filter keeps the menu open, the grid changing behind it; a sort closes it (M11).
        onFilter = { picked ->
            filterPaused = false
            if (picked != filter) recentScope.launch { recentStore.setVideoFilter(chatId, picked) }
        },
        // Play all (WP-32): the first listed video, then the chat's order a page at a time (PlayAll, ChatOrder).
        onPlayAll = listedItems.firstOrNull()?.let { oldestLoaded ->
            {
                val first = shownOrder().firstOrNull() ?: oldestLoaded
                sorting = false
                com.tmplayer.data.PlayAll.arm(com.tmplayer.data.PlayAll.Request(first.chatId, first.messageId, com.tmplayer.data.PlayAll.Mode.Chat))
                playListed(first)
            }
        },
        // Shuffle (WP-87): one of the loaded videos in a seeded order, the rest drawn by pages. Not for a chat of one video.
        onShuffle = if (listedItems.size < 2) null else ({
            sorting = false
            val seed = com.tmplayer.data.PlayAll.newSeed(System.nanoTime())
            com.tmplayer.data.PlayAll.shuffleFirst(seed, listedItems)?.let { first ->
                com.tmplayer.data.PlayAll.arm(com.tmplayer.data.PlayAll.Request(first.chatId, first.messageId, com.tmplayer.data.PlayAll.Mode.ChatShuffle, seed))
                onPlay(first)
            }
        }),
        // One of the videos loaded so far, never a whole chat fetched for it (PlayRandom).
        onPlayRandom = if (listedItems.isEmpty()) null else ({
            sorting = false
            com.tmplayer.data.PlayRandom.next(
                scope = com.tmplayer.data.PlayRandom.chatScope(chatId, topicBar?.selected ?: 0),
                items = listedItems,
                id = { it.id },
                watched = { SettingsStore.progressKey(it.chatId, it.messageId) in watchedVideos },
            )?.let(onPlay)
        }),
        facets = facets,
        genres = chatGenres.offered,
        onReadAll = (state as? com.tmplayer.ui.components.UiState.Content)?.value?.takeIf { !it.endReached && query.isBlank() }?.let {
            {
                sorting = false
                viewModel.readAll()
            }
        },
        languages = gridLanguages,
        years = gridYears,
        onFacets = { picked ->
            filterPaused = false
            if (picked != facets) recentScope.launch { recentStore.setVideoFacets(chatId, picked) }
        },
        // The switch reads what is applied now: off while "Show them" has the small ones up. It
        // stays in the menu when pressed, so the remote stays on it while the grid changes behind.
        hideSmall = SizeFilter.hidesSmallClips(floor),
        onHideSmall = { on ->
            if (on && showAllThisVisit && SizeFilter.hidesSmallClips(minSizeBytes)) {
                showAllThisVisit = false
            } else {
                showAllThisVisit = false
                recentScope.launch { val _ = runCatchingCancellable { recentStore.setHideSmallClips(on) } }
            }
        },
        customLimits = if (SizeFilter.hasCustomLimits(minSizeBytes, maxSizeBytes)) SizeFilter.describe(minSizeBytes, maxSizeBytes) else null,
        onResetLimits = {
            showAllThisVisit = false
            recentScope.launch { val _ = runCatchingCancellable { recentStore.resetSizeLimits() } }
        },
    )
    // Small videos left out by "Hide small clips", said by the row that ends the grid and, for a
    // chat with nothing else, by the empty state. A search ignores the floor, so it hides nothing.
    val sizeHidden by viewModel.sizeHidden.collectAsStateWithLifecycle()
    val shownHidden = if (query.isBlank()) sizeHidden else 0
    // The count and length of what the grid holds, for the header (user, 2026-12-06; ChatTotals). Not while searching.
    val totalsList = (state as? com.tmplayer.ui.components.UiState.Content)?.value
    val totalsLabel = rememberChatTotalsLabel(totalsList?.items, shownHidden, totalsList?.endReached ?: false, searching = query.isNotBlank())
    // A search for the developer phrase turns on the hidden name check in Settings instead.
    val submit: () -> Unit = {
        if (query.trim().equals(com.tmplayer.data.DEVELOPER_PHRASE, ignoreCase = true)) {
            recentScope.launch { recentStore.setDeveloperOptions(true) }
            com.tmplayer.ui.components.showMessage(context, s.logsDeveloperOn)
            query = ""
        } else {
            viewModel.search(query)
        }
    }
    // Typing searches the chat once it rests (MediaListViewModel.type); the search key, a recent
    // search, voice and Clear go through submit, at once.
    LaunchedEffect(query) { viewModel.type(query) }
    val chatSearching by viewModel.searching.collectAsStateWithLifecycle()
    // A phone's Sort is a popover over the chat's bar, drawn by TouchMediaScaffold; a remote's is this panel.
    if (sorting && !isTouch()) {
        VideoSortSheet(menu, onDismiss = { sorting = false })
    }
    // Whatever the remote is standing on, for the name strip along the bottom.
    var standingOn by remember { mutableStateOf<MediaItem?>(null) }
    // It changes on every move of the remote, so the grid's own Box reads only whether there is
    // one (for the chips' clearance) and the strip reads which one in its own scope below: a
    // read here recomposed the whole grid on every step.
    val standing by remember { derivedStateOf { standingOn != null } }
    // The states every tile reads, collected once for the grid ([LocalTileShared]).
    val tileShared = com.tmplayer.ui.components.rememberTileShared()
    val connectionOffset = if (connectionNotice == ConnectionNotice.Hidden) 0.dp else 56.dp
    var reconnectPending by remember(chatId) { mutableStateOf(false) }
    var reportTarget by remember { mutableStateOf<SponsoredItem?>(null) }
    var reportTitle by remember { mutableStateOf("") }
    var reportOptions by remember { mutableStateOf<List<SponsoredReportOption>>(emptyList()) }

    fun handleReport(item: SponsoredItem, optionId: ByteArray = byteArrayOf()) {
        viewModel.reportSponsored(
            item = item,
            optionId = optionId,
            onResult = { outcome ->
                when (outcome) {
                    is SponsoredReportOutcome.Options -> {
                        reportTarget = item
                        reportTitle = outcome.title
                        reportOptions = outcome.options
                    }
                    SponsoredReportOutcome.Reported -> {
                        reportTarget = null
                        reportOptions = emptyList()
                        onOfflineAction(s.gridSponsoredReported)
                    }
                    SponsoredReportOutcome.AdsHidden -> {
                        reportTarget = null
                        reportOptions = emptyList()
                        onOfflineAction(s.gridSponsoredHidden)
                    }
                    SponsoredReportOutcome.PremiumRequired -> {
                        reportTarget = null
                        reportOptions = emptyList()
                        onOfflineAction(s.gridSponsoredPremium)
                    }
                    SponsoredReportOutcome.Unavailable -> {
                        reportTarget = null
                        reportOptions = emptyList()
                        onOfflineAction(s.gridSponsoredUnavailable)
                    }
                }
            },
            onFailure = onOfflineAction,
        )
    }

    val openSponsored = rememberSponsorPress(viewModel::clickSponsored, onOfflineAction)

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshLocalAvailability()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(telegramConnected) {
        if (!telegramConnected) {
            reconnectPending = true
        } else if (reconnectPending) {
            reconnectPending = false
            viewModel.load()
        }
    }

    val refresh = {
        viewModel.load()
        if (offline) onOfflineAction(s.gridOfflineRefresh)
    }

    // The video whose page is open (nothing while none is), over the pages "More like this" was taken from, so Back
    // walks back through them before it closes the page.
    val details = rememberDetailBackStack<MediaItem>(chatId, itemOf = { it }, rebuild = { item, _ -> item })
    // The listing as last arranged, shows folded together: where an open show is looked up again
    // after the phone is turned and the activity made anew.
    /** The show whose seasons and episodes are open over the grid, kept across a turn of the phone. */
    val openSeries = rememberOpenSeries(chatId) { key, chat ->
        shelfShown.firstNotNullOfOrNull { entry -> (entry as? ShelfEntry.Show)?.series?.takeIf { it.key == key && it.cover.chatId == chat } }
    }
    // Whichever video a long press is asking about: the quick menu, which leads to the page.
    var heldMenuOf by remember(chatId) { mutableStateOf<MediaItem?>(null) }
    // The tile the remote was on last, for the header's Options pill; read only by the pill (WP-14).
    val lastTile = remember(chatId) { mutableStateOf<OptionsTarget?>(null) }
    val tileScroller = remember(chatId) { TileScroller() }
    val tileReturn = rememberTileReturn()
    // A show card held: its menu (HX20).
    var heldSeries by remember(chatId) { mutableStateOf<com.tmplayer.data.Series?>(null) }

    // The videos ticked for one batch download, held as the items themselves rather than as ids:
    // the download is worked out and started well after the tick, by which time paging may have
    // handed the listing a fresh list, and an id with nothing to look it up in is not a video.
    var selected by remember(chatId) { mutableStateOf<Map<String, MediaItem>>(emptyMap()) }
    var selecting by remember(chatId) { mutableStateOf(false) }
    // The batch Mark as watched (true) or unwatched (false) waiting for its one confirm.
    var markAsk by remember(chatId) { mutableStateOf<Boolean?>(null) }
    val scope = rememberCoroutineScope()
    val settings = remember(context) { SettingsStore(context) }
    // The remote's hint on a tile, and the one slot a hint of this grid's visit shares (WP-14).
    val tileHint = rememberTileOptionsHint(settings)
    val hintSlot = remember(chatId) { com.tmplayer.ui.components.HintSlot() }
    val tileStrip = remember(chatId) { com.tmplayer.ui.components.TileStrip() }
    val detailFirst by settings.detailFirst.collectAsState(initial = true)
    val watch = remember(watchProgress, watchedVideos, touchTimes) {
        SeriesWatch(
            point = { watchProgress[SettingsStore.progressKey(it.chatId, it.messageId)] },
            finished = { SettingsStore.progressKey(it.chatId, it.messageId) in watchedVideos },
            touchedAt = { touchTimes[SettingsStore.progressKey(it.chatId, it.messageId)] },
        )
    }

    fun leaveSelection() {
        // The bar goes, and the remote with it if it stood there: back to the card it came from.
        // Its place too, for a card an action took out of the list: the neighbour takes the remote.
        lastTile.value?.key?.let {
            tileReturn.comeBackTo(it, shelfShown.indexOfFirst { e -> e.key == it })
            // At once, while the bar is still there: the remote left without a place took the first
            // card for a frame, and the grid went back to its top for it.
            val _ = tileReturn.request(it)
        }
        selecting = false
        selected = emptyMap()
    }

    // Ctrl+A from a hardware keyboard (WP-39): the same as the bar's Select all, entering the mode if need be.
    // What Select all takes. A phone's list keeps its shows while ticking, so it takes what is shown:
    // the videos the filter leaves and every episode of the shows among them. A television's list
    // opens its shows into episodes while ticking, so there it is the listing.
    val pickable = remember(touch, shelfShown, listedItems) {
        if (!touch) listedItems else shelfShown.flatMap { entry ->
            when (entry) {
                is ShelfEntry.File -> listOf(entry.item)
                is ShelfEntry.Show -> entry.series.episodes.map { it.item }
            }
        }
    }
    val latestPickable by rememberUpdatedState(pickable)
    DisposableEffect(chatId) {
        val handler: () -> Boolean = handler@{
            if (latestPickable.isEmpty()) return@handler false
            selecting = true
            selected = latestPickable.associateBy { it.id }
            true
        }
        GridKeys.selectAll = handler
        onDispose { if (GridKeys.selectAll === handler) GridKeys.selectAll = null }
    }

    fun toggle(item: MediaItem) {
        selected = selected.toggled(item)
        // A phone's selection ends with its last tick.
        if (touch && selected.isEmpty()) leaveSelection()
    }

    fun startSelecting(item: MediaItem) {
        selected = mapOf(item.id to item)
        selecting = true
    }

    // Only while there is a selection to leave, so Back still leaves the chat the rest of the time.
    BackHandler(enabled = selecting) { leaveSelection() }

    /**
     * Queues videos, having first asked the disk whether they fit: see [queueDownloads], which
     * every route in goes through, the detail panel's Download included.
     */
    fun downloadThese(ticked: List<MediaItem>) {
        // A chat that restricts saving content may be watched here but not kept, so its videos
        // drop out of a selection quietly; the bar does not offer Download when only they are left.
        val chosen = ticked.filter { it.canBeSaved }
        if (chosen.isEmpty()) return
        leaveSelection()
        scope.launch {
            queueDownloads(context, settings, chosen, byPress = true) { chatTitle }?.let(onOfflineAction)
        }
    }

    // A refresh that keeps its content stays a Content state throughout, so the pull gesture waits
    // on a new state instance instead. The timeout stops the spinner turning for ever when a
    // request against a dead connection never emits at all.
    var refreshing by remember(chatId) { mutableStateOf(false) }
    LaunchedEffect(refreshing) {
        if (!refreshing) return@LaunchedEffect
        val before = viewModel.state.value
        withTimeoutOrNull(REFRESH_TIMEOUT_MS) { viewModel.state.first { it !== before } }
        refreshing = false
    }

    // The television's search field is being typed into. Each pause in the typing lists the
    // answer, and nothing the listing does then may take the field's focus: that closed the
    // keyboard after a letter or two (user, 2026-10-23).
    var typing by remember { mutableStateOf(false) }
    // The remote's Search key asks the grid to take the focus once the answer has a first tile.
    var focusResults by remember { mutableStateOf(false) }
    val typingNow = typing && !selecting

    val listing: @Composable () -> Unit = {
      CompositionLocalProvider(
          com.tmplayer.ui.components.LocalTileShared provides tileShared,
          com.tmplayer.ui.components.LocalTileOptionsHint provides tileHint,
          com.tmplayer.ui.components.LocalHintSlot provides hintSlot,
          com.tmplayer.ui.components.LocalTileStrip provides tileStrip.takeIf { !isTouch() },
      ) {
        StateScaffold(
            state,
            onRetry = viewModel::load,
            loading = { MediaGridSkeleton() },
            takeFocus = !typingNow,
            onAction = { action ->
                viewModel.act(action)
                // The search across every chat lives with the chat list: back there, where it opens.
                if (action == com.tmplayer.ui.components.StateAction.SearchAllChats) onBack()
                if (action == com.tmplayer.ui.components.StateAction.ShowSmall) showAllThisVisit = true
            },
        ) { list ->
            // On a phone the column count follows the width, which follows the orientation.
            // Everything that counts in columns, the paging lead included, reads it from here so
            // there is only ever one figure in play.
            val gridDensity = LocalDensity.current
            val windowSize = LocalWindowInfo.current.containerSize
            var containerSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
            val effectiveSize = if (containerSize.width > 0 && containerSize.height > 0) containerSize else windowSize
            val maxWidth = with(gridDensity) { effectiveSize.width.toDp() }
            val maxHeight = with(gridDensity) { effectiveSize.height.toDp() }
            Box(
                Modifier
                    .fillMaxSize()
                    .onSizeChanged { if (it.width > 0 && it.height > 0 && it != containerSize) containerSize = it },
            ) {
            // Films and shows are 2:3 posters, every other video a 16:9 card, and the two counts
            // across differ; the grid's own columns are a count both divide (see TileGrid).
            val landscape = maxWidth > maxHeight
            // The Details layout is one count of rows across for posters and wide cards alike.
            val rowColumns = if (rows) TileGrid.rowColumns(maxWidth - edge * 2, touch) else 0
            val landscapeCards = com.tmplayer.ui.components.LocalLandscapeCards.current
            val posterColumns = if (rows) rowColumns else if (landscapeCards) TileGrid.wideColumns(maxWidth - edge * 2, touch, landscape, com.tmplayer.ui.theme.LocalCoverSize.current) else TileGrid.posterColumns(maxWidth - edge * 2, touch, landscape, gridDensity.fontScale, com.tmplayer.ui.theme.LocalCoverSize.current)
            val wideColumns = if (rows) rowColumns else TileGrid.wideColumns(maxWidth - edge * 2, touch, landscape, com.tmplayer.ui.theme.LocalCoverSize.current)
            val columns = TileGrid.columns(posterColumns, wideColumns)
            // A show is one tile that opens its seasons and episodes, and a film posted several
            // times over (720p, 1080p, HEVC) is one tile led by the copy the viewer already
            // started, the rest a pick in its details. Not while searching or ticking videos:
            // then every episode stands on its own, to be found or picked one by one.
            // A phone's list stands still when ticking starts: same shows, same filter, same place.
            val grouping = query.isBlank() && (!selecting || touch)
            // Worked out off the main thread: grouping reads every file name through the name
            // parser, which on a page of a few hundred videos is a frame or two on a television
            // stick. The skeleton stays up until the first answer, so tiles never jump from one
            // file each into shows; later pages keep the previous listing up while they are read.
            // Sorted only outside a search, whose order is its ranking.
            val order = if (query.isBlank()) sort else com.tmplayer.data.VideoSort.Newest
            // Filtered too, outside a search and outside ticking, where every video has to be reachable.
            val shownFilter = if (grouping && !filterPaused) filter else com.tmplayer.data.VideoFilter.All
            val shownFacets = if (grouping && !filterPaused) facets else com.tmplayer.data.VideoFacets.NONE
            // A chat opened again from the page cache lists what it listed last time: the shelf laid
            // out from those same videos then is used for the first frame, rather than a frame or
            // two of skeleton while it is worked out again.
            val noPosterStamp = com.tmplayer.ui.browse.DebugGridTools.stamp
            val played = if (order == com.tmplayer.data.VideoSort.LastPlayed) touchTimes else emptyMap()
            val inputs = shelfInputs(list.items, watchProgress, grouping, order, corrections, watchedVideos, shownFilter, shownFacets, played, noPosterStamp, chatGenres, wholeParts)
            val calm = remember(chatId) { CalmPage() }
            val arrangedShelf = rememberChatShelf(chatId, calm, tileReturn, inputs, list.items) {
                // Each tile's online question read here, off the main thread, where the tiles
                // would otherwise each read it as they scroll in ([MediaItem.metaQuery]).
                if (com.tmplayer.online.OnlineMetadata.current != null) list.items.forEach { it.metaQuery }
                arrangeShelf(list.items, watchProgress, grouping, order, watchedVideos.keys, corrections, shownFilter, shownFacets, genres = chatGenres.bits, touchTimes = played, extraScreen = com.tmplayer.ui.browse.DebugGridTools.screener())
            }
            val (shelf, repeatedCaptions, posterKeys) = arrangedShelf ?: run {
                MediaGridSkeleton()
                return@Box
            }
            // A sponsored card takes the whole row, so it waits for the row it falls in to fill.
            val feed = remember(shelf, list.sponsored, columns, posterColumns, wideColumns, posterKeys) {
                placeSponsored(shelf, list.sponsored, columns) {
                    if (it.key in posterKeys) columns / posterColumns else columns / wideColumns
                }
            }
            // A chat or a topic that is one course of lessons says how far through it the viewer
            // is, over the listing; not while searching or ticking, when the listing is a pick.
            // Off the main thread, as the shelf is: it reads every name through the lesson parser,
            // and runs again whenever anything is watched.
            val course by produceState<com.tmplayer.data.CourseProgress?>(null, list.items, watch, grouping) {
                value = if (grouping) withContext(Dispatchers.Default) { watch.course(list.items) } else null
            }
            val courseTitle = topicBar?.let { bar -> bar.nameOf(bar.selected) } ?: chatTitle
            // Every order but Newest is of what has loaded so far, while older pages remain.
            val loadedOnly = com.tmplayer.data.VideoSorting.sortsLoadedOnly(order, list.endReached)
            // A filter in force says so over the listing, with the way out, so a chat that seems to
            // have lost half its videos never reads as TMPlayer losing them.
            val filterTotal = arrangedShelf?.total ?: 0
            val filterHidden = arrangedShelf?.hidden ?: 0
            val filterLabel = videoFiltersLabel(shownFilter, shownFacets, s)
            LaunchedEffect(arrangedShelf?.languages) { arrangedShelf?.languages?.let { if (grouping) gridLanguages = it } }
            LaunchedEffect(arrangedShelf?.years) { arrangedShelf?.years?.let { if (grouping) gridYears = it } }
            // Every loaded video hidden: the empty state with Clear filters, in the grid's place.
            val hidesAll = filterLabel != null && shelf.isEmpty() && filterTotal > 0
            // Pages the grid asked for by itself while the filters kept it short (U6): a few, then Keep looking.
            var autoPages by remember(chatId, shownFilter, shownFacets) { mutableIntStateOf(0) }
            // Loads the grid asked for by itself since the viewer last moved it, and where it stood then.
            // A search, a topic or a filter is another list, with a cap of its own.
            val idleList = listOf(chatId, query, topicBar?.selected ?: 0, shownFilter, shownFacets, filterPaused)
            var idleLoads by remember(idleList) { mutableIntStateOf(0) }
            val idleFrom = remember(idleList) { intArrayOf(-1) }
            val idleStopped = filterLabel == null && !list.endReached && !list.loadingMore && feed.isNotEmpty() &&
                !com.tmplayer.data.VideoFaceting.mayLoadIdle(idleLoads)
            val keepLooking = filterLabel != null && !list.endReached && autoPages >= com.tmplayer.data.VideoFaceting.AUTO_PAGES
            // Where the remote goes when a Keep looking button it stood on goes away (see [KeepLookingFocus]).
            val looking = remember(chatId) { KeepLookingFocus() }
            val landing = remember { FocusRequester() }
            val lookFrom = { action: () -> Unit -> { looking.pressed(shelf.size, lastTile.value?.key, shelf.map { it.key }); action() } }
            val filterNote = (filterLabel != null && !hidesAll && filterHidden > 0) || (filterPaused && filtersOn && grouping)
            // Self-destructing videos are left out (only Telegram opens them): a quiet line says so.
            val selfDestructing by viewModel.selfDestructing.collectAsStateWithLifecycle()
            val selfDestructNote = query.isBlank() && selfDestructing > 0
            // A closed note takes no header line, so the header item and the index offset count only what shows.
            val loadedNote = com.tmplayer.ui.components.rememberNoteDismissal(com.tmplayer.data.CardIds.NOTE_SORT_LOADED)
            val selfDestructNoteState = com.tmplayer.ui.components.rememberNoteDismissal(com.tmplayer.data.CardIds.NOTE_SELF_DESTRUCT)
            val loadedNoteShown = loadedOnly && loadedNote.shown
            val selfDestructShown = selfDestructNote && selfDestructNoteState.shown
            // One place for every note above the list.
            val noteModifier = Modifier.padding(horizontal = if (touch) 4.dp else 0.dp).padding(bottom = 6.dp) // size-ok: the gap the lines above the list have always had
            val courseHeader: @Composable () -> Unit = {
                if (touch && totalsLabel != null) {
                    ChatTotalsLine(totalsLabel, Modifier.padding(horizontal = 4.dp).padding(bottom = 6.dp))
                }
                if (filterNote) {
                    FilterNote(
                        hidden = filterHidden,
                        paused = filterPaused,
                        onShowThem = { filterPaused = true },
                        onFilterAgain = { filterPaused = false },
                        onClear = clearFilter,
                        onKeepLooking = if (keepLooking) lookFrom { autoPages = 0; viewModel.loadMore() } else null,
                        modifier = noteModifier,
                    )
                }
                if (loadedOnly) {
                    com.tmplayer.ui.components.DismissibleNote(
                        com.tmplayer.data.CardIds.NOTE_SORT_LOADED,
                        s.gridSortLoadedNote(list.items.size),
                        noteModifier,
                        dismissal = loadedNote,
                    )
                }
                if (selfDestructNote) {
                    com.tmplayer.ui.components.DismissibleNote(
                        com.tmplayer.data.CardIds.NOTE_SELF_DESTRUCT,
                        s.gridSelfDestructingHidden(selfDestructing),
                        noteModifier,
                        dismissal = selfDestructNoteState,
                    )
                }
                course?.let {
                    CourseHeader(
                        progress = it,
                        title = courseTitle,
                        onPlay = onPlay,
                        modifier = Modifier.padding(horizontal = if (touch) 4.dp else 0.dp).padding(bottom = 4.dp),
                    )
                }
            }
            LaunchedEffect(list.items) {
                listedItems = list.items
                com.tmplayer.data.NameReport.remember(chatId, list.items)
            }
            LaunchedEffect(shelf) { shelfShown = shelf }
            // Online metadata is on by default, so the first grid says once where posters come
            // from (see OnlineMetaNotice); not while searching or ticking, when the listing is a pick.
            val metaNotice = grouping && metaNoticeShown()
            // Where this listing was left on the last visit, so coming back to a chat finds the
            // same pages at the same place ([MediaListViewModel.restoredScroll]); written as it goes.
            val restored = remember(viewModel) { viewModel.restoredScroll }
            val gridState = com.tmplayer.ui.components.rememberAheadGridState(restored.first, restored.second)
            DisposableEffect(viewModel) {
                onDispose { viewModel.rememberScroll(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset) }
            }
            KeepCalm(calm, gridState, covered = details.top != null || heldMenuOf != null || openSeries.series != null || heldSeries != null || selecting)
            val firstItem = remember { FocusRequester() }
            // The tile a video's page (or a show's, or the hold menu) was opened from, which the
            // remote goes back to when it closes rather than to the first tile.
            // The tiles a Page or Channel key, or the first Back from deep in the grid, can land on.
            val pageTiles = com.tmplayer.ui.components.rememberPageTiles(settings)
            val firstKey = shelf.firstOrNull()?.key
            // The first row of a television's listing, by key. Focus landing there asks to be
            // brought into view with the focus clearance above it, which scrolls the listing a
            // little way off the top. Back to the very top instead, once that scroll has settled.
            val firstRowKeys = remember(feed, posterColumns, wideColumns) {
                if (touch) {
                    emptySet()
                } else {
                    val across = if (firstKey in posterKeys) posterColumns else wideColumns
                    feed.takeWhile { it is MediaFeedEntry.Media }
                        .take(across)
                        .map { (it as MediaFeedEntry.Media).item.key }
                        .toSet()
                }
            }
            val metaNoticeCard: @Composable () -> Unit = {
                OnlineMetaNotice(
                    start = if (touch) 4.dp else 0.dp,
                    end = if (touch) 4.dp else 0.dp,
                    onTurnedOff = onOfflineAction,
                    // The pressed button goes with the note, so a remote is handed back to a video.
                    onDismissed = { if (!touch) { val _ = runCatching { firstItem.requestFocus() } } },
                )
            }
            // An off left over from an older version is asked about once, here rather than over
            // Home, where it would be the first thing on screen.
            OnlineMetaInvite(onAnswered = { if (!touch) { val _ = runCatching { firstItem.requestFocus() } } })
            // A television's listing runs to the screen's foot; only its end, and the focused card,
            // keep clear of the foot strip.
            // Where a card does not fit above a two-line strip (large text on a small screen), the
            // name takes one line: the card already says it. Worked out from the card's own
            // measures, not the cards in view, so the strip keeps one height while scrolling.
            val nameLines = if (touch || rows) 2 else {
                val density = LocalDensity.current
                val measurer = rememberTextMeasurer()
                val nameStyle = tvCardName(MaterialTheme.typography.bodyMedium)
                val factStyle = MaterialTheme.typography.labelSmall
                val cardPx = remember(density, measurer, nameStyle, factStyle, effectiveSize.width, edge, columns, posterColumns, landscapeCards, s) {
                    with(density) {
                        // The widest poster: the grid rounds its cells unevenly.
                        val gapPx = TileGrid.TvGap.roundToPx()
                        val inside = effectiveSize.width - 2 * edge.roundToPx() - (columns - 1) * gapPx
                        val span = columns / posterColumns
                        val width = (inside + columns - 1) / columns * span + gapPx * (span - 1)
                        val art = if (landscapeCards) width * 9f / 16f else width * 3f / 2f
                        val name = if (landscapeCards) 0 else measurer.measure("Ag\nAg", nameStyle).size.height
                        val fact = measurer.measure(s.formatter.size(1L shl 30), factStyle).size.height
                        art.roundToInt() + name + fact + (10.dp + 2.dp).roundToPx()
                    }
                }
                val twoLinesPx = with(density) { (tvFootRoom() + connectionOffset + Tv.FocusClearance).toPx() }
                val lines by remember(cardPx, twoLinesPx) {
                    derivedStateOf {
                        val height = gridState.layoutInfo.viewportSize.height
                        if (height > 0 && cardPx > height - twoLinesPx) 1 else 2
                    }
                }
                lines
            }
            val footRoom = if (touch) 0.dp else tvFootRoom(nameLines) + connectionOffset
            val footPx = with(LocalDensity.current) { footRoom.toPx() }
            fun focusOf(entry: ShelfEntry): Modifier {
                val lands = if (entry.key == looking.landKey) Modifier.focusRequester(landing) else Modifier
                val first = (if (entry.key == firstKey) Modifier.focusRequester(firstItem) else Modifier).then(lands)
                if (entry.key !in firstRowKeys) return first
                return first.onFocusChanged { state ->
                    if (state.isFocused) {
                        scope.launch {
                            delay(FOCUS_SETTLE_MS)
                            // The remote only passed over this tile, on its way back to another.
                            if (!touch && !tileReturn.isOn(entry.key)) return@launch
                            // Only when the list has moved off its start: asked again on every
                            // press along a row already at the top, it pulled the grid back up
                            // after each step and the row jumped.
                            // At once on a television, as every other move of the remote is there.
                            val tv = com.tmplayer.ui.theme.Motion.television
                            // Not where the top would put this card under the foot strip: a card
                            // too tall for that stays where the remote's step brought it.
                            val page = gridState.layoutInfo
                            val head = page.visibleItemsInfo.firstOrNull { it.index == 0 }
                            val card = page.visibleItemsInfo.firstOrNull { it.key == entry.key }
                            if (footPx > 0f && head != null && card != null &&
                                page.beforeContentPadding + card.offset.y - head.offset.y + card.size.height > page.viewportSize.height - footPx
                            ) {
                                return@launch
                            }
                            if (gridState.firstVisibleItemIndex != 0 || gridState.firstVisibleItemScrollOffset != 0) {
                                if (tv) gridState.scrollToItem(0) else gridState.animateScrollToItem(0)
                            }
                        }
                    }
                }
            }

            // The phone's grid is compact but not captionless: two lines of the name under each
            // card, since the name is often the only thing telling two releases apart.
            val dense = touch
            // On a phone a new order, a search or a filter moves the cards to their new places and
            // fades the newcomers in, rather than redrawing the list at once. Not past a few
            // hundred, where the bookkeeping costs more than the motion is worth.
            val animateCards = touch && !lessMotion && feed.size <= ANIMATED_ITEMS_MAX
            val gap = if (touch) TileGrid.TouchGap else TileGrid.TvGap
            val padding = PaddingValues(
                start = edge,
                end = edge,
                // Room above the first row for a focused tile to grow into.
                top = if (touch) 0.dp else Tv.FocusClearance,
                // A television crops its outermost few percent, so the last row needs
                // clearance or its titles are cut off the bottom of the panel. A phone crops
                // nothing but does put a gesture bar over the last row.
                bottom = if (touch) maxOf(navigationBarPadding(), LocalBottomChrome.current) + 16.dp else footRoom,
            )

            // The strip only belongs there while the remote is somewhere in the listing, and a
            // move between two cards drops focus for a frame before the next card takes it. The
            // wait absorbs that gap, so stepping along a row does not make the strip blink.
            var listHasFocus by remember { mutableStateOf(false) }
            LaunchedEffect(listHasFocus) {
                if (!listHasFocus) {
                    delay(FOCUS_SETTLE_MS)
                    standingOn = null
                }
            }

            Box(
                Modifier
                    .fillMaxSize()
                    .onFocusChanged { listHasFocus = it.hasFocus }
                    // An arrow while Keep looking reads: the viewer has the remote, and the landing leaves it be.
                    .onPreviewKeyEvent { event ->
                        if (looking.pending && event.type == androidx.compose.ui.input.key.KeyEventType.KeyDown &&
                            event.key in ARROW_KEYS
                        ) {
                            looking.viewerMoved = true
                        }
                        false
                    },
            ) {
                ClearOfFootStrip(footRoom, { gridState.layoutInfo.viewportSize.height }) {
                    StepList(gridState) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(columns),
                            state = gridState,
                            modifier = Modifier.fillMaxSize().then(calm.watch).fromSkeleton().glideJumps(horizontal = false).keepTopInSight(gridState, enabled = !touch, footRoom = footRoom).dropStaleArrowRepeats().pageKeys(gridState, pageTiles),
                            contentPadding = padding,
                            horizontalArrangement = Arrangement.spacedBy(gap),
                            verticalArrangement = Arrangement.spacedBy(gap),
                        ) {
                            if (metaNotice) {
                                item(key = "meta-notice", span = { GridItemSpan(maxLineSpan) }) { metaNoticeCard() }
                            }
                            if (course != null || loadedNoteShown || filterNote || selfDestructShown || (touch && totalsLabel != null)) {
                                listingHeader { courseHeader() }
                            }
                            if (hidesAll) {
                                item(key = "filter-hides-all", span = { GridItemSpan(maxLineSpan) }) {
                                    FilterHidesAll(
                                        message = s.gridFilterHidesAll(filterTotal, filterLabel.orEmpty()),
                                        onClear = clearFilter,
                                        onKeepLooking = if (keepLooking) lookFrom { autoPages = 0; viewModel.loadMore() } else null,
                                        takeFocus = !typingNow,
                                    )
                                }
                            }
                            shelfGrid(
                                feed = feed,
                                posterKeys = posterKeys,
                                columns = columns,
                                posterColumns = posterColumns,
                                wideColumns = wideColumns,
                                animate = animateCards,
                            ) { entry ->
                                    when (entry) {
                                        is MediaFeedEntry.Media -> {
                                            val shelved = entry.item
                                            if (shelved is ShelfEntry.Show && rows) {
                                                val showProgress = remember(shelved.series, watch) { watch.progress(shelved.series) }
                                                SeriesDetailRow(
                                                    series = shelved.series,
                                                    allRead = list.endReached,
                                                    progress = showProgress,
                                                    fresh = remember(shelved.series, watch) { watch.newEpisodes(shelved.series) > 0 },
                                                    onClick = {
                                                        tileReturn.open(shelved.key)
                                                        openSeries.open(shelved.series)
                                                    },
                                                    // The next episode to watch, or the one in progress; none once all are watched.
                                                    onPlay = showProgress.next?.let { next -> { onPlay(watch.pick(next, showProgress)) } },
                                                    onFocused = {
                                                        standingOn = shelved.series.cover
                                                        if (lastTile.value?.key != shelved.key) lastTile.value = OptionsTarget(shelved.key, shelved.series.title, null, shelved.series)
                                                    },
                                                    onLongClick = if (selecting) null else ({
                                                        tileReturn.open(shelved.key)
                                                        heldSeries = shelved.series
                                                    }),
                                                    modifier = focusOf(shelved)
                                                        .pageTile(pageTiles, shelved.key)
                                                        .returnTile(tileReturn, shelved.key),
                                                )
                                            } else if (shelved is ShelfEntry.File && rows) {
                                                val item = shelved.item
                                                VideoDetailRow(
                                                    item = item,
                                                    watched = watchProgress[SettingsStore.progressKey(item.chatId, item.messageId)],
                                                    finished = SettingsStore.progressKey(item.watchedBy.chatId, item.watchedBy.messageId) in watchedVideos,
                                                    selected = if (selecting) selected.ticks(item) else null,
                                                    onClick = {
                                                        tileReturn.open(shelved.key, feedIndexOfTile(feed, shelved.key))
                                                        if (selecting) toggle(item) else if (detailFirst) details.open(item) else playListed(item)
                                                    },
                                                    onPlay = { playListed(item) },
                                                    onMenu = if (selecting) null else ({ tileReturn.open(shelved.key); heldMenuOf = item }),
                                                    onLongClick = if (selecting) null else {
                                                        {
                                                            tileReturn.open(shelved.key)
                                                            if (touch) startSelecting(item) else heldMenuOf = item
                                                        }
                                                    },
                                                    onFocused = {
                                                        standingOn = item
                                                        if (lastTile.value?.key != shelved.key) lastTile.value = OptionsTarget(shelved.key, SeriesShelf.tileTitle(item), item, null)
                                                    },
                                                    modifier = focusOf(shelved)
                                                        .pageTile(pageTiles, shelved.key)
                                                        .returnTile(tileReturn, shelved.key),
                                                )
                                            } else if (shelved is ShelfEntry.Show) {
                                                SeriesCard(
                                                    series = shelved.series,
                                                    allRead = list.endReached,
                                                    progress = remember(shelved.series, watch) { watch.progress(shelved.series) },
                                                    fresh = remember(shelved.series, watch) { watch.newEpisodes(shelved.series) > 0 },
                                                    onClick = {
                                                        tileReturn.open(shelved.key)
                                                        openSeries.open(shelved.series)
                                                    },
                                                    dense = dense,
                                                    poster = true,
                                                    onFocused = {
                                                        standingOn = shelved.series.cover
                                                        if (lastTile.value?.key != shelved.key) lastTile.value = OptionsTarget(shelved.key, shelved.series.title, null, shelved.series)
                                                    },
                                                    // The show's menu (HX20); not while picking videos to download.
                                                    onLongClick = if (selecting) null else ({
                                                        tileReturn.open(shelved.key)
                                                        heldSeries = shelved.series
                                                    }),
                                                    modifier = focusOf(shelved)
                                                        .pageTile(pageTiles, shelved.key)
                                                        .returnTile(tileReturn, shelved.key),
                                                )
                                            } else {
                                            val item = (shelved as ShelfEntry.File).item
                                            MediaCard(
                                                item = item,
                                                watched = watchProgress[
                                                    SettingsStore.progressKey(item.chatId, item.messageId),
                                                ],
                                                finished = SettingsStore.progressKey(item.watchedBy.chatId, item.watchedBy.messageId) in watchedVideos,
                                                dense = dense,
                                                poster = shelved.key in posterKeys,
                                                selected = if (selecting) selected.ticks(item) else null,
                                                onMenu = if (selecting) null else ({ tileReturn.open(shelved.key); heldMenuOf = item }),
                                                onClick = {
                                                    tileReturn.open(shelved.key, feedIndexOfTile(feed, shelved.key))
                                                    if (selecting) toggle(item) else if (detailFirst) details.open(item) else playListed(item)
                                                },
                                                onLongClick = if (selecting) null else {
                                                    {
                                                        tileReturn.open(shelved.key)
                                                        if (touch) startSelecting(item) else heldMenuOf = item
                                                    }
                                                },
                                                onFocused = {
                                                    standingOn = item
                                                    if (lastTile.value?.key != shelved.key) lastTile.value = OptionsTarget(shelved.key, SeriesShelf.tileTitle(item), item, null)
                                                },
                                                modifier = focusOf(shelved)
                                                        .pageTile(pageTiles, shelved.key)
                                                        .returnTile(tileReturn, shelved.key),
                                            )
                                            }
                                        }
                                        is MediaFeedEntry.Sponsored -> SponsoredCard(
                                            item = entry.item,
                                            onFullyVisible = {
                                                viewModel.markSponsoredViewed(entry.item.messageId)
                                            },
                                            onOpen = { openSponsored(entry.item, false) },
                                            onOpenMedia = { openSponsored(entry.item, true) },
                                            onReport = { handleReport(entry.item) },
                                        )
                                    }
                            }
                            // The next page on its way: a row of placeholder tiles where it will land.
                            if (list.loadingMore) {
                                item(key = "more-skeleton", span = { GridItemSpan(maxLineSpan) }, contentType = "more-skeleton") {
                                    com.tmplayer.ui.components.MediaGridSkeletonRow(wideColumns, gap, dense)
                                }
                            }
                            // The grid stopped reading by itself: how far it read, with Keep looking.
                            if (idleStopped && list.searchNote == null) {
                                item(key = "idle-stop", span = { GridItemSpan(maxLineSpan) }, contentType = "search-note") {
                                    SearchNoteRow(
                                        s.gridFilterBudget(count = list.items.size),
                                        onDeeper = lookFrom {
                                            idleLoads = 0
                                            viewModel.loadMore()
                                        },
                                    )
                                }
                            }
                            // A search that read only the newest part of the chat says so, with Keep looking.
                            if (!list.loadingMore && feed.isNotEmpty()) {
                                searchNoteItem(list.searchNote, if (list.canSearchDeeper) lookFrom(viewModel::searchDeeper) else null)
                            }
                            // Small videos left out by "Hide small clips": said where the chat ends, with Show them.
                            smallHiddenItem(shownHidden, exact = list.endReached, onShow = { showAllThisVisit = true })
                            // The chat's compressed files named like videos, greyed, each with why (U10).
                            archiveItems(
                                list.archives,
                                noVideos = feed.isEmpty(),
                                first = if (feed.isEmpty()) firstItem else null,
                                onExplain = onOfflineAction,
                            )
                            // Under the last row, so it never moves a tile: Updating, "Up to date" after a press, or
                            // the failure with Try again and Send logs; on a television Down from the last row reaches it.
                            if (work is com.tmplayer.data.WorkStatus.Syncing || work is com.tmplayer.data.WorkStatus.Failed ||
                                work is com.tmplayer.data.WorkStatus.Updated
                            ) {
                                item(key = "work-foot", span = { GridItemSpan(maxLineSpan) }, contentType = "work-foot") {
                                    com.tmplayer.ui.components.WorkStatusLine(
                                        status = work,
                                        asked = workAsked || work is com.tmplayer.data.WorkStatus.Failed,
                                        onRetry = viewModel::load,
                                        sendLogs = { com.tmplayer.ui.settings.SendLogsButton() },
                                        modifier = Modifier.padding(top = 8.dp),
                                    )
                                }
                            }
                        }
                    }
                    ScrollToTop(gridState)
                    // On the television the first Back from deep in the grid goes to its top (WP-12).
                    // Not while a selection or a search owns Back.
                    BackToTop(gridState, pageTiles, enabled = !selecting && query.isBlank())
                    // The hold to scroll handle, its bubble saying where the grid is in the chat's order.
                    val scrollStrings = LocalStrings.current
                    val entryByKey = remember(feed) {
                        feed.mapNotNull { (it as? MediaFeedEntry.Media)?.item }.associateBy { it.key }
                    }
                    val scrollLabel: (Any) -> String? = { key -> entryByKey[key]?.let { ScrollLabels.video(it, order, scrollStrings) } }
                    FastScroller(gridState, label = scrollLabel)

                    heldSeries?.let { series ->
                        SeriesMenuOpened(
                            series = series,
                            watch = watch,
                            chatTitle = chatTitle,
                            onOpen = { openSeries.open(series) },
                            onDismiss = { heldSeries = null },
                        )
                    }

                    openSeries.series?.let { series ->
                        SeriesOpened(
                            series = series,
                            watch = watch,
                            onPlay = { playListed(it) },
                            onDismiss = { openSeries.open(null) },
                            onLongClick = { heldMenuOf = it },
                            onDownload = { request ->
                                scope.launch { queueSeason(context, settings, request, byPress = true) { chatTitle }?.let(onOfflineAction) }
                            },
                            chatTitle = chatTitle,
                            // The search across every chat lives with the chat list: back there, where it opens.
                            onSearchOpened = onBack,
                        )
                    }

                    heldMenuOf?.let { item ->
                        val key = SettingsStore.progressKey(item.chatId, item.messageId)
                        // A listed video is this chat's, an old group's from before the upgrade too.
                        val listed = listedItems.any { it.id == item.id }
                        MediaDetailOpened(
                            item = item,
                            chatTitle = if (item.chatId == chatId || listed) chatTitle else "",
                            watched = watchProgress[key],
                            finished = key in watchedVideos,
                            onSetWatched = { onSetWatched(item, it) },
                            onPlay = { playListed(item) },
                            // Only a tile of this grid can be ticked: not an episode of a show's page.
                            // Nor from over a show's page, which ticks for itself: the grid behind would tick unseen.
                            onSelectVideos = if (selecting || !listed || openSeries.series != null) null else ({ startSelecting(item) }),
                            onDownload = { downloadThese(listOf(item)) },
                            onRemoved = viewModel::refreshLocalAvailability,
                            onDismiss = { heldMenuOf = null },
                            // Done from the bar's dots: the selection is over, as from the bar itself.
                            onActed = { if (touch && selecting) leaveSelection() },
                            asMenu = true,
                            onOpenDetails = { details.open(item) },
                        )
                    }

                    details.top?.let { entry ->
                        val item = entry.page
                        // The episode list on the page shows where the viewer is in each episode.
                        androidx.compose.runtime.CompositionLocalProvider(LocalSeriesWatch provides watch) {
                            MediaDetailOpened(
                                item = item,
                                // A video from "More like this" may be from another chat, whose name this grid does not know.
                                chatTitle = if (item.chatId == chatId || listedItems.any { it.id == item.id }) chatTitle else "",
                                watched = watchProgress[
                                    SettingsStore.progressKey(item.chatId, item.messageId),
                                ],
                                finished = SettingsStore.progressKey(item.watchedBy.chatId, item.watchedBy.messageId) in watchedVideos,
                                onSetWatched = { onSetWatched(item, it) },
                                onPlay = { playListed(item) },
                                onDownload = { downloadThese(listOf(item)) },
                                onRemoved = viewModel::refreshLocalAvailability,
                                onDismiss = { details.clear() },
                                onOpenItem = { details.push(it) },
                                onTurnTo = { details.turn(it) },
                                onBack = if (details.canGoBack) ({ details.back() }) else null,
                                returnTo = entry.returnTo,
                            )
                        }
                    }
                }

                // Pages are fetched well ahead of the last row, and in a chat that posts each film
                // ten times a page folds into a tile or two, so the fetching goes on page after page
                // while the viewer is still near the top. The chip is for the viewer who has reached
                // the end and is waiting, not a flash for every quiet fetch ahead of them.
                val atEnd by remember { derivedStateOf { !gridState.canScrollForward } }
                // The next page's placeholder row is in the listing itself; a page that will not
                // come says so over the foot, with a way to ask again.
                if (list.loadingMore && atEnd) {
                    com.tmplayer.ui.components.SlowAnswerNotice(
                        key = list.items.size,
                        onRetry = viewModel::retryMore,
                        card = true,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            // Above the name strip when there is one, rather than through it.
                            .padding(
                                // Tv.SafeV is overscan clearance and means nothing on a phone,
                                // where the gesture bar is the real obstacle.
                                bottom = if (touch) navigationBarPadding() + (if (standing) 46.dp else 0.dp) + connectionOffset else footRoom,
                            ),
                    )
                }
                // The last page failed: said where the chip was, with Try again, rather than the
                // listing quietly stopping short.
                if (list.moreFailed && !list.loadingMore) {
                    Surface(
                        shape = CircleShape,
                        color = Tone.surfaceHigh,
                        contentColor = Tone.text,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(
                                bottom = if (touch) navigationBarPadding() + (if (standing) 46.dp else 0.dp) + connectionOffset else footRoom,
                            ),
                    ) {
                        Row(
                            Modifier.padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(s.gridMoreFailed, style = MaterialTheme.typography.bodyMedium)
                            TmButton(onClick = viewModel::retryMore) {
                                TmButtonGlyph(TmIcons.Refresh)
                                Text(s.commonTryAgain)
                            }
                        }
                    }
                }

                // What the listing does behind the grid, said where the viewer is looking (F-01): in a chat
                // of thousands the foot line is a long way down. A pill never takes focus and moves no
                // tile; a failure is words here for a few seconds and the header's Refresh becomes Try
                // again. The chips above (a page that is slow, a page that failed) speak for themselves.
                if (!touch && !list.loadingMore && !list.moreFailed) {
                    com.tmplayer.ui.components.WorkStatusPill(
                        status = work,
                        asked = workAsked || work is com.tmplayer.data.WorkStatus.Failed,
                        failedWords = s.stateFailedPillHeader,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .zIndex(1f)
                            .padding(bottom = footRoom)
                            .tvPillSlot(),
                    )
                }

                if (!touch) {
                    TvFootStrip(
                        name = { standingOn?.title },
                        hint = { tileStrip.hint },
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = connectionOffset),
                        ground = Tone.background,
                        lines = nameLines,
                    )
                }
            }

            // A new first item (a search answer, a refresh) asks for focus again, or the remote is
            // left with nowhere to go. Only on a remote: on a phone this would highlight a card
            // nobody pointed at. Not while the search is being typed into: the answer is what
            // changed the first item. And not while the remote is already somewhere in the grid:
            // a video arriving in the chat put a new first item above a viewer at row 20 and
            // sent the remote back to row 1. A search or a sort change reshapes the whole
            // listing, so that one takes the remote wherever it stood.
            var shapedBy by remember { mutableStateOf(query to sort) }
            LaunchedEffect(list.items.firstOrNull()?.id, touch, query, sort) {
                val reshaped = shapedBy != (query to sort)
                shapedBy = query to sort
                if (!touch && !typingNow && (reshaped || !listHasFocus)) { val _ = runCatching { firstItem.requestFocus() } }
            }
            // After the keyboard's Search the results take the remote, as soon as there is one:
            // the text field would otherwise keep it, and Down from there is a guess.
            LaunchedEffect(focusResults, list.items.firstOrNull()?.id) {
                if (focusResults && !touch && list.items.isNotEmpty()) {
                    val _ = runCatching { firstItem.requestFocus() }
                    focusResults = false
                }
            }
            // Back from a video's page the remote lands on the tile it was opened from: a page
            // of messages arriving meanwhile asked for the first tile above (Mi TV, 2026-10-23).
            val scrollToTile: suspend (Any) -> Boolean = scroll@{ key ->
                val at = feedIndexOfTile(feed, key)
                if (at < 0) return@scroll false
                // The notes the listing may start with are items of their own.
                val lead = (if (metaNotice) 1 else 0) +
                    (if (course != null || loadedNoteShown || filterNote || selfDestructShown) 1 else 0) +
                    (if (hidesAll) 1 else 0)
                gridState.scrollToItem(lead + at)
                true
            }
            // The header's Options pill brings a tile that has scrolled away back first (WP-14).
            val latestScroll = androidx.compose.runtime.rememberUpdatedState(scrollToTile)
            DisposableEffect(tileScroller) {
                tileScroller.run = { key -> latestScroll.value(key) }
                onDispose { tileScroller.run = null }
            }
            // A search or a filter that leaves the remembered tile out takes the Options pill away with it.
            LaunchedEffect(feed) {
                val target = lastTile.value
                if (target != null && feedIndexOfTile(feed, target.key) < 0) lastTile.value = null
            }
            ReturnToTile(
                tileReturn,
                // Ticking counts as a page over the grid: leaving it puts the remote back.
                pageOpen = details.top != null || heldMenuOf != null || openSeries.series != null || selecting,
                // A grid built again after the activity was killed has no tiles until its first page is in.
                ready = feed.isNotEmpty(),
                // A video gone meanwhile: the tile now at its place, or the one before it.
                nearest = { at ->
                    var i = at.coerceAtMost(feed.lastIndex)
                    while (i >= 0 && at >= 0 && (feed[i] as? MediaFeedEntry.Media) == null) i--
                    if (at < 0 || i < 0) null else (feed[i] as? MediaFeedEntry.Media)?.item?.key
                },
                scrollTo = scrollToTile,
            )

            // Keep looking pressed: the button it was pressed on goes away while the next pages are read
            // (the note and the buttons are rebuilt), which sent the remote to the back arrow (Mi TV,
            // 2026-12-06). Put it back on the tile it last stood on at once, and on the first video
            // the reading added when it has finished, unless the viewer moved the remote meanwhile.
            val latestShelf by rememberUpdatedState(shelf)
            val latestList by rememberUpdatedState(list)
            // The tile with [key] takes the remote: the landing requester is moved onto it, and asked
            // frame by frame until that tile has the remote, the list scrolled to it when it is not
            // laid out. Asked once right after moving the requester it still sat on the tile before
            // (or on none), so the remote landed on tile 1, 2 or 4 (Mi TV, 2026-12-07).
            suspend fun putOn(key: String): Boolean {
                looking.landKey = key
                repeat(LANDING_FRAMES) { frame ->
                    withFrameNanos { }
                    if (lastTile.value?.key == key && listHasFocus) return true
                    if (frame == 4 && feedIndexOfTile(feed, key) >= 0) { val _ = runCatching { scrollToTile(key) } }
                    val _ = runCatching { landing.requestFocus() }
                }
                withFrameNanos { }
                return lastTile.value?.key == key && listHasFocus
            }
            LaunchedEffect(looking.from, listHasFocus) {
                if (touch || !looking.pending || looking.holding || listHasFocus) return@LaunchedEffect
                delay(FOCUS_SETTLE_MS)
                if (listHasFocus) return@LaunchedEffect
                val key = looking.holder ?: latestShelf.firstOrNull()?.key
                val placed = key != null && putOn(key)
                if (!placed) {
                    // Scrolled out of the composed rows: the first tile does as well as any.
                    val _ = runCatching { firstItem.requestFocus() }
                }
                looking.held(if (placed) key else latestShelf.firstOrNull()?.key)
            }
            LaunchedEffect(looking.from) {
                val from = looking.from
                if (from < 0) return@LaunchedEffect
                withTimeoutOrNull(KEEP_LOOKING_WAIT_MS) {
                    snapshotFlow { latestList.loadingMore || latestShelf.size > from }.first { it }
                    snapshotFlow { latestList.loadingMore }.first { !it }
                }
                delay(FOCUS_SETTLE_MS)
                val next = KeepLookingFocus.landingKey(
                    shelf = latestShelf.map { it.key },
                    from = from,
                    viewerMoved = looking.viewerMoved,
                    before = looking.before,
                )
                if (next != null && !touch) {
                    // The shelf is laid out again off the main thread: the new tile may need a frame or two.
                    val _ = putOn(next)
                }
                looking.done()
            }

            // Fetch the next page well before the user reaches the bottom row: two rows ahead.
            val nearEnd by remember(list.items.size, columns, feed) {
                derivedStateOf {
                    val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                    last >= feed.size - columns * 2
                }
            }
            // Keyed on the feed as well: a filter, a search or the grouping changes it without a page
            // arriving, and a short grid left that way has to ask for more by itself.
            // With a filter on, a grid too short to scroll asks by itself only a few times
            // ([com.tmplayer.data.VideoFaceting.mayAutoLoad]), never a whole chat of thousands.
            // And never more than a few loads while the viewer has not moved the grid
            // ([com.tmplayer.data.VideoFaceting.mayLoadIdle]): past them the foot offers Keep looking.
            // And on a load ending: a page that added nothing changes none of the other keys.
            LaunchedEffect(gridState, list.items.size, columns, feed, list.loadingMore, idleList) {
                snapshotFlow { nearEnd }.collect { near ->
                    if (!near) return@collect
                    val filtering = filterLabel != null
                    if (!com.tmplayer.data.VideoFaceting.mayAutoLoad(filtering, shelf.size, columns * 3, autoPages)) return@collect
                    val first = gridState.firstVisibleItemIndex
                    if (first != idleFrom[0]) {
                        idleFrom[0] = first
                        idleLoads = 0
                    }
                    if (!com.tmplayer.data.VideoFaceting.mayLoadIdle(idleLoads)) return@collect
                    if (list.loadingMore || list.endReached) return@collect
                    // A failed page waits for Try again, or for the viewer to move the grid.
                    if (list.moreFailed && idleLoads > 0) return@collect
                    idleLoads++
                    if (filtering && shelf.size < columns * 3) autoPages++
                    viewModel.loadMore()
                }
            }
            }
        }
      }
    }

    // Null while every ticked video comes from a chat that restricts saving content.
    // No Download while only videos of a chat that restricts saving are ticked.
    val downloadSelected: (() -> Unit)? = if (selected.isNotEmpty() && selected.values.none { it.canBeSaved }) null else ({ downloadThese(selected.values.toList()) })
    // The bar's dots with one ticked: that video's whole menu (UX-A). With more, the bar's own lines.
    val selectionMenu: (() -> Unit)? = selected.values.singleOrNull()?.let { only -> { heldMenuOf = only } }
    val selectionLines = listOf(
        watchLaterLine(selected.values.map { Picked(it, chatTitle) }, onOfflineAction) { leaveSelection() },
    )
    // A phone marks at once and offers Undo; only unwatching several asks, as that has no way back.
    fun markSelected(watched: Boolean) {
        if (touch && (watched || selected.size == 1)) {
            val picked = selected.values.toList()
            leaveSelection()
            onSetManyWatched(picked, watched)
        } else {
            markAsk = watched
        }
    }

    markAsk?.let { watched ->
        val count = selected.size
        // Nothing is deleted from Telegram, and the remote starts on Cancel (TvConfirm).
        if (count == 0) markAsk = null else com.tmplayer.ui.components.TvConfirm(
            title = if (watched) s.gridMarkManyWatchedTitle(count) else s.gridMarkManyUnwatchedTitle(count),
            message = if (watched) s.gridMarkManyWatchedMessage else s.gridMarkManyUnwatchedMessage,
            confirmLabel = if (watched) s.gridMarkWatched else s.gridMarkUnwatched,
            destructive = false,
            onConfirm = {
                val picked = selected.values.toList()
                markAsk = null
                leaveSelection()
                onSetManyWatched(picked, watched)
            },
            onDismiss = { markAsk = null },
        )
    }

    var chatInfoOpen by remember { mutableStateOf(false) }
    if (chatInfoOpen) {
        ChatInfoSheet(chatId, chatTitle, chatPhotoFileId, chatMiniThumbnail, onDismiss = { chatInfoOpen = false })
    }

    if (touch) {
        TouchMediaScaffold(
            chatTitle = chatTitle,
            chatPhotoFileId = chatPhotoFileId,
            chatMiniThumbnail = chatMiniThumbnail,
            onChatInfo = { chatInfoOpen = true },
            isFavorite = isFavorite,
            query = query,
            onQuery = { query = it },
            onSubmit = submit,
            searchBusy = chatSearching,
            onBack = onBack,
            onToggleFavorite = onToggleFavorite,
            onRefresh = refresh,
            recentSearches = recentSearches,
            onClearRecent = clearRecent,
            onSort = { sorting = true },
            onPlayAll = menu.onPlayAll,
            sortPopover = { anchor ->
                VideoMenuPopover(open = sorting, anchor = anchor, state = menu, onDismiss = { sorting = false })
            },
            filtered = filtersOn,
            topicTabs = topicBar?.let { bar ->
                { TopicTabs(bar, viewModel::selectTopic, Modifier.padding(vertical = 6.dp), edge = edge) }
            },
            selectionBar = if (!selecting) null else {
                {
                    SelectionBar(
                        count = selected.size,
                        onDownload = downloadSelected,
                        onSelectAll = { selected = pickable.associateBy { it.id } },
                        onMark = ::markSelected,
                        onCancel = { leaveSelection() },
                        edge = edge,
                        shown = pickable.size,
                        onMore = selectionMenu,
                        overflow = selectionLines,
                    )
                }
            },
            onLeaveSelection = { leaveSelection() },
            content = {
                // The circular arrow stays in the overflow too, because a listing that is empty or
                // in an error state has nothing to drag.
                TouchPullRefresh(
                    isRefreshing = refreshing,
                    onRefresh = {
                        // Nothing moves under a selection.
                        if (!selecting) {
                            refreshing = true
                            refresh()
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Column {
                        com.tmplayer.ui.browse.WholeChatLine(viewModel)
                        listing()
                    }
                }
            },
        )
    } else {
        Column(Modifier.fillMaxSize()) {
            // The bar takes the heading's place rather than sitting under it. The remote reaches it
            // by pressing Up out of the grid, which is the one move that already had a meaning
            // there, and the search field it covers is no use while videos are being ticked.
            if (selecting) {
                SelectionBar(
                    count = selected.size,
                    onDownload = downloadSelected,
                    onSelectAll = { selected = listedItems.associateBy { it.id } },
                    onMark = { markAsk = it },
                    onCancel = { leaveSelection() },
                    edge = edge,
                    shown = listedItems.size,
                )
            } else {
                Header(
                    chatTitle = chatTitle,
                    totals = totalsLabel,
                    chatPhotoFileId = chatPhotoFileId,
                    chatMiniThumbnail = chatMiniThumbnail,
                    isFavorite = isFavorite,
                    query = query,
                    onQuery = { query = it },
                    onSubmit = {
                        if (query.isNotBlank()) focusResults = true
                        submit()
                    },
                    onToggleFavorite = onToggleFavorite,
                    edge = edge,
                    onRefresh = refresh,
                    refreshFailed = work is com.tmplayer.data.WorkStatus.Failed,
                    onBack = onBack,
                    // While the chat loads the remote rests on Back only for want of a tile, and its tip covered the search field.
                    backTip = state !is UiState.Loading,
                    recentSearches = recentSearches,
                    onClearRecent = clearRecent,
                    onSort = { sorting = true },
                    onPlayAll = menu.onPlayAll,
                    filtered = filtersOn,
                    onChatInfo = { chatInfoOpen = true },
                    onTyping = { typing = it },
                    optionsTarget = lastTile,
                    onOptions = { leave ->
                        // The tile first, so Back from its menu finds it in view; then the same menu a long OK opens.
                        val target = lastTile.value
                        if (target != null && !selecting) {
                            scope.launch {
                                val found = runCatching { tileScroller.run?.invoke(target.key) }.getOrNull() == true
                                // A search or a filter took the tile out of the listing (or the listing is not drawn): its
                                // menu must not open from a stale remembered video, and the pill goes.
                                if (!found) {
                                    // The remote leaves first: dropping the pill while it holds the remote strands it.
                                    leave()
                                    lastTile.value = null
                                    return@launch
                                }
                                tileReturn.open(target.key)
                                if (target.item != null) heldMenuOf = target.item else heldSeries = target.series
                            }
                        }
                    },
                )
            }
            // Under the heading and over the grid, so Up from the first row of tiles reaches it.
            // Not while videos are being ticked: a pick would throw the ticked ones away.
            topicBar?.let { bar ->
                if (!selecting) TopicTabs(bar, viewModel::selectTopic, Modifier.padding(bottom = 12.dp), edge = edge)
            }
            com.tmplayer.ui.browse.WholeChatLine(viewModel)
            listing()
        }
    }

    val target = reportTarget
    if (target != null && reportOptions.isNotEmpty()) {
        // Pick one reason of several, so the pickers' panel rather than a menu of actions: the
        // same panel as the language and subtitle pickers, with Close at the bottom end, and Back closing it.
        val dismiss = {
            reportTarget = null
            reportOptions = emptyList()
        }
        val touch = isTouch()
        val first = remember { FocusRequester() }
        ChoiceSheet(
            title = reportTitle.ifBlank { s.gridReportSponsored },
            note = s.gridReportSponsoredDetail,
            onDismiss = dismiss,
            onClose = dismiss,
            ignoreRelease = !touch,
        ) {
            ChoiceList {
                reportOptions.forEachIndexed { index, option ->
                    ChoiceLine(
                        title = option.text,
                        modifier = if (index == 0) Modifier.focusRequester(first) else Modifier,
                    ) { handleReport(target, option.id) }
                }
            }
            FocusOnOpen(first)
        }
    }
}

/**
 * The phone's version of this screen's chrome, laid out for a phone held in one hand.
 *
 * The top keeps only what is read: the chat's own picture and its name beside the round Back,
 * scrolling away with the grid and back on the first pull down. Everything pressed is at the foot,
 * in a sticky bar that stays put while the grid scrolls: Search, the star, Sort, rows or tiles,
 * and Refresh. Search turns that bar into the field, which rides up with the keyboard and back
 * down when it closes; the recent searches sit just above it. A selection turns it into the
 * selection's bar, and Back into Close.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TouchMediaScaffold(
    chatTitle: String,
    chatPhotoFileId: Int,
    chatMiniThumbnail: ByteArray?,
    /** Opens the chat's info sheet from its name at the top; null leaves the name inert. */
    onChatInfo: (() -> Unit)? = null,
    isFavorite: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    onSubmit: () -> Unit,
    /** A search of the chat is on its way while the old listing stays up: a spinner in the field. */
    searchBusy: Boolean = false,
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRefresh: () -> Unit,
    /** Offered as chips while the search is open and still empty. */
    recentSearches: List<String> = emptyList(),
    onClearRecent: () -> Unit = {},
    /** Opens the Sort menu; null leaves it out. */
    onSort: (() -> Unit)? = null,
    /** The Sort menu ([VideoMenuPopover]), drawn over everything and grown out of the Sort button ([anchor]). */
    sortPopover: (@Composable (anchor: PopoverAnchor) -> Unit)? = null,
    /** A filter is on: the Sort button is drawn in the accent, so the filtered state shows from the bar. */
    filtered: Boolean = false,
    /** Play all, as the Sort menu's first line; null leaves it out. */
    onPlayAll: (() -> Unit)? = null,
    /** The topic row of a group with topics, under the title. Null for every other chat. */
    topicTabs: (@Composable () -> Unit)? = null,
    /** Opens with the search already showing, for the screenshot fixture. */
    startSearching: Boolean = false,
    /**
     * The selection's bar, shown in place of the sticky bar while videos are being ticked; Back
     * becomes Close ([onLeaveSelection]) meanwhile.
     */
    selectionBar: (@Composable () -> Unit)? = null,
    onLeaveSelection: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val s = LocalStrings.current
    var searching by rememberSaveable { mutableStateOf(startSearching) }
    val field = remember { FocusRequester() }
    // The star ticks under the finger as it fills or empties ("Vibrate on tap").
    val tick = com.tmplayer.ui.components.rememberToggleTick()
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    // On a Fire tablet the keyboard is where dictation lives, so the mic button opens it instead.
    val startVoice = rememberVoiceSearch(
        s.gridVoicePromptVideo,
        onKeyboard = {
            val _ = runCatching { field.requestFocus() }
            keyboard?.show()
        },
    ) {
        onQuery(it)
        onSubmit()
    }
    val closeSearch = {
        searching = false
        onQuery("")
        onSubmit()
    }

    // The first Back closes the keyboard (the keyboard takes it itself), the next leaves the search,
    // whatever was typed, then the chat. Back never brings the keyboard back: the cross clears the
    // text and keeps it (2026-12-29).
    BackHandler(enabled = searching, onBack = closeSearch)

    val compact = rememberCompactChrome()
    val density = LocalDensity.current
    // Measured from the bottom of the window: the keyboard when it is up, else the navigation bar.
    val under = with(density) {
        maxOf(WindowInsets.navigationBars.getBottom(this), WindowInsets.ime.getBottom(this)).toDp()
    }
    val recentShown = searching && query.isEmpty() && recentSearches.isNotEmpty() && selectionBar == null
    // What floats over the end of the grid, which the grid pads its last row clear of.
    val room = under + FloatingChrome.clearance(compact, labelled = !compact) + if (recentShown) RECENT_ROW else 0.dp
    val sortAnchor = rememberPopoverAnchor()
    // Each button's name under it, as on the main bar, unless the phone is on its side and short of height.
    val caption: (String) -> String? = { if (compact) null else it }

    // The grid, recorded for the glass of the chrome floating over it (Back, the title, the bar).
    val backdrop = rememberBackdrop()
    CompositionLocalProvider(LocalBackdrop provides backdrop) {
        Box(Modifier.fillMaxSize()) {
            // No scroll behaviour here: the title is a floating pill, not a TopAppBar, and a behaviour
            // with no bar to set its limit took every scroll for itself, so the grid never moved.
            BackdropSource(backdrop) {
                Scaffold(
                    // The grid runs to the foot of the window, under the bar that floats over it, and from
                    // under the floating Back and title at the top, which it starts clear of.
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                ) { padding ->
                    // The same top inset the floating Back and title use (safeDrawing: a cutout or a
                    // window's caption bar counts there, not in statusBars), so the first line under
                    // them (topic chips, "N videos so far") starts below the pill on a wide tablet.
                    Column(
                        Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                            .padding(top = FloatingChrome.Button + 16.dp),
                    ) {
                        if (selectionBar == null) topicTabs?.invoke()
                        CompositionLocalProvider(LocalBottomChrome provides room) {
                            Box(Modifier.fillMaxSize()) { content() }
                        }
                    }
                }
            }

            // The chat's picture and name in a floating pill beside Back: both stay put while the
            // list scrolls under them, so where you are is always in sight.
            Row(
                Modifier
                    .align(Alignment.TopStart)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(start = FloatingChrome.Inset + FloatingChrome.Button + 8.dp, top = 10.dp, end = FloatingChrome.Inset)
                    .height(FloatingChrome.Button)
                    .shadow(FloatingChrome.Shadow, CircleShape)
                    .frosted(FloatingTone.menu, CircleShape)
                    .border(floatingBorder(), CircleShape)
                    // The name is the way to the chat's info: its picture, username and description.
                    // no-press: the header's title
                    .then(if (onChatInfo != null) Modifier.clickable(onClickLabel = LocalStrings.current.chatsInfoAbout, onClick = onChatInfo) else Modifier)
                    // The 36 dp picture 4 dp clear of the 44 dp pill all round its end.
                    .padding(start = 4.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MediaPreview(
                    miniThumbnail = chatMiniThumbnail,
                    thumbnailFileId = chatPhotoFileId,
                    fallbackLabel = chatTitle,
                    modifier = Modifier.size(36.dp).clip(CircleShape),
                )
                Spacer(Modifier.width(10.dp))
                M3Text(
                    chatTitle,
                    style = M3MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = Tone.text,
                )
            }

            FloatingBackButton(
                icon = when {
                    selectionBar != null -> TmIcons.Close
                    else -> TmIcons.ArrowBack
                },
                label = when {
                    selectionBar != null -> s.gridStopSelecting
                    searching -> s.browseCloseSearch
                    else -> LocalChatBackLabel.current ?: s.gridBackToChats
                },
                onClick = {
                    when {
                        selectionBar != null -> onLeaveSelection()
                        searching -> closeSearch()
                        else -> onBack()
                    }
                },
                modifier = Modifier.align(Alignment.TopStart),
            )

            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                if (recentShown) {
                    // Just over the field, where the thumb already is.
                    TouchRecentSearches(
                        searches = recentSearches,
                        onPick = {
                            onQuery(it)
                            onSubmit()
                        },
                        onClear = onClearRecent,
                    )
                }
                when {
                    selectionBar != null -> selectionBar()
                    searching -> StickyActionBar(
                        // With the keyboard up the field floated over the grid, a line squeezed under it.
                        modifier = if (WindowInsets.ime.getBottom(density) > 0) Modifier.findGround(Tone.background, if (compact) FloatingChrome.CompactBar else FloatingChrome.Bar) else Modifier,
                        compact = compact,
                        fill = true,
                    ) {
                        FloatingBarIcon(TmIcons.ArrowBack, s.browseCloseSearch, closeSearch)
                        MediaSearchField(
                            query = query,
                            // Only the text: the search follows once the typing rests, not per letter.
                            onQueryChange = onQuery,
                            onSubmit = onSubmit,
                            busy = searchBusy,
                            onVoiceSearch = startVoice,
                            modifier = Modifier.focusRequester(field),
                            rowModifier = Modifier.weight(1f),
                        )
                    }
                    else -> StickyActionBar(compact = compact, labelled = !compact) {
                        FloatingBarIcon(
                            icon = if (isFavorite) TmIcons.Star else TmIcons.StarOutline,
                            label = if (isFavorite) s.browseRemoveFavourite else s.browseAddFavourite,
                            onClick = { tick(!isFavorite); onToggleFavorite() },
                            // Only the filled star is coloured, so the outline sits with the others.
                            tint = if (isFavorite) Tone.accent else Tone.text,
                            checked = isFavorite,
                            // "Favourite", as the desktop and the web app name the same button and the list it fills.
                            caption = caption(s.browseFavourite),
                            // The star pops as it fills and dips as it empties.
                            glyph = { StarIcon(isFavorite, TmIcons.Star, TmIcons.StarOutline, on = Tone.accent, off = Tone.text) },
                        )
                        onPlayAll?.let { FloatingBarIcon(TmIcons.Play, s.browsePlayAll, it, caption = caption(s.browsePlayAll)) }
                        // Search and Sort at the end, Sort last, where the thumb reaches first.
                        FloatingBarIcon(TmIcons.Search, s.gridSearchThisChat, { searching = true }, caption = caption(s.commonSearch))
                        onSort?.let {
                            FloatingBarIcon(
                                TmIcons.Sort,
                                if (filtered) s.gridFilterOn else s.gridSort,
                                it,
                                modifier = sortAnchor.modifier,
                                tint = if (filtered) Tone.accent else Tone.text,
                                caption = caption(s.gridSort),
                            )
                        }
                    }
                }
            }
        }
    }

    sortPopover?.invoke(sortAnchor)

    LaunchedEffect(searching) {
        if (!searching) return@LaunchedEffect
        // The field is the bar at the foot, so it is on screen whatever the grid has done; the
        // keyboard comes up with it and the field rides up on top of the keyboard.
        withFrameNanos { }
        val _ = runCatching { field.requestFocus() }
    }
}

/**
 * Solid [ground] from the middle of the find field down to the keyboard, faded in from 16 dp above
 * it: no name or facts line shows between the two.
 */
internal fun Modifier.findGround(ground: Color, field: Dp): Modifier = drawBehind {
    // The bar's box starts at the field's top and runs on under the keyboard.
    val top = -16.dp.toPx()
    val middle = field.toPx() / 2f
    drawRect(
        Brush.verticalGradient(listOf(ground.copy(alpha = 0f), ground), startY = top, endY = middle),
        topLeft = Offset(0f, top),
        size = Size(size.width, middle - top),
    )
    drawRect(ground, topLeft = Offset(0f, middle), size = Size(size.width, size.height - middle))
}

@Composable
private fun MediaSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    busy: Boolean,
    onVoiceSearch: (() -> Unit)?,
    modifier: Modifier = Modifier,
    rowModifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    // Not a Material SearchBar: that component owns the whole top of the screen, arrow and
    // suggestion sheet included, and this search sits inside the sticky bar at the foot. It
    // borrows the shape and the colour so it still reads as a search bar.
    Surface(
        // The sticky bar is the field's own pill: a second, lighter pill inside it read as two
        // controls stacked, so this one draws no fill of its own.
        color = Color.Transparent,
        contentColor = Tone.text,
        modifier = rowModifier.padding(end = 4.dp),
    ) {
        Row(
            Modifier
                .padding(
                    start = 4.dp,
                    // A trailing icon brings its own room with it; without one the text would run
                    // into the rounded end of the field.
                    end = if (query.isEmpty() && onVoiceSearch == null) 16.dp else 4.dp,
                )
                .defaultMinSize(minHeight = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The text and caret held here, the screen told of each edit (HeldText): a late
            // answer never drags the caret back.
            val held = com.tmplayer.ui.components.rememberHeldText(query)
            BasicTextField(
                value = held.value,
                onValueChange = { held.edit(it, onQueryChange) },
                singleLine = true,
                textStyle = M3MaterialTheme.typography.bodyLarge.copy(color = Tone.text),
                cursorBrush = SolidColor(Tone.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = {
                    onSubmit()
                    keyboard?.hide()
                }),
                modifier = modifier.weight(1f),
                decorationBox = { inner ->
                    if (query.isEmpty()) {
                        M3Text(
                            s.gridSearchThisChat,
                            style = M3MaterialTheme.typography.bodyLarge,
                            color = Tone.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                },
            )
            if (busy && query.isNotEmpty()) {
                // Shown only once Telegram is asked, never while the typing settles.
                IndeterminateSpinner(
                    strokeWidth = 2.dp,
                    color = Tone.muted,
                    modifier = Modifier.padding(horizontal = 4.dp).size(18.dp),
                )
            }
            if (query.isNotEmpty()) {
                com.tmplayer.ui.components.IconTip(s.browseClearSearch) {
                    com.tmplayer.ui.components.ClearButton(s.browseClearSearch, onClick = { onQueryChange("") })
                }
            } else if (onVoiceSearch != null) {
                com.tmplayer.ui.components.IconTip(s.browseSearchByVoice) {
                    PressIconButton(onClick = onVoiceSearch) {
                        M3Icon(TmIcons.Mic, contentDescription = s.browseSearchByVoice)
                    }
                }
            }
        }
    }
}

@Composable
internal fun Header(
    chatTitle: String,
    /** The count and length of the chat's videos ([rememberChatTotalsLabel]), in the caption's place; null keeps the caption. Text only, never a focus stop. */
    totals: String? = null,
    chatPhotoFileId: Int,
    chatMiniThumbnail: ByteArray?,
    isFavorite: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    onSubmit: () -> Unit,
    onToggleFavorite: () -> Unit,
    /** How far in from the side the header starts, which is overscan on a TV and taste on a phone. */
    edge: Dp,
    onRefresh: () -> Unit,
    /** The listing's refresh failed: Refresh reads Try again and carries a caution dot (F-01). */
    refreshFailed: Boolean = false,
    onBack: () -> Unit,
    /** Whether Back says its name under the remote; off while the chat loads. */
    backTip: Boolean = true,
    /** Offered as a row of pills while the remote is in the header and nothing is typed. */
    recentSearches: List<String> = emptyList(),
    onClearRecent: () -> Unit = {},
    /** Shows the recent row whatever has focus, for the screenshot fixture. */
    alwaysShowRecent: Boolean = false,
    /** Opens the Sort menu ([VideoSortSheet]); null leaves it out. */
    onSort: (() -> Unit)? = null,
    /** A filter is on: the Sort pill's glyph is drawn in the accent. */
    filtered: Boolean = false,
    /** Play all, as the Sort menu's first line; null leaves it out. */
    onPlayAll: (() -> Unit)? = null,
    /** Opens the chat's info panel, from a button beside its name; null leaves it out. */
    onChatInfo: (() -> Unit)? = null,
    /** Told whether the search field is being typed into (its text field holds the focus). */
    onTyping: (Boolean) -> Unit = {},
    /** The tile the remote was on last, which the Options pill names and acts on; null leaves the pill out (WP-14). */
    optionsTarget: State<OptionsTarget?>? = null,
    /** Opens that tile's menu, the one a long OK opens. */
    onOptions: (leave: () -> Unit) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    // Back clears the search first, and leaves the chat only from a listing of all of it.
    BackHandler(enabled = query.isNotBlank()) {
        onQuery("")
        onSubmit()
    }
    // On Fire TV the voice button opens the keyboard, which the remote's mic dictates into.
    var keyboardRequests by remember { mutableStateOf(0) }
    val startVoice = rememberVoiceSearch(s.gridVoicePromptVideo, onKeyboard = { keyboardRequests++ }) {
        onQuery(it)
        onSubmit()
    }

    Column(modifier.padding(start = edge, end = edge, top = Tv.SafeV, bottom = 12.dp).tvHeaderEdge()) {
        // The same picture the chat was picked by, so it is obvious which one this listing is.
        Row(verticalAlignment = Alignment.CenterVertically) {
            // The way out, drawn. The remote's Back key works, but Back is the key stick owners
            // are least sure of, so the screen says it as well.
            Pill(LocalChatBackLabel.current ?: s.gridBackToChats, TmIcons.ArrowBack, showLabel = false, tipSide = com.tmplayer.ui.components.TipSide.End, tipShown = backTip, onClick = onBack)
            Spacer(Modifier.width(16.dp))
            MediaPreview(
                miniThumbnail = chatMiniThumbnail,
                thumbnailFileId = chatPhotoFileId,
                fallbackLabel = chatTitle,
                modifier = Modifier.size(52.dp).clip(CircleShape),
            )
            Spacer(Modifier.width(16.dp))
            // Gives way to the info button: a long name would otherwise squeeze it to no width.
            Column(Modifier.weight(1f, fill = false)) {
                Text(
                    chatTitle,
                    style = MaterialTheme.typography.headlineLarge,
                    color = Tone.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    totals ?: s.gridVideosFromChat,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Tone.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onChatInfo != null) {
                Spacer(Modifier.width(16.dp))
                Pill(s.chatsInfoAbout, TmIcons.Info, showLabel = false, onClick = onChatInfo)
            }
        }
        Spacer(Modifier.height(12.dp))
        val searchField = remember { FocusRequester() }
        val sortField = remember { FocusRequester() }
        // The recent searches belong to the search, so they are shown only while the remote is up
        // here with it: down in the grid they would cost a row of posters for nothing.
        var headerFocused by remember { mutableStateOf(false) }
        Column(Modifier.onFocusChanged { headerFocused = it.hasFocus }) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {

            TvSearchField(
                value = query,
                onValueChange = onQuery,
                placeholder = s.gridSearchThisChat,
                onSubmit = onSubmit,
                editRequests = keyboardRequests,
                // The field's own box focused is the remote passing by; the text field inside it
                // focused is typing.
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(searchField)
                    .onFocusChanged { onTyping(it.hasFocus && !it.isFocused) },
            )
            if (startVoice != null) {
                // The microphone says what it does, so no label takes room from the search field.
                Pill(label = s.browseVoiceSearch, icon = TmIcons.Mic, showLabel = false, onClick = startVoice)
            }
            if (query.isNotBlank()) {
                Pill(s.commonClear, TmIcons.Close) {
                    // Focus has to leave before the state change, because clearing the query is
                    // what removes this pill from the layout. Letting it vanish while focused
                    // strands the remote: the next press goes nowhere or jumps to the rail.
                    val _ = runCatching { searchField.requestFocus() }
                    onQuery("")
                    onSubmit()
                }
            }
            Pill(
                label = if (isFavorite) s.gridRemoveFavouriteShort else s.gridAddFavouriteShort,
                icon = if (isFavorite) TmIcons.Star else TmIcons.StarOutline,
                tintWhenIdle = if (isFavorite) Tone.accent else Tone.text,
                starred = isFavorite,
                onClick = onToggleFavorite,
            )
            onSort?.let { Pill(if (filtered) s.gridFilterOn else s.gridSort, TmIcons.Sort, tintWhenIdle = if (filtered) Tone.accent else Tone.text, showLabel = false, modifier = Modifier.focusRequester(sortField), onClick = it) }
            onPlayAll?.let { Pill(s.browsePlayAll, TmIcons.Play, showLabel = false, onClick = it) }
            // Telegram pushes new messages into TDLib's database, but this grid was built from a
            // search that ran when it opened, so a video posted since then needs a fresh search.
            // Icon only, like the refresh on the chat list: a label costs the search field 90dp.
            val spin = com.tmplayer.ui.components.rememberRefreshSpin()
            Pill(
                if (refreshFailed) s.commonTryAgain else s.commonRefresh,
                TmIcons.Refresh,
                tintWhenIdle = if (refreshFailed) Tone.danger else Tone.text,
                showLabel = false,
                spin = spin,
                alert = refreshFailed,
                onClick = {
                    spin.kick()
                    onRefresh()
                },
            )
            // The options of the tile the remote left, a button for a remote with no Menu key (WP-14).
            // Last, so its slot, empty until the remote has stood on a tile, leaves no hole among the others.
            optionsTarget?.let { target ->
                OptionsPill(target) { onOptions { val _ = runCatching { (if (onSort != null) sortField else searchField).requestFocus() } } }
            }
        }
        if (query.isBlank() && recentSearches.isNotEmpty() && (headerFocused || alwaysShowRecent)) {
            Row(
                Modifier.padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(s.gridRecentSearchesLabel, style = MaterialTheme.typography.bodyMedium, color = Tone.muted)
                for (recent in recentSearches) {
                    Pill(recent, TmIcons.History, plain = true) {
                        // The row goes as soon as there is a query, so focus moves first, as Clear does.
                        val _ = runCatching { searchField.requestFocus() }
                        onQuery(recent)
                        onSubmit()
                    }
                }
                Pill(s.gridClearRecentSearches, TmIcons.Close, showLabel = false) {
                    val _ = runCatching { searchField.requestFocus() }
                    onClearRecent()
                }
            }
        }
        }
    }
}

/**
 * The phone's recent searches: a scrolling row of chips just over the open search field, with
 * Clear at the end. Shown only while the field is empty, which is when a chip saves typing.
 */
@Composable
private fun TouchRecentSearches(
    searches: List<String>,
    onPick: (String) -> Unit,
    onClear: () -> Unit,
) {
    val s = LocalStrings.current
    // On a panel of its own: over the list the chips would sit on whatever rows are behind them,
    // and neither would read.
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = Tone.surfaceHigh,
        shadowElevation = com.tmplayer.ui.theme.Floating.Shadow,
        modifier = Modifier.fillMaxWidth().padding(horizontal = TOUCH_EDGE).padding(bottom = 8.dp),
    ) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 6.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (recent in searches) {
            // Plain words on the panel, no box each: the panel already says these go together.
            val recentPress = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            Row(
                Modifier
                    .pressScale(recentPress, Micro.PillPressScale)
                    .clip(RoundedCornerShape(Corner.Large))
                    .clickable(interactionSource = recentPress, indication = androidx.compose.foundation.LocalIndication.current, role = Role.Button) { onPick(recent) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                M3Icon(TmIcons.History, contentDescription = null, tint = Tone.muted, modifier = Modifier.size(18.dp))
                M3Text(recent, style = M3MaterialTheme.typography.bodyMedium, color = Tone.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        TextButton(onClick = onClear) { M3Text(s.commonClear) }
    }
    }
}

/**
 * True from a font 1.3 times the normal: a phone's bar of words and buttons no longer fits side by
 * side, and the actions drop their words (selection bars, [SelectionBar]).
 */
@Composable
internal fun rememberLargeFont(): Boolean = androidx.compose.ui.platform.LocalDensity.current.fontScale >= LARGE_FONT_SCALE

private const val LARGE_FONT_SCALE = 1.3f

/**
 * What is on offer while videos are being ticked, on the two devices this screen runs on.
 *
 * A phone gets the contextual app bar it already knows: a cross where the back arrow was, the count
 * where the chat's name was, and the actions on the right. A television gets the same three actions
 * as the pills the heading is built from, because a remote can only reach what can take focus, and
 * an icon-only bar drawn for a thumb is a row of unlabelled squares from a sofa.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SelectionBar(
    count: Int,
    /** Null while nothing ticked may be saved, which leaves the bar without a Download. */
    onDownload: (() -> Unit)?,
    onSelectAll: () -> Unit,
    onCancel: () -> Unit,
    edge: Dp,
    /** Mark every ticked video watched (true) or unwatched (false); null leaves the two actions out. */
    onMark: ((Boolean) -> Unit)? = null,
    /**
     * How many videos Select all takes: the ones the page has loaded so far, which in a very large chat is
     * not the chat (WP-44), so the action says the number. 0 keeps the plain words.
     */
    shown: Int = 0,
    /** The dots, on a phone: the one ticked video's whole menu; null shows [overflow] under them. */
    onMore: (() -> Unit)? = null,
    /** A phone's X, where the page has no Close of its own on screen; null leaves it out. */
    onClose: (() -> Unit)? = null,
    /** A phone's dots without [onMore]: the page's own lines, after Mark as unwatched. */
    overflow: List<MenuAction> = emptyList(),
) {
    val s = LocalStrings.current
    val label = s.gridSelectedCount(count)
    val selectAllLabel = if (shown > 0) s.gridSelectAllShown(shown) else s.gridSelectAll

    if (isTouch()) {
        // What the dots hold when they are not one video's own menu.
        val rest = if (onMore != null) {
            emptyList()
        } else {
            listOfNotNull(onMark?.let { mark -> MenuAction(s.gridMarkUnwatched, TmIcons.VisibilityOff) { mark(false) } }) + overflow
        }
        var restOpen by remember { mutableStateOf(false) }
        val dots: (() -> Unit)? = onMore ?: if (rest.isEmpty() || count == 0) null else ({ restOpen = true })
        if (restOpen && rest.isNotEmpty() && count > 0) {
            com.tmplayer.ui.components.TvMenu(
                label,
                rest.map { line -> line.copy(onSelect = { restOpen = false; line.onSelect() }) },
                onDismiss = { restOpen = false },
            )
        }
        val polite = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        val close: @Composable () -> Unit = { if (onClose != null) FloatingBarIcon(TmIcons.Close, s.gridStopSelecting, onClose) }
        // At the foot, where the sticky bar was.
        // Words only where there is room for them beside the count: not on a phone held upright, nor at a large font.
        val iconsOnly = rememberLargeFont() || androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600
        val compact = rememberCompactChrome()
        if (iconsOnly) {
            PickBarFrame(
                label = label,
                number = s.formatter.number(count),
                buttons = 1 + listOf(onClose, onMark, onDownload, dots).count { it != null },
                start = close,
            ) {
                FloatingBarIcon(TmIcons.Checklist, selectAllLabel, onSelectAll)
                if (onMark != null) FloatingBarIcon(TmIcons.Visibility, s.gridMarkWatched, { onMark(true) }, enabled = count > 0)
                if (onDownload != null) FloatingBarIcon(TmIcons.Download, s.gridDownloadSelected, onDownload, enabled = count > 0)
                if (dots != null) FloatingBarIcon(TmIcons.MoreVert, s.commonMoreOptions, dots)
            }
            return
        }
        StickyActionBar(compact = compact, fill = true) {
            close()
            M3Text(
                label,
                style = M3MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = polite.weight(1f).padding(start = 14.dp),
            )
            TextButton(onClick = onSelectAll) { M3Text(selectAllLabel, maxLines = 1) }
            // Icons named for a screen reader and in a tooltip: the words would crowd out the count.
            if (onMark != null) FloatingBarIcon(TmIcons.Visibility, s.gridMarkWatched, { onMark(true) }, enabled = count > 0)
            // Words, not a bare arrow: this is the one control on the bar that acts on the
            // ticked videos, and a corner glyph would say nothing about what it starts.
            if (onDownload != null) PressButton(
                onClick = onDownload,
                enabled = count > 0,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                modifier = Modifier.padding(end = 2.dp),
            ) {
                M3Icon(
                    TmIcons.Download,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                M3Text(s.gridDownloadSelected, maxLines = 1)
            }
            if (dots != null) FloatingBarIcon(TmIcons.MoreVert, s.commonMoreOptions, dots)
        }
        return
    }

    // Two rows: the five pills are wider than the screen, and beside them the count got no width
    // and wrapped a letter a line. Long languages wrap the actions instead of cutting them.
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = edge, end = edge, top = Tv.SafeV, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.headlineSmall,
                color = Tone.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Pill(s.commonCancel, TmIcons.Close, onClick = onCancel)
        }
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (onDownload != null) Pill(s.gridDownload, TmIcons.Download, onClick = onDownload)
            Pill(selectAllLabel, TmIcons.Check, onClick = onSelectAll)
            if (onMark != null && count > 0) {
                Pill(s.gridMarkWatched, TmIcons.Visibility, onClick = { onMark(true) })
                Pill(s.gridMarkUnwatched, TmIcons.Close, onClick = { onMark(false) })
            }
        }
    }
}

/**
 * A phone's bar at the foot where the words of the actions do not fit: icons, and the count whole.
 * The words of the count stand beside them where there is room, else the number alone, else the
 * words on a pill of their own over the bar. Never cut, at any width, font or language.
 */
@Composable
internal fun PickBarFrame(
    label: String,
    number: String,
    /** Every button the bar draws, [start]'s too: what the count's room is worked out from. */
    buttons: Int,
    modifier: Modifier = Modifier,
    /** A second line with the count, a selection's size. */
    detail: String? = null,
    detailColor: Color = Tone.muted,
    start: @Composable () -> Unit = {},
    actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    val compact = rememberCompactChrome()
    val style = M3MaterialTheme.typography.titleSmall
    val small = M3MaterialTheme.typography.bodySmall
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth()) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        fun width(text: String, of: androidx.compose.ui.text.TextStyle = style) =
            with(density) { measurer.measure(text, of, maxLines = 1).size.width.toDp() }
        // 32 the bar's margins, 16 its own ends, 14 before the words.
        val room = maxWidth - (32 + 16 + 14).dp - com.tmplayer.ui.components.FloatingChrome.Icon * buttons
        val detailFits = detail == null || width(detail, small) <= room
        val shown = when {
            !detailFits -> null
            width(label) <= room -> label
            width(number) <= room -> number
            else -> null
        }
        val spoken = Modifier.semantics {
            liveRegion = LiveRegionMode.Polite
            if (shown != null && shown != label) contentDescription = label
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            if (shown == null) {
                androidx.compose.material3.Surface(
                    color = FloatingTone.menu,
                    contentColor = Tone.text,
                    shape = RoundedCornerShape(Corner.Large),
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                ) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        M3Text(label, style = style, maxLines = 1, modifier = spoken)
                        if (detail != null) M3Text(detail, style = small, color = detailColor, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
            StickyActionBar(compact = compact, fill = shown != null) {
                start()
                if (shown != null) {
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        M3Text(shown, style = style, maxLines = 1, modifier = spoken)
                        if (detail != null) M3Text(detail, style = small, color = detailColor, maxLines = 1)
                    }
                }
                actions()
            }
        }
    }
}

/** The dots at the end of History's selection row: the one ticked video's menu. */
@Composable
internal fun SelectionDots(onClick: () -> Unit) {
    val label = LocalStrings.current.commonMoreOptions
    com.tmplayer.ui.components.IconTip(label, side = com.tmplayer.ui.components.TipSide.Above) {
        PressIconButton(onClick = onClick) { M3Icon(TmIcons.MoreVert, contentDescription = label) }
    }
}

/**
 * An ad's press: Telegram hears of the click through [click], and only then is the sponsor's address
 * opened, or shown as a code on a television.
 */
@Composable
internal fun rememberSponsorPress(
    click: (item: SponsoredItem, media: Boolean, onSuccess: () -> Unit, onFailure: (String) -> Unit) -> Unit,
    onFailure: (String) -> Unit,
): (SponsoredItem, Boolean) -> Unit {
    val context = LocalContext.current
    val s = LocalStrings.current
    val open = rememberOutsideLink(s.gridSponsoredPage) { url ->
        if (!openWeb(context, url, outside = true)) onFailure(s.gridSponsoredNoApp)
    }
    return { item, media ->
        click(item, media, { if (item.sponsorUrl.isNotBlank()) open(item.sponsorUrl) }, onFailure)
    }
}

/**
 * Telegram-sponsored content stays visually and behaviorally separate from playable media.
 * The complete disclosure and message text are measured as one block and only marked viewed once
 * that entire block is inside the TV viewport.
 */
@Composable
internal fun SponsoredCard(
    item: SponsoredItem,
    onFullyVisible: () -> Unit,
    onOpen: () -> Unit,
    onOpenMedia: () -> Unit,
    onReport: () -> Unit,
) {
    val s = LocalStrings.current
    var textTop by remember(item.messageId) { mutableStateOf(Float.NaN) }
    var textBottom by remember(item.messageId) { mutableStateOf(Float.NaN) }
    var shownTop by remember(item.messageId) { mutableStateOf(Float.NaN) }
    var shownBottom by remember(item.messageId) { mutableStateOf(Float.NaN) }
    var viewportHeight by remember(item.messageId) { mutableStateOf(0f) }
    val fullyVisible = remember(textTop, textBottom, shownTop, shownBottom, viewportHeight) {
        !textTop.isNaN() && !textBottom.isNaN() && !shownTop.isNaN() && !shownBottom.isNaN() &&
            isSponsoredBlockShown(textTop, textBottom, shownTop, shownBottom, viewportHeight)
    }
    LaunchedEffect(item.messageId, fullyVisible) {
        if (fullyVisible) onFullyVisible()
    }

    val touch = isTouch()
    // The amber edge is the whole point of the treatment: this block is an advertisement and has to
    // stay tellable from the videos around it. On a phone that outline belongs to a card, which
    // draws it in the theme's own amber and surface rather than a panel painted dark by hand.
    val body: @Composable () -> Unit = {
        Row(
            Modifier
                .fillMaxWidth()
                .then(
                    if (touch) {
                        Modifier
                    } else {
                        Modifier
                            .clip(RoundedCornerShape(Corner.Medium))
                            .background(Tone.surfaceHigh)
                            .border(2.dp, Caution.copy(alpha = 0.8f), RoundedCornerShape(Corner.Medium))
                    },
                )
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (item.miniThumbnail != null || item.thumbnailFileId != 0) {
                val mediaInteractions = remember { MutableInteractionSource() }
                val mediaFocused by mediaInteractions.collectIsFocusedAsState()
                MediaPreview(
                    miniThumbnail = item.miniThumbnail,
                    thumbnailFileId = item.thumbnailFileId,
                    fallbackLabel = item.title.ifBlank { item.label },
                    modifier = (
                        if (isTouch()) Modifier.weight(TOUCH_ART_SHARE) else Modifier.width(190.dp)
                        )
                        .aspectRatio(16f / 9f)
                        .pressScale(mediaInteractions, Micro.PillPressScale)
                        .clip(RoundedCornerShape(Corner.Small))
                        .border(
                            3.dp,
                            if (mediaFocused) Tone.accent else Color.Transparent,
                            RoundedCornerShape(Corner.Small),
                        )
                        .pressable(mediaInteractions, onOpenMedia),
                )
            }

            Column(
                Modifier
                    .weight(if (isTouch()) 1f - TOUCH_ART_SHARE else 1f)
                    .onGloballyPositioned { coordinates ->
                        // `boundsInWindow` is clipped (an empty rect for a block scrolled out), so the
                        // unclipped place is measured too and both must agree that all of it is shown.
                        val bounds = coordinates.boundsInWindow()
                        shownTop = bounds.top
                        shownBottom = bounds.bottom
                        textTop = coordinates.positionInWindow().y
                        textBottom = textTop + coordinates.size.height
                        viewportHeight = coordinates.findRootCoordinates().size.height.toFloat()
                    },
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    item.label.uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = Tone.caution,
                )
                if (item.title.isNotBlank()) {
                    Text(
                        item.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = Tone.text,
                    )
                }
                if (item.text.isNotBlank()) {
                    Text(item.text, style = MaterialTheme.typography.bodyLarge, color = Tone.text)
                }
                if (item.additionalInfo.isNotBlank()) {
                    Text(
                        item.additionalInfo,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Tone.muted,
                    )
                }
                if (item.sponsorInfo.isNotBlank()) {
                    Text(
                        item.sponsorInfo,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Tone.muted,
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (item.buttonText.isNotBlank()) {
                    SponsoredButton(item.buttonText, primary = true, onClick = onOpen)
                }
                if (item.canBeReported) {
                    SponsoredButton(s.gridReport, primary = false, onClick = onReport)
                }
            }
        }
    }

    if (touch) {
        OutlinedCard(
            shape = RoundedCornerShape(Corner.Medium),
            border = BorderStroke(2.dp, Tone.caution),
            modifier = Modifier.fillMaxWidth(),
        ) {
            body()
        }
    } else {
        body()
    }
}

/**
 * The call to action and the report affordance on a sponsored block.
 *
 * On a phone these are real buttons, so a screen reader announces them as pressable and the touch
 * target is the full height: reporting an advertisement has to be something a viewer can actually
 * do. The television keeps the hand-drawn one, whose job is to invert when the remote lands on it.
 */
@Composable
private fun SponsoredButton(label: String, primary: Boolean, onClick: () -> Unit) {
    if (isTouch()) {
        if (primary) {
            PressTonalButton(onClick = onClick) { M3Text(label, maxLines = 1) }
        } else {
            TextButton(onClick = onClick) { M3Text(label, maxLines = 1) }
        }
        return
    }

    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val background by animateColorAsState(
        targetValue = if (focused) Color.White else if (primary) Tone.accent else Tone.surface,
        animationSpec = Motion.standard(Motion.Fast),
        label = "sponsoredButton",
    )
    Text(
        label,
        style = MaterialTheme.typography.bodyLarge,
        color = if (focused) Color.Black else Tone.text,
        modifier = Modifier
            .pressScale(interactions, Micro.PillPressScale)
            .clip(CircleShape)
            .background(background)
            .pressable(interactions, onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

/**
 * "Options for {name}" in the header, beside Sort, once the remote has stood on a tile of this grid
 * (WP-14): an icon that says the tile it means under it while the remote is on it, and reads the
 * same to a screen reader. It reads the tile here, so the header is not drawn again as the remote
 * moves down in the grid.
 */
@Composable
internal fun OptionsPill(target: State<OptionsTarget?>, onClick: () -> Unit) {
    val named = target.value
    val s = LocalStrings.current
    if (named == null) {
        // Same size, drawn and read by nobody, never focused: only the place is kept (no shift when a tile is first focused).
        Box(Modifier.alpha(0f).focusProperties { canFocus = false }.clearAndSetSemantics {}) {
            Pill("", TmIcons.MoreVert, showLabel = false, onClick = {})
        }
        return
    }
    val name = optionsNameClipped(named.name)
    Pill(s.browseTileOptionsNamed(name), TmIcons.MoreVert, showLabel = false, tip = s.browseTileOptionsTip(name), onClick = onClick)
}

/**
 * [label] is always given, even where [showLabel] hides it: it is what a screen reader announces,
 * and an icon with no name is a button nobody can identify.
 */
@Composable
private fun Pill(
    label: String,
    icon: ImageVector,
    tintWhenIdle: Color = Tone.text,
    showLabel: Boolean = true,
    /** Plain words until the remote is on it: a recent search, with no box of its own. */
    plain: Boolean = false,
    /** The favourite pill's: the star pops as it fills ([StarIcon]) instead of a plain icon. */
    starred: Boolean? = null,
    /** The refresh pill's: its arrow turns once for each press ([RefreshGlyph]). */
    spin: com.tmplayer.ui.components.RefreshSpin? = null,
    /** A caution dot on the pill: what it opens needs the viewer (a failed refresh). */
    alert: Boolean = false,
    /** What the tip under the pill says while the remote is on it, when it says more than [label]. */
    tip: String = label,
    tipSide: com.tmplayer.ui.components.TipSide = com.tmplayer.ui.components.TipSide.Below,
    /** False holds the tip back. */
    tipShown: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val background by animateColorAsState(
        targetValue = if (focused) Tone.focusFill else if (plain) Color.Transparent else Tone.surfaceHigh,
        animationSpec = Motion.standard(Motion.Fast),
        label = "pill",
    )
    val foreground = if (focused) Tone.onFocusFill else tintWhenIdle
    // A remote's answer to a press is the focus moving, so the pill the remote lands on grows a
    // touch, as a card does; nothing sinks, since nothing is under a finger.
    val lessMotion = com.tmplayer.ui.components.rememberLessMotion()
    val scale by rememberFocusScale(focused && !lessMotion, focusScale, "pillScale")

    // An icon on its own says its name under it while the remote is on it, as the rail's icons do.
    Box {
        if (!showLabel && !isTouch()) com.tmplayer.ui.components.FocusTip(focused && tipShown, tip, side = tipSide)
        Row(
            modifier
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .height(48.dp)
                .pressScale(interactions, Micro.PillPressScale)
                .clip(CircleShape)
                .background(background)
                .focusRing(focused, CircleShape)
                .pressable(interactions, onClick)
                // Even padding when there are no words, so the pill comes out round rather than as a
                // wide one with a gap in it.
                .padding(horizontal = if (showLabel) 16.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (starred != null) {
                StarIcon(starred, TmIcons.Star, TmIcons.StarOutline, on = foreground, off = foreground, size = IconSize.Standard)
            } else if (spin != null) {
                com.tmplayer.ui.components.RefreshGlyph(spin, if (showLabel) null else label, Modifier.size(IconSize.Standard), tint = foreground)
            } else {
                Icon(icon, contentDescription = if (showLabel) null else label, tint = if (plain && !focused) Tone.muted else foreground, modifier = Modifier.size(IconSize.Standard))
            }
            if (showLabel) {
                Text(label, style = MaterialTheme.typography.bodyLarge, color = foreground, maxLines = 1)
            }
        }
        if (alert) {
            Box(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 6.dp).size(10.dp).background(Tone.danger, CircleShape))
        }
    }
}

/**
 * The strip at the foot of a television page ([com.tmplayer.ui.components.TileStrip]): the focused
 * video's whole [name], and after it the [hint] on how to reach its options. The page keeps
 * [tvFootRoom] at its listing's end, so no row moves as it comes and goes.
 *
 * With a [ground] (a page whose rows run to the screen's foot) the strip is the full width of the
 * page, holds its own safe area, and while it has words dims the rows behind them toward the
 * ground: clear [FOOT_FADE] over the pill, [FOOT_DIM] of the ground at the screen's foot, so the
 * cards stay in sight around the pill. The words' contrast is the pill's own.
 */
@Composable
internal fun TvFootStrip(name: () -> String?, hint: () -> String?, modifier: Modifier = Modifier, ground: Color? = null, lines: Int = 2) {
    val named = name()
    val hinted = hint()
    if (named == null && hinted == null) return
    if (ground == null) {
        TvFootPill(named, hinted, modifier, lines)
        return
    }
    Box(
        modifier
            .fillMaxWidth()
            .drawWithCache {
                // One rectangle. No layer, no blur.
                val fade = Brush.verticalGradient(listOf(ground.copy(alpha = 0f), ground.copy(alpha = FOOT_DIM)))
                onDrawBehind { drawRect(fade) }
            }
            .padding(start = Tv.SafeH, top = FOOT_FADE, end = Tv.SafeH, bottom = Tv.SafeV),
        contentAlignment = Alignment.BottomEnd,
    ) {
        TvFootPill(named, hinted, Modifier, lines)
    }
}

/**
 * For a television's list or grid that runs under [TvFootStrip]: what takes focus is scrolled far
 * enough to stand above the bottom [room]. A card taller than what is left (big text) gives up the
 * top of its picture rather than its name. Put it round the [com.tmplayer.ui.components.StepList].
 * [viewport] is that list's height: a request from anything scrolling another length (a row of
 * chips) is left alone.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ClearOfFootStrip(room: Dp, viewport: () -> Int, content: @Composable () -> Unit) {
    val inner = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
    val keep by androidx.compose.runtime.rememberUpdatedState(with(LocalDensity.current) { room.toPx() })
    val height by androidx.compose.runtime.rememberUpdatedState(viewport)
    val spec = remember(inner) {
        object : androidx.compose.foundation.gestures.BringIntoViewSpec {
            @Deprecated("Matches the interface; the snap is the point.")
            override val scrollAnimationSpec: androidx.compose.animation.core.AnimationSpec<Float> =
                androidx.compose.animation.core.snap()

            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val distance = inner.calculateScrollDistance(offset, size, containerSize)
                if (keep <= 0f || containerSize.toInt() != height()) return distance
                val over = offset - distance + size - (containerSize - keep)
                return if (over > 0f) distance + over else distance
            }
        }
    }
    CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec, content = content)
}

/** The pill itself, black on every theme, so its words are white on every theme. */
@Composable
private fun TvFootPill(named: String?, hinted: String?, modifier: Modifier, lines: Int) {
    val style = tvCardName(MaterialTheme.typography.bodyMedium).copy(textDirection = TextDirection.Content)
    Row(
        modifier
            .heightIn(max = tvFootHeight(lines))
            .testTag(TV_FOOT_STRIP)
            .clip(RoundedCornerShape(Corner.Small))
            .background(Color.Black.copy(alpha = 0.82f))
            .padding(horizontal = 16.dp, vertical = FOOT_PAD),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (named != null) {
            Text(named, style = style, color = Tone.onArt, maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        }
        if (hinted != null) {
            // At one line the hint takes what it needs and the name, which the card says too, gives way.
            val width = if (lines == 1) Modifier else Modifier.widthIn(max = FOOT_HINT_WIDTH)
            Text(hinted, style = style, color = Tone.onArtMuted, maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = width)
        }
    }
}

/**
 * The room a television page keeps under its listing for [TvFootStrip] at [lines] (one or two), safe
 * area included. At one line room is already short, so the gap over the strip is given up.
 */
@Composable
internal fun tvFootRoom(lines: Int = 2): Dp =
    tvFootHeight(lines) + (if (lines == 1) 0.dp else Tv.FocusClearance) + Tv.SafeV

/**
 * [TvFootStrip] at [lines], as this device's fonts draw them: Arabic, Malayalam or Burmese fall
 * back to faces taller than the style's line. A script taller still is cut at this height.
 */
@Composable
private fun tvFootHeight(lines: Int): Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = tvCardName(MaterialTheme.typography.bodyMedium)
    return remember(measurer, density, style, lines) {
        val sample = if (lines == 1) FOOT_SAMPLE.substringBefore('\n') else FOOT_SAMPLE
        with(density) { measurer.measure(sample, style).size.height.toDp() } + FOOT_PAD * 2
    }
}

private const val FOOT_SAMPLE = "\u0d2e\u0d4d\u0d32 \u0627\u0644 \u1019\u103c \u0e1b\u0e39\u0e48 Ag\n\u0d2e\u0d4d\u0d32 \u0627\u0644 \u1019\u103c \u0e1b\u0e39\u0e48 Ag"

internal const val TV_FOOT_STRIP = "tv-foot-strip"
private val FOOT_PAD = 6.dp
private val FOOT_FADE = 32.dp
private const val FOOT_DIM = 0.6f
private val FOOT_HINT_WIDTH = 360.dp

/**
 * The tile the remote was last on in a chat's grid, which the header's Options pill acts on (WP-14).
 * It holds the video or show itself and the tile's list [key], not a position, so two tiles of the
 * same name never mix and a grid that reloaded still opens the right menu.
 */
@androidx.compose.runtime.Immutable
internal class OptionsTarget(val key: String, val name: String, val item: MediaItem?, val series: com.tmplayer.data.Series?)

/** Where the grid hands the header a way to bring a tile into view by its list key (set by the listing, read by the pill). */
internal class TileScroller {
    var run: (suspend (Any) -> Boolean)? = null
}

/**
 * Where the tile with list [key] stands among the listing's [feed] entries (a video or a show, by
 * [ShelfEntry.key]; a sponsored card has no tile key), or -1 when a search or a filter left it out.
 */
internal fun feedIndexOfTile(feed: List<MediaFeedEntry<ShelfEntry>>, key: Any): Int =
    feed.indexOfFirst { (it as? MediaFeedEntry.Media)?.item?.key == key }

/** The longest name the Options pill says: the rest is cut with an ellipsis. */
internal const val OPTIONS_NAME_MAX = 24

internal fun optionsNameClipped(name: String): String =
    if (name.length <= OPTIONS_NAME_MAX) name else name.take(OPTIONS_NAME_MAX - 1).trimEnd() + "\u2026"

/**
 * What the tiles of one screen need for the options hint of a remote (WP-14), or null on a phone and
 * the desktop, where a long press and the context menu are known. Remembered by the screen's root
 * and handed to [com.tmplayer.ui.components.LocalTileOptionsHint] with a [com.tmplayer.ui.components.HintSlot]
 * of the screen's own, so the one hint per visit applies.
 */
@Composable
internal fun rememberTileOptionsHint(settings: SettingsStore? = null): com.tmplayer.ui.components.TileOptionsHint? {
    if (isTouch()) return null
    val context = androidx.compose.ui.platform.LocalContext.current
    val store = settings ?: remember(context) { SettingsStore(context) }
    val label = LocalStrings.current.browseHoldOrMenuHint
    return remember(store, label) { com.tmplayer.ui.components.TileOptionsHint(store, label) }
}

/**
 * A video's tile: the art first, with the name and the facts under it and no panel round any of it.
 *
 * The same tile on the phone, in a chat's grid and on Home, and on the television; [dense] is the
 * phone's, with two lines of name and the running time on the art in place of the line of facts.
 * Focus and the press are drawn on the art alone (see [VideoTile]).
 *
 * [badge] is the caller's own mark for the art's top end corner, a "New" say, where the quality
 * tags used to sit before they moved into the line of facts. The top start corner is this tile's:
 * the download queue's state, else where the copy is, else the watched tick.
 */
@Composable
internal fun MediaCard(
    item: MediaItem,
    watched: WatchPoint?,
    onClick: () -> Unit,
    /** Null for a card nothing listens to, which then keeps no watcher on its focus. */
    onFocused: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    /** On the Watched list, or marked watched: the tick in the art's corner. */
    finished: Boolean = false,
    /** The phone's tile: two lines of name, always, and the smaller badges. */
    dense: Boolean = false,
    /** A long press on a phone, or a hold of OK on a remote, which opens the tile's own menu. */
    onLongClick: (() -> Unit)? = null,
    /**
     * Ticked, unticked, or `null` for the ordinary card that is not being picked at all.
     *
     * Three states rather than a boolean, because an unticked tile in a selection still has to say
     * that it can be ticked, and a tile outside one must not carry any such mark.
     */
    selected: Boolean? = null,
    badge: (@Composable () -> Unit)? = null,
    /**
     * A film's 2:3 poster card ([SeriesShelf.isFilm]) rather than a video's 16:9 card. The caller
     * says, since only it knows whether the row or grid around it has room for a tall card.
     */
    poster: Boolean = false,
    /** What the caption says in place of the file's own name: Home's New episodes row names the episode. */
    title: String? = null,
    /** The line of facts in place of the file's own (Home's New episodes row: the chat, quality and size). */
    meta: (@Composable (ink: androidx.compose.ui.graphics.ColorProducer) -> Unit)? = null,
    /** Offline Home (R4): the card cannot play with no line, so it is dimmed and says "Needs internet". */
    needsInternet: Boolean = false,
    /** A phone's menu for this video where the hold starts selecting ([pickPress]). */
    onMenu: (() -> Unit)? = null,
) {
    // This video's correction alone, from the screen's one collector ([LocalTileShared]).
    val renamed = com.tmplayer.ui.components.rememberCorrection(item.id)?.title
    val named = if (poster) remember(item, renamed) { SeriesShelf.posterTitle(item) } else tileTitle(item)
    VideoTile(
        title = title ?: named,
        // An 18+ video: the first press reveals it, focus stays on the card, the next opens it (LG7).
        onClick = remember(item, onClick) { { com.tmplayer.ui.components.SensitiveGate.openOrReveal(item, onClick) } },
        onLongClick = onLongClick,
        onMenu = onMenu,
        onFocused = onFocused,
        dense = dense,
        poster = poster,
        selected = selected,
        needsInternet = needsInternet,
        // Every video card, in a chat's grid, Home and search: its stream warmed on focus or press.
        modifier = modifier.then(Modifier.warmUpOnIntent(item)),
        meta = meta ?: { ink ->
            MetaLine(item, watched, ink, finished = finished, poster = poster)
            // Debug builds with "No poster only" on: the parsed title and why there is no poster.
            com.tmplayer.ui.browse.DebugPosterCaption(item)
        },
    ) {
        MediaArt(
            item = item,
            watched = watched,
            finished = finished,
            compact = dense,
            selected = selected,
            badge = badge,
            poster = poster,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/**
 * The frame every tile in a grid or a row shares, a video's ([MediaCard]) and a show's
 * ([SeriesCard]): the art clipped to [Corner.Medium], 16:9 for a video and 2:3 for a [poster],
 * then the name, then a line of facts.
 *
 * No fill and no hairline at rest, on any platform: the art's own edge is the tile's, and the art
 * is never white (a picture, or a dark [com.tmplayer.ui.components.GeneratedCover]). Focus is three
 * things at once, never colour alone: the art grows by [Motion.FocusScale] about its centre, a
 * [Focus.Ring] in the accent goes round it, and the line of facts goes from muted to the full
 * text colour, all over [Motion.Fast]. A finger presses the art down to [Motion.PressScale] and
 * its ripple stays inside the art. With the system's animations off nothing scales; the ring and
 * the colour still say where focus is.
 *
 * [meta] draws the line of facts in the colour it is handed. A video's name takes two lines on a
 * phone ([dense]) and on a television, where the name is read from the sofa; a poster's always
 * reserves two, in a smaller type.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun VideoTile(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dense: Boolean = false,
    poster: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    /** Null for a tile nothing listens to, which then keeps no watcher on its focus. */
    onFocused: (() -> Unit)? = null,
    selected: Boolean? = null,
    meta: (@Composable (ink: androidx.compose.ui.graphics.ColorProducer) -> Unit)? = null,
    /** False for a card that writes its name on the art (Home's Continue watching), keeping only [meta] under it. */
    showTitle: Boolean = true,
    /** Offline Home (R4): dimmed with "Needs internet" over the art; still focusable and pressable. */
    needsInternet: Boolean = false,
    /** A phone's menu for this video where the hold starts selecting ([pickPress]). */
    onMenu: (() -> Unit)? = null,
    art: @Composable BoxScope.() -> Unit,
) {
    // Card shape set to Landscape: a poster card is 16:9 and wears its name on the art.
    val onArt = poster && com.tmplayer.ui.components.LocalLandscapeCards.current
    val touch = isTouch()
    val interactions = remember { MutableInteractionSource() }
    // Kept as a State and, on a television, read only where it is drawn (the ring, the grow and
    // the caption's colour), so a press of the remote composes neither the tile it leaves nor the
    // one it reaches: on a 1 GB stick each tile composed again cost a frame of its own.
    val focusedState = interactions.collectIsFocusedAsState()
    val still = rememberReducedMotion()
    val latestOnFocused = androidx.compose.runtime.rememberUpdatedState(onFocused)
    if (onFocused != null) {
        LaunchedEffect(focusedState) {
            snapshotFlow { focusedState.value }.collect { if (it) latestOnFocused.value?.invoke() }
        }
    }
    val accent = Tone.accent
    val text = Tone.text
    val muted = Tone.muted
    val shape = RoundedCornerShape(Corner.Medium)
    val grownTo = focusScale
    // The press, multiplied into the tile's own grow: one layer, one scale.
    val sink = rememberPressSink(interactions, Motion.PressScale)
    val scale: () -> Float
    val ink: androidx.compose.ui.graphics.ColorProducer
    val ring: Modifier
    if (touch) {
        val focused by focusedState
        val grown = animateFloatAsState(
            targetValue = when {
                still -> 1f
                focused -> grownTo
                else -> 1f
            },
            animationSpec = Motion.standard(PRESS_MS),
            label = "tileScale",
        )
        scale = { grown.value * sink.value }
        val inkState = animateColorAsState(if (focused) text else muted, Motion.standard(Motion.Fast), label = "tileInk")
        ink = remember(inkState) { androidx.compose.ui.graphics.ColorProducer { inkState.value } }
        val ringColor by animateColorAsState(if (focused) accent else Color.Transparent, Motion.standard(Motion.Fast), label = "tileRing")
        ring = Modifier.border(Focus.Ring, ringColor, shape)
    } else {
        // A short grow on a television (2026-12-23, the user asked for motion), read in the tile's own
        // layer alone, so no frame of it composes or lays anything out.
        val grown = rememberFocusScale(focusedState.value && !still, grownTo, "tvTileScale")
        scale = remember(grown, sink) { { grown.value * sink.value } }
        ink = remember(focusedState, text, muted) { androidx.compose.ui.graphics.ColorProducer { if (focusedState.value) text else muted } }
        // Drawn only round the focused tile: a transparent ring was still a rounded stroke drawn
        // on every tile in view.
        ring = Modifier.focusDrawn(focusedState, accent, shape)
    }
    val needsInternetLabel = LocalStrings.current.homeNeedsInternet
    // Where the page has a strip at its foot, a name this card cuts is said there whole. A name
    // drawn on the art cannot tell whether it was cut, so it is said too.
    val strip = if (touch) null else com.tmplayer.ui.components.LocalTileStrip.current
    var nameCut by remember(title) { mutableStateOf(false) }
    if (strip != null) com.tmplayer.ui.components.TileStripName(strip, title, focusedState) { onArt || !showTitle || nameCut }
    Column(
        modifier
            .fillMaxWidth()
            .needsInternetSemantics(needsInternet, needsInternetLabel)
            .then(
                if (touch) {
                    // The ripple is drawn on the art below rather than across the whole column.
                    Modifier.pickPress(interactions, null, onClick, onLongClick, onMenu, selected)
                } else {
                    Modifier.holdOrPress(interactions, onClick, onLongClick)
                },
            ),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(if (poster && !onArt) 2f / 3f else 16f / 9f)
                // The page this card opens grows out of its picture.
                .origin(interactions)
                // The grow and the rounded corners in one layer: a scale layer with a clip layer
                // inside it was two render nodes a tile, every tile on screen, every frame.
                // Where the hold menu grows from.
                .origin(interactions)
                .graphicsLayer {
                    val grow = scale()
                    scaleX = grow
                    scaleY = grow
                    this.shape = shape
                    clip = true
                }
                .then(if (touch) Modifier.indication(interactions, LocalIndication.current) else Modifier)
                .then(ring)
                .selectionEdge(selected.takeUnless { touch }, shape),
            content = {
                art()
                if (needsInternet) NeedsInternetCover()
                // On a remote, the tile's second line says how to reach its options (WP-14).
                if (!touch && onLongClick != null) com.tmplayer.ui.components.TileOptionsTip(focusedState)
            },
        )
        Spacer(Modifier.height(if (touch) 8.dp else 10.dp))
        // Two lines, and always two where a row of tiles sits under this one, so the pictures
        // beneath a short name stay in a straight line with the rest.
        val lines = if (poster || dense || !touch) 2 else 1
        val nameRoom = remember { CardNameRoom() }
        val named = with(nameRoom) { Modifier.nameBox() }
        if (!showTitle || onArt) {
            // The name is on the art; the facts under it are the whole caption.
        } else if (touch) {
            val name: @Composable (Modifier) -> Unit = { at -> M3Text(
                title,
                modifier = at.then(named),
                onTextLayout = nameRoom::read,
                style = if (poster) M3MaterialTheme.typography.bodyMedium else M3MaterialTheme.typography.titleSmall,
                color = Tone.text,
                maxLines = lines,
                minLines = lines,
                overflow = TextOverflow.Ellipsis,
            ) }
            if (CARD_DOTS && onMenu != null) {
                Row {
                    name(Modifier.weight(1f))
                    RowMoreButton(onMenu)
                }
            } else {
                name(Modifier)
            }
        } else {
            Text(
                title,
                style = tvCardName(if (poster) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium),
                color = Tone.text,
                maxLines = lines,
                minLines = lines,
                overflow = TextOverflow.Ellipsis,
                modifier = named,
                onTextLayout = { nameRoom.read(it); nameCut = it.hasVisualOverflow || it.isLineEllipsized(it.lineCount - 1) },
            )
        }
        if (meta != null) {
            Spacer(Modifier.height(2.dp))
            if (!showTitle || onArt) meta(ink) else Column(with(nameRoom) { Modifier.underName() }) { meta(ink) }
        }
    }
}

/**
 * Visible three dots beside a phone card's name, opening its menu: off until the user decides
 * (private/plans/touch-patterns, 4B-1). The menu is already at hand as [VideoTile]'s onMenu.
 */
private const val CARD_DOTS = false

/**
 * A television card's name in [style], on lines of one fixed height: Arabic, Tamil and Malayalam
 * fall back to taller fonts, whose own line grew the card past the two lines kept for it.
 */
internal fun tvCardName(style: androidx.compose.ui.text.TextStyle): androidx.compose.ui.text.TextStyle = style.copy(
    lineHeight = TV_CARD_NAME_LINE,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

private val TV_CARD_NAME_LINE = 1.4.em

/**
 * A line of facts under a tile in the tile's [ink]. On a television the colour is read where the
 * text is drawn, so the tile's focus repaints the line without composing it again; on a phone and
 * the desktop it is read here, as the animated colour always was.
 */
@Composable
internal fun TileCaption(
    text: String,
    style: androidx.compose.ui.text.TextStyle,
    ink: androidx.compose.ui.graphics.ColorProducer,
    /** What a screen reader says in place of [text], where the drawn separators would be read out (WP-17). */
    description: String? = null,
    /** Stand-ins for [text], shortest last, taken in turn while it does not fit its line ([shorterFacts]). */
    shorter: List<String> = emptyList(),
) {
    // Callers that join their facts with the middle dot get commas for a screen reader without saying so.
    val read = remember(text, description) {
        description ?: text.takeIf { '\u00b7' in it }?.replace(Regex("\\s*\u00b7\\s*"), ", ")
    }
    val spoken = if (read == null) Modifier else Modifier.semantics { contentDescription = read }
    val window = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    var step by remember(text, window) { androidx.compose.runtime.mutableIntStateOf(0) }
    val shown = if (step == 0) text else shorter[step - 1]
    val fit: (androidx.compose.ui.text.TextLayoutResult) -> Unit = remember(text, window, shorter) {
        { if (step < shorter.size && it.isLineEllipsized(0)) step++ }
    }
    // Right to left, each fact is isolated so a number stays beside its unit ("270" and "MB").
    val drawn = com.tmplayer.ui.components.factsLine(shown)
    if (isTouch()) {
        M3Text(drawn, style = style, color = ink(), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = spoken, onTextLayout = fit)
    } else {
        // The television's scale already holds every caption style at 14 sp or more (TvTypeScale).
        androidx.compose.foundation.text.BasicText(drawn, style = style, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = spoken, onTextLayout = fit)
    }
}

/**
 * A History video (Continue watching, Watch later, Watched, a list's video) as a list row, the
 * space-saving one: a small 16:9 thumbnail with its length on the foot, the name on up to two
 * lines, one line of facts and, at the end, More ([onMore]) for the actions the row's hold menu
 * has. No raw file name, no format chips, no tall picture.
 *
 * [fraction] lays the progress line on the thumbnail's foot while a video is part way through;
 * [finished] puts the watched tick in its corner instead. [detail] is what the tab says about
 * the video (where it stopped, when it was watched), and [chatTitle] the chat it came from: one
 * line, so neither one cuts the other short.
 */
@Composable
internal fun VideoListRow(
    item: MediaItem,
    title: String,
    detail: String,
    chatTitle: String,
    fraction: Float,
    finished: Boolean,
    onClick: () -> Unit,
    onHold: () -> Unit,
    modifier: Modifier = Modifier,
    /** The row's menu from its More button; null while a selection is on, where the tick has that corner. */
    onMore: (() -> Unit)? = onHold,
    /** A phone's menu where [onHold] starts selecting ([pickPress]). */
    onMenu: (() -> Unit)? = null,
) {
    val touch = isTouch()
    // MediaArt draws the line from a watch point, so the fraction is handed over as one.
    val watched = if (!finished && fraction > 0f) WatchPoint(positionMs = (fraction * 10_000).toLong(), durationMs = 10_000) else null
    val s = LocalStrings.current
    val length = remember(item.durationSec, s) { if (item.durationSec > 0) s.formatter.duration(item.durationSec.toLong()) else "" }
    ListRow(
        onClick = onClick,
        onFocused = {},
        modifier = modifier,
        onLongClick = onHold,
        onMenu = onMenu,
        onMore = onMore,
        art = { frame ->
            Box(frame) {
                MediaArt(item, watched, Modifier.fillMaxSize(), compact = true, finished = finished, poster = false, thumb = true)
                DurationBadge(
                    length,
                    Modifier.align(Alignment.BottomEnd).padding(end = 4.dp, bottom = if (watched != null) 8.dp else 4.dp),
                )
            }
        },
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = Tone.text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        // Accent while there is a place to go back to, as a show's row marks its progress.
        VideoRowFacts(chatTitle, detail, if (watched != null) Tone.accent else Tone.muted)
    }
}

/**
 * The line under a list row's title, "Chat  ·  21:49  ·  1h left". Where it is too long the chat's
 * name takes the dots and the place and time left stay whole: a phone upright showed "21:49  · ..."
 * (phone round of build 17). On a phone with no room left for a readable name they take two lines
 * instead: the name was down to "B..." (phone round of build 18).
 */
@Composable
internal fun VideoRowFacts(chatTitle: String, detail: String, color: Color) {
    val style = MaterialTheme.typography.labelMedium
    val chat = compactRowMeta(chatTitle)
    val rest = compactRowMeta(detail)
    if (chat.isEmpty() || rest.isEmpty()) {
        val one = chat + rest
        if (one.isNotEmpty()) Text(one, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        return
    }
    if (isTouch()) {
        RoomyRowFacts(chat, rest, style, color)
        return
    }
    // One thing to a screen reader, as it was one line.
    Row(Modifier.semantics(mergeDescendants = true) {}) {
        Text(chat, Modifier.weight(1f, fill = false), style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("  ·  $rest", style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The least of a chat's name a phone's row shows beside the place and time left. */
private val CHAT_NAME_LEAST = 96.sp

/** [VideoRowFacts] on a phone: one line while the name keeps [CHAT_NAME_LEAST], else the name over the rest. */
@Composable
private fun RoomyRowFacts(chat: String, rest: String, style: TextStyle, color: Color) {
    Layout(
        modifier = Modifier.semantics(mergeDescendants = true) {},
        content = {
            Text(chat, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("  ·  ", style = style, color = color, maxLines = 1)
            Text(rest, style = style, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
        },
    ) { (name, dot, facts), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val dotWide = dot.maxIntrinsicWidth(constraints.maxHeight)
        val factsWide = facts.maxIntrinsicWidth(constraints.maxHeight)
        val least = minOf(name.maxIntrinsicWidth(constraints.maxHeight), CHAT_NAME_LEAST.roundToPx())
        if (least.toLong() + dotWide + factsWide <= constraints.maxWidth) {
            val after = facts.measure(loose)
            val between = dot.measure(loose)
            val before = name.measure(loose.copy(maxWidth = constraints.maxWidth - between.width - after.width))
            layout(before.width + between.width + after.width, maxOf(before.height, after.height)) {
                before.placeRelative(0, 0)
                between.placeRelative(before.width, 0)
                after.placeRelative(before.width + between.width, 0)
            }
        } else {
            val over = name.measure(loose)
            val under = facts.measure(loose)
            layout(maxOf(over.width, under.width), over.height + under.height) {
                over.placeRelative(0, 0)
                under.placeRelative(0, over.height)
            }
        }
    }
}

/**
 * A video's 16:9 thumbnail on its own, for a row drawn somewhere else (a download's row): the
 * same picture and length badge as [VideoListRow], with the progress line when [fraction] is above
 * nothing. No "Downloaded" or "Cached" corner: the page it sits on already says which the video is.
 */
@Composable
internal fun VideoRowThumb(item: MediaItem, fraction: Float, modifier: Modifier = Modifier, queueBadge: Boolean = true) {
    val touch = isTouch()
    val s = LocalStrings.current
    val watched = if (fraction > 0f) WatchPoint(positionMs = (fraction * 10_000).toLong(), durationMs = 10_000) else null
    val length = remember(item.durationSec, s) { if (item.durationSec > 0) s.formatter.duration(item.durationSec.toLong()) else "" }
    Box(
        modifier
            .width(if (touch) COMPACT_THUMB_TOUCH else COMPACT_THUMB_LARGE)
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(Corner.Small)),
    ) {
        PickArt(LocalTicked.current.takeIf { touch }, Modifier.fillMaxSize(), corner = Corner.Small, small = true) {
            MediaArt(item.copy(onDevice = false), watched, Modifier.fillMaxSize(), compact = true, poster = false, thumb = true, queueBadge = queueBadge)
            DurationBadge(length, Modifier.align(Alignment.BottomEnd).padding(end = 4.dp, bottom = if (watched != null) 8.dp else 4.dp))
        }
    }
}

/** A television list row's own padding: its list bleeds by this, so the pictures stand on the page's margin. */
internal val LIST_ROW_PAD = 12.dp

/**
 * The frame of a row in a list: a small 16:9 [art] at the start, [text] taking the rest of the
 * width and, with [onMore], the More button at the end. No card behind a row on either: on a television the row the remote is on fills and
 * takes the focus edge, the others are the poster and its words on the page's own background.
 */
@Composable
private fun ListRow(
    onClick: () -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    selected: Boolean? = null,
    onMore: (() -> Unit)? = null,
    onMenu: (() -> Unit)? = null,
    art: @Composable (Modifier) -> Unit,
    text: @Composable ColumnScope.() -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val focusedState = interactions.collectIsFocusedAsState()
    val focused by focusedState
    LaunchedEffect(focused) { if (focused) onFocused() }

    val touch = isTouch()
    val row: @Composable () -> Unit = {
        Row(
            (if (touch) Modifier else modifier)
                .fillMaxWidth()
                .then(
                    if (touch) {
                        Modifier
                    } else {
                        Modifier
                            .tvPressScale(interactions)
                            .clip(RoundedCornerShape(Corner.Medium))
                            .background(if (focused) Tone.surfaceHigh else Color.Transparent)
                            .focusEdge(focused, RoundedCornerShape(Corner.Medium))
                            .selectionEdge(selected, RoundedCornerShape(Corner.Medium))
                            .holdOrPress(interactions, onClick, onLongClick)
                    },
                )
                .padding(if (touch) 10.dp else LIST_ROW_PAD),
            horizontalArrangement = Arrangement.spacedBy(if (touch) 14.dp else 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val posterFrame = Modifier
                .width(if (touch) COMPACT_THUMB_TOUCH else COMPACT_THUMB_LARGE)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(Corner.Small))
            if (!touch && onLongClick != null) {
                // The tip is a popup of the poster's box, so the row's own spacing is left as it was (WP-14).
                Box(posterFrame) {
                    art(Modifier.fillMaxSize())
                    com.tmplayer.ui.components.TileOptionsTip(focusedState)
                }
            } else {
                art(posterFrame)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp), content = text)
            if (onMore != null) RowMoreButton(onMore)
        }
    }

    if (touch) {
        // No card: rows of a small poster and its words read as a list on spacing alone, and a
        // card around each one only boxed the text in. A ticked row is tinted and edged instead.
        Box(
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Corner.Medium))
                .then(
                    if (selected == true) {
                        Modifier.background(Tone.accent.copy(alpha = 0.14f))
                    } else {
                        Modifier
                    },
                )
                .longPressable(onClick, onLongClick, onMenu, selected),
        ) {
            row()
        }
    } else {
        row()
    }
}

/**
 * How much room the gesture bar or the navigation buttons take at the bottom of a phone.
 *
 * Read rather than assumed: 0 on a device with hardware keys, about 24 dp under gesture navigation
 * and about 48 dp under three buttons. Without it the last row of a grid sits under the bar.
 */
@Composable
private fun navigationBarPadding(): Dp = with(LocalDensity.current) {
    WindowInsets.navigationBars.getBottom(this).toDp()
}

/**
 * A video's art with what a tile says on it: one corner badge, the quality on a film's poster,
 * where playback stopped, and the selection mark.
 *
 * A file with no picture gets its [com.tmplayer.ui.components.GeneratedCover] rather than a letter.
 */
@Composable
internal fun MediaArt(
    item: MediaItem,
    watched: WatchPoint?,
    modifier: Modifier = Modifier,
    /**
     * A tile a third of a phone wide, where the badges have to come down with it: at the
     * television's figures two of them would cover most of the artwork they annotate.
     */
    compact: Boolean = false,
    /**
     * The tick, or the empty ring inviting one. Over the artwork rather than beside the title,
     * because the picture is the part of a tile a viewer is looking at, and on a television it is
     * the only part big enough for a mark to be read from a sofa.
     */
    selected: Boolean? = null,
    /** On the Watched list, or marked watched: the tick, when no other badge has the corner. */
    finished: Boolean = false,
    /** The caller's own mark for the top end corner; see [MediaCard]. */
    badge: (@Composable () -> Unit)? = null,
    /** A film's 2:3 poster: see [PosterArt]. */
    poster: Boolean = false,
    /**
     * A list row's small thumbnail, beside a title and a facts line that already say the name and
     * the quality: no quality badge and no name drawn on a generated cover, either of which would
     * fill most of a picture this size.
     */
    thumb: Boolean = false,
    /** False where the row beside the picture already says what the queue is doing. */
    queueBadge: Boolean = true,
) {
    val s = LocalStrings.current
    val named = rememberCover(item)
    // Every tile and row writes its name beside or under the art, and a name on the cover as well
    // would be the same words twice a few dp apart, cut short in both places.
    val cover = named
    val inset = if (compact) 4.dp else TileBadgeInset
    // Whether the answer is still on its way too: a television holds the thumbnail back for it.
    val meta = com.tmplayer.ui.online.rememberMetaState(item, showOnly = true)
    // The picture the viewer chose for this video ("Fix this video"), over any online poster.
    val own = com.tmplayer.ui.browse.rememberOwnPosterUrl(item)
    val landscape = poster && !thumb && com.tmplayer.ui.components.LocalLandscapeCards.current
    // On a touch screen a selection shrinks the picture and marks its corner ([PickArt]).
    val touch = isTouch()
    val picked = if (touch) selected ?: LocalTicked.current else null
    PickArt(picked, modifier, corner = if (thumb) Corner.Small else Corner.Medium, small = thumb) {
        // An 18+ video stays a blurred minithumbnail until revealed (LG7): the picture below is not even composed.
        com.tmplayer.ui.components.SensitiveShield(item) {
            if (landscape) {
                com.tmplayer.ui.components.LandscapeArt(meta.value, own, item.miniThumbnail, item.thumbnailFileId, cover, Modifier.fillMaxSize(), compact, item.thumbnailKey)
            } else if (poster) {
                PosterArt(
                    item.miniThumbnail,
                    item.thumbnailFileId,
                    cover,
                    own ?: meta.value?.posterUrl,
                    Modifier.fillMaxSize(),
                    compactCover = compact,
                    showCoverTitle = false,
                    posterPending = meta.pending && own == null,
                    thumbnailKey = item.thumbnailKey,
                )
            } else {
                // On Home, the show's or the film's own picture over the frame once a match arrives.
                com.tmplayer.ui.online.OnlineArt(item, Modifier.fillMaxSize()) {
                    MediaPreview(
                        miniThumbnail = item.miniThumbnail,
                        thumbnailFileId = item.thumbnailFileId,
                        fallbackLabel = item.title,
                        modifier = Modifier.fillMaxSize(),
                        cover = cover,
                        showCoverTitle = false,
                        thumbnailKey = item.thumbnailKey,
                    )
                }
            }
        }

        if (landscape) {
            val covered = com.tmplayer.ui.components.SensitiveGate.hidden(item)
            com.tmplayer.ui.components.LandscapeMark(remember(item) { SeriesShelf.posterTitle(item) }, meta.value.takeUnless { covered }, Modifier.fillMaxSize())
        }

        // What the download queue is doing with this video, if anything. Read through
        // [derivedStateOf] so a grid of forty tiles does not all recompose once a second because
        // one of them is counting bytes: only the tile whose own entry changed is invalidated.
        // The screen's one collector where it has one ([com.tmplayer.ui.components.LocalTileShared]).
        val queue = com.tmplayer.ui.components.rememberDownloadQueue()
        val coming by remember(item.fileId) {
            androidx.compose.runtime.derivedStateOf { queue.value[item.fileId] }
        }
        // One badge in the corner at most, the most pressing first: a video being fetched, then
        // where its copy is, then whether it has been watched. Two in one corner would overlap,
        // and a badge in every corner turns the picture into a form.
        val corner = Modifier.align(Alignment.TopStart).padding(inset)
        val waiting = coming.takeIf { queueBadge }
        when {
            // The selection's mark has this corner.
            picked != null -> {}
            waiting != null -> TileBadge(
                when (waiting.stage) {
                    OfflineDownloads.Stage.Running ->
                        waiting.fraction?.let { s.formatter.percent(it.toDouble()) } ?: s.gridStageDownloading
                    OfflineDownloads.Stage.Queued -> s.gridStageQueued
                    OfflineDownloads.Stage.Paused -> s.gridStagePausedLong
                    OfflineDownloads.Stage.Offline, OfflineDownloads.Stage.Yielding -> s.gridStageWaiting
                    OfflineDownloads.Stage.NoWifi -> s.gridStageNoWifi
                    OfflineDownloads.Stage.Moving -> s.gridStageMoving
                    OfflineDownloads.Stage.Failed -> s.gridStageFailed
                },
                corner,
                fill = if (waiting.stage == OfflineDownloads.Stage.Failed) Tone.danger.copy(alpha = 0.92f) else TileBadgeFill,
            )
            // Two words for two kinds of copy: one the viewer kept, and one playing left behind
            // that the next play may take.
            item.onDevice -> TileBadge(
                if (item.locality == MediaItem.Locality.Downloaded) s.gridBadgeDownloaded else s.gridBadgeCached,
                corner,
            )
            finished -> WatchedBadge(corner)
        }
        // The top end corner: the caller's own mark, else on a poster the resolution (720p and up,
        // from the stated size, else the name: FormatFacts.tileTag), which a film's card shows
        // where a video's carries it in its line of facts.
        val quality = remember(item.width, item.height, item.fileName, item.title) { com.tmplayer.data.FormatFacts.tileTag(item) }
        // A video cut into parts says how many, a lone ZIP or RAR its kind (Archives.badge): the same
        // words as the archive rows, the desktop and the web. A poster leaves a whole
        // video's part count out and wears its quality (Archives.tileBadge).
        val posterCard = poster && !thumb
        val partMark = remember(item.fileName, item.pieces, item.parts, posterCard) { com.tmplayer.data.Archives.tileBadge(item, posterCard) }
        when {
            badge != null -> Box(Modifier.align(Alignment.TopEnd).padding(inset)) { badge() }
            partMark != null -> TileBadge(partMark, Modifier.align(Alignment.TopEnd).padding(inset))
            // Only on its own: two chips across a narrow poster would meet in the middle.
            poster && !thumb && quality != null && waiting == null && !item.onDevice && !finished -> com.tmplayer.ui.components.FormatBadge(quality, Modifier.align(Alignment.TopEnd).padding(inset), onArt = true)
        }

        // Where playback stopped, as a line laid on the foot of the picture. Only with a saved
        // place: a finished video says so with its tick, and a full line would say it twice.
        val fraction = watched?.takeIf { it.positionMs > 0 }?.fraction ?: 0f
        if (fraction > 0f) {
            ProgressLine(fraction, Modifier.align(Alignment.BottomCenter), inset = if (compact) 6.dp else ProgressLineInset)
        }
        // The bottom end corner: the title's one score, only when it is already on the device.
        if (!thumb) {
            com.tmplayer.ui.online.CardScore(
                meta.value,
                Modifier.align(Alignment.BottomEnd).padding(end = inset, bottom = inset + if (fraction > 0f) 6.dp else 0.dp),
                compact = compact,
            )
        }
        // A television marks over the middle, read from the sofa.
        if (selected != null && !touch) {
            val ring = if (compact) 30.dp else 44.dp
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        if (selected) {
                            Tone.accent.copy(alpha = 0.34f)
                        } else {
                            Color.Black.copy(alpha = 0.28f)
                        },
                    ),
            )
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(ring)
                    .clip(CircleShape)
                    .background(if (selected) Tone.accent else Color.Black.copy(alpha = 0.55f))
                    .border(2.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    M3Icon(
                        TmIcons.Check,
                        contentDescription = s.gridSelected,
                        tint = Tone.onAccent,
                        modifier = Modifier.size(ring * 0.6f),
                    )
                }
            }
        }
    }
}

/**
 * The name a tile goes by: see [SeriesShelf.tileTitle]. The release name with its tags stays in
 * the detail panel, the list arrangement and the TV's name strip, which are for reading it whole.
 */
@Composable
private fun tileTitle(item: MediaItem): String {
    // A rename redraws the tile it names, and only that tile.
    val renamed = com.tmplayer.ui.components.rememberCorrection(item.id)?.title
    return remember(item, renamed) { SeriesShelf.tileTitle(item) }
}

/**
 * Click, and on a phone long press, on whatever this is applied to.
 *
 * [combinedClickable] rather than `Card(onClick =)` because a card's own click has nowhere to hang
 * a long press. Where there is no long press to hang, this is a plain clickable and the ripple is
 * the same one either way.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.longPressable(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    onMenu: (() -> Unit)? = null,
    selected: Boolean? = null,
): Modifier = pickPress(null, LocalIndication.current, onClick, onLongClick, onMenu, selected)

/**
 * The remote's equivalent: OK opens the video, holding OK opens its menu.
 *
 * A television has no second button, so a hold is the only way to reach the menu that a phone
 * opens with a long press, and that menu is the way into picking several videos at once.
 */
@Composable
internal fun Modifier.holdOrPress(
    interactions: MutableInteractionSource,
    onClick: () -> Unit,
    onHold: (() -> Unit)?,
): Modifier =
    // On a television one modifier with or without a hold: see [holdable].
    // no-press: the shared wrapper
    if (onHold == null && isTouch()) pressable(interactions, onClick)
    // no-press: the shared wrapper
    else holdable(interactions, onClick, onHold)

/**
 * The band that says a card has been ticked.
 *
 * Drawn on top of the focus border rather than instead of it, and thicker than it: on a television
 * these two answer different questions at the same time, one being "where is the remote" and the
 * other "what will be downloaded", and a selection read across a room has to survive the remote
 * standing somewhere else entirely.
 */
@Composable
private fun Modifier.selectionEdge(selected: Boolean?, shape: Shape): Modifier =
    if (selected != true) this else border(SELECTED_EDGE, Tone.accent, shape)

/**
 * Running time, file size or the number of copies, the quality the name states, and where playback
 * stopped, on the one line under a tile and in a list row. [ink] is the tile's: muted at rest and
 * the full text colour under focus.
 */
@Composable
private fun MetaLine(
    item: MediaItem,
    watched: WatchPoint?,
    ink: androidx.compose.ui.graphics.ColorProducer,
    finished: Boolean = false,
    /** A film's poster: the year first, and no quality, which the poster wears on its art. */
    poster: Boolean = false,
) {
    val s = LocalStrings.current
    // Worked out once per change of what it says, not on every composition of the tile.
    // A landscape card is wide at any cover size, and its caption is all it has under it: a year
    // alone there read as the card's name.
    val tiny = tinyCovers() && !(poster && com.tmplayer.ui.components.LocalLandscapeCards.current)
    val facts = remember(item, watched, finished, poster, s, tiny) {
        val copies = com.tmplayer.data.VideoCopies.versionCount(item)
        val year = if (poster) item.titleYear ?: item.parsedName.year else null
        val duration = s.formatter.duration(item.durationSec.toLong())
        // A tile standing for several copies says how many rather than one copy's size.
        val size = if (copies > 1) s.detailVersions(copies) else com.tmplayer.data.SplitPieces.sizeFact(item, s.formatter.size(item.sizeBytes))
        val resume = watched
            ?.takeIf { it.positionMs > 0 }
            ?.let { s.gridStoppedAt(s.formatter.clock(it.positionMs)) }
            ?: s.commonWatched.takeIf { finished }
        if (poster && tiny) return@remember listOfNotNull(tinyPosterFact(copies, size, year?.toString()))
        listOfNotNull(
            year?.toString(),
            // A poster is narrow: the year and the size or the copies say most, and the detail the rest.
            duration.ifEmpty { null }?.takeIf { !poster },
            size.ifEmpty { null },
            // On a video's card the quality is here rather than a second badge on the picture.
            com.tmplayer.data.QualityRead.of(item)?.takeIf { !poster },
            resume,
        )
    }
    // Drawn with the middle dot, read with commas: a screen reader says "middle dot" for the mark.
    val text = remember(facts) { facts.joinToString(DOT_SEPARATOR) }
    val spoken = remember(facts) { facts.joinToString(", ") }
    val style = if (isTouch()) {
        if (poster) M3MaterialTheme.typography.labelSmall else M3MaterialTheme.typography.labelMedium
    } else {
        if (poster) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium
    }
    val shorter = remember(facts) {
        shorterFacts(
            text,
            listOfNotNull(
                com.tmplayer.data.QualityRead.of(item),
                s.formatter.size(item.sizeBytes),
                s.formatter.duration(item.durationSec.toLong()),
                (item.titleYear ?: item.parsedName.year)?.toString(),
            ),
        )
    }
    TileCaption(text, style, ink, description = spoken, shorter = shorter)
}

/**
 * What a line of facts says where it does not fit: [line] with the facts in [leastFirst] dropped
 * whole, one more each time, so no number is ever cut. At least one fact stays.
 */
internal fun shorterFacts(line: String, leastFirst: List<String>): List<String> {
    var facts = line.split('\u00b7').map { it.trim() }.filter { it.isNotEmpty() }
    return leastFirst.mapNotNull { drop ->
        if (facts.size < 2 || drop !in facts) return@mapNotNull null
        facts = facts - drop
        facts.joinToString("  \u00b7  ")
    }
}

/** The television's Compact cover size: a poster about 100 dp wide, where a caption and a badge have to give way. */
@Composable
internal fun tinyCovers(): Boolean = !isTouch() && com.tmplayer.ui.theme.LocalCoverSize.current == com.tmplayer.data.CoverSize.Compact

/**
 * The one fact a Compact television poster's caption has room for (about 100 dp: "2001 · 467 MB"
 * came out "2001 · 467 ...", "2005 · 8 versions" "8 ver...", Mi TV 2026-12-06): "8 versions" for a
 * tile standing for several copies ([size] is that text then), else the year, else the size.
 */
internal fun tinyPosterFact(copies: Int, size: String, year: String?): String? =
    if (copies > 1) size.ifEmpty { null } else year ?: size.ifEmpty { null }

/** No overscan to clear on a phone, so the margin is only what keeps art off the bezel. */
internal val TOUCH_EDGE = 16.dp


/**
 * How much of a list row the art takes on a phone, where a width in dp cannot work: the same row
 * is 360dp upright and twice that on its side. Two fifths leaves a thumbnail big enough to
 * recognise and a title wide enough to read at both.
 */
private const val TOUCH_ART_SHARE = 0.4f

/** The chat's picture in the app bar, at Material's own app-bar avatar size. */
private val BAR_AVATAR = 40.dp

/** The recent searches over the open search field: one row of chips. */
private val RECENT_ROW = 48.dp

/** The longest chat listing whose cards move to a new order rather than being redrawn in it. */
private const val ANIMATED_ITEMS_MAX = 300

/** How long a finger takes to press a tile's art down to [Motion.PressScale]. */
private const val PRESS_MS = 100

/**
 * Thicker than the focus border it is drawn over, so the two never read as the same mark.
 *
 * Kept thin: a heavier edge on every ticked tile turns the grid into a wall of accent and eats
 * enough of each thumbnail to change what the picture shows. This still reads as deliberate
 * against the two dp focus ring, and the tick in the corner is what says "selected" anyway.
 */
private val SELECTED_EDGE = 2.5.dp

/** Half the panel, so the strip never reaches back across the listing it belongs to. */

/** How long a pull to refresh keeps its spinner before it accepts that nothing is coming back. */
private const val REFRESH_TIMEOUT_MS = 20_000L

/** How long a gap in focus has to last before the name strip counts it as having left. */
private const val FOCUS_SETTLE_MS = 150L

/** Frames the remote is asked onto a tile for before Keep looking gives up on it. */
private const val LANDING_FRAMES = 12

private val ARROW_KEYS = setOf(
    androidx.compose.ui.input.key.Key.DirectionUp,
    androidx.compose.ui.input.key.Key.DirectionDown,
    androidx.compose.ui.input.key.Key.DirectionLeft,
    androidx.compose.ui.input.key.Key.DirectionRight,
)

/** The longest the remote is kept for a Keep looking that read nothing back. */
private const val KEEP_LOOKING_WAIT_MS = 30_000L

/**
 * The remote's place across a Keep looking press (TV): the button it stood on is rebuilt while the
 * pages are read, so the grid holds the remote on the tile it last stood on ([holder]) and, once the
 * reading ended, moves it to the first video it added ([landingKey]), unless the viewer moved it
 * meanwhile ([viewerMoved]). [landKey] is the tile that carries the grid's landing requester.
 */
internal class KeepLookingFocus {
    /** The videos the grid held when the button was pressed, or -1 while none is waiting. */
    var from by mutableIntStateOf(-1)
        private set
    var holder by mutableStateOf<String?>(null)
        private set

    /** The tiles listed when the button was pressed: the first one after them is the first new video. */
    var before: Set<String> = emptySet()
        private set

    /** The remote has been put on [holder] (it had gone from the grid). */
    var holding by mutableStateOf(false)
        private set
    var landKey by mutableStateOf<String?>(null)

    /** An arrow pressed after Keep looking: the viewer took the remote, and it is left where they put it. */
    var viewerMoved = false

    val pending: Boolean get() = from >= 0

    fun pressed(loaded: Int, standingOn: String?, listed: Collection<String> = emptyList()) {
        from = loaded
        holder = standingOn
        before = listed.toHashSet()
        holding = false
        landKey = null
        viewerMoved = false
    }

    /** The remote was put back on [key] while the pages are read. */
    fun held(key: String?) {
        holder = key
        holding = true
    }

    fun done() {
        from = -1
        holder = null
        before = emptySet()
        holding = false
        landKey = null
        viewerMoved = false
    }

    companion object {
        /**
         * The tile to put the remote on when the reading ended: the first video after the last one
         * listed [before] the press (or, with none given, the one at [from]), unless the viewer moved
         * the remote meanwhile ([viewerMoved]). Null leaves the remote alone: the viewer moved it,
         * no press is waiting, or nothing new came (new episodes folded into a show listed before).
         */
        fun landingKey(shelf: List<String>, from: Int, viewerMoved: Boolean, before: Set<String> = emptySet()): String? {
            if (viewerMoved || from < 0) return null
            if (before.isEmpty()) return shelf.getOrNull(from)
            val lastOld = shelf.indexOfLast { it in before }
            return shelf.asSequence().drop(lastOld + 1).firstOrNull { it !in before }
                ?: shelf.firstOrNull { it !in before }
        }
    }
}

/** The grid's listing once arranged: the entries in order, the caption lines to skip, and which are posters. */
internal data class Shelved(
    val shelf: List<ShelfEntry>,
    val repeatedCaptions: Set<String>,
    val posterKeys: Set<String>,
    /** How many entries there were before the filter, for "Showing Unwatched: 3 of 40". */
    val total: Int = shelf.size,
    /** Of [total], screened out by Show or by what a video is ([com.tmplayer.data.VideoFaceting]). */
    val hidden: Int = total - shelf.size,
    /** Of [shelf], listed although their length or picture size is not known. */
    val unknown: Int = 0,
    /** The languages the loaded names state, for the Language group ([com.tmplayer.data.VideoFaceting.languagesIn]). */
    val languages: List<String> = emptyList(),
    /** The years they state, for the Year group ([com.tmplayer.data.VideoFaceting.yearsIn]). */
    val years: List<Int> = emptyList(),
)

/**
 * What a grid's shelf is made from: it is laid out again when one of these changes. Of the saved
 * positions and the watched list [arrangeShelf] reads only which videos are in them, so a position
 * that moved on does not rebuild a chat of thousands.
 */
internal fun shelfInputs(
    items: List<MediaItem>,
    watchProgress: Map<String, WatchPoint>,
    grouping: Boolean,
    order: com.tmplayer.data.VideoSort,
    corrections: Map<String, com.tmplayer.data.VideoCorrection>,
    watched: Map<String, *>,
    filter: com.tmplayer.data.VideoFilter,
    facets: com.tmplayer.data.VideoFacets,
    played: Map<String, Long>,
    stamp: Any?,
    genres: Any? = null,
    wholeParts: Set<String> = emptySet(),
): List<Any?> = listOf(items, watchProgress.keys, grouping, order, corrections, watched.keys, filter, facets, played, stamp, genres, wholeParts)

/**
 * What a chat's listing draws, in the chat's own order: shows folded into one entry each while
 * [grouping], and copies of one film folded into one (led by the copy the viewer started). Films,
 * shows and other videos are not split apart, and in the grid every card is a portrait poster
 * ([SeriesShelf.posterKeys]). Shared with the promo fixture, so its shots are of
 * this arrangement and not a copy of it.
 */
internal fun arrangeShelf(
    items: List<MediaItem>,
    watchProgress: Map<String, WatchPoint>,
    grouping: Boolean,
    /** The chat's order (see [com.tmplayer.data.VideoSorting]); the chat's own by default. */
    sort: com.tmplayer.data.VideoSort = com.tmplayer.data.VideoSort.Newest,
    /** The Watched list's keys, keyed like [watchProgress], for "Unwatched first". */
    watchedKeys: Set<String> = emptySet(),
    corrections: Map<String, com.tmplayer.data.VideoCorrection> = com.tmplayer.data.VideoCorrections.current,
    /** Which entries are listed (see [com.tmplayer.data.VideoFiltering]); every one by default. */
    filter: com.tmplayer.data.VideoFilter = com.tmplayer.data.VideoFilter.All,
    /** The filters by what a video is (U6, [com.tmplayer.data.VideoFaceting]); none by default. */
    facets: com.tmplayer.data.VideoFacets = com.tmplayer.data.VideoFacets.NONE,
    /** The chat's genre bits ([com.tmplayer.ui.browse.ChatGenres]), for the Genre filter. */
    genres: Map<String, Long> = emptyMap(),
    /** Now, in seconds, for the Added filter. */
    nowSec: Long = System.currentTimeMillis() / 1000,
    /** When each video was last watched, keyed like [watchProgress], for Last played. */
    touchTimes: Map<String, Long> = emptyMap(),
    /** Debug builds only: the "No poster only" screen ([com.tmplayer.ui.browse.DebugGridTools.screener]), after the filters. */
    extraScreen: ((List<ShelfEntry>) -> List<ShelfEntry>)? = null,
    /** A folder's page: one title once across its chats ([com.tmplayer.data.FolderFeed.shelf]). */
    acrossChats: Boolean = false,
): Shelved {
    val progressOf: (MediaItem) -> com.tmplayer.data.VideoSorting.Progress = { item ->
        val key = SettingsStore.progressKey(item.chatId, item.messageId)
        when {
            key in watchedKeys -> com.tmplayer.data.VideoSorting.Progress.Watched
            key in watchProgress -> com.tmplayer.data.VideoSorting.Progress.InProgress
            else -> com.tmplayer.data.VideoSorting.Progress.Untouched
        }
    }
    val arranged = if (acrossChats) {
        com.tmplayer.data.FolderFeed.shelf(items, grouping, corrections)
    } else if (grouping) {
        SeriesShelf.arrange(items, corrections)
    } else {
        SeriesShelf.foldFilmCopies(items, corrections).map { ShelfEntry.File(it) }
    }
    val led = com.tmplayer.data.VideoSorting.sort(
        arranged.map { entry ->
            val film = (entry as? ShelfEntry.File)?.item?.takeIf { it.versions.size > 1 } ?: return@map entry
            val started = film.versions.firstOrNull { SettingsStore.progressKey(it.chatId, it.messageId) in watchProgress }
            if (started == null) entry else ShelfEntry.File(started.asVersion(film))
        },
        sort,
        progress = progressOf,
        lastPlayed = { touchTimes[SettingsStore.progressKey(it.chatId, it.messageId)] },
    )
    val faceted = com.tmplayer.data.VideoFaceting.screen(com.tmplayer.data.VideoFiltering.filter(led, filter, progressOf), facets, nowSec, genres)
    val shown = extraScreen?.invoke(faceted.shown) ?: faceted.shown
    val posters = SeriesShelf.posterKeys(shown)
    val languages = if (grouping) com.tmplayer.data.VideoFaceting.languagesIn(led, keep = facets.language) else emptyList()
    val years = if (grouping) com.tmplayer.data.VideoFaceting.yearsIn(led, keep = facets.year) else emptyList()
    return Shelved(shown, MediaMapper.repeatedCaptionLines(items), posters, total = led.size, unknown = faceted.unknown, languages = languages, years = years)
}

/** The lines above the listing as one item, stacked: a lazy grid draws an item's siblings on top of each other (issue 70). */
internal fun LazyGridScope.listingHeader(lines: @Composable () -> Unit) =
    item(key = "course", span = { GridItemSpan(maxLineSpan) }) { Column(Modifier.fillMaxWidth()) { lines() } }

/**
 * A chat's grid of [feed]: posters spanning [columns] / [posterColumns], wide cards and the rest
 * [columns] / [wideColumns], a sponsored message the whole row. [card] draws each entry; the promo
 * fixture calls this with the same cards, so its shots are of the real grid.
 */
internal fun LazyGridScope.shelfGrid(
    feed: List<MediaFeedEntry<ShelfEntry>>,
    posterKeys: Set<String>,
    columns: Int,
    posterColumns: Int,
    wideColumns: Int,
    /** Moves cards to their new places and fades new ones in ([animateItem]): a phone's, after a sort or a search. */
    animate: Boolean = false,
    card: @Composable (MediaFeedEntry<ShelfEntry>) -> Unit,
) {
    gridItems(
        items = feed,
        key = {
            when (it) {
                is MediaFeedEntry.Media -> it.item.key
                is MediaFeedEntry.Sponsored -> "sponsor-${it.item.messageId}"
            }
        },
        contentType = { feedContentType(it, posterKeys) },
        span = {
            when {
                it is MediaFeedEntry.Sponsored -> GridItemSpan(maxLineSpan)
                (it as MediaFeedEntry.Media).item.key in posterKeys -> GridItemSpan(columns / posterColumns)
                else -> GridItemSpan(columns / wideColumns)
            }
        },
    ) { entry ->
        if (animate) {
            Box(Modifier.animateItem(), propagateMinConstraints = true) { card(entry) }
        } else {
            card(entry)
        }
    }
}

/**
 * The filter in force over a chat's listing, on the phone and the TV: "Showing Unwatched: 3 of 40"
 * with Clear filter. When the filter hides everything loaded so far, it says that in its place
 * ("Unwatched hides all 40 videos loaded so far."), so an empty grid is never taken for an empty
 * chat; the pages go on loading under it, and each one is screened as it comes.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun FilterNote(
    hidden: Int,
    paused: Boolean,
    onShowThem: () -> Unit,
    onFilterAgain: () -> Unit,
    onClear: () -> Unit,
    /** Set once the grid has paged by itself as far as it may ([com.tmplayer.data.VideoFaceting.AUTO_PAGES]). */
    onKeepLooking: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    androidx.compose.foundation.layout.FlowRow(
        modifier.padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val line = if (paused) s.gridFilterPaused else s.gridFilterHidden(hidden)
        Text(line, style = MaterialTheme.typography.bodyMedium, color = Tone.muted, modifier = Modifier.align(Alignment.CenterVertically))
        if (paused) {
            com.tmplayer.ui.components.TmSecondaryButton(onClick = onFilterAgain) { Text(s.gridFilterAgain) }
        } else {
            if (hidden > 0) com.tmplayer.ui.components.TmSecondaryButton(onClick = onShowThem) { Text(s.gridFilterShowThem) }
            onKeepLooking?.let { com.tmplayer.ui.components.TmSecondaryButton(onClick = it) { Text(s.commonKeepLooking) } }
        }
        com.tmplayer.ui.components.TmSecondaryButton(onClick = onClear) { Text(s.gridFilterClear) }
    }
}

/**
 * Every video loaded so far hidden by the filters: the empty pages' picture and words with Clear
 * filters ([com.tmplayer.ui.components.StateAction.ClearFilters]), the remote on the button, and
 * Keep looking once the grid has paged by itself as far as it may: under it on a phone, beside it on a television.
 */
@Composable
internal fun FilterHidesAll(message: String, onClear: () -> Unit, onKeepLooking: (() -> Unit)?, takeFocus: Boolean) {
    val action = com.tmplayer.ui.components.StateAction.ClearFilters
    // A television has no height for a third line: under Clear filters, Keep looking stood past the foot of the screen.
    val beside = !com.tmplayer.ui.components.isTouch()
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp)) {
        com.tmplayer.ui.components.BigEmpty(
            message,
            icon = com.tmplayer.ui.components.UiState.Empty(message, action).picture,
            actionLabel = action.label,
            onAction = onClear,
            takeFocus = takeFocus,
            secondLabel = com.tmplayer.ui.components.StateAction.KeepLooking.label.takeIf { beside },
            onSecondAction = onKeepLooking.takeIf { beside },
        )
        onKeepLooking?.takeUnless { beside }?.let {
            androidx.compose.material3.TextButton(onClick = it) { Text(com.tmplayer.ui.components.StateAction.KeepLooking.label) }
        }
    }
}

/** What a feed's cell is drawn as, so the lazy layout reuses a poster for a poster, a show for a show. */
private fun feedContentType(entry: MediaFeedEntry<ShelfEntry>, posterKeys: Set<String>): Int = when (entry) {
    is MediaFeedEntry.Sponsored -> 0
    is MediaFeedEntry.Media -> when {
        entry.item is ShelfEntry.Show -> 1
        entry.item.key in posterKeys -> 2
        else -> 3
    }
}

/**
 * Keys the shell hands to the chat grid that is open (WP-39): the activity sees the key, the grid
 * owns the selection. Null while no grid is on screen, so the key does nothing elsewhere.
 */
internal object GridKeys {
    @Volatile
    var selectAll: (() -> Boolean)? = null

    /** Ticks every loaded video of the open grid; false when no grid is open or it has none. */
    fun askSelectAll(): Boolean = selectAll?.invoke() == true
}
