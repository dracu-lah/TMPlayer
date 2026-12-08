package com.tmplayer.player

import android.content.Context
import android.text.Layout
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.updateLayoutParams
import com.tmplayer.R
import com.tmplayer.data.FormFactor

/**
 * The loading and failure sheet in one of three shapes, chosen by the width it is given.
 *
 * A phone held sideways has around 390dp of height, and the sheet is a poster, a title, a message
 * and up to three buttons: stacked, that overflows and the buttons fall off the bottom of the
 * display. Side by side it is a picture on the left and everything readable on the right, with the
 * buttons in a row under the words. The same phone held upright is the opposite case: beside a
 * 176dp poster the words had about 145dp, the title ran out mid word and a two word button broke
 * over two lines, so there it stacks again, with a smaller poster than a television's, centred over
 * the same column of words and buttons. A television goes side by side too, at its own size: the
 * large poster and the name on the left, and on the right the message over the buttons in one
 * column, which is the direction a remote moves in. Stacked, as it was until 2026-10-23, a failure
 * with five ways out ran the last of them off the bottom of a 540dp screen while two thirds of
 * its width stood empty. In a column Go back and Save logs share one row under the others where
 * both fit ([SheetActions.pairing]).
 *
 * Decided at measure time by [StatusSheet] rather than once at startup: the player chooses its own
 * orientation and is not recreated when it changes, so the screen it was built against is regularly
 * not the screen it ends up on. Kept out of the activity so the render tests draw the sheet in the
 * shape the player gives it.
 */
object StatusSheetShape {

    enum class Shape {
        /** A television: the large poster beside the words, the buttons one under another. */
        Tv,

        /** A narrow handset: a smaller poster over the words, the buttons in a column. */
        Stacked,

        /** A wide handset: the poster beside the words, the buttons in one row of equal width under them. */
        SideBySide,
    }

    /**
     * The shape for a sheet [widthDp] wide.
     *
     * The width is the one the sheet is actually laid out in, which is the honest answer on almost
     * every phone. It is not on all of them: one test phone presents the player as a portrait
     * window rotated onto a landscape panel, so the views, the display metrics, the rotation and
     * Configuration.orientation all say a 393dp portrait while the sheet is plainly drawn sideways.
     * [askedSideways] covers that phone: when the player itself has asked for landscape, the screen
     * is sideways whatever the window claims, so the sheet goes side by side regardless of width.
     */
    fun choose(tv: Boolean, widthDp: Float, askedSideways: Boolean): Shape = when {
        tv -> Shape.Tv
        askedSideways || widthDp >= SIDE_BY_SIDE_MIN_WIDTH_DP -> Shape.SideBySide
        else -> Shape.Stacked
    }

    /**
     * [overlay] is `status_overlay` from activity_player.xml, or the sheet inside it; [widthDp] is
     * the width the sheet is laid out in.
     *
     * One page in every shape (2026-12-08, "not enough symmetry, looks broken"): two parts, the
     * picture with the video's name and the words with the buttons, each a fixed width, both centred
     * on one axis, the whole block centred on the screen so the margins to the left and the right
     * are the same. The width of the words is the width of the buttons and the width of the picture
     * ([columnWidthDp]), the words break evenly instead of leaving an orphan, the name breaks at
     * its underscores ([FileNameView]), and the icon starts where the title starts. Stacked, the
     * picture is centred over the same column.
     */
    fun apply(overlay: View, shape: Shape, widthDp: Float = Float.MAX_VALUE) {
        val sheet = overlay.findViewById<LinearLayout>(R.id.status_sheet) ?: return
        val column = overlay.findViewById<LinearLayout>(R.id.status_column) ?: return
        val side = overlay.findViewById<LinearLayout>(R.id.status_side) ?: return
        val sideBySide = shape == Shape.SideBySide || shape == Shape.Tv
        sheet.orientation = if (sideBySide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL

        val resources = overlay.resources
        val density = resources.displayMetrics.density
        fun px(dp: Float) = (dp * density).toInt()
        val poster = overlay.findViewById<ImageView>(R.id.status_poster)
        val name = overlay.findViewById<TextView>(R.id.status_name)
        val icon = overlay.findViewById<ImageView>(R.id.status_icon)

        val room = (widthDp - (sheet.paddingLeft + sheet.paddingRight) / density).coerceAtLeast(0f)
        val gap = when (shape) {
            Shape.Tv -> TV_GAP_DP
            Shape.SideBySide -> SIDE_GAP_DP
            Shape.Stacked -> 0f
        }
        val posterWidth = when (shape) {
            Shape.Tv -> columnWidthDp(room, gap, shared = true)
            Shape.SideBySide -> SIDE_POSTER_WIDTH_DP
            Shape.Stacked -> STACKED_POSTER_WIDTH_DP
        }
        val wordsWidth = when (shape) {
            Shape.Tv -> posterWidth
            Shape.SideBySide -> columnWidthDp(room - posterWidth, gap, shared = false, most = SIDE_COLUMN_DP)
            Shape.Stacked -> columnWidthDp(room, 0f, shared = false)
        }
        // Both parts are as wide as they are drawn, so nothing between them or beside them is slack.
        side.updateLayoutParams<LinearLayout.LayoutParams> {
            width = px(if (shape == Shape.Stacked) wordsWidth else posterWidth)
            marginEnd = px(gap)
            bottomMargin = if (shape == Shape.Stacked) px(STACK_GAP_DP) else 0
        }
        column.updateLayoutParams<LinearLayout.LayoutParams> {
            width = px(wordsWidth)
            weight = 0f
        }
        poster?.updateLayoutParams<LinearLayout.LayoutParams> {
            width = px(posterWidth)
            height = when (shape) {
                Shape.Tv -> px(posterWidth * POSTER_RATIO)
                Shape.SideBySide -> px(SIDE_POSTER_HEIGHT_DP)
                Shape.Stacked -> px(STACKED_POSTER_HEIGHT_DP)
            }
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = px(NAME_GAP_DP)
        }
        // Two lines at most, from the picture's own width, so the two read as one thing.
        name?.apply {
            maxLines = NAME_LINES
            gravity = if (shape == Shape.Stacked) Gravity.CENTER_HORIZONTAL else Gravity.START
        }
        name?.updateLayoutParams<LinearLayout.LayoutParams> {
            width = if (shape == Shape.Stacked) px(posterWidth.coerceAtLeast(wordsWidth)) else px(posterWidth)
            gravity = Gravity.CENTER_HORIZONTAL
        }
        // The same centre line for both parts, and the whole block in the middle of the sheet.
        sheet.gravity = Gravity.CENTER
        column.gravity = Gravity.START or Gravity.TOP
        side.gravity = if (shape == Shape.Stacked) Gravity.CENTER_HORIZONTAL else Gravity.START
        // The icon's drawing is inset from its box by the stroke and the margin of the artwork, so
        // it is pulled back by that much and its edge, not its box, lines up with the title's.
        icon?.updateLayoutParams<LinearLayout.LayoutParams> { marginStart = -px(ICON_INSET_DP) }
        // Evenly broken, no hyphens: a last line of one word under two long ones reads as a mistake.
        listOfNotNull<TextView>(
            overlay.findViewById(R.id.status_title),
            overlay.findViewById(R.id.status_meta),
            overlay.findViewById(R.id.status_text),
            overlay.findViewById(R.id.status_detail),
            overlay.findViewById(R.id.status_format),
        ).forEach {
            it.gravity = Gravity.START
            it.breakStrategy = Layout.BREAK_STRATEGY_BALANCED
            it.hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
        }
        // A row of equal buttons only where a phone held sideways has no height for a column.
        val actions = overlay.findViewById<SheetActions>(R.id.status_actions)
        actions?.inRow = shape == Shape.SideBySide
        actions?.centred = false
        // Go back and Save logs share a row under the other buttons where a column is kept.
        actions?.pairing = shape != Shape.SideBySide
        if (actions != null) {
            for (i in 0 until actions.childCount) {
                val button = actions.getChildAt(i) as? Button ?: continue
                button.minWidth = if (shape == Shape.SideBySide) px(ROW_BUTTON_MIN_WIDTH_DP) else 0
                button.minimumWidth = button.minWidth
                button.minHeight = px(BUTTON_HEIGHT_DP)
                button.minimumHeight = button.minHeight
                button.maxLines = 2
            }
        }
    }

    /**
     * The width of the words (and the buttons, and on a television the picture) in a [room] of dp:
     * [COLUMN_DP], or less on a screen that cannot afford it, on the 8 dp grid. [shared] is the
     * picture and the words splitting [room] after a [gap].
     */
    fun columnWidthDp(room: Float, gap: Float, shared: Boolean, most: Float = COLUMN_DP): Float {
        val share = if (shared) (room - gap) / 2 else room - gap
        return minOf(most, kotlin.math.floor(share / 8f) * 8f).coerceAtLeast(MIN_COLUMN_DP)
    }

    /**
     * The narrowest sheet that goes side by side. A phone held sideways is 640dp and up, and held
     * upright 360 to 430: at this width the words beside a 176dp poster still have about 300dp,
     * enough for the title on one line and the buttons in a row.
     */
    const val SIDE_BY_SIDE_MIN_WIDTH_DP = 560f

    /** The width of the words, of every button and, on a television, of the picture. */
    private const val COLUMN_DP = 360f
    private const val MIN_COLUMN_DP = 160f

    /** A sideways handset's words are wider: its buttons share one row, as wide as three labels. */
    private const val SIDE_COLUMN_DP = 640f

    /** The gap between the picture and the words, a television's wider than a handset's. */
    private const val TV_GAP_DP = 64f
    private const val SIDE_GAP_DP = 24f

    /** The television's picture is 16:9. */
    private const val POSTER_RATIO = 9f / 16f

    /** The picture's slice of a sideways handset's sheet, and the name that sits under it. */
    private const val SIDE_POSTER_WIDTH_DP = 176f
    private const val SIDE_POSTER_HEIGHT_DP = 99f
    private const val NAME_GAP_DP = 16f
    private const val NAME_LINES = 2

    /** An upright phone's poster: smaller than a television's, so the words and buttons fit under it. */
    private const val STACKED_POSTER_WIDTH_DP = 160f
    private const val STACKED_POSTER_HEIGHT_DP = 90f
    private const val STACK_GAP_DP = 24f

    /** Every button's least height, and the least width of one in a row. */
    private const val BUTTON_HEIGHT_DP = 48f
    private const val ROW_BUTTON_MIN_WIDTH_DP = 112f

    /** The warning's drawing starts this far inside its 40dp box (1.25 of 24 units: stroke included). */
    private const val ICON_INSET_DP = 2f
}

/**
 * `status_sheet`: the sheet that picks its own [StatusSheetShape.Shape] from the width it is
 * measured at, so the decision follows the space the sheet really has rather than what the
 * configuration says, and is made again whenever that space changes.
 */
class StatusSheet @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {

    private val tv = FormFactor.isTv(context)

    private var lastWidthDp = -1f

    /** The shape last applied; null until the first measure. */
    var shape: StatusSheetShape.Shape? = null
        private set

    /** Set by the player while it has asked for landscape ([StatusSheetShape.choose]). */
    var askedSideways: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val widthDp = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            resources.configuration.screenWidthDp.toFloat()
        } else {
            MeasureSpec.getSize(widthMeasureSpec) / resources.displayMetrics.density
        }
        val wanted = StatusSheetShape.choose(tv, widthDp, askedSideways)
        // Only on a change: the children's parameters are rewritten here, inside this measure, so
        // the pass that follows reads the new shape and the next one has nothing to redo.
        if (wanted != shape) {
            shape = wanted
            StatusSheetShape.apply(this, wanted, widthDp)
        } else if (widthDp != lastWidthDp) {
            StatusSheetShape.apply(this, wanted, widthDp)
        }
        lastWidthDp = widthDp
        // The picture's part is there only while it has something to show: with no poster and no
        // name an empty part would stand as a blank column and push the words off the middle.
        val side = findViewById<View>(R.id.status_side)
        val showSide = listOf(R.id.status_poster, R.id.status_name).any { findViewById<View>(it)?.visibility == View.VISIBLE }
        val wantSide = if (showSide) View.VISIBLE else View.GONE
        if (side != null && side.visibility != wantSide) side.visibility = wantSide
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
