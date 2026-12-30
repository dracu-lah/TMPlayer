package com.tmplayer.ui.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.IntOffset
import kotlin.math.ceil

/**
 * The line a short name leaves empty on a card that keeps two, so the pictures under a row stay in
 * line. [nameBox] and [read] on the name measure it, [underName] on the facts lifts them over it,
 * and the spare line ends up at the foot of the card. No card changes its height.
 */
class CardNameRoom {
    private var box by mutableIntStateOf(0)
    private var words by mutableIntStateOf(0)

    fun Modifier.nameBox(): Modifier = layout { measurable, constraints ->
        val placed = measurable.measure(constraints)
        box = placed.height
        layout(placed.width, placed.height) { placed.place(0, 0) }
    }

    fun read(result: TextLayoutResult) {
        words = if (result.lineCount > 0) ceil(result.getLineBottom(result.lineCount - 1)).toInt() else 0
    }

    // Read where the facts are placed, after the name is measured: no second composition.
    fun Modifier.underName(): Modifier = layout { measurable, constraints ->
        val placed = measurable.measure(constraints)
        layout(placed.width, placed.height) {
            placed.place(IntOffset(0, if (words > 0) -(box - words).coerceAtLeast(0) else 0))
        }
    }
}
