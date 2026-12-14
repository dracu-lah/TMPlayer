package com.tmplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaName
import com.tmplayer.data.NameColour
import com.tmplayer.data.NameInitial
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.OnArt
import com.tmplayer.ui.theme.Scrims
import com.tmplayer.ui.theme.TmType

/**
 * What a [GeneratedCover] draws for one file, worked out once and remembered: the title to write,
 * the number in the file name, which of [CoverArt.Pairs] to paint, and the chat's initial where
 * the chat is not obvious from the screen.
 */
@Immutable
data class Cover(
    val title: String,
    val number: Int?,
    val pair: Int,
    val chatInitial: String? = null,
)

/** Tag for the large end-anchored initial or play glyph fallback on a [GeneratedCover]. */
const val COVER_MARK_TAG = "generated-cover-mark"

/** Tag for the foot [TitleMark] on a [GeneratedCover]. */
const val COVER_TITLE_TAG = "generated-cover-title"

/**
 * Designed cover v2 (T0.14) for an unmatched video with no picture:
 * - Tone-on-tone diagonal gradient from [NameColour] ([CoverArt.Pairs]), with a soft top-start light
 *   cached per size so a grid or a low-end TV stick pays no per-frame allocation and runs zero animation;
 * - One large initial in Manrope ExtraBold ([TmType.mark]) anchored to the logical end edge at low
 *   contrast (mirroring automatically in RTL), falling back to a play glyph when the title has no
 *   letters (digits or emoji only);
 * - The cleaned title set as a [TitleMark] over [Scrims.cardFoot] at the bottom-start across 16:9,
 *   2:3 and hero sizes from one drawing.
 */
@Composable
fun GeneratedCover(
    cover: Cover,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    showTitle: Boolean = true,
    playMark: Boolean = true,
    markBox: MarkBox? = null,
) {
    val (start, end) = CoverArt.Pairs[cover.pair.mod(CoverArt.Pairs.size)]
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val inset = if (compact) 8.dp else 12.dp
    val initial = remember(cover.title) { CoverArt.letterInitial(cover.title) }

    BoxWithConstraints(
        modifier
            .background(Brush.linearGradient(listOf(start, end)))
            .drawWithCache {
                val glowCenter = Offset(
                    x = if (rtl) size.width * 0.85f else size.width * 0.15f,
                    y = size.height * 0.12f,
                )
                val glow = Brush.radialGradient(
                    colors = listOf(OnArt.copy(alpha = GLOW_ALPHA), Color.Transparent),
                    center = glowCenter,
                    radius = maxOf(size.width, size.height) * 0.85f,
                )
                onDrawBehind { drawRect(glow) }
            },
    ) {
        val minDim = minOf(maxWidth, maxHeight)
        val resolvedBox = markBox ?: when {
            minDim >= 260.dp -> MarkBox.Hero
            else -> MarkBox.Card
        }

        if (playMark) {
            val markTint = OnArt.copy(alpha = WATERMARK_ALPHA)
            if (initial != null) {
                val fontSp = (minDim.value * 0.68f).coerceIn(36f, 220f).sp
                Box(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = inset)
                        .testTag(COVER_MARK_TAG),
                ) {
                    BasicText(
                        text = initial,
                        style = TmType.mark.copy(
                            color = markTint,
                            fontSize = fontSp,
                            lineHeight = fontSp,
                        ),
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                }
            } else {
                val glyphSize = (minDim * 0.44f).coerceIn(28.dp, 128.dp)
                Icon(
                    TmIcons.Play,
                    contentDescription = null,
                    tint = markTint,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = inset)
                        .size(glyphSize)
                        .testTag(COVER_MARK_TAG),
                )
            }
        }

        cover.chatInitial?.let { chatLetter ->
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(inset)
                    .size(if (compact) 20.dp else 24.dp)
                    .clip(CircleShape)
                    .background(OnArt.copy(alpha = CHAT_INITIAL_FILL_ALPHA)),
                contentAlignment = Alignment.Center,
            ) {
                Text(chatLetter, style = MaterialTheme.typography.labelSmall, color = OnArt, maxLines = 1)
            }
        }

        if (showTitle && cover.title.isNotBlank()) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(Scrims.CARD_FOOT_SHARE)
                    .background(Scrims.cardFoot),
            )
            val titleWidth = (maxWidth - inset * 2).coerceAtLeast(24.dp)
            if (TitleMarkRules.markable(cover.title)) {
                TitleMark(
                    name = cover.title,
                    box = resolvedBox,
                    maxWidth = titleWidth,
                    alignment = Alignment.BottomStart,
                    color = OnArt,
                    maxLines = if (compact) 2 else TitleMarkRules.MAX_LINES,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(inset)
                        .testTag(COVER_TITLE_TAG),
                )
            } else {
                Text(
                    text = cover.title.trim(),
                    style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                    color = OnArt,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(inset)
                        .testTag(COVER_TITLE_TAG),
                )
            }
        }
    }
}

/** [CoverArt.of] for [item], remembered for as long as the item is the same. */
@Composable
fun rememberCover(item: MediaItem, chatTitle: String? = null): Cover =
    remember(item.chatId, item.messageId, item.title, item.caption, chatTitle) { CoverArt.of(item, chatTitle) }

/** How a [Cover] is chosen: the pure half of [GeneratedCover], kept apart so it can be tested. */
object CoverArt {

    /**
     * Eight hand-tuned dark tone-on-tone pairs from [NameColour.Pairs], the lighter stop first:
     * indigo, teal, plum, rust, forest, sea blue, violet and olive. Every stop keeps white text at
     * 6.9:1 or better, so the title reads at 4.5:1 or better with or without the foot scrim.
     */
    val Pairs: List<Pair<Color, Color>> = NameColour.Pairs.map { (light, deep) -> Color(light) to Color(deep) }

    /** The cover for [item], with [chatTitle]'s initial where the screen does not say the chat. */
    fun of(item: MediaItem, chatTitle: String? = null): Cover =
        of(item.chatId, item.nameForParsing, item.caption, chatTitle, fallbackTitle = item.title)

    /**
     * The cover for the file called [name] in chat [chatId]. The title written on it is the name as
     * [MediaName] reads it ("Harbour Notes" from "Harbour.Notes.S01E03.1080p.mkv"), or
     * [fallbackTitle] when that comes out empty.
     */
    fun of(
        chatId: Long,
        name: String,
        caption: String? = null,
        chatTitle: String? = null,
        fallbackTitle: String = name,
    ): Cover {
        val parsed = MediaName.parse(name, caption)
        val title = parsed.title.ifBlank { fallbackTitle }
        return Cover(
            title = title,
            number = parsed.episode ?: numeral(name) ?: caption?.let(::numeral),
            pair = pairIndex(title),
            chatInitial = chatTitle?.let(NameInitial::of),
        )
    }

    /** Which of [Pairs] a title wears: [NameColour.indexOf] over the cleaned title, shared with the web app. */
    fun pairIndex(title: String): Int = NameColour.indexOf(TitleMarkRules.cleaned(title))

    /**
     * The single large initial for [title]: the first letter (with any combining marks) of the
     * cleaned title, upper case, or null when the name carries no letters (digits or emoji alone),
     * in which case [GeneratedCover] draws the play glyph instead.
     */
    fun letterInitial(title: String?): String? {
        val cleaned = TitleMarkRules.cleaned(title.orEmpty())
        if (cleaned.isEmpty()) return null
        var i = 0
        while (i < cleaned.length) {
            val c = cleaned[i]
            if (c.isHighSurrogate() && i + 1 < cleaned.length && cleaned[i + 1].isLowSurrogate()) {
                i += 2
                continue
            }
            if (c.isLetter()) {
                var end = i + 1
                while (end < cleaned.length && cleaned[end].isCombiningMark()) end++
                return cleaned.substring(i, end).uppercase()
            }
            i++
        }
        return null
    }

    /**
     * The number a course or a set of parts puts in its names: "Lecture 07" gives 7, "Part 4" 4,
     * "Chapter 12" 12. Episodes ("S01E03") are [MediaName]'s and are asked for there first; this is
     * for the words it does not read. Null when the name carries no such number.
     */
    fun numeral(name: String): Int? =
        NUMBERED.find(name.replace(SEPARATORS, " "))?.groupValues?.get(1)?.toIntOrNull()

    private fun Char.isCombiningMark(): Boolean = when (category) {
        CharCategory.NON_SPACING_MARK, CharCategory.COMBINING_SPACING_MARK, CharCategory.ENCLOSING_MARK -> true
        else -> false
    }

    private val SEPARATORS = Regex("""[._]+""")

    private val NUMBERED = Regex(
        """(?<!\p{L})(?:lecture|lect|lec|part|pt|chapter|chap|ch|lesson|class|module|session|unit|day|week|episode|ep)""" +
            """\s*[#:-]?\s*(\d{1,3})(?!\d)""",
        RegexOption.IGNORE_CASE,
    )
}

/** Low-contrast tone-on-tone opacity for the end-anchored initial or play glyph. */
internal const val WATERMARK_ALPHA = 0.14f

/** The light in the top start corner: enough to give the colour depth, never a bright spot. */
private const val GLOW_ALPHA = 0.10f

/** The chat's initial sits on a disc of white at this alpha. */
private const val CHAT_INITIAL_FILL_ALPHA = 0.18f
