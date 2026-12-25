package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.testTag
import com.tmplayer.data.ChatGate
import com.tmplayer.data.LibraryHit
import com.tmplayer.data.LibraryIndex
import com.tmplayer.data.LibraryQuery
import com.tmplayer.data.LibraryResult
import com.tmplayer.data.MediaItem
import com.tmplayer.online.KnownMedia
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.components.ButtonGlyph
import com.tmplayer.ui.components.PressOutlinedButton
import com.tmplayer.ui.components.WideTitleCard
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Space
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.launch

/** Cards drawn for one set of chips; the count above them says how many videos there are. */
private const val LIBRARY_CARDS = 60
private const val PICK_TRIES = 10

/** The chips' and the pick's state on one Search page. */
class LibraryBrowse(
    /** The video as Telegram still has it, or null when it is gone. */
    private val open: suspend (Long, Long) -> MediaItem? = { chat, message -> TdHomeSource.mediaItem(chat, message) },
) {
    var query by mutableStateOf(LibraryQuery(limit = LIBRARY_CARDS))
    val menu = LibraryChipMenu()
    private val picks = PickSession()
    private val gone = HashSet<String>()

    /** The open pick card: null while there is none; a null video when nothing is left to pick. */
    var pick by mutableStateOf<Picked?>(null)
        private set
    private var includeWatched = false

    class Picked(val item: MediaItem?)

    /** Back takes the chips off before it leaves the page; false when there is nothing to undo. */
    fun back(): Boolean {
        if (!query.narrowed) return false
        query = LibraryQuery(limit = LIBRARY_CARDS)
        return true
    }

    fun closePick() {
        pick = null
        includeWatched = false
    }

    suspend fun pickOne(seen: Set<String>, watchedToo: Boolean = includeWatched) {
        includeWatched = watchedToo
        repeat(PICK_TRIES) {
            val pool = LibraryIndex.query(
                query.copy(unwatched = !watchedToo, seen = seen, includeSensitive = false, limit = Int.MAX_VALUE),
            ).hits
            val hit = picks.next(pool, gone) ?: run {
                pick = Picked(null)
                return
            }
            val item = fetch(hit.entry.chatId, hit.entry.messageId)
            if (item != null && !item.sensitive) {
                pick = Picked(item)
                return
            }
            // Marked 18+ since it was listed: never picked, and the index learns it.
            if (item != null) LibraryIndex.note(listOf(item))
            gone.add(hit.entry.id)
        }
        pick = Picked(null)
    }

    /** Plays the picked video if it is still there, else quietly shows another. */
    suspend fun play(item: MediaItem, seen: Set<String>, onPlay: (MediaItem) -> Unit) {
        val now = fetch(item.chatId, item.messageId)
        if (now == null || now.sensitive) {
            if (now != null) LibraryIndex.note(listOf(now))
            gone.add(item.id)
            pickOne(seen)
        } else if (LibraryIndex.shows(now.chatId)) {
            closePick()
            onPlay(now)
        } else {
            closePick()
        }
    }

    private suspend fun fetch(chatId: Long, messageId: Long): MediaItem? = try {
        open(chatId, messageId)
    } catch (stop: kotlinx.coroutines.CancellationException) {
        throw stop
    } catch (_: Exception) {
        null
    }
}

/** What a Search page draws of the viewer's videos on one frame. */
class LibraryView(
    val browse: LibraryBrowse,
    val result: LibraryResult,
    val cards: List<Pair<LibraryHit, MediaItem>>,
    val seen: Set<String>,
    val postersOn: Boolean,
) {
    /** Too few videos and nothing narrowed: the page is as it was before the chips. */
    val offered: Boolean get() = libraryOffered(result) || browse.query.narrowed
    val narrowed: Boolean get() = browse.query.narrowed
}

/** [seen]: [com.tmplayer.data.ProgressKeys.of] of every video started or watched. */
@Composable
fun rememberLibraryView(seen: Set<String>, browse: LibraryBrowse = remember { LibraryBrowse() }): LibraryView {
    val query = browse.query.copy(seen = if (browse.query.unwatched) seen else emptySet())
    val result by remember(query) { LibraryIndex.results(query) }.collectAsState(LibraryResult.NONE)
    var cards by remember { mutableStateOf(emptyList<Pair<LibraryHit, MediaItem>>()) }
    LaunchedEffect(result.hits, browse.query.narrowed) {
        if (!browse.query.narrowed) {
            cards = emptyList()
            return@LaunchedEffect
        }
        val known = KnownMedia.all().associateBy { it.id }
        cards = result.hits.mapNotNull { hit ->
            val item = known[hit.entry.id] ?: RecordItems.lookup(hit.entry.chatId, hit.entry.messageId)
            item?.let { hit to it }
        }
    }
    // Asked as it is drawn: the kids lock can go on over a list already up.
    val allowed by ChatGate.allowed.collectAsState()
    val shown = remember(cards, allowed, result) { cards.filter { LibraryIndex.shows(it.first.entry.chatId) } }
    return LibraryView(browse, result, shown, seen, OnlineMetadata.current?.store?.now?.enabled != false)
}

private fun titleOf(item: MediaItem): String = item.parsedName.title.ifBlank { item.title }

/** The viewer's videos on a Search page before anything is typed: the chips with "Pick one for me". */
fun LazyListScope.libraryChipsItem(view: LibraryView, firstChip: FocusRequester? = null) {
    if (!view.offered) return
    val browse = view.browse
    item(key = "library-chips", contentType = "library-chips") {
        val s = LocalStrings.current
        val scope = rememberCoroutineScope()
        androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(Space.X1)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = Space.X4), verticalAlignment = Alignment.CenterVertically) {
                Text(s.libraryHeading, style = MaterialTheme.typography.titleSmall, color = Tone.text, modifier = Modifier.weight(1f))
                PressOutlinedButton(onClick = { scope.launch { browse.pickOne(view.seen, false) } }, modifier = Modifier.testTag("library-pick")) {
                    ButtonGlyph(TmIcons.Dice)
                    Text(s.libraryPick)
                }
            }
            LibraryChips(view.result, browse.query, { browse.query = it }, browse.menu, firstChip = firstChip)
            if (view.narrowed) LibraryNotes(view.result, view.postersOn)
        }
    }
}

/** The videos the chips leave, in [columns]; nothing while no chip is on. */
fun LazyListScope.libraryResultItems(view: LibraryView, columns: Int, onOpen: (MediaItem) -> Unit) {
    val browse = view.browse
    if (!view.narrowed) return
    if (view.result.cards == 0) {
        item(key = "library-none", contentType = "library-none") {
            val s = LocalStrings.current
            androidx.compose.foundation.layout.Column(Modifier.padding(Space.X4), verticalArrangement = Arrangement.spacedBy(Space.X2)) {
                Text(s.libraryNone, style = MaterialTheme.typography.bodyMedium, color = Tone.muted)
                PressOutlinedButton(onClick = { browse.back() }) {
                    ButtonGlyph(TmIcons.Close)
                    Text(s.searchClearFilters)
                }
            }
        }
    }
    val rows = view.cards.chunked(columns.coerceAtLeast(1))
    items(rows.size, key = { "library-row-" + rows[it].first().first.entry.id }, contentType = { "library-row" }) { index ->
        Row(Modifier.fillMaxWidth().padding(horizontal = Space.X4, vertical = Space.X1), horizontalArrangement = Arrangement.spacedBy(Space.X2)) {
            rows[index].forEach { (hit, item) ->
                Box(Modifier.weight(1f).testTag("library-card-${hit.entry.id}")) {
                    WideTitleCard(title = titleOf(item), onClick = { onOpen(item) }, video = item, modifier = Modifier.fillMaxWidth())
                }
            }
            repeat(columns - rows[index].size) { Box(Modifier.weight(1f)) }
        }
    }
}

/** The chips' cards of choices and the pick card. Call it last in a box that fills the screen. */
@Composable
fun LibraryOverlays(view: LibraryView, chatName: (Long) -> String, onPlay: (MediaItem) -> Unit) {
    LibraryChipPopover(view.result, view.browse.query, { view.browse.query = it }, view.browse.menu)
    LibraryPick(view, chatName, onPlay)
}

/** The pick card alone, a window of its own: a television draws the chips' choices its own way. */
@Composable
fun LibraryPick(view: LibraryView, chatName: (Long) -> String, onPlay: (MediaItem) -> Unit) {
    val s = LocalStrings.current
    val browse = view.browse
    val scope = rememberCoroutineScope()
    val picked = browse.pick ?: return
    val item = picked.item
    val allowed by ChatGate.allowed.collectAsState()
    if (item != null && remember(allowed, item) { !LibraryIndex.shows(item.chatId) }) {
        LaunchedEffect(item) { browse.closePick() }
        return
    }
    PickCard(
        item = item,
        title = item?.let(::titleOf).orEmpty(),
        facts = item?.let {
            listOfNotNull(
                it.parsedName.episodeCode,
                it.parsedName.year?.toString(),
                it.durationSec.takeIf { sec -> sec > 0 }?.let { sec -> s.formatter.duration(sec.toLong()) },
            ).joinToString(" · ")
        }.orEmpty(),
        chatName = item?.let { chatName(it.chatId) }.orEmpty(),
        onPlay = { scope.launch { browse.play(it, view.seen, onPlay) } },
        onAnother = { scope.launch { browse.pickOne(view.seen) } },
        onClose = browse::closePick,
        onIncludeWatched = { scope.launch { browse.pickOne(view.seen, true) } },
    )
}
