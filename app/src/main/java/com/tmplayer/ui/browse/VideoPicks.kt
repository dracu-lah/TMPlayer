package com.tmplayer.ui.browse

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tmplayer.App
import com.tmplayer.data.HistoryEdits
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MessageLookup
import com.tmplayer.data.SplitPieces
import com.tmplayer.data.Td
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.i18n.L
import com.tmplayer.data.ResultGroup
import com.tmplayer.data.Series
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.WatchedStore
import com.tmplayer.ui.components.TvConfirm
import com.tmplayer.ui.i18n.LocalStrings
import kotlinx.coroutines.launch

/** A ticked video of a list that spans chats, with its chat's name for the download. */
internal class Picked(val item: MediaItem, val chatTitle: String)

/**
 * The videos ticked on a phone's list or search results (UX-A), by the key each row is drawn by.
 * Held as the videos themselves: the row may have left the screen by the time they are used.
 */
internal class VideoPicks {
    var picked by mutableStateOf<Map<String, Picked>>(emptyMap())
        private set
    val on: Boolean get() = picked.isNotEmpty()

    fun toggle(key: String, video: Picked) {
        picked = if (key in picked) picked - key else picked + (key to video)
    }

    fun all(videos: Map<String, Picked>) {
        picked = videos
    }

    fun clear() {
        picked = emptyMap()
    }
}

/**
 * The ticked videos as Telegram has them now, for a download: one drawn from a saved record knows
 * neither its pieces nor whether its chat restricts saving. A deleted one is left out; without an
 * answer it stays as ticked, and the download asks again before it keeps anything.
 */
internal suspend fun freshPicks(
    chosen: List<Picked>,
    lookup: suspend (MediaItem) -> MessageLookup = { Td.lookupMedia(it.chatId, it.messageId) },
    pieces: suspend (MediaItem) -> List<MediaItem>? = ::piecesOf,
): List<Picked> = chosen.mapNotNull { pick ->
    var item = pick.item
    // A record's item: no message date and no thumbnail.
    if (item.date == 0 && item.thumbnailFileId == 0) {
        when (val answer = lookup(item)) {
            is MessageLookup.Found -> item = answer.item
            is MessageLookup.Gone -> return@mapNotNull null
            MessageLookup.Unreachable -> {}
        }
    }
    if (item.pieces.isEmpty() && SplitPieces.worthLookingUp(item.fileName, handed = item.pieces)) {
        val found = runCatchingCancellable { pieces(item) }.getOrNull().orEmpty()
        SplitPieces.join(found).firstOrNull { joined -> joined.pieces.any { it.id == item.id } }?.let { item = it }
    }
    Picked(item, pick.chatTitle)
}.distinctBy { it.item.id }

/** The chat searched for the other pieces of a cut video. */
private suspend fun piecesOf(item: MediaItem): List<MediaItem>? = SplitPieces.lookUp(item) { query, cursors ->
    runCatchingCancellable { TdHomeSource.searchPage(item.chatId, item.topicId, query, cursors) }.getOrNull()
}

/** The chat grid's [SelectionBar] over a list's picks: Download, Watched, and the dots with one ticked. */
@Composable
internal fun VideoPickBar(
    picks: VideoPicks,
    /** Every video the list shows, for Select all. */
    all: Map<String, Picked>,
    /** How many the list shows, for Select all's words; [all] may also hold ticks from elsewhere. */
    shown: Int = all.size,
    /** The dots, with one ticked; null leaves them out. */
    onMore: ((Picked) -> Unit)?,
    onMessage: (String) -> Unit,
) {
    val s = LocalStrings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = remember(context) { SettingsStore(context) }
    val chosen = picks.picked.values.toList()
    var markAsk by remember { mutableStateOf<Boolean?>(null) }
    BackHandler { picks.clear() }
    SelectionBar(
        count = chosen.size,
        // A chat that restricts saving may be watched but not kept: nothing to download there.
        onDownload = if (chosen.none { it.item.canBeSaved }) null else ({
            picks.clear()
            App.backgroundScope.launch {
                val fresh = freshPicks(chosen)
                val titles = fresh.associate { it.item.id to it.chatTitle }
                val savable = fresh.map { it.item }.filter { it.canBeSaved }
                val said = if (savable.isEmpty() && fresh.isNotEmpty()) {
                    L.detailProtected
                } else {
                    queueDownloads(context, settings, savable, byPress = true) { titles[it.id].orEmpty() }
                }
                said?.let { scope.launch { onMessage(it) } }
            }
        }),
        onSelectAll = { picks.all(all) },
        onCancel = { picks.clear() },
        edge = 0.dp,
        onMark = { markAsk = it },
        shown = shown,
        onMore = chosen.singleOrNull()?.let { only -> onMore?.let { more -> { more(only) } } },
    )
    val watched = markAsk ?: return
    TvConfirm(
        title = if (watched) s.gridMarkManyWatchedTitle(chosen.size) else s.gridMarkManyUnwatchedTitle(chosen.size),
        message = if (watched) s.gridMarkManyWatchedMessage else s.gridMarkManyUnwatchedMessage,
        confirmLabel = if (watched) s.gridMarkWatched else s.gridMarkUnwatched,
        destructive = false,
        onConfirm = {
            markAsk = null
            picks.clear()
            val store = WatchedStore(context)
            App.backgroundScope.launch {
                val _ = runCatching {
                    if (watched) {
                        chosen.groupBy { it.chatTitle }.forEach { (title, videos) ->
                            HistoryEdits.markManyWatched(settings, store, videos.map { it.item }, title)
                        }
                    } else {
                        HistoryEdits.markManyUnwatched(store, chosen.map { it.item })
                    }
                }
            }
        },
        onDismiss = { markAsk = null },
    )
}

/** The copy of a search result a hold acts on: the one part way through, or the best ([ResultGroup.lead]). */
internal fun ResultGroup.heldCopy(progress: (MediaItem) -> Float?): MediaItem =
    copies.firstOrNull { (progress(it) ?: 0f) > 0f } ?: lead

/**
 * What a hold, Menu or a right click on a search result opens (UX-B): a show's menu, or the best
 * copy's, the same as everywhere. [onSelect] ticks it, on a phone.
 */
@Composable
internal fun ResultMenu(
    group: ResultGroup,
    watch: SeriesWatch,
    titleOf: (Long) -> String,
    onPlay: (MediaItem) -> Unit,
    onDetails: (MediaItem) -> Unit,
    onOpenShow: (Series) -> Unit,
    onMessage: (String) -> Unit,
    onDismiss: () -> Unit,
    onSelect: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val series = remember(group) {
        if (group.isShow) SeriesShelf.arrange(group.copies).firstNotNullOfOrNull { (it as? ShelfEntry.Show)?.series } else null
    }
    if (series != null) {
        SeriesMenuOpened(series, watch, titleOf(group.lead.chatId), onOpen = { onOpenShow(series) }, onDismiss = onDismiss)
        return
    }
    val item = remember(group) { group.heldCopy { watch.point(it)?.fraction } }
    val chatTitle = titleOf(item.chatId)
    val settings = remember(context) { SettingsStore(context) }
    MediaDetailOpened(
        item = item,
        chatTitle = chatTitle,
        watched = watch.point(item),
        finished = watch.finished(item),
        onPlay = { onPlay(item) },
        onSetWatched = { watched ->
            val store = WatchedStore(context)
            App.backgroundScope.launch {
                val _ = runCatching {
                    if (watched) HistoryEdits.markManyWatched(settings, store, listOf(item), chatTitle)
                    else HistoryEdits.markManyUnwatched(store, listOf(item))
                }
            }
        },
        onDownload = {
            scope.launch { queueDownloads(context, settings, listOf(item), byPress = true) { chatTitle }?.let(onMessage) }
        },
        onSelectVideos = onSelect,
        onDismiss = onDismiss,
        asMenu = true,
        onOpenDetails = { onDetails(item) },
    )
}

/** A phone's search results as [VideoPicks] sees them: a hold ticks a video and opens a show's menu. */
internal class ResultPicking(
    private val picks: VideoPicks,
    private val progress: (MediaItem) -> Float?,
    private val titleOf: (Long) -> String,
    private val onMenu: (ResultGroup) -> Unit,
) {
    fun picked(group: ResultGroup): Picked = group.heldCopy(progress).let { Picked(it, titleOf(it.chatId)) }

    /** Whether the card is ticked; null while nothing is, and for a show, which is never ticked. */
    fun ticked(group: ResultGroup): Boolean? = if (!picks.on || group.isShow) null else group.key in picks.picked

    fun hold(group: ResultGroup) {
        if (group.isShow) onMenu(group) else picks.toggle(group.key, picked(group))
    }

    fun click(group: ResultGroup, open: () -> Unit) {
        if (picks.on && !group.isShow) picks.toggle(group.key, picked(group)) else open()
    }
}
