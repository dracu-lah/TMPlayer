package com.tmplayer.ui.browse

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import com.tmplayer.data.CalmJoin
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SameTitle
import com.tmplayer.data.ShelfEntry
import com.tmplayer.online.MetaQuery
import com.tmplayer.online.OnlineMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

/** How long after the last answer the tiles brought before a listing is looked at again. */
private const val ANSWERS_SETTLE_MS = 1_000L

/** Frames the card under the remote is asked for after its key changed. */
private const val HAND_OVER_FRAMES = 12

/**
 * One listing as the viewer has it, for late matches: where it is scrolled, whether it was used,
 * and what it was last arranged from. Plain fields: nothing redraws for them.
 */
class CalmPage {
    var grid: LazyGridState? = null

    /** A page, a menu or a selection is over the listing. */
    var covered = false

    /** Videos are ticked: a join would take one from under its tick. Asked when a shelf is ready. */
    var selecting: () -> Boolean = { false }

    private var touched = false
    private var pressed = false
    private var basis: List<Any?>? = null

    /** Sees every press, wheel turn and key on the listing, without taking any. */
    val watch: Modifier = Modifier
        .pointerInput(this) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    pressed = event.changes.any { it.pressed }
                    if (event.type == PointerEventType.Press || event.type == PointerEventType.Scroll) touched = true
                }
            }
        }
        .onPreviewKeyEvent {
            touched = true
            false
        }

    /**
     * Whether [next] may be drawn over [shown]. Anything but a late match changed ([inputs]): it
     * always may. Else [CalmJoin] says. [keyOf] is a card's key in the grid, [focused] the remote's.
     */
    fun takes(
        inputs: List<Any?>,
        shown: List<ShelfEntry>?,
        next: List<ShelfEntry>,
        keyOf: (ShelfEntry) -> Any,
        tv: Boolean = false,
        focused: Any? = null,
    ): Boolean {
        val natural = shown == null || basis != inputs
        if (!natural && !CalmJoin.may(shown.orEmpty().map(CalmJoin::videos), next.map(CalmJoin::videos), guard(shown.orEmpty(), keyOf, tv, focused))) {
            return false
        }
        basis = inputs
        return true
    }

    private fun guard(shown: List<ShelfEntry>, keyOf: (ShelfEntry) -> Any, tv: Boolean, focused: Any?): CalmJoin.Guard {
        val places = HashMap<Any, Int>(shown.size * 2)
        shown.forEachIndexed { at, entry -> places[keyOf(entry)] = at }
        val state = grid
        return CalmJoin.Guard(
            tv = tv,
            touched = touched || state?.canScrollBackward == true,
            moving = covered || selecting() || pressed || state?.isScrollInProgress == true,
            focused = focused?.let { places[it] } ?: -1,
            lastVisible = state?.layoutInfo?.visibleItemsInfo?.maxOfOrNull { places[it.key] ?: -1 } ?: -1,
        )
    }
}

/**
 * The stamp of what matches join in [items] ([SameTitle.joinStamp]), for the inputs a listing is
 * arranged from. Nothing is read before [drawn]; then the kept answers, from the disk alone, and
 * again a second after the last answer the tiles brought.
 */
@Composable
fun rememberJoinStamp(
    items: List<MediaItem>,
    drawn: Boolean,
    initial: Int = 0,
    acrossChats: Boolean = false,
    playing: () -> Boolean = { false },
): Int {
    var stamp by remember { mutableIntStateOf(initial) }
    val asked = remember { HashSet<MetaQuery>() }
    LaunchedEffect(items, drawn, acrossChats) {
        val online = OnlineMetadata.current
        if (!drawn || online == null) return@LaunchedEffect
        withFrameNanos { }
        var seen = online.filmsBrought.value
        SameTitle.readKept(items, asked, Dispatchers.IO, playing)
        stamp = withContext(Dispatchers.Default) { SameTitle.joinStamp(items, acrossChats) }
        online.filmsBrought.collectLatest { count ->
            if (count == seen) return@collectLatest
            onceSettled(playing) { stamp = withContext(Dispatchers.Default) { SameTitle.joinStamp(items, acrossChats) } }
            seen = count
        }
    }
    return stamp
}

/** [look], once, after the answers settle and no video plays. Cancelled by the next answer. */
internal suspend fun onceSettled(playing: () -> Boolean, look: suspend () -> Unit) {
    delay(ANSWERS_SETTLE_MS)
    while (playing()) delay(ANSWERS_SETTLE_MS)
    look()
}

/** The card under the remote and the key that now holds its videos, when its own key is gone. */
private fun heir(old: List<ShelfEntry>, next: List<ShelfEntry>, focused: Any?, keyOf: (ShelfEntry) -> Any): Any? {
    if (focused == null || next.any { keyOf(it) == focused }) return null
    val at = old.indexOfFirst { keyOf(it) == focused }
    val card = next.getOrNull(at) ?: return null
    return keyOf(card).takeIf { CalmJoin.videos(card).containsAll(CalmJoin.videos(old[at])) }
}

/**
 * A listing arranged by [arrange] whenever [inputs] change or a late match joins cards, the second
 * only where [page] allows it. The last listing stays up meanwhile. [keep] is told what was drawn,
 * with the inputs and the stamp after them. A card under the remote that took copies in under a new
 * key gets the remote again through [request].
 */
@Composable
fun <T> rememberLateShelf(
    page: CalmPage,
    inputs: List<Any?>,
    items: List<MediaItem>,
    cards: (T) -> List<ShelfEntry>,
    arrange: suspend () -> T,
    /** Arranged again when this changes too, without being part of what [keep] is told. */
    also: Any? = null,
    initialStamp: Int = 0,
    initial: (List<Any?>) -> T? = { null },
    keep: (List<Any?>, T) -> Unit = { _, _ -> },
    late: Boolean = true,
    acrossChats: Boolean = false,
    keyOf: (ShelfEntry) -> Any = { it.key },
    tv: Boolean = false,
    focused: () -> Any? = { null },
    request: (Any) -> Boolean = { false },
    playing: () -> Boolean = { false },
): T? {
    var drawn by remember(page) { mutableStateOf(false) }
    val stamp = rememberJoinStamp(items, late && drawn, initialStamp, acrossChats, playing)
    val keyed = inputs + stamp
    val before = remember(page) { initial(keyed) }
    val shelf by produceState(before, *(keyed + also).toTypedArray()) {
        val next = arrange()
        val shown = value?.let(cards)
        val on = focused()
        if (!page.takes(inputs + also, shown, cards(next), keyOf, tv, on)) return@produceState
        val heir = shown?.let { heir(it, cards(next), on, keyOf) }
        keep(keyed, next)
        value = next
        if (heir != null) {
            for (frame in 0 until HAND_OVER_FRAMES) {
                withFrameNanos { }
                if (focused() == heir) break
                val _ = request(heir)
            }
        }
    }
    SideEffect { drawn = shelf != null }
    return shelf
}
