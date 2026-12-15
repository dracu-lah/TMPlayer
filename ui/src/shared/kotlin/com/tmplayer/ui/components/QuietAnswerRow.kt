package com.tmplayer.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.about.SupportButton

/** One quiet answer of a dialog or sheet: Not now, Later, Don't ask again, Skip. Never a destructive one. */
@Immutable
class QuietAnswer(val label: String, val onClick: () -> Unit, val modifier: Modifier = Modifier)

/**
 * The quiet answers of a popup, sheet or dialog on ONE row of equal width text buttons under the
 * primary answer (owner, 2026-12-08): "Not now" and "Don't ask again" side by side instead of two
 * more full width buttons. One shared part, so no popup lays out its own.
 *
 * - Two answers always share one row; their words wrap onto a second line inside the button when a
 *   large font or a translation needs it, and are never clipped.
 * - Three share one row while each fits on one line; if not, they wrap to two rows (two, then the
 *   third full width). Four or more wrap the same way, two to a row.
 * - Every button of a row is as tall as the tallest, so the row reads as one.
 * - The order is reading order: the first answer is at the start (left, right in right to left),
 *   so on a television D-pad Left and Right walk it the way it reads, and the focus walks down
 *   from the primary button to the row.
 * - Only quiet answers belong here: a destructive answer (Delete, Sign out) stays its own button.
 *
 * [button] draws one answer; it must fill the width it is given. The default is the quiet
 * [SupportButton] (no fill at rest, the focus fill under a remote or a keyboard); the Android app's
 * own dialogs pass their text button.
 */
@Composable
fun QuietAnswerRow(
    answers: List<QuietAnswer>,
    modifier: Modifier = Modifier,
    button: @Composable (QuietAnswer, Modifier) -> Unit = { answer, m ->
        SupportButton(answer.label, answer.onClick, m.then(answer.modifier), quiet = true)
    },
) {
    if (answers.isEmpty()) return
    val gap = 8.dp
    Layout(content = { answers.forEach { button(it, Modifier) } }, modifier = modifier) { measurables, constraints ->
        val gapPx = gap.roundToPx()
        val maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth else measurables.maxOf { it.maxIntrinsicWidth(Int.MAX_VALUE) } * measurables.size
        fun cell(columns: Int) = ((maxWidth - gapPx * (columns - 1)) / columns).coerceAtLeast(0)
        val columns = when {
            measurables.size <= 2 -> measurables.size
            else -> {
                val three = cell(3)
                if (measurables.size == 3 && measurables.all { it.maxIntrinsicWidth(Int.MAX_VALUE) <= three }) 3 else 2
            }
        }
        val rows = measurables.chunked(columns)
        val placed = rows.map { row ->
            // A row's lone last button takes the whole width; otherwise each takes an equal cell.
            val width = if (row.size == 1) maxWidth else cell(columns)
            val height = row.maxOf { it.minIntrinsicHeight(width) }
            row.map { it.measure(Constraints(minWidth = width, maxWidth = width, minHeight = height, maxHeight = Constraints.Infinity)) }
        }
        val rowHeights = placed.map { row -> row.maxOf { it.height } }
        val totalHeight = rowHeights.sum() + gapPx * (rows.size - 1)
        layout(maxWidth, totalHeight) {
            var y = 0
            placed.forEachIndexed { r, row ->
                var x = 0
                row.forEach { p ->
                    p.placeRelative(x, y)
                    x += p.width + gapPx
                }
                y += rowHeights[r] + gapPx
            }
        }
    }
}
