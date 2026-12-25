package com.tmplayer.ui.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.takeOrElse

/**
 * A title that never breaks inside a word: where a word is wider than the line ("Notification / s"
 * in Settings' narrow list, phone round of build 17) the letters step down until it fits, and at the
 * smallest step the title stands on one line and ends in dots.
 */
@Composable
fun WholeWordsText(text: AnnotatedString, maxLines: Int, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    val style = androidx.compose.material3.LocalTextStyle.current
    var scale by remember(text, style) { mutableFloatStateOf(1f) }
    // The line width the letters last stepped down for: a wider one (a window made larger) starts again.
    val steppedAt = remember(text, style) { intArrayOf(0) }
    val last = scale <= SMALLEST
    Text(
        text,
        modifier = modifier,
        color = color,
        style = if (scale == 1f) style else style.copy(fontSize = style.fontSize.takeOrElse { DEFAULT_SIZE } * scale, lineHeight = if (style.lineHeight.isSp) style.lineHeight * scale else 1.3.em),
        maxLines = if (last) 1 else maxLines,
        softWrap = !last,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = {
            val width = it.layoutInput.constraints.maxWidth
            if (scale < 1f && width > steppedAt[0]) {
                steppedAt[0] = width
                scale = 1f
            } else if (!last && breaksInsideAWord(it)) {
                steppedAt[0] = width
                scale = (scale - STEP).coerceAtLeast(SMALLEST)
            }
        },
    )
}

/** Whether a line of [layout] ends between two letters of one word; scripts written without spaces do not count. */
internal fun breaksInsideAWord(layout: TextLayoutResult): Boolean {
    val text = layout.layoutInput.text.text
    return (0 until layout.lineCount - 1).any { line ->
        val end = layout.getLineEnd(line)
        end in 1 until text.length && spaced(text[end - 1]) && spaced(text[end])
    }
}

/** A letter or digit of a script that puts spaces between words: below the CJK blocks. */
private fun spaced(c: Char): Boolean = c.isLetterOrDigit() && c.code < FIRST_UNSPACED

/** The size of text where no theme names one. */
private val DEFAULT_SIZE = 16.sp // size-ok: the fallback for text no theme gives a size

private const val FIRST_UNSPACED = 0x2E80
private const val SMALLEST = 0.75f
private const val STEP = 0.05f
