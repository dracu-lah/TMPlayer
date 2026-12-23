package com.tmplayer.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** The sizes of [moreBelow]. A list keeps its focused row this far from its foot, so the fade never covers it. */
object MoreBelow {
    /** The fade over the peeking row. */
    val Fade = 56.dp
    val BarWidth = 3.dp

    /** From the list's end edge to the bar, into the margin beside it. */
    val BarGap = 8.dp
    internal val BarMin = 24.dp
}

/**
 * A television list that goes on has to look as if it does: while more follows, its foot fades into
 * [ground] over the next row ([bottomFade]), and a thin bar beside its end edge shows the place and
 * the length. At the end there is no fade, and a list that fits shows neither. A list that keeps no
 * room under its focused row passes no [ground] and gets the bar alone, so nothing is ever faded
 * under the remote. Read in the draw phase, so scrolling composes nothing.
 */
fun Modifier.moreBelow(state: LazyListState, ground: Color?, bar: Color, barGap: Dp = MoreBelow.BarGap): Modifier =
    drawWithContent {
        drawContent()
        if (!state.canScrollForward && !state.canScrollBackward) return@drawWithContent
        val info = state.layoutInfo
        val first = info.visibleItemsInfo.firstOrNull() ?: return@drawWithContent
        val last = info.visibleItemsInfo.last()
        val total = info.totalItemsCount.toFloat()
        // Places in items, a part of one for an item an edge cuts.
        val start = first.index + ((info.viewportStartOffset - first.offset).toFloat() / first.size.coerceAtLeast(1)).coerceIn(0f, 1f)
        val end = last.index + ((info.viewportEndOffset - last.offset).toFloat() / last.size.coerceAtLeast(1)).coerceIn(0f, 1f)
        drawBar(state.canScrollForward, state.canScrollBackward, start / total, (end - start) / total, bar, barGap)
    }.then(if (ground == null) Modifier else Modifier.bottomFade({ state.canScrollForward }, MoreBelow.Fade, ground))

/** [moreBelow]'s bar for a plain scrolling column; put it before `verticalScroll`. */
fun Modifier.moreBelow(state: ScrollState, bar: Color, barGap: Dp = MoreBelow.BarGap): Modifier =
    drawWithContent {
        drawContent()
        val max = state.maxValue
        if (max <= 0 || max == Int.MAX_VALUE) return@drawWithContent
        val whole = size.height + max
        drawBar(state.canScrollForward, state.canScrollBackward, state.value / whole, size.height / whole, bar, barGap)
    }

private fun ContentDrawScope.drawBar(
    forward: Boolean,
    backward: Boolean,
    start: Float,
    length: Float,
    bar: Color,
    barGap: Dp,
) {
    val width = MoreBelow.BarWidth.toPx()
    val gap = barGap.toPx()
    val x = if (layoutDirection == LayoutDirection.Ltr) size.width + gap else -gap - width
    val thumb = (length * size.height).coerceIn(MoreBelow.BarMin.toPx().coerceAtMost(size.height), size.height)
    // At either end the thumb touches it, whatever the items' sizes make of the sum.
    val top = when {
        !backward -> 0f
        !forward -> size.height - thumb
        else -> (start * size.height).coerceIn(0f, size.height - thumb)
    }
    val round = CornerRadius(width / 2f)
    drawRoundRect(bar.copy(alpha = 0.2f), Offset(x, 0f), Size(width, size.height), round)
    drawRoundRect(bar, Offset(x, top), Size(width, thumb), round)
}
