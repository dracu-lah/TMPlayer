package com.tmplayer.ui.browse

import kotlinx.coroutines.launch
import com.tmplayer.ui.components.StepList
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tmplayer.data.ListCard
import com.tmplayer.data.ListsStore
import com.tmplayer.data.MediaItem
import com.tmplayer.data.VisibleList
import com.tmplayer.data.WatchLaterRecord
import com.tmplayer.ui.components.FloatingBackButton
import com.tmplayer.ui.components.dropStaleArrowRepeats
import com.tmplayer.ui.components.pageKeys
import com.tmplayer.ui.components.pageTile
import com.tmplayer.ui.components.MenuAction
import com.tmplayer.ui.components.TopMessageHost
import com.tmplayer.ui.components.TvMenu
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.Tv

/**
 * Asks the browse screen to open "Your lists" (M10), from the account menu, which stands on every
 * page. Where the browse screen is showing, the lists' page opens over the tab already there, so Back
 * lands where the viewer was; from a page without it, History is gone to first.
 */
object ListsPageRequest {
    private val asked = kotlinx.coroutines.flow.MutableStateFlow(false)
    val pending: kotlinx.coroutines.flow.StateFlow<Boolean> get() = asked

    /** The browse screens composed now. */
    internal var hosts = 0

    /** [goToBrowse] is taken only when no browse screen is there to open the page. */
    fun open(goToBrowse: () -> Unit) {
        asked.value = true
        if (hosts == 0) goToBrowse()
    }

    fun taken() {
        asked.value = false
    }
}

/**
 * The viewer's lists (HX43) on a phone and a television: a page in a window of its own, as a show's
 * page is, so Back closes it and what opens from it (a show's page, a video's page, the player)
 * comes up over it and Back lands here again.
 *
 * Its cards are the grid's own [MediaCard]s; a tile asks for its picture ([onArtWanted]) only once
 * it is drawn, so a list of 5,000 asks Telegram for a screen's worth. The hold (a long press, a
 * held OK) opens the card's menu: Play or Details, and Remove from list, which takes every line
 * the card stands for.
 */
@Composable
internal fun ListPage(
    initial: String?,
    lists: List<VisibleList>?,
    store: ListsStore,
    art: Map<String, MediaItem>,
    onArtWanted: (WatchLaterRecord) -> Unit,
    onOpen: (WatchLaterRecord) -> Unit,
    onDetails: (WatchLaterRecord) -> Unit,
    onMessage: (String) -> Unit,
    onDismiss: () -> Unit,
    /** Play all and Shuffle for the shown list (WP-32): the host arms the run and plays the first video. */
    onPlay: ((VisibleList, Boolean) -> Unit)? = null,
    /** Where each video stands, for its held menu. */
    watch: SeriesWatch = SeriesWatch(point = { null }, finished = { false }),
    onSetWatched: (MediaItem, String, Boolean) -> Unit = { _, _, _ -> },
    /** Plays a saved video at once, from its held menu. */
    onPlayVideo: (WatchLaterRecord) -> Unit = onOpen,
    /** The host's own download, where it has one (the demo). */
    onStartDownload: ((MediaItem, String) -> Unit)? = null,
) {
    val touch = isTouch()
    val s = LocalStrings.current
    var selected by rememberSaveable { mutableStateOf(initial?.ifEmpty { null }) }
    var menu by remember { mutableStateOf<Pair<VisibleList, ListCard>?>(null) }
    // A hold on a phone ticks; the bar's dots open the menu (UX-A).
    val picks = remember(selected) { VideoPicks() }
    var onScreen by remember { mutableStateOf<Pair<VisibleList, List<ListCard>>?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val actions = rememberListPageActions(store, onMessage)
    val undoToast = com.tmplayer.ui.components.rememberActionToast()
    val sides = if (touch) PaddingValues(horizontal = 16.dp) else PaddingValues(horizontal = Tv.SafeH)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        com.tmplayer.PerfPage("lists")
        Box(Modifier.fillMaxSize().background(Tone.background).dropStaleArrowRepeats().testTag(LIST_PAGE_TAG)) {
            ListPageScaffold(
                lists = lists,
                selectedId = selected,
                onSelect = { selected = it },
                store = store,
                onMessage = onMessage,
                sides = sides,
                onPlay = onPlay,
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
                    .padding(top = if (touch) 64.dp else Tv.SafeV),
            ) { list, cards, _ ->
                val listState = androidx.compose.foundation.lazy.rememberLazyListState()
                androidx.compose.runtime.SideEffect { onScreen = list to cards }
                // The rows a Page or Channel key can land on (WP-12), by their lazy item key.
                val pageTiles = com.tmplayer.ui.components.rememberPageTiles()
                // Space-saving rows (a small 16:9 picture, two lines of name, one of facts, More): a long list reads at a glance.
                StepList(listState) {
                    androidx.compose.foundation.lazy.LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(
                            // On a television the row's ground bleeds, its picture on the page's margin.
                            start = sides.calculateLeftPadding(androidx.compose.ui.unit.LayoutDirection.Ltr) - if (touch) 0.dp else LIST_ROW_PAD,
                            end = sides.calculateRightPadding(androidx.compose.ui.unit.LayoutDirection.Ltr) - if (touch) 0.dp else LIST_ROW_PAD,
                            bottom = if (touch) 24.dp else Tv.SafeV,
                        ),
                        verticalArrangement = Arrangement.spacedBy(if (touch) 2.dp else 4.dp),
                        modifier = Modifier.fillMaxWidth().weight(1f).dropStaleArrowRepeats().pageKeys(listState, pageTiles).testTag(LIST_GRID_TAG),
                    ) {
                        items(cards, key = { it.key }) { card ->
                            val tile = card.tile
                            LaunchedEffect(tile.key) { onArtWanted(tile) }
                            val item = art[tile.key] ?: remember(tile) { tile.toMediaItem() }
                            val ticked = if (picks.on && !tile.isShow) card.key in picks.picked else null
                            TickedCard(ticked, row = true) { VideoListRow(
                                item = item,
                                // A show is named as the show, its episode's picture on it.
                                title = tile.title.takeIf { tile.isShow } ?: rememberVideoName(item),
                                detail = "",
                                chatTitle = tile.chatTitle,
                                fraction = 0f,
                                finished = false,
                                onClick = { if (picks.on && !tile.isShow) picks.toggle(card.key, Picked(item, tile.chatTitle)) else onOpen(tile) },
                                onHold = { if (touch && !tile.isShow) picks.toggle(card.key, Picked(item, tile.chatTitle)) else menu = list to card },
                                modifier = Modifier.pageTile(pageTiles, card.key),
                                // A remote holds OK for the menu; a button beside every row grew past the safe area.
                                onMore = if (picks.on || !touch) null else ({ menu = list to card }),
                            ) }
                        }
                    }
                }
            }
            if (touch) FloatingBackButton(icon = TmIcons.ArrowBack, label = s.commonBack, onClick = onDismiss)
            val shown = onScreen
            if (picks.on && shown != null) {
                Box(Modifier.align(androidx.compose.ui.Alignment.BottomCenter)) {
                    VideoPickBar(
                        picks = picks,
                        all = shown.second.filterNot { it.isShow }
                            .associate { it.key to Picked(art[it.tile.key] ?: it.tile.toMediaItem(), it.tile.chatTitle) },
                        onMore = { menu = shown.second.firstOrNull { it.key in picks.picked }?.let { shown.first to it } },
                        onMessage = onMessage,
                    )
                }
            }
            // This page is a window of its own: its messages (Undo after a remove) are drawn in it.
            TopMessageHost()
        }
    }
    menu?.let { (list, card) ->
        val tile = card.tile
        val remove = MenuAction(s.listsRemove, TmIcons.Close, destructive = true) {
            picks.clear()
            actions.remove(list, tile.title, card.records.mapTo(HashSet()) { it.id }, undoToast)
        }
        if (tile.isShow) {
            TvMenu(
                title = tile.title,
                subtitle = list.info.name,
                onDismiss = { menu = null },
                actions = listOf(
                    MenuAction(s.detailOpenDetails, TmIcons.Info) { menu = null; onOpen(tile) },
                    remove.copy(onSelect = { menu = null; remove.onSelect() }),
                ),
            )
        } else {
            // The video's own menu, as everywhere (UX-B), with the list's Remove.
            val item = art[tile.key] ?: tile.toMediaItem()
            MediaDetailOpened(
                item = item,
                chatTitle = tile.chatTitle,
                watched = watch.point(item),
                finished = watch.finished(item),
                onPlay = { onPlayVideo(tile) },
                onSetWatched = { onSetWatched(item, tile.chatTitle, it) },
                onDownload = {
                    if (onStartDownload != null) {
                        onStartDownload(item, tile.chatTitle)
                    } else {
                        scope.launch {
                            queueDownloads(context, com.tmplayer.data.SettingsStore(context), listOf(item), byPress = true) { tile.chatTitle }?.let(onMessage)
                        }
                    }
                },
                onDismiss = { menu = null },
                asMenu = true,
                onOpenDetails = { onDetails(tile) },
                pageLines = PageLines(remove),
            )
        }
    }
}

const val LIST_PAGE_TAG = "list-page"
const val LIST_GRID_TAG = "list-grid"
