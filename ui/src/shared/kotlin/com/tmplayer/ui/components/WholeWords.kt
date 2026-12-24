package com.tmplayer.ui.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp

/** The smallest share of its own size a name is drawn at to keep a long word whole. */
internal const val WHOLE_WORD_MIN_SCALE = 0.8f

private const val ELLIPSIS = "\u2026"

/** A word as far as a line may break it: at spaces and after a hyphen. */
private val WORDS = Regex("""[^\s-]+-?|-""")

/** Scripts that wrap between characters or by dictionary: their runs are not one word. */
private fun breaksInside(word: String): Boolean = word.any {
    it.code in 0x0E00..0x0EFF || it.code in 0x1000..0x109F || it.code in 0x1780..0x17FF ||
        it.code in 0x2E80..0x9FFF || it.code in 0xAC00..0xD7AF || it.code in 0xF900..0xFAFF || it.code in 0xFF00..0xFF60
}

/**
 * How to draw [text] in [maxWidth] so that no line breaks inside a word: the whole text smaller
 * when its longest word needs it, down to [WHOLE_WORD_MIN_SCALE]; a word still too long then ends
 * with dots. [widthOf] is a run's width at full size.
 */
internal fun fitWholeWords(text: String, maxWidth: Float, widthOf: (String) -> Float): Pair<String, Float> {
    val words = WORDS.findAll(text).map { it.value }.filterNot(::breaksInside).toList()
    val longest = words.maxOfOrNull(widthOf) ?: 0f
    if (longest <= maxWidth || maxWidth <= 0f) return text to 1f
    // A hair under the exact share: glyphs are not quite linear in the text size.
    val scale = maxOf(WHOLE_WORD_MIN_SCALE, maxWidth / longest * 0.97f)
    val cut = WORDS.replace(text) { match ->
        val word = match.value
        if (breaksInside(word) || widthOf(word) * scale <= maxWidth) return@replace word
        var end = word.length - 1
        while (end > 1 && widthOf(word.take(end) + ELLIPSIS) * scale > maxWidth) end--
        // Never half of a surrogate pair.
        if (end > 0 && word[end - 1].isHighSurrogate()) end--
        word.take(end) + ELLIPSIS
    }
    return cut to scale
}

/** A name centred over or under a picture [width] wide, broken between words only ([fitWholeWords]). */
@Composable
fun WholeWordsText(
    text: String,
    width: Dp,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    fontWeight: androidx.compose.ui.text.font.FontWeight? = null,
    minLines: Int = 1,
    maxLines: Int = 2,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val drawn = if (fontWeight == null) style else style.copy(fontWeight = fontWeight)
    val (shown, scale) = remember(text, width, drawn, density.density, density.fontScale) {
        val room = with(density) { width.roundToPx() }.toFloat()
        fitWholeWords(text, room) { measurer.measure(it, drawn, maxLines = 1, softWrap = false).size.width.toFloat() }
    }
    Text(
        shown,
        // A screen reader says the whole name.
        modifier = if (shown == text) modifier else modifier.semantics { contentDescription = text },
        style = if (scale == 1f) drawn else drawn.copy(fontSize = drawn.fontSize * scale),
        color = color,
        textAlign = TextAlign.Center,
        minLines = minLines,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}
