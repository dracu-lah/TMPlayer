package com.tmplayer.player

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.children
import com.tmplayer.R
import kotlin.math.roundToInt

/**
 * The phone player's top bar: back, the name, the card. Where the name would get less than
 * [MIN_TITLE_DP] beside the two (an upright phone with cast and the version chip), it moves to a line
 * of its own under them, so the card keeps its whole width and More is never pushed off (round 22).
 */
class PlayerTopBar @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {

    /** The height the name's own line adds under the buttons, 0 while it stands beside them. */
    var onSecondLine: (Int) -> Unit = {}

    private var secondLine = 0

    private val titles: ViewGroup get() = findViewById(R.id.controls_top_titles)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val names = titles
        val shown = names.children.any { it.visibility != View.GONE && !(it as? TextView)?.text.isNullOrEmpty() }
        var line = 0
        if (shown && names.measuredWidth < (MIN_TITLE_DP * resources.displayMetrics.density).roundToInt()) {
            val room = MeasureSpec.makeMeasureSpec(measuredWidth - paddingLeft - paddingRight, MeasureSpec.EXACTLY)
            names.measure(room, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            line = names.measuredHeight
            // The bar measures the card after the weighted name, so with the bar's whole width: held
            // here to what is left beside back, where the version chip gives way.
            val card = getChildAt(childCount - 1)
            val gap = (card.layoutParams as MarginLayoutParams).marginStart
            val beside = MeasureSpec.getSize(room) - getChildAt(0).measuredWidth - gap
            card.measure(
                MeasureSpec.makeMeasureSpec(beside, MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(card.layoutParams.height, MeasureSpec.EXACTLY),
            )
            val buttons = children.filter { it !== names && it.visibility != View.GONE }.maxOf { it.measuredHeight }
            setMeasuredDimension(measuredWidth, paddingTop + buttons + line + paddingBottom)
        }
        if (line != secondLine) {
            secondLine = line
            post { onSecondLine(secondLine) }
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        if (secondLine == 0) return super.onLayout(changed, l, t, r, b)
        val names = titles
        val shown = children.filter { it !== names && it.visibility != View.GONE }.toList()
        val row = shown.maxOf { it.measuredHeight }
        val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        fun place(view: View, fromLeft: Boolean) {
            val x = if (fromLeft) paddingLeft else r - l - paddingRight - view.measuredWidth
            val y = paddingTop + (row - view.measuredHeight) / 2
            view.layout(x, y, x + view.measuredWidth, y + view.measuredHeight)
        }
        // Back at the start, the card at the end.
        place(shown.first(), fromLeft = !rtl)
        place(shown.last(), fromLeft = rtl)
        names.layout(paddingLeft, paddingTop + row, paddingLeft + names.measuredWidth, paddingTop + row + names.measuredHeight)
    }

    private companion object {
        const val MIN_TITLE_DP = 120
    }
}
