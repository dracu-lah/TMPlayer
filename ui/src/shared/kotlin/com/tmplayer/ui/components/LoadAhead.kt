package com.tmplayer.ui.components

import kotlin.math.abs
import com.tmplayer.data.VideoFaceting
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Asks for the next page of a list before its end comes into view: [onLoadMore] runs once the
 * last item on screen is within [ahead] items of the end, and again each time [enabled] comes
 * back (a page landed, so the list may still be short of the screen). A list pages with this,
 * passing `enabled = !loading && !done && failure == null`, so one request runs at a time and a
 * failed one waits for its Try again ([PageFoot]). The one end of list trigger for every list and
 * grid on every platform. A list whose pages can add nothing (a search) passes [idle], or it would
 * read to its end by itself.
 */
@Composable
fun LoadMoreAhead(state: LazyListState, enabled: Boolean, ahead: Int = LIST_AHEAD, idle: IdleLoads? = null, onLoadMore: () -> Unit) =
    LoadMoreAhead(state, enabled, count = 0, ahead = ahead, idle = idle, onLoadMore = onLoadMore)

/**
 * [LoadMoreAhead] for a list that holds [count] items, which it asks about only once its layout
 * has them all: a row composed ahead below the screen is not laid out again as pages land, and
 * its last layout kept saying the end was in view, so a Home row on a television read every
 * chat to its start by itself, at a core and a half, while nobody touched it.
 */
@Composable
fun LoadMoreAhead(state: LazyListState, enabled: Boolean, count: Int, ahead: Int = LIST_AHEAD, idle: IdleLoads? = null, onLoadMore: () -> Unit) {
    LoadMoreWhen(state, enabled, onLoadMore, idle, { state.firstVisibleItemIndex }) {
        val info = state.layoutInfo
        info.totalItemsCount >= count && nearEnd(info.visibleItemsInfo.lastOrNull()?.index, info.totalItemsCount, ahead)
    }
}

/** [LoadMoreAhead] for a grid: [ahead] counts cells, so a few rows' worth is rows times columns. */
@Composable
fun LoadMoreAhead(state: LazyGridState, enabled: Boolean, ahead: Int = GRID_AHEAD, idle: IdleLoads? = null, onLoadMore: () -> Unit) {
    LoadMoreWhen(state, enabled, onLoadMore, idle, { state.firstVisibleItemIndex }) {
        val info = state.layoutInfo
        nearEnd(info.visibleItemsInfo.lastOrNull()?.index, info.totalItemsCount, ahead)
    }
}

@Composable
private fun LoadMoreWhen(key: Any, enabled: Boolean, onLoadMore: () -> Unit, idle: IdleLoads?, first: () -> Int, near: () -> Boolean) {
    val load by rememberUpdatedState(onLoadMore)
    LaunchedEffect(key, enabled, idle) {
        if (!enabled) return@LaunchedEffect
        // Where the list stands while its end is near, -1 while it is not. Without a cap only near counts.
        snapshotFlow { if (!near()) -1 else if (idle == null) 0 else first() }
            .distinctUntilChanged()
            .collect { if (it >= 0 && (idle == null || idle.may(it))) load() }
    }
}

/**
 * How many pages a list has asked for by itself since the viewer last moved it, held to
 * [VideoFaceting.mayLoadIdle]: the one cap of the searches, whose pages can add no card.
 */
class IdleLoads {
    /** What a move asks for once the cap is spent. */
    var load: () -> Unit = {}
    private var place: Any? = null
    private var asked = 0

    /** Whether one more page may be asked for with the list at [at]; counts it. */
    fun may(at: Any?): Boolean {
        if (at != place) {
            place = at
            asked = 0
        }
        if (!VideoFaceting.mayLoadIdle(asked)) return false
        asked++
        return true
    }

    /** The viewer scrolled or pressed down: the count starts over, and a spent cap asks at once. */
    fun moved() {
        val spent = !VideoFaceting.mayLoadIdle(asked)
        asked = 0
        if (spent) load()
    }
}

/** An [IdleLoads] for the list of [key] (the words searched), asking with [load]. */
@Composable
fun rememberIdleLoads(key: Any?, load: () -> Unit): IdleLoads = remember(key) { IdleLoads() }.also { it.load = load }

/**
 * Tells [idle] of the viewer's own moves over this list: the wheel, a drag or a key down. A list
 * too short to scroll has no other way to say it was tried.
 */
fun Modifier.movesList(idle: IdleLoads): Modifier = onPreviewKeyEvent {
    if (it.type == KeyEventType.KeyDown && (it.key == Key.DirectionDown || PageKeys.step(it.key) > 0)) idle.moved()
    false
}.pointerInput(idle) {
    awaitPointerEventScope {
        var from = 0f
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val y = event.changes.firstOrNull()?.position?.y ?: continue
            when (event.type) {
                PointerEventType.Scroll -> idle.moved()
                PointerEventType.Press -> from = y
                PointerEventType.Release -> if (abs(y - from) > viewConfiguration.touchSlop) idle.moved()
            }
        }
    }
}

/**
 * The next page for rows that are no [LazyListState]'s to watch: asked while [wanted], again as
 * each page lands (one that added nothing too), and no more than [idle] allows while the list
 * stands at [place] with [size] cards.
 */
@Composable
fun LoadMoreAgain(idle: IdleLoads, wanted: Boolean, place: Any?, size: Int) {
    LaunchedEffect(idle, wanted, place, size) { if (wanted && idle.may(place)) idle.load() }
}

/**
 * [LoadMoreAhead] for a list that is not lazy (a sheet's column of lines): [onShown] runs when the
 * line this is set on, the list's "More" at its foot, comes into the window's view, and again
 * whenever it comes back after a page landed. The line stays a control of its own, for a remote
 * or a click, as well.
 */
fun Modifier.loadWhenShown(onShown: () -> Unit): Modifier = this then LoadWhenShownElement(onShown)

private data class LoadWhenShownElement(
    val onShown: () -> Unit,
) : ModifierNodeElement<LoadWhenShownNode>() {
    override fun create(): LoadWhenShownNode = LoadWhenShownNode(onShown)

    override fun update(node: LoadWhenShownNode) {
        node.onShown = onShown
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "loadWhenShown"
        properties["onShown"] = onShown
    }
}

private class LoadWhenShownNode(
    var onShown: () -> Unit,
) : Modifier.Node(), GlobalPositionAwareModifierNode {
    private var inView = false
    private var pending: Job? = null

    override fun onDetach() {
        inView = false
        pending?.cancel()
        pending = null
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        val seen = coordinates.isAttached && coordinates.boundsInWindow().let { it.width > 0f && it.height > 0f }
        if (seen != inView) {
            inView = seen
            pending?.cancel()
            pending = if (seen && isAttached) coroutineScope.launch { onShown() } else null
        }
    }
}

/**
 * Whether a list whose last item on screen is [lastVisible] (null with nothing laid out) of
 * [total] is within [ahead] items of its end. An empty list is not: its first page is the
 * screen's own load, not a next page.
 */
fun nearEnd(lastVisible: Int?, total: Int, ahead: Int): Boolean =
    lastVisible != null && total > 0 && lastVisible >= total - 1 - ahead.coerceAtLeast(0)

/**
 * The foot of a list that pages: [skeleton] (a row of placeholder tiles shaped like the list's
 * own) while the next page is read, or why it failed with Try again, which calls [onRetry]. Takes
 * no room otherwise, so the last tiles sit where they did once the list is read to its end.
 */
@Composable
fun PageFoot(
    loading: Boolean,
    failure: String?,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    skeleton: @Composable () -> Unit,
) {
    when {
        failure != null -> Row(
            modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                failure,
                style = MaterialTheme.typography.bodyMedium,
                color = Tone.muted,
                // Spoken as it appears: a next page that failed is otherwise silent to a screen reader.
                modifier = Modifier.weight(1f, fill = false).liveMessage(),
            )
            PressOutlinedButton(onClick = onRetry) {
                ButtonGlyph(TmIcons.Refresh)
                Text(LocalStrings.current.commonTryAgain)
            }
        }
        loading -> skeleton()
    }
}

/** Items ahead of a list's end that its next page is asked for at: a screen of rows or so. */
const val LIST_AHEAD = 8

/** Cells ahead of a grid's end: a few rows of a wide grid. */
const val GRID_AHEAD = 18
