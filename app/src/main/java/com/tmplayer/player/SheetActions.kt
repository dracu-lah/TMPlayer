package com.tmplayer.player

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import kotlin.math.max

/**
 * The status sheet's buttons, as one column or as a row that wraps, on one grid.
 *
 * Every button is the same height, and the same width: in a column each is the width of the column
 * (which is also the width of the words above it), in a row each is the width of the widest label,
 * so the buttons line up in both directions and none is a small pill among large ones. Gaps are
 * [GAP_DP] between buttons and [TOP_DP] between the words and the first one, whatever the buttons'
 * own margins say.
 *
 * A column is what a television and an upright phone keep: one axis of the D-pad reaches every
 * button, in the order they should be tried. A phone held sideways has about 390dp of height, and
 * three pills under a message pushed the last one off the bottom while the right half of the
 * screen sat empty. There the same buttons go side by side from the start edge and a line too
 * long for what is left starts the next one ([inRow]). Only a label wider than the whole sheet is
 * given the width there is and allowed to wrap.
 */
class SheetActions @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : ViewGroup(context, attrs) {

    private val density = resources.displayMetrics.density
    private val gap = (GAP_DP * density).toInt()

    /** Above the first button: the words end and the buttons begin. */
    private val topGap = (TOP_DP * density).toInt()

    /** Side by side when true; one under another, each as wide as this view, when false. */
    var inRow: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    /** Each line (in a row) centred across the width rather than from the start edge. */
    var centred: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    /**
     * The button that goes beside the one before it when they both fit side by side ([pairing]):
     * Go back and Save logs under a full width Reload. Buttons after it (Send to developer, where
     * the build has an inbox) stand full width under the pair. Null for none.
     */
    var pairedLast: View? = null
        set(value) {
            if (field === value) return
            field = value
            requestLayout()
        }

    /** Whether [pairedLast] may share a row with the button before it; set by the sheet's shape. */
    var pairing: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    /** The button before [pairedLast] when the two stand in one row, decided at measure time; null when not. */
    private var pairFirst: View? = null

    private val paired get() = pairFirst != null

    /** The width every button has in a row. */
    private var rowWidth = 0

    private fun exactly(px: Int) = MeasureSpec.makeMeasureSpec(px, MeasureSpec.EXACTLY)

    /** The same height for every real button: a label that wraps makes its own taller and the rest follow it. */
    private fun tallest(views: List<View>): Int = views.filterIsInstance<android.widget.Button>().maxOfOrNull { it.measuredHeight } ?: 0

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val unbounded = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED
        val maxWidth = if (unbounded) Int.MAX_VALUE else MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        val anyHeight = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        val anyWidth = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        val shown = shown()
        var width = 0
        var height = 0
        pairFirst = null
        if (inRow) {
            // The width of the widest label on one line, and only the room there is when even a
            // line of its own is too narrow for that: then the labels may wrap.
            shown.forEach { it.measure(anyWidth, anyHeight) }
            rowWidth = minOf(shown.maxOfOrNull { it.measuredWidth } ?: 0, maxWidth)
            shown.forEach { it.measure(exactly(rowWidth), anyHeight) }
            val tall = tallest(shown)
            shown.forEach { it.measure(exactly(rowWidth), if (it is android.widget.Button) exactly(tall) else anyHeight) }
            val lines = lines(shown, maxWidth)
            lines.forEach { line -> width = max(width, lineWidth(line)) }
            if (lines.isNotEmpty()) height = topGap + lines.sumOf(::lineHeight) + gap * (lines.size - 1)
        } else {
            // Each as wide as the column; with no width given, as wide as the widest.
            val wide = if (unbounded) {
                shown.forEach { it.measure(anyWidth, anyHeight) }
                shown.maxOfOrNull { it.measuredWidth } ?: 0
            } else {
                maxWidth
            }
            shown.forEach { it.measure(exactly(wide), anyHeight) }
            val tall = tallest(shown)
            shown.forEach { it.measure(exactly(wide), if (it is android.widget.Button) exactly(tall) else anyHeight) }
            // [pairedLast] beside the button before it when each fits in half the column on one
            // line and the second is a single pill: one row instead of two.
            val last = pairedLast
            val at = if (last == null) -1 else shown.indexOf(last)
            if (pairing && last != null && at >= 1 && !unbounded) {
                val first = shown[at - 1]
                val half = (wide - gap) / 2
                first.measure(anyWidth, anyHeight)
                last.measure(anyWidth, anyHeight)
                val fits = first.measuredWidth <= half && last.measuredWidth <= half
                if (fits) {
                    first.measure(exactly(half), exactly(tall))
                    last.measure(exactly(half), anyHeight)
                    if (last.measuredHeight <= tall && first.measuredHeight <= tall) pairFirst = first
                }
                if (paired) {
                    last.measure(exactly(half), exactly(tall))
                } else {
                    first.measure(exactly(wide), exactly(tall))
                    last.measure(exactly(wide), anyHeight)
                }
            }
            shown.forEach { width = max(width, it.measuredWidth) }
            if (paired) width = wide
            val rows = if (paired) shown.size - 1 else shown.size
            if (shown.isNotEmpty()) {
                height = topGap + gap * (rows - 1)
                // The paired row is one row tall.
                height += shown.filterNot { paired && it === last }.sumOf { it.measuredHeight }
            }
        }
        setMeasuredDimension(
            resolveSize(width + paddingLeft + paddingRight, widthMeasureSpec),
            resolveSize(height + paddingTop + paddingBottom, heightMeasureSpec),
        )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val inner = r - l - paddingLeft - paddingRight
        var y = paddingTop + topGap
        val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        if (!inRow) {
            val shown = shown()
            val first = pairFirst
            val last = pairedLast.takeIf { first != null }
            for (child in shown) {
                if (child === last) continue
                if (child === first && last != null) {
                    // In reading order: the first of the two at the start edge, the other after it.
                    var x = 0
                    for (half in listOf(first, last)) {
                        val left = if (rtl) paddingLeft + inner - x - half.measuredWidth else paddingLeft + x
                        half.layout(left, y, left + half.measuredWidth, y + half.measuredHeight)
                        x += half.measuredWidth + gap
                    }
                    y += max(first.measuredHeight, last.measuredHeight) + gap
                    continue
                }
                val x = if (rtl) paddingLeft + inner - child.measuredWidth else paddingLeft
                child.layout(x, y, x + child.measuredWidth, y + child.measuredHeight)
                y += child.measuredHeight + gap
            }
            wireFocus(shown)
            return
        }
        for (line in lines(shown(), inner)) {
            val height = lineHeight(line)
            var x = if (centred) ((inner - lineWidth(line)) / 2).coerceAtLeast(0) else 0
            for (child in line) {
                val left = if (rtl) paddingLeft + inner - x - child.measuredWidth else paddingLeft + x
                child.layout(left, y, left + child.measuredWidth, y + height)
                x += child.measuredWidth + gap
            }
            y += height + gap
        }
    }

    /**
     * Down from the button above a pair lands on the first of the two (Go back), not on whichever
     * is nearer its middle, and Up from either returns to it; Up from the button under the pair
     * lands on the first of the two as well, and Down from either reaches it. Left and Right move
     * between the two by position, which mirrors by itself on a right to left screen. Left clear
     * where there is no pair.
     */
    private fun wireFocus(shown: List<View>) {
        for (child in shown) {
            if (child.id == NO_ID) continue
            child.nextFocusDownId = NO_ID
            child.nextFocusUpId = NO_ID
        }
        val first = pairFirst ?: return
        val last = pairedLast ?: return
        val at = shown.indexOf(first)
        val above = shown.getOrNull(at - 1)
        val below = shown.getOrNull(at + 2)
        if (above != null && above.id != NO_ID) {
            if (first.id != NO_ID) above.nextFocusDownId = first.id
            if (first.id != NO_ID) first.nextFocusUpId = above.id
            if (last.id != NO_ID) last.nextFocusUpId = above.id
        }
        if (below != null && below.id != NO_ID) {
            if (first.id != NO_ID) below.nextFocusUpId = first.id
            if (first.id != NO_ID) first.nextFocusDownId = below.id
            if (last.id != NO_ID) last.nextFocusDownId = below.id
        }
    }

    /** The buttons cut into lines no wider than [width], in order. */
    private fun lines(shown: List<View>, width: Int): List<List<View>> {
        val lines = mutableListOf<MutableList<View>>()
        var used = 0
        for (child in shown) {
            val line = lines.lastOrNull()
            if (line == null || used + gap + child.measuredWidth > width) {
                lines += mutableListOf(child)
                used = child.measuredWidth
            } else {
                line += child
                used += gap + child.measuredWidth
            }
        }
        return lines
    }

    private fun lineWidth(line: List<View>): Int = line.sumOf { it.measuredWidth } + gap * (line.size - 1)

    private fun lineHeight(line: List<View>): Int = line.maxOf { it.measuredHeight }

    override fun generateLayoutParams(attrs: AttributeSet?): LayoutParams = MarginLayoutParams(context, attrs)

    override fun generateDefaultLayoutParams(): LayoutParams =
        MarginLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)

    override fun checkLayoutParams(p: LayoutParams?): Boolean = p is MarginLayoutParams

    override fun generateLayoutParams(p: LayoutParams?): LayoutParams = MarginLayoutParams(p)

    private fun shown(): List<View> = (0 until childCount).map(::getChildAt).filter { it.visibility != View.GONE }

    private companion object {
        /** Between one button and the next, down a column and along a row. */
        const val GAP_DP = 8f

        /** Between the words and the first button. */
        const val TOP_DP = 24f
    }
}
