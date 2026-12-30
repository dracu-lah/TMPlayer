package com.tmplayer.player

import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.View
import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.SubtitleView

/**
 * Subtitles in the small window (picture in picture). The full size share of the picture is a few
 * pixels there, so the text is sized from the window's height, with a floor, and made smaller where
 * a cue would take more than [MAX_LINES] lines. Under [MIN_WIDTH_DP] nothing could be read, and the
 * lines are hidden. Picture subtitles scale with the picture.
 */
@OptIn(UnstableApi::class)
object SubtitlePip {

    const val MIN_WIDTH_DP = 180
    const val MAX_LINES = 2
    private const val FLOOR_DP = 10f

    /** Text height as a share of the window's, at the Medium size. */
    private const val SHARE = 0.095f
    private const val MOST_SHARE = 0.15f
    private const val BOTTOM = 0.04f

    /** The room a line has, as a share of the window's width. */
    private const val LINE_WIDTH = 0.9f

    fun shown(widthPx: Int, density: Float): Boolean = widthPx >= MIN_WIDTH_DP * density - 0.5f

    /** The text size in pixels for [cues] in a window of [widthPx] by [heightPx]. */
    fun textPx(widthPx: Int, heightPx: Int, density: Float, style: SubtitleStyle, cues: List<Cue>): Float {
        val floor = FLOOR_DP * density
        var size = (heightPx * SHARE * style.cueScale).coerceAtMost(heightPx * MOST_SHARE).coerceAtLeast(floor)
        while (size > floor && cues.any { lines(it, size, (widthPx * LINE_WIDTH).toInt()) > MAX_LINES }) {
            size = (size * 0.9f).coerceAtLeast(floor)
        }
        return size
    }

    /** How many lines [cue] takes at [size] across [width]; none for a picture cue. */
    fun lines(cue: Cue, size: Float, width: Int): Int {
        val text = cue.text?.toString()?.takeIf { it.isNotEmpty() } ?: return 0
        if (width <= 0) return 0
        val paint = TextPaint().apply { textSize = size }
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, width).build().lineCount
    }

    /** Sets [view], which fills a picture [heightPx] high in a window [widthPx] wide, for the small window. */
    fun apply(view: SubtitleView, widthPx: Int, heightPx: Int, style: SubtitleStyle, cues: List<Cue>) {
        val density = view.resources.displayMetrics.density
        view.visibility = if (shown(widthPx, density)) View.VISIBLE else View.GONE
        // The file's own sizes are for a full screen.
        view.setApplyEmbeddedFontSizes(false)
        view.setFixedTextSize(TypedValue.COMPLEX_UNIT_PX, textPx(widthPx, heightPx, density, style, cues))
        view.setBottomPaddingFraction(BOTTOM)
    }
}
