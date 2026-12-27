package com.tmplayer.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.TmType
import com.tmplayer.ui.theme.joinsLetters

/** The box a [TitleMark] sits in, which sets how big its four steps are. */
enum class MarkBox { Hero, Detail, Card }

/** The rules of the mark, away from composition so they can be tested. */
object TitleMarkRules {
    const val MAX_LINES = 2

    /** Longest weighted length (see [weight]) of each of the first three steps; anything longer is step 3. */
    private val STEP_LIMITS = intArrayOf(14, 28, 48)

    private val SIZES = mapOf(
        MarkBox.Hero to intArrayOf(36, 30, 26, 22),
        MarkBox.Detail to intArrayOf(32, 27, 23, 20),
        MarkBox.Card to intArrayOf(18, 16, 14, 14),
    )

    private val YEAR = Regex("""\s*[(\[]\s*(?:19|20)\d{2}\s*[)\]]\s*$""")

    /** [raw] as written, with the whitespace tidied and a trailing year in brackets left off. */
    fun cleaned(raw: String): String = raw.trim().replace(Regex("\\s+"), " ").replace(YEAR, "").trim()

    /** True when [name] has a letter or digit to set; a name of emoji or marks alone is left to the designed cover. */
    fun markable(name: String): Boolean = cleaned(name).any { it.isLetterOrDigit() }

    /** CJK, Hangul and kana, which are about twice as wide as a Latin letter. */
    private fun wide(c: Char) = c in '\u2E80'..'\u9FFF' || c in '\u3040'..'\u30FF' || c in '\uAC00'..'\uD7AF' || c in '\u1100'..'\u11FF' || c in '\uFF00'..'\uFFEF'

    /** Indic and Southeast Asian scripts, whose letters carry marks that a tight tracking would crowd. */
    private fun marked(c: Char) = c in '\u0900'..'\u0FFF'

    /** The length the steps compare: a wide character counts twice, so a short Japanese title is not set as big as a short Latin one. */
    fun weight(text: String): Int = text.sumOf { if (wide(it)) 2 else 1 }

    /** 0 (short) to 3 (long): the step of the size for [text]. */
    fun step(text: String): Int {
        val w = weight(text)
        return STEP_LIMITS.indexOfFirst { w <= it }.let { if (it < 0) STEP_LIMITS.size else it }
    }

    fun size(text: String, box: MarkBox): TextUnit = (SIZES.getValue(box)[step(text)]).sp

    /**
     * The line's height in font sizes: scripts with marks over and under their letters, joined ones
     * and CJK are taller than Latin, and a tight line cuts their tops and feet, and a Latin descender.
     */
    fun lineHeight(text: String): Float =
        if (joinsLetters(text) || text.any { wide(it) || marked(it) }) 1.4f else 1.3f

    /** The mark's own 1 % tight tracking, but none where it would break joined or marked letters, or a right-to-left page. */
    fun tracking(text: String, rtl: Boolean): TextUnit =
        if (rtl || joinsLetters(text) || text.any { wide(it) || marked(it) }) 0.em else (-0.01).em
}

/**
 * The name of a video with no logo, set as a mark: the theme's display face in ExtraBold, as written
 * (no forced capitals), a size stepped by length for its [box], two lines at most with a balanced
 * wrap, the rest ellipsised. A name with nothing to set (see [TitleMarkRules.markable]) draws
 * nothing. Used by [com.tmplayer.ui.online.TitleArt] where there is no logo.
 */
@Composable
fun TitleMark(
    name: String,
    box: MarkBox,
    modifier: Modifier = Modifier,
    maxWidth: Dp = Dp.Unspecified,
    alignment: Alignment = Alignment.BottomStart,
    color: Color = Tone.text,
    maxLines: Int = TitleMarkRules.MAX_LINES,
    /** The name as laid out, for a caller that must know how tall this machine's fonts drew it. */
    onTextLayout: (TextLayoutResult) -> Unit = {},
) {
    if (!TitleMarkRules.markable(name)) return
    val text = TitleMarkRules.cleaned(name)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val size = TitleMarkRules.size(text, box)
    val style: TextStyle = TmType.mark.copy(
        color = color,
        fontSize = size,
        lineHeight = size * TitleMarkRules.lineHeight(text),
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
        letterSpacing = TitleMarkRules.tracking(text, rtl),
        lineBreak = LineBreak.Heading,
        textAlign = if (alignment == Alignment.BottomCenter || alignment == Alignment.Center) TextAlign.Center else TextAlign.Start,
    )
    Box(modifier.then(if (maxWidth.isSpecified) Modifier.widthIn(max = maxWidth) else Modifier), contentAlignment = alignment) {
        BasicText(text, style = style, maxLines = maxLines.coerceAtLeast(1), overflow = TextOverflow.Ellipsis, onTextLayout = onTextLayout)
    }
}
