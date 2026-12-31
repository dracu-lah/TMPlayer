package com.tmplayer.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.relocation.bringIntoView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.theme.Motion
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Keeps a list's top in sight whenever the row the remote stands on fits on the list's first
 * screen. A heading, a blurb or a picture at the top of a list takes no focus, and moving focus
 * back up to the first row only scrolls far enough to show that row: the heading above it stayed
 * cut in half (Settings on a television, going down and coming back to the first page). Here the
 * list goes all the way back to its start instead, which shows that row just the same.
 *
 * On a television the list jumps back rather than gliding, as every other remote-driven scroll
 * there does ([stillWhenVisible]).
 *
 * Put it on every remote-driven lazy list whose first item is not focusable. [enabled] is false
 * where a pointer or a finger scrolls the list, which never moves focus this way. [footRoom] is
 * the room the list keeps under the focused row (the television's Settings pane, above its strip):
 * the top comes back only while the row and that room both fit on the first screen.
 */
fun Modifier.keepTopInSight(
    state: LazyListState,
    enabled: Boolean = true,
    footRoom: Dp = 0.dp,
    /** The focused row's own place, for a list that keeps a [footRoom] under it; null when it cannot say. */
    focusedRow: () -> LayoutCoordinates? = { null },
): Modifier =
    if (!enabled) this else keepTopInSight(TopLink(state, footRoom, focusedRow))

/** [keepTopInSight] for a grid. */
fun Modifier.keepTopInSight(state: LazyGridState, enabled: Boolean = true, footRoom: Dp = 0.dp): Modifier =
    if (!enabled) this else keepTopInSight(TopLink(state, footRoom))

/**
 * The list's own node keeps the list's place, hears where a newly focused row is and starts the
 * scroll. It hears it as the list passes on the row's request to be brought into view (a row asks
 * when it takes focus), not from `onFocusedBoundsChanged`: Compose 1.13 made that a no-op, and the
 * desktop and iOS builds are on 1.13 while Android's BOM is still on 1.12. The element compares
 * equal while the list's state is the same, so a recomposition does not replace the node.
 */
private fun Modifier.keepTopInSight(link: TopLink): Modifier = this then KeepTopElement(link)

/** Names the list's state; equal for the same state. */
private class TopLink(val state: Any, val footRoom: Dp = 0.dp, val row: () -> LayoutCoordinates? = { null }) {
    override fun equals(other: Any?): Boolean = other is TopLink && other.state === state && other.footRoom == footRoom

    override fun hashCode(): Int = state.hashCode() * 31 + footRoom.hashCode()
}

private class KeepTopElement(private val link: TopLink) : ModifierNodeElement<KeepTopNode>() {
    override fun create() = KeepTopNode(link)

    override fun update(node: KeepTopNode) = node.relink(link)

    override fun InspectorInfo.inspectableProperties() {
        name = "keepTopInSight"
        properties["state"] = link.state
    }

    override fun equals(other: Any?): Boolean = other is KeepTopElement && other.link == link

    override fun hashCode(): Int = link.hashCode()
}

private class KeepTopNode(private var link: TopLink) :
    Modifier.Node(), GlobalPositionAwareModifierNode, BringIntoViewModifierNode {
    private var list: LayoutCoordinates? = null
    private var job: Job? = null
    private var check: Job? = null

    fun relink(next: TopLink) {
        link = next
    }

    override fun onDetach() {
        list = null
        job = null
        check = null
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        list = coordinates
    }

    /**
     * A row inside asked to be shown, through the list's own scroll, which moves to it first.
     * Once that scroll has settled the row's place is read again ([boundsProvider] is asked
     * afresh), and the request goes on up to whatever holds the list, as it did without this node.
     */
    override suspend fun bringIntoView(childCoordinates: LayoutCoordinates, boundsProvider: () -> Rect?) {
        check?.cancel()
        check = coroutineScope.launch {
            withFrameNanos { }
            snapshotFlow { scrolling() }.first { !it }
            val rect = boundsProvider() ?: return@launch
            onFocusedBounds(childCoordinates, rect)
        }
        val mine = requireLayoutCoordinates()
        bringIntoView {
            val rect = boundsProvider()
            if (rect == null || !childCoordinates.isAttached || !mine.isAttached) null
            else rect.translate(mine.localPositionOf(childCoordinates, Offset.Zero))
        }
    }

    private fun onFocusedBounds(from: LayoutCoordinates, focused: Rect) {
        if (!isAttached) return
        val list = list ?: return
        if (!list.isAttached || !from.isAttached) return
        // Already at the top, or scrolled past the first item: nothing to bring back.
        val offset = firstOffset()
        if (firstIndex() != 0 || offset == 0) return
        if (job?.isActive == true) return
        // Where the focused row's foot would be with the list at its top.
        // Where the row really is, when the list can say: the place passed up by its own scroll is where the row
        // would have gone, not where a list at its end stopped, and going by it took the last row off the screen
        // (Sign out of Telegram, Settings' Account page, 2026-12-23).
        val row = link.row()?.takeIf { it.isAttached }
        val top = if (row != null) list.localPositionOf(row, Offset.Zero).y else list.localPositionOf(from, focused.topLeft).y
        val foot = top + (row?.size?.height?.toFloat() ?: focused.height) + offset
        val room = with(requireDensity()) { link.footRoom.toPx() }
        if (foot + room <= list.size.height) job = coroutineScope.launch { scrollToTop() }
    }

    private fun scrolling(): Boolean = when (val state = link.state) {
        is LazyListState -> state.isScrollInProgress
        is LazyGridState -> state.isScrollInProgress
        else -> false
    }

    private fun firstIndex(): Int = when (val state = link.state) {
        is LazyListState -> state.firstVisibleItemIndex
        is LazyGridState -> state.firstVisibleItemIndex
        else -> -1
    }

    private fun firstOffset(): Int = when (val state = link.state) {
        is LazyListState -> state.firstVisibleItemScrollOffset
        is LazyGridState -> state.firstVisibleItemScrollOffset
        else -> 0
    }

    private suspend fun scrollToTop() {
        // A television moves its lists at once: a glide is a dozen frames or more on a 1 GB stick.
        val jump = Motion.television
        when (val state = link.state) {
            is LazyListState -> if (jump) state.scrollToItem(0) else state.animateScrollToItem(0)
            is LazyGridState -> if (jump) state.scrollToItem(0) else state.animateScrollToItem(0)
        }
    }
}
