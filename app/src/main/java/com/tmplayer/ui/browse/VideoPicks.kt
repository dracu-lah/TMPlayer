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
import com.tmplayer.data.Accounts
import com.tmplayer.data.HistoryEdits
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaText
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
import com.tmplayer.data.isCurrent
import com.tmplayer.ui.components.MenuAction
import com.tmplayer.ui.components.TvConfirm
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.i18n.LocalStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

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

/** How many ticked videos are looked up at once: a few, so a long list is not a flood. */
private const val LOOKUPS_AT_ONCE = 3

/** As long as a message lookup waits: offline, TDLib holds a search until the network is back. */
private const val SEARCH_TIMEOUT_MS = 6_000L

/** A saved record's item has no message date and no thumbnail. */
private val MediaItem.fromRecord: Boolean get() = date == 0 && thumbnailFileId == 0

private fun MediaItem.needsLookup(): Boolean =
    fromRecord || (pieces.isEmpty() && SplitPieces.worthLookingUp(fileName, handed = pieces))

/** A piece of a cut video that is no video by itself ([SplitPieces.worthLookingUp]). */
private fun neverPlaysAlone(fileName: String): Boolean {
    val piece = SplitPieces.pieceOf(fileName) ?: return false
    return piece.certain || fileName.trim().substringAfterLast('.', "").lowercase() !in MediaText.VIDEO_EXTENSIONS
}

/**
 * One ticked video looked up: null [pick] for a deleted one, [answered] false once Telegram did
 * not answer, [partOnly] for a piece whose set could not be searched.
 */
private class Looked(val pick: Picked?, val answered: Boolean = true, val partOnly: Boolean = false)

private suspend fun lookAt(
    pick: Picked,
    ask: Boolean,
    lookup: suspend (MediaItem) -> MessageLookup,
    pieces: suspend (MediaItem) -> List<MediaItem>?,
): Looked {
    var item = pick.item
    var answered = ask
    var partOnly = false
    if (ask && item.fromRecord) {
        when (val answer = lookup(item)) {
            is MessageLookup.Found -> item = answer.item
            is MessageLookup.Gone -> return Looked(null)
            MessageLookup.Unreachable -> answered = false
        }
    }
    if (item.pieces.isEmpty() && SplitPieces.worthLookingUp(item.fileName, handed = item.pieces)) {
        val found = if (answered) runCatchingCancellable { pieces(item) }.getOrNull() else null
        if (found == null) {
            answered = false
            partOnly = neverPlaysAlone(item.fileName)
        } else {
            SplitPieces.join(found).firstOrNull { joined -> joined.pieces.any { it.id == item.id } }?.let { item = it }
        }
    }
    return Looked(Picked(item, pick.chatTitle), answered, partOnly)
}

/**
 * The ticked videos as Telegram has them now, for a download: one drawn from a saved record knows
 * neither its pieces nor whether its chat restricts saving. A deleted one is left out. Once
 * Telegram does not answer, no more are asked for: the rest stay as ticked, and the download asks
 * again before it keeps anything. A piece whose set could not be searched is left out, never kept
 * as the whole video, and [leftOut] is told how many videos that was.
 */
internal suspend fun freshPicks(
    chosen: List<Picked>,
    lookup: suspend (MediaItem) -> MessageLookup = { Td.lookupMedia(it.chatId, it.messageId) },
    pieces: suspend (MediaItem) -> List<MediaItem>? = ::piecesOf,
    /** False once the ticks' profile is gone: no more is asked. */
    current: () -> Boolean = { true },
    leftOut: (Int) -> Unit = {},
): List<Picked> {
    val looked = ArrayList<Looked>()
    var reachable = true
    for (wave in chosen.chunked(LOOKUPS_AT_ONCE)) {
        if (!current()) break
        val ask = reachable
        looked += coroutineScope { wave.map { async { lookAt(it, ask, lookup, pieces) } }.awaitAll() }
        reachable = looked.all { it.answered }
    }
    val (parts, whole) = looked.partition { it.partOnly }
    val fresh = whole.mapNotNull { it.pick }.distinctBy { it.item.id }
    val covered = fresh.flatMapTo(HashSet()) { pick -> pick.item.pieces.map { it.id } }
    leftOut(
        parts.mapNotNull { it.pick?.item }.filter { it.id !in covered }
            .distinctBy { it.chatId to it.splitPiece?.key }.size,
    )
    return fresh
}

/**
 * The chat searched for the other pieces of a cut video; null when a search went unanswered, as
 * what was found then may not be the whole set.
 */
private suspend fun piecesOf(item: MediaItem): List<MediaItem>? {
    var unanswered = false
    val found = SplitPieces.lookUp(item) { query, cursors ->
        withTimeoutOrNull(SEARCH_TIMEOUT_MS) {
            runCatchingCancellable { TdHomeSource.searchPage(item.chatId, item.topicId, query, cursors) }.getOrNull()
        }.also { if (it == null) unanswered = true }
    }
    return if (unanswered) null else found.orEmpty()
}

/**
 * Download over ticked videos: looks them up ([freshPicks]), hands the ones that may be kept to
 * [queue] and tells [say] what happened. Nothing is queued once the profile they were ticked in
 * is gone.
 */
internal suspend fun downloadPicks(
    chosen: List<Picked>,
    say: suspend (String) -> Unit,
    lookup: suspend (MediaItem) -> MessageLookup = { Td.lookupMedia(it.chatId, it.messageId) },
    pieces: suspend (MediaItem) -> List<MediaItem>? = ::piecesOf,
    queue: suspend (List<Picked>) -> String?,
) {
    val owner = Accounts.stamp
    if (chosen.any { it.item.needsLookup() }) say(L.commonLoading)
    var cut = 0
    val fresh = freshPicks(chosen, lookup, pieces, current = { owner.isCurrent }) { cut = it }
    if (!owner.isCurrent) return
    val savable = fresh.filter { it.item.canBeSaved }
    val said = when {
        savable.isNotEmpty() -> queue(savable)
        fresh.isNotEmpty() -> L.detailProtected
        cut > 0 -> null
        chosen.size == 1 -> L.searchNoLongerThere
        else -> L.continueGoneLeftYourLists(chosen.size)
    }
    val left = if (cut > 0) L.accountsResetOffline else null
    val words = listOfNotNull(said, left).joinToString("\n")
    if (words.isNotEmpty()) say(words)
}

/**
 * The bar over a list's [picks]: [SelectionBar] with Download, Watched and the dots. A screen shows it
 * while [VideoPicks.on], passes `selected` to its cards ([com.tmplayer.ui.components.pickPress]) and
 * gives [onMore] the one ticked video's menu (with its own `onActed` clearing the picks). Back, the X
 * ([showClose], off where the page has a Close of its own) and unticking the last one end it.
 */
@Composable
internal fun VideoPickBar(
    picks: VideoPicks,
    /** Every video the list shows, for Select all. */
    all: Map<String, Picked>,
    /** How many the list shows, for Select all's words; [all] may also hold ticks from elsewhere. */
    shown: Int = all.size,
    /** The dots, with one ticked; null leaves it the bar's own lines. */
    onMore: ((Picked) -> Unit)?,
    onMessage: (String) -> Unit,
    showClose: Boolean = true,
    /** The page's own lines under the dots with several ticked (its Remove). Each clears the picks itself. */
    extra: List<MenuAction> = emptyList(),
) {
    val s = LocalStrings.current
    val context = LocalContext.current
    val touch = isTouch()
    val settings = remember(context) { SettingsStore(context) }
    val removal = rememberHistoryRemoval()
    val chosen = picks.picked.values.toList()
    var markAsk by remember { mutableStateOf<Boolean?>(null) }
    BackHandler { picks.clear() }
    fun mark(watched: Boolean) {
        val store = WatchedStore(context)
        picks.clear()
        if (watched && touch) {
            // No question on a phone: the line that follows has Undo, one for every chat ticked.
            val titles = chosen.associate { (it.item.chatId to it.item.messageId) to it.chatTitle }
            removal.run({ L.mainMarkedManyWatched(it) }) { st, w ->
                HistoryEdits.markManyWatched(st, w, chosen.map { it.item }, titleOf = { titles[it.chatId to it.messageId].orEmpty() })
            }
            return
        }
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
    }
    val later = watchLaterLine(chosen, onMessage) { picks.clear() }
    SelectionBar(
        count = chosen.size,
        // A chat that restricts saving may be watched but not kept: nothing to download there.
        onDownload = if (chosen.none { it.item.canBeSaved }) null else ({
            picks.clear()
            App.backgroundScope.launch {
                // The bar leaves with the ticks, so its own scope could not say anything.
                downloadPicks(chosen, say = { withContext(Dispatchers.Main) { onMessage(it) } }) { savable ->
                    val titles = savable.associate { it.item.id to it.chatTitle }
                    queueDownloads(context, settings, savable.map { it.item }, byPress = true) { titles[it.id].orEmpty() }
                }
            }
        }),
        onSelectAll = { picks.all(all) },
        onCancel = { picks.clear() },
        edge = 0.dp,
        onMark = { watched -> if (touch && (watched || chosen.size == 1)) mark(watched) else markAsk = watched },
        shown = shown,
        onMore = chosen.singleOrNull()?.let { only -> onMore?.let { more -> { more(only) } } },
        onClose = if (showClose) ({ picks.clear() }) else null,
        overflow = listOf(later) + extra,
    )
    val watched = markAsk ?: return
    TvConfirm(
        title = if (watched) s.gridMarkManyWatchedTitle(chosen.size) else s.gridMarkManyUnwatchedTitle(chosen.size),
        message = if (watched) s.gridMarkManyWatchedMessage else s.gridMarkManyUnwatchedMessage,
        confirmLabel = if (watched) s.gridMarkWatched else s.gridMarkUnwatched,
        destructive = false,
        onConfirm = {
            markAsk = null
            mark(watched)
        },
        onDismiss = { markAsk = null },
    )
}

/** Add to Watch later for every ticked video, then [done] (the selection ends) and one line said. */
@Composable
internal fun watchLaterLine(chosen: List<Picked>, onMessage: (String) -> Unit, done: () -> Unit): MenuAction {
    val s = LocalStrings.current
    val context = LocalContext.current
    val line = detailRow(com.tmplayer.data.DetailAction.AddWatchLater, s, null, "", {})
    return MenuAction(line.label, line.icon) {
        val store = com.tmplayer.data.WatchLaterStore(context)
        val now = System.currentTimeMillis()
        done()
        App.backgroundScope.launch {
            val _ = runCatchingCancellable {
                // A moment apart, the first ticked newest, so the list keeps the ticks' order.
                chosen.forEachIndexed { i, pick -> store.add(com.tmplayer.data.WatchLaterRecord.of(pick.item, pick.chatTitle, now - i)) }
            }.onSuccess { withContext(Dispatchers.Main) { onMessage(L.backupRestoreWatchLater(chosen.size)) } }
        }
    }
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
    /** Told when a line of the video's menu has run, for a selection to end. */
    onActed: () -> Unit = {},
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
        onActed = onActed,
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
