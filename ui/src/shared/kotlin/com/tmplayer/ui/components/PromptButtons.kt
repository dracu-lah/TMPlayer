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
 *
 * With [equal] they share the whole line in equal parts instead, and stack as soon as one button's
 * longest word is wider than its part.
 */
@Composable
fun PromptButtons(modifier: Modifier = Modifier, spacing: Dp = 8.dp, equal: Boolean = false, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        if (measurables.isEmpty()) return@Layout layout(constraints.minWidth, constraints.minHeight) {}
        val gap = spacing.roundToPx()
        val gaps = gap * (measurables.size - 1)
        val share = if (equal && constraints.hasBoundedWidth) (constraints.maxWidth - gaps) / measurables.size else null
        // A shared line may wrap a label between words, so there the longest word is what has to fit.
        val wanted = measurables.map {
            if (share != null) it.minIntrinsicWidth(Constraints.Infinity) else it.maxIntrinsicWidth(Constraints.Infinity)
        }
        val needed = if (share != null) wanted.max() * wanted.size + gaps else wanted.sum() + gaps
        val stacked = measurables.size > 1 && constraints.hasBoundedWidth && needed > constraints.maxWidth
        val widths = when {
            stacked -> wanted.map { constraints.maxWidth }
            share != null -> wanted.map { share }
            else -> wanted.map { it.coerceAtMost(constraints.maxWidth) }
        }
        val line = widths.sum() + gaps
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
