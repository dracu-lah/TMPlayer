package com.tmplayer.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.util.AttributeSet
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import com.tmplayer.R
import com.tmplayer.i18n.Translator

/**
 * The number inside the skip buttons' arrow ([R.drawable.ic_seek_back], [R.drawable.ic_seek_forward]):
 * a view over the button's own arrow, with the same padding, that draws its text through [SkipGlyph]
 * so the figure is fitted to the arrow's circle, not to a text box.
 *
 * It was a plain centred TextView, which put the digits about 1.2 dp above the circle's centre,
 * against the arrowhead, and (at 14 dp on a television) wider than the circle's inner edge. A
 * TextView also keeps the size it is told; this one takes its size from the arrow, so the figure
 * is the same share of the circle at every button size and at every system font.
 */
class SeekFigureView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : TextView(context, attrs) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bounds = Rect()

    override fun onDraw(canvas: Canvas) {
        val label = text?.toString().orEmpty()
        val room = (width - paddingLeft - paddingRight).coerceAtLeast(0)
        val high = (height - paddingTop - paddingBottom).coerceAtLeast(0)
        val size = minOf(room, high).toFloat()
        if (label.isEmpty() || size <= 0f) return
        ink.typeface = paint.typeface
        ink.color = currentTextColor
        // The arrow is a square, fitted to the middle of the room the padding leaves (scaleType fitCenter).
        SkipGlyph.drawFigure(canvas, label, paddingLeft + (room - size) / 2f, paddingTop + (high - size) / 2f, size, ink, bounds)
    }
}

/**
 * Where the figure sits in the skip arrow, in one place for the button on the row and the picture-in-picture
 * window's button.
 *
 * The arrow is Material Symbols "replay" on a 24 unit square: a ring of outer radius 8 and inner radius 6,
 * centred at (12, 13), with the arrowhead standing in the ring's top, its flat edge at x = 12 from y = 1 to
 * y = 11. Digits centred on the ring's centre run into that arrowhead, so the figure is centred a little
 * lower, at (12, 14.2), and is at most 9 units wide and 5.2 high: inside the inner edge (12 wide) with
 * room at the sides, and under the arrowhead's tip (y = 11), a unit clear of it. The test that draws it (SkipGlyphRenderTest) measures
 * the pixels against these.
 */
object SkipGlyph {
    const val CENTRE_X = 12f / 24f
    const val CENTRE_Y = 14.2f / 24f
    const val MAX_WIDTH = 9.0f / 24f
    const val MAX_HEIGHT = 5.2f / 24f

    /** The size the figure is measured at before it is scaled to fit, in pixels. */
    private const val PROBE = 100f

    /**
     * Draws [label] with its ink centred at the figure's place in the square of side [size] whose top left
     * is ([left], [top]), as large as fits ([MAX_WIDTH], [MAX_HEIGHT]). [paint] carries the typeface and
     * colour; [scratch] is a rectangle to measure into.
     */
    fun drawFigure(canvas: Canvas, label: String, left: Float, top: Float, size: Float, paint: Paint, scratch: Rect) {
        if (label.isEmpty() || size <= 0f) return
        paint.textSize = PROBE
        paint.getTextBounds(label, 0, label.length, scratch)
        if (scratch.width() <= 0 || scratch.height() <= 0) return
        val fit = minOf(size * MAX_WIDTH / scratch.width(), size * MAX_HEIGHT / scratch.height())
        paint.textSize = PROBE * fit
        paint.getTextBounds(label, 0, label.length, scratch)
        canvas.drawText(label, left + size * CENTRE_X - scratch.exactCenterX(), top + size * CENTRE_Y - scratch.exactCenterY(), paint)
    }

    /**
     * The whole glyph as a white bitmap, for a place that takes a picture and not a view (the corner
     * window of Android 8 to 10). Null when the arrow cannot be loaded.
     */
    fun bitmap(context: Context, forward: Boolean, seconds: Int, sizePx: Int): Bitmap? {
        val arrow = AppCompatResources.getDrawable(context, if (forward) R.drawable.ic_seek_forward else R.drawable.ic_seek_back) ?: return null
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        arrow.setBounds(0, 0, sizePx, sizePx)
        arrow.draw(canvas)
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        }
        drawFigure(canvas, Translator.messages.formatter.number(seconds), 0f, 0f, sizePx.toFloat(), ink, Rect())
        return bitmap
    }
}
