package com.tmplayer.player

import android.content.Context
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.AttributeSet
import android.widget.TextView

/**
 * A file name laid out for a column of a fixed width: it breaks after an underscore, a dot or a
 * dash instead of in the middle of a word, and a name too long for [maxLines] lines loses its
 * middle, keeping the start (which video it is) and the end (the extension and the release group).
 *
 * A text line breaker has no break opportunity inside `The_Substitute_S01E02_1080p_AMZN_WEB_DL.mkv`
 * (an underscore is a letter to it), so the name ran to the edge of its column and was cut where
 * the pixels ran out: "WEB_D" over "L_MULTi" (2026-12-08). A zero width space after each
 * separator gives it somewhere to break. [TextView.setEllipsize] cannot help: START and MIDDLE
 * ellipsis work on a single line only.
 */
object FileNameFit {

    /** Zero width space: a place the line may break, drawn as nothing. */
    private const val BREAK = '​'
    private const val ELLIPSIS = "…"

    /** Where a name may break: after these. */
    private const val SEPARATORS = "_.-+ "

    /** [name] with a break opportunity after each separator, none after the last character. */
    fun breakable(name: String): String {
        val out = StringBuilder(name.length + name.length / 4)
        for ((i, c) in name.withIndex()) {
            out.append(c)
            if (c in SEPARATORS && i < name.length - 1 && name[i + 1] !in SEPARATORS) out.append(BREAK)
        }
        return out.toString()
    }

    /**
     * [name] ready to draw: breakable, and shortened in the middle until [fits] says the result
     * fits the lines it may have. [fits] gets the text exactly as it will be drawn and answers from
     * a real layout; it only has to be monotonic (a shorter text never fits worse).
     */
    fun fit(name: String, fits: (CharSequence) -> Boolean): CharSequence {
        val whole = breakable(name)
        if (name.isEmpty() || fits(whole)) return whole
        // The end keeps the extension and a few characters before it; the start gets the rest.
        val tailMin = (name.length - name.lastIndexOf('.').let { if (it < 0) name.length else it }).let { it + TAIL_BEFORE_EXTENSION }
        fun shorter(keep: Int): String {
            val tail = minOf(maxOf(tailMin, keep / 3), keep - 1).coerceAtLeast(0)
            val head = (keep - tail).coerceAtLeast(0)
            return breakable(name.substring(0, head)) + ELLIPSIS + breakable(name.substring(name.length - tail))
        }
        var low = 2
        var high = name.length - 1
        if (high < low || !fits(shorter(low))) return shorter(low.coerceAtMost(maxOf(high, 0)))
        // The most characters kept that still fit.
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (fits(shorter(mid))) low = mid else high = mid - 1
        }
        return shorter(low)
    }

    /** Characters kept before the extension at the end of a shortened name. */
    private const val TAIL_BEFORE_EXTENSION = 6

    /** Whether [text] takes at most [maxLines] lines of [width] pixels in [paint]. */
    fun fits(text: CharSequence, paint: TextPaint, width: Int, maxLines: Int): Boolean =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(1))
            .setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .build()
            .lineCount <= maxLines
}

/**
 * The failure sheet's file name: set with the plain name, drawn with [FileNameFit] at the width it
 * is given and the lines [setMaxLines] allows. Reads back as the name it was given for a screen
 * reader and for anything that asks its text.
 */
class FileNameView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : TextView(context, attrs) {

    private var name: CharSequence = ""
    private var drawn: CharSequence? = null
    private var lastWidth = -1
    private var lastLines = -1
    private var fitting = false

    init {
        breakStrategy = Layout.BREAK_STRATEGY_BALANCED
        hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
    }

    override fun setText(text: CharSequence?, type: BufferType?) {
        if (!fitting) {
            name = text ?: ""
            drawn = null
            contentDescription = name.takeIf { it.isNotEmpty() }
        }
        super.setText(text, type)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val mode = MeasureSpec.getMode(widthMeasureSpec)
        val limit = if (mode == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE else MeasureSpec.getSize(widthMeasureSpec)
        val room = (minOf(limit, if (maxWidth in 1 until Int.MAX_VALUE) maxWidth else Int.MAX_VALUE) - compoundPaddingLeft - compoundPaddingRight)
        if (name.isNotEmpty() && room in 1 until Int.MAX_VALUE && (drawn == null || room != lastWidth || maxLines != lastLines)) {
            val lines = maxLines.coerceAtLeast(1)
            val paint = paint
            drawn = FileNameFit.fit(name.toString()) { FileNameFit.fits(it, paint, room, lines) }
            lastWidth = room
            lastLines = maxLines
            fitting = true
            try {
                super.setText(drawn, BufferType.NORMAL)
            } finally {
                fitting = false
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
