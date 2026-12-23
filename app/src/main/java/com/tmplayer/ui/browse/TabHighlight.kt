package com.tmplayer.ui.browse

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.rememberMotion

/**
 * The one focus fill of the television bar's tabs, which glides from tab to tab. It covers the tab
 * the remote lands on from the first frame (stretched from the one it left, whose end then draws
 * in), so the label is never read against nothing. Draw phase only; at Subtle and Off it stands on
 * the tab at once.
 */
@Stable
internal class TabHighlight {
    private var row: LayoutCoordinates? = null
    private val places = HashMap<Any, LayoutCoordinates>()

    /** The tab the remote is on, null when it is on none. */
    var on: Any? by mutableStateOf(null)
        private set

    /** The tab it was on last, while the remote stays in the bar. */
    private var last: Any? = null

    var from: Any? = null
        private set

    var moves: Int by mutableIntStateOf(0)
        private set

    fun placeRow(coordinates: LayoutCoordinates) {
        row = coordinates
    }

    fun place(tab: Any, coordinates: LayoutCoordinates) {
        places[tab] = coordinates
    }

    fun focus(tab: Any, focused: Boolean) {
        if (focused) {
            from = last
            last = tab
            on = tab
            moves++
        } else if (on == tab) {
            on = null
        }
    }

    fun leftBar() {
        last = null
    }

    private fun bounds(tab: Any?): Rect? {
        val row = row?.takeIf { it.isAttached } ?: return null
        val place = places[tab]?.takeIf { it.isAttached } ?: return null
        return row.localBoundingBoxOf(place, clipBounds = false)
    }

    /** Where the fill stands [progress] of the way from the tab left to the tab held. */
    fun at(progress: Float): Rect? {
        val to = bounds(on) ?: return null
        val start = bounds(from) ?: return to
        return stretch(start, to, progress)
    }

    companion object {
        /** The span of [from] and [to] at 0, [to] alone at 1: the end left behind draws in. */
        fun stretch(from: Rect, to: Rect, progress: Float): Rect {
            val p = progress.coerceIn(0f, 1f)
            val left = minOf(from.left, to.left)
            val right = maxOf(from.right, to.right)
            return Rect(left + (to.left - left) * p, to.top, right + (to.right - right) * p, to.bottom)
        }
    }
}

/** On the row the tabs stand in: draws [highlight] behind them. */
@Composable
internal fun Modifier.tabHighlight(highlight: TabHighlight, color: Color): Modifier {
    val shown = rememberMotion()
    val progress = remember { Animatable(1f) }
    // The move the animation has been started for; a newer one is drawn at its start until it is.
    val started = remember { intArrayOf(0) }
    LaunchedEffect(highlight.moves) {
        if (shown != Effects.Full) {
            started[0] = highlight.moves
            progress.snapTo(1f)
            return@LaunchedEffect
        }
        progress.snapTo(0f)
        started[0] = highlight.moves
        progress.animateTo(1f, tween(Motion.FocusInMs, easing = Motion.Standard))
    }
    return onFocusChanged { if (!it.hasFocus) highlight.leftBar() }
        .onGloballyPositioned(highlight::placeRow)
        .drawBehind {
            val value = progress.value
            val at = when {
                shown != Effects.Full -> 1f
                started[0] != highlight.moves -> 0f
                else -> value
            }
            val rect = highlight.at(at) ?: return@drawBehind
            drawRoundRect(color, rect.topLeft, Size(rect.width, rect.height), CornerRadius(rect.height / 2))
        }
}
