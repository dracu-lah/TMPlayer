package com.tmplayer.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The buttons of a prompt, whatever they are made of: one line ending at the end edge, all one
 * height, so their words share a baseline. When the words do not fit on the line (a long
 * translation, a large font) they stack, each at full width, in the same order; none is ever cut.
 */
@Composable
fun PromptButtons(modifier: Modifier = Modifier, spacing: Dp = 8.dp, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        if (measurables.isEmpty()) return@Layout layout(constraints.minWidth, constraints.minHeight) {}
        val gap = spacing.roundToPx()
        val wanted = measurables.map { it.maxIntrinsicWidth(Constraints.Infinity) }
        val line = wanted.sum() + gap * (wanted.size - 1)
        val stacked = measurables.size > 1 && constraints.hasBoundedWidth && line > constraints.maxWidth
        val widths = if (stacked) wanted.map { constraints.maxWidth } else wanted.map { it.coerceAtMost(constraints.maxWidth) }
        val tallest = measurables.indices.maxOf { measurables[it].minIntrinsicHeight(widths[it]) }
        val placeables = measurables.indices.map {
            measurables[it].measure(Constraints(minWidth = widths[it], maxWidth = widths[it], minHeight = tallest))
        }
        val height = placeables.maxOf { it.height }
        val width = if (stacked) constraints.maxWidth else maxOf(line, constraints.minWidth).coerceAtMost(constraints.maxWidth)
        val whole = if (stacked) placeables.sumOf { it.height } + gap * (placeables.size - 1) else height
        layout(width, whole) {
            var at = if (stacked) 0 else width - line.coerceAtMost(width)
            placeables.forEach {
                if (stacked) {
                    it.placeRelative(0, at)
                    at += it.height + gap
                } else {
                    it.placeRelative(at, 0)
                    at += it.width + gap
                }
            }
        }
    }
}
