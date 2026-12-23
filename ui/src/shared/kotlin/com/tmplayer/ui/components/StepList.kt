package com.tmplayer.ui.components

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.tmplayer.ui.theme.Motion
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * A lazy list or grid on a television steps to what the remote landed on in one frame.
 *
 * A [BringIntoViewSpec]'s own `snap()` is not enough there: `LazyColumn`, `LazyRow` and the lazy
 * grids wrap the spec in one of their own (for sticky headers) that passes on the distance alone,
 * so the animation is the interface's default spring, and the list was laid out again on every
 * frame of it (foundation 1.12, `LazyLayoutBringIntoViewSpec`). So the step is taken here: the
 * spec this provides asks the rule it wraps for the distance, scrolls [state] by it at once, and
 * answers 0, which leaves the list's own scroll nothing to do.
 *
 * Put it directly round the lazy component, inside whatever rule says where a focused item stands
 * ([EdgeStep], [StillWhenVisible], a list's own). A request from something of another size than
 * [state]'s viewport (a row inside a list, without one of its own) is left to the wrapped rule.
 * Off a television nothing changes.
 *
 * A list with a sticky header passes its height as [stuck] ([stuckSize]): the list takes it off the
 * room it asks with.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StepList(state: ScrollableState, stuck: () -> Int = { 0 }, content: @Composable () -> Unit) {
    if (!Motion.television) return content()
    val inner = LocalBringIntoViewSpec.current
    val scope = rememberCoroutineScope()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val stepped = remember(state) { Stepped() }
    val spec = remember(state, inner, rtl) {
        object : BringIntoViewSpec {
            // For a plain scrolling row inside, which does read it.
            @Deprecated("Matches the interface; the snap is the point.")
            override val scrollAnimationSpec: AnimationSpec<Float> = snap()

            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val distance = inner.calculateScrollDistance(offset, size, containerSize)
                // Under half a pixel the list moves nothing by itself; under one is no step either: a
                // row took a second one of 0.6 px after a real one.
                if (abs(distance) < 0.5f) return distance
                if (abs(distance) < 1f) return 0f
                val axis = axisOf(state) ?: return distance
                // With a sticky header the list asks with what is left under it.
                val asked = containerSize.toInt()
                if (asked != axis.length && asked != axis.length - stuck()) return distance
                // The distance is in screen pixels; the list counts towards its own end.
                val sign = if ((axis.horizontal && rtl) != axis.reversed) -1f else 1f
                // Asked again before the step ran: the newer distance is measured from the same layout.
                val idle = stepped.pending == null
                stepped.pending = distance
                if (idle) {
                    scope.launch {
                        val wanted = stepped.pending ?: return@launch
                        stepped.pending = null
                        val moved = state.scrollBy(wanted * sign)
                        if (moved != 0f) stepped.listeners[axis.horizontal]?.invoke(moved * sign)
                    }
                }
                return 0f
            }
        }
    }
    // The outermost list is the screen's visit where none was opened above it ([GlideVisit]).
    val gate = LocalGlideGate.current ?: remember(state) { GlideGate() }
    CompositionLocalProvider(
        LocalBringIntoViewSpec provides spec,
        LocalStepped provides stepped,
        LocalGlideGate provides gate,
        content = content,
    )
}

/** [StepList] for a row or column that has no state of its own to hand. */
@Composable
fun StepList(content: @Composable (LazyListState) -> Unit) {
    val state = rememberLazyListState()
    StepList(state) { content(state) }
}

/** [StepList] for a grid that has no state of its own to hand. */
@Composable
fun StepGrid(content: @Composable (LazyGridState) -> Unit) {
    val state = rememberLazyGridState()
    StepList(state) { content(state) }
}

/** What a [StepList] tells the layer that glides over it ([glideJumps]): how far it just stepped. */
internal class Stepped {
    var pending: Float? = null

    /** By axis, true for sideways. Screen pixels, positive towards the right or the foot. */
    val listeners = mutableMapOf<Boolean, (Float) -> Unit>()
}

internal val LocalStepped = compositionLocalOf<Stepped?> { null }

private class Axis(val length: Int, val horizontal: Boolean, val reversed: Boolean)

private fun axisOf(state: ScrollableState): Axis? = when (state) {
    is LazyListState -> state.layoutInfo.let {
        val horizontal = it.orientation == Orientation.Horizontal
        Axis(if (horizontal) it.viewportSize.width else it.viewportSize.height, horizontal, it.reverseLayout)
    }
    is LazyGridState -> state.layoutInfo.let {
        val horizontal = it.orientation == Orientation.Horizontal
        Axis(if (horizontal) it.viewportSize.width else it.viewportSize.height, horizontal, it.reverseLayout)
    }
    else -> null
}

/** The size of the sticky header [key] where it is on screen: what a list takes off the room it asks with. */
fun LazyListState.stuckSize(key: Any): Int = layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }?.size ?: 0
