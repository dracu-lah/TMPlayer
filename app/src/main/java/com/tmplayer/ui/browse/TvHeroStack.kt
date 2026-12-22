package com.tmplayer.ui.browse

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas as GraphicsCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.online.HeroLogoPicture
import com.tmplayer.ui.online.HeroLogoState
import com.tmplayer.ui.online.HERO_LOGO_MAX_WIDTH
import com.tmplayer.ui.online.heroLogoBox
import com.tmplayer.ui.theme.TmType
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.joinsLetters
import kotlin.math.ceil
import kotlin.math.roundToInt

/*
 * The words of the television's Home hero: the title (its logo, or the name in type), one line of
 * facts and a few lines of the description, stacked from the buttons up with the same step of 18 dp
 * between the ink of each pair (TH-1, private/plans/tv-hero). "Ink" is the cap top of a text's first
 * line to the baseline of its last; a logo's and a block's ink is its box.
 */

/** Between the ink of each pair. */
internal val HERO_STEP = 18.dp

/** The words' width, and the facts line's before genres give way. */
internal val HERO_WORDS_WIDTH = 448.dp
internal val HERO_FACTS_WIDTH = 520.dp

/** The most the body text grows with the system font, and the most the name does. */
internal const val HERO_WORDS_MAX_SCALE = 1.3f
internal const val HERO_NAME_MAX_SCALE = 1.15f

/** The held logo's still block, and the least a logo gives up to before the description does. */
internal val HERO_BLOCK_WIDTH = 260.dp
internal val HERO_BLOCK_HEIGHT = 56.dp

/** A Latin cap's height as a share of the font size; marked scripts reach over and under by [MARKED_EXTRA] more. */
private const val CAP = 0.72f
private const val MARKED_EXTRA = 0.10f

/** The name's four sizes in sp: up to 14 letters on one line, 34 on two, 52 on two, longer on three. */
internal val HERO_NAME_SIZES = floatArrayOf(44f, 38f, 30f, 24f)
internal val HERO_NAME_LINES = intArrayOf(1, 2, 2, 3)
private val NAME_LENGTHS = intArrayOf(14, 34, 52)

/** The smallest a single word wider than the column is shrunk to. */
private const val NAME_MIN_SP = 20f

private const val MARKED_NAME_SCALE = 0.86f

/** A letter of a script whose marks reach past the cap and the baseline, or which is written joined. */
internal fun heroMarked(text: String): Boolean = joinsLetters(text) || text.any { it in '\u0900'..'\u0FFF' }

private fun wideLetter(c: Char) = c in '\u2E80'..'\u9FFF' || c in '\uAC00'..'\uD7AF' || c in '\u1100'..'\u11FF' || c in '\uFF00'..'\uFF60'

/** Which of [HERO_NAME_SIZES] a name starts at; a wide letter counts twice. */
internal fun heroNameStep(name: String): Int {
    val length = name.sumOf { c -> if (wideLetter(c)) 2 else 1 }
    val at = NAME_LENGTHS.indexOfFirst { length <= it }
    return if (at < 0) NAME_LENGTHS.size else at
}

private val HANGING = charArrayOf('g', 'j', 'p', 'q', 'y', 'Q', 'J', ',', ';', '(', ')', '[', ']')

/** What the hero fits into its height: the lines of the description and how the title is drawn. */
internal data class HeroFit(
    val descLines: Int,
    val logoRoom: Float,
    val nameSp: Float,
    val nameLines: Int,
)

/**
 * What gives way when the height is short, in this order: the third line of the description, the
 * name's size, the logo down to [blockHeight], the second line of the description, then the name's
 * own lines. [available] is the height from the top limit to the foot of the words, [facts] the facts
 * line's cap height (0 with none), [desc] the ink height of that many description lines (0 lines for
 * none), [nameInk] the ink height of the name at a step and line limit, [logoFull] the logo's height
 * with all the room there is (0 with no logo). Everything in pixels.
 */
internal fun heroFit(
    available: Float,
    step: Float,
    facts: Float,
    descWanted: Int,
    descReserved: Int,
    desc: (Int) -> Float,
    logoFull: Float,
    blockHeight: Float,
    nameStart: Int,
    nameInk: (size: Int, lines: Int) -> Float,
    isName: Boolean,
): HeroFit {
    fun under(lines: Int): Float = (if (lines > 0) desc(lines) + step else 0f) + (if (facts > 0f) facts + step else 0f)
    var lines = if (descReserved > 0) descReserved else descWanted
    var size = nameStart
    var nameLines = HERO_NAME_LINES[size]
    if (isName) {
        fun tooTall() = under(lines) + nameInk(size, nameLines) > available
        if (descReserved == 0 && lines > 2 && tooTall()) lines = 2
        while (tooTall() && size < HERO_NAME_SIZES.lastIndex) {
            size++
            nameLines = HERO_NAME_LINES[size]
        }
        if (descReserved == 0 && lines > 1 && tooTall()) lines = 1
        while (tooTall() && nameLines > 1) nameLines--
    } else if (logoFull > 0f) {
        if (descReserved == 0 && lines > 2 && under(lines) + logoFull > available) lines = 2
        if (descReserved == 0 && lines > 1 && available - under(lines) < minOf(blockHeight, logoFull)) lines = 1
    }
    return HeroFit(lines, available - under(lines), HERO_NAME_SIZES[size], nameLines)
}

/**
 * The column of the glyph that first has ink at the start edge of [first] as [style] draws it, so the
 * text is moved back by it and its ink, not its advance box, stands on the edge.
 */
private fun inkShift(measurer: TextMeasurer, first: String, style: TextStyle, density: Density, rtl: Boolean): Int {
    if (first.isBlank()) return 0
    val laid = measurer.measure(first, style, softWrap = false, maxLines = 1)
    val w = laid.size.width
    val h = laid.size.height
    if (w <= 0 || h <= 0 || w > 1000 || h > 1000) return 0
    val bitmap = ImageBitmap(w, h)
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, GraphicsCanvas(bitmap), Size(w.toFloat(), h.toFloat())) {
        drawText(laid, color = Color.Black)
    }
    val pixels = IntArray(w * h)
    bitmap.readPixels(pixels)
    for (i in 0 until w) {
        val x = if (rtl) w - 1 - i else i
        for (y in 0 until h) if ((pixels[y * w + x] ushr 24) > 127) return i.coerceAtMost(w / 3)
    }
    return 0
}

private fun firstLetter(text: String): String =
    if (text.isEmpty()) "" else text.substring(0, if (text.length > 1 && text[0].isHighSurrogate()) 2 else 1)

@Composable
private fun rememberInkShift(text: String, style: TextStyle): Int {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val first = firstLetter(text)
    // A line that reads the other way starts with its last letter here: left where it falls.
    if (rtl && !joinsLetters(first) && first.none { it in '\u0590'..'\u08FF' }) return 0
    return remember(first, style, density, rtl) { runCatching { inkShift(measurer, first, style, density, rtl) }.getOrDefault(0) }
}

private enum class Slot { Title, Facts, Description }

/** Where a placed child's ink starts and ends within it, in pixels, and how far it is moved to stand on the edge. */
private class InkBox(val top: Float, val bottom: Float, val shift: Int)

/**
 * The hero's words. [bottom] is where the last line's baseline stands, [topLimit] how high the logo
 * may reach, both from the top of the layout, which fills the height it is given.
 */
@Composable
internal fun HeroStack(
    title: String,
    logo: HeroLogoState,
    facts: HeroFacts,
    description: String,
    /** Lines kept for a description still on its way; 0 once it is known. */
    reservedLines: Int,
    bottom: Dp,
    topLimit: Dp,
    modifier: Modifier = Modifier,
    /** Keep the facts line's place while the answer is on its way. */
    reserveFacts: Boolean = false,
) {
    val density = LocalDensity.current
    val scale = density.fontScale.coerceAtMost(HERO_WORDS_MAX_SCALE)
    CompositionLocalProvider(LocalDensity provides Density(density.density, scale)) {
        HeroStackContent(title, logo, facts, description, reservedLines, bottom, topLimit, modifier, scale, reserveFacts)
    }
}

@Composable
private fun HeroStackContent(
    title: String,
    logo: HeroLogoState,
    facts: HeroFacts,
    description: String,
    reservedLines: Int,
    bottom: Dp,
    topLimit: Dp,
    modifier: Modifier,
    fontScale: Float,
    reserveFacts: Boolean,
) {
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val measurer = rememberTextMeasurer()
    val marked = remember(title, description) { heroMarked(title + description) }
    val extra = if (marked) MARKED_EXTRA else 0f
    // Lines hug the start edge of the page, whatever the direction of their own words.
    val align = if (rtl) TextAlign.Right else TextAlign.Left

    val descStyle = MaterialTheme.typography.bodyLarge.copy(
        fontSize = 16.sp,
        lineHeight = if (heroMarked(description)) 26.sp else 24.sp,
        fontWeight = FontWeight.Medium,
        color = Tone.soft,
        textAlign = align,
        lineBreak = LineBreak.Paragraph,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )
    val factsStyle = MaterialTheme.typography.bodyLarge.copy(
        fontSize = 16.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Medium,
        color = Tone.text,
        fontFeatureSettings = "tnum",
    )
    // The name grows with the font to 1.15 only: its sizes are scaled back from the body's.
    val nameScale = minOf(fontScale, HERO_NAME_MAX_SCALE) / fontScale
    val nameBase = TmType.mark.copy(
        fontWeight = FontWeight.Bold,
        color = Tone.text,
        textAlign = align,
        lineBreak = LineBreak.Heading,
        hyphens = Hyphens.Auto,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
        letterSpacing = if (rtl || heroMarked(title) || title.any(::wideLetter)) 0.em else (-0.012).em,
    )
    fun nameStyle(sp: Float): TextStyle {
        val size = sp * nameScale * if (heroMarked(title)) MARKED_NAME_SCALE else 1f
        return nameBase.copy(fontSize = size.sp, lineHeight = (size * if (heroMarked(title)) 1.38f else 1.14f).sp)
    }

    val widthPx = with(density) { HERO_WORDS_WIDTH.roundToPx() }
    val bottomPx = with(density) { bottom.toPx() }
    val topPx = with(density) { topLimit.toPx() }
    val stepPx = with(density) { HERO_STEP.toPx() }
    val sizePx = with(density) { 16.sp.toPx() }
    val descLh = with(density) { descStyle.lineHeight.toPx() }

    val descWanted = remember(description, descStyle, widthPx) {
        if (description.isBlank()) 0 else measurer.measure(description, descStyle, constraints = Constraints(maxWidth = widthPx), maxLines = 3).lineCount
    }
    val reserved = if (reservedLines > 0) reservedLines else 0
    // One long word shrinks the name until it fits the column.
    val wordScale = remember(title, widthPx, density) {
        val word = title.split(' ').maxByOrNull { it.length }.orEmpty()
        val w = if (word.isEmpty()) 0 else measurer.measure(word, nameStyle(HERO_NAME_SIZES[heroNameStep(title)]), softWrap = false).size.width
        if (w > widthPx && w > 0) widthPx / w.toFloat() else 1f
    }
    fun nameStyleFit(sp: Float) = nameStyle((sp * wordScale).coerceAtLeast(minOf(sp, NAME_MIN_SP)))

    fun nameLayout(sp: Float, lines: Int) =
        measurer.measure(title, nameStyleFit(sp), overflow = TextOverflow.Ellipsis, maxLines = lines, constraints = Constraints(maxWidth = widthPx))

    fun nameInk(index: Int, lines: Int): Float {
        val style = nameStyleFit(HERO_NAME_SIZES[index])
        val laid = nameLayout(HERO_NAME_SIZES[index], lines)
        val px = with(density) { style.fontSize.toPx() }
        return laid.lastBaseline - laid.firstBaseline + (CAP + extra) * px
    }

    val logoRatio = (logo as? HeroLogoState.Shown)?.logo?.ratio
    val logoFull = logoRatio?.let { heroLogoBox(it, Float.POSITIVE_INFINITY) }?.let { with(density) { it.height.dp.toPx() } } ?: 0f
    val blockPx = with(density) { HERO_BLOCK_HEIGHT.toPx() }
    val isName = logo == HeroLogoState.Name && title.isNotBlank()
    val line = !facts.isEmpty || reserveFacts
    val fit = heroFit(
        available = bottomPx - topPx,
        step = stepPx,
        facts = if (!line) 0f else (CAP + extra) * sizePx,
        descWanted = descWanted,
        descReserved = reserved,
        desc = { n -> (n - 1) * descLh + (CAP + extra) * sizePx },
        logoFull = if (logo == HeroLogoState.Held) blockPx else logoFull,
        blockHeight = blockPx,
        nameStart = heroNameStep(title),
        nameInk = ::nameInk,
        isName = isName,
    )

    val descShown = fit.descLines > 0 && (description.isNotBlank() || reserved > 0)
    val nameStyle = nameStyleFit(fit.nameSp)
    val hangs = isName && remember(title, nameStyle, fit.nameLines, widthPx) {
        val laid = nameLayout(fit.nameSp, fit.nameLines)
        val last = laid.lineCount - 1
        title.substring(laid.getLineStart(last).coerceIn(0, title.length), laid.getLineEnd(last).coerceIn(0, title.length)).any { it in HANGING }
    }
    val nameShift = if (isName) rememberInkShift(title, nameStyle) else 0
    val factsShift = if (!facts.isEmpty) rememberInkShift(listOfNotNull(facts.kind, facts.year, facts.genres.firstOrNull(), facts.length, facts.rating).firstOrNull().orEmpty(), factsStyle) else 0
    val descShift = if (descShown) rememberInkShift(description, descStyle) else 0

    Layout(
        modifier = modifier,
        content = {
            when (logo) {
                HeroLogoState.Held -> Spacer(
                    Modifier.layoutId(Slot.Title).testTag(HERO_HELD_TAG).size(HERO_BLOCK_WIDTH, HERO_BLOCK_HEIGHT)
                        .background(Tone.surfaceHigh.copy(alpha = 0.6f), androidx.compose.foundation.shape.RoundedCornerShape(com.tmplayer.ui.theme.Corner.Medium)),
                )
                HeroLogoState.Name -> if (title.isNotBlank()) {
                    Text(title, Modifier.layoutId(Slot.Title), style = nameStyle, maxLines = fit.nameLines, overflow = TextOverflow.Ellipsis)
                }
                is HeroLogoState.Shown -> HeroLogoImage(logo.logo, title, fit.logoRoom, Modifier.layoutId(Slot.Title))
            }
            if (!facts.isEmpty) {
                HeroFactsLine(facts, factsStyle, Modifier.layoutId(Slot.Facts))
            } else if (reserveFacts) {
                Text(" ", Modifier.layoutId(Slot.Facts).clearAndSetSemantics { }, style = factsStyle)
            }
            if (descShown) {
                Text(
                    description.ifBlank { " " },
                    Modifier.layoutId(Slot.Description).then(if (description.isBlank()) Modifier.clearAndSetSemantics { } else Modifier),
                    style = descStyle,
                    minLines = fit.descLines,
                    maxLines = fit.descLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
    ) { measurables, constraints ->
        val height = constraints.maxHeight
        val widest = with(density) { HERO_FACTS_WIDTH.roundToPx() }.coerceAtMost(constraints.maxWidth)
        fun measured(slot: Slot): Placeable? = measurables.firstOrNull { it.layoutId == slot }?.measure(
            Constraints(maxWidth = if (slot == Slot.Facts) widest else widthPx.coerceAtMost(constraints.maxWidth)),
        )
        val desc = measured(Slot.Description)
        val facts1 = measured(Slot.Facts)
        val head = measured(Slot.Title)
        val placed = mutableListOf<Pair<Placeable, Int>>()
        val xs = mutableListOf<Int>()
        var y = bottomPx
        fun up(p: Placeable?, ink: (Placeable) -> InkBox) {
            if (p == null) return
            val box = ink(p)
            val top = (y - box.bottom).roundToInt()
            placed += p to top
            xs += -box.shift
            y = top + box.top - stepPx
        }
        up(desc) {
            val first = it[FirstBaseline].toFloat()
            InkBox(first - (CAP + extra) * sizePx, first + (fit.descLines - 1) * descLh, descShift)
        }
        up(facts1) {
            val first = it[FirstBaseline].toFloat()
            InkBox(first - (CAP + extra) * sizePx, first, factsShift)
        }
        up(head) {
            if (isName) {
                val px = nameStyle.fontSize.toPx()
                val below = (if (hangs) MARKED_EXTRA else 0f) * px + extra * px
                InkBox(it[FirstBaseline] - (CAP + extra) * px, it[LastBaseline] + below, nameShift)
            } else {
                InkBox(0f, it.height.toFloat(), 0)
            }
        }
        layout(constraints.maxWidth, height) {
            placed.forEachIndexed { i, (p, top) -> p.placeRelative(xs[i], top) }
        }
    }
}

internal const val HERO_HELD_TAG = "heroLogoHeld"
internal const val HERO_LOGO_TAG = "heroLogo"

/** The logo, its ink box exactly the node's, lifted or darkened where it would not read on the page. */
@Composable
private fun HeroLogoImage(logo: HeroLogoPicture, title: String, room: Float, modifier: Modifier) {
    val density = LocalDensity.current
    val box = heroLogoBox(logo.ratio, with(density) { room.toDp().value }) ?: return
    val dark = Tone.background.luminance() < 0.5f
    val filter = remember(logo, dark) {
        when {
            dark && logo.dark -> ColorFilter.colorMatrix(
                ColorMatrix(
                    floatArrayOf(
                        LIFT, 0f, 0f, 0f, 255f * 0.84f,
                        0f, LIFT, 0f, 0f, 255f * 0.85f,
                        0f, 0f, LIFT, 0f, 255f * 0.86f,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                ),
            )
            !dark && logo.bright -> ColorFilter.colorMatrix(
                ColorMatrix(floatArrayOf(0.25f, 0f, 0f, 0f, 0f, 0f, 0.25f, 0f, 0f, 0f, 0f, 0f, 0.25f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)),
            )
            else -> null
        }
    }
    val painter = remember(logo) {
        BitmapPainter(logo.picture, IntOffset(logo.left, logo.top), IntSize(logo.width, logo.height), com.tmplayer.data.Thumbnails.drawFilter)
    }
    androidx.compose.foundation.Image(
        painter = painter,
        contentDescription = title,
        modifier = modifier.testTag(HERO_LOGO_TAG).size(box.width.dp, box.height.dp),
        contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
        colorFilter = filter,
    )
}

private const val LIFT = 0.16f

private val DOT_GAP_FACTS = 10.dp

/** One line: parts set apart by a small dot, the time left after its bar, the rating last after a star. */
@Composable
private fun HeroFactsLine(facts: HeroFacts, style: TextStyle, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val max = with(density) { HERO_FACTS_WIDTH.toPx() }
    // Over the width: the second genre goes, then the genre.
    val genres = remember(facts, style, density) {
        fun width(count: Int): Float {
            val parts = listOfNotNull(facts.kind, facts.year, facts.genres.take(count).joinToString(", ").ifEmpty { null }, facts.length, facts.rating)
            var total = parts.sumOf { measurer.measure(it, style, softWrap = false).size.width }.toFloat()
            with(density) {
                total += (parts.size - 1).coerceAtLeast(0) * 24.dp.toPx()
                if (facts.progress != null) total += 74.dp.toPx()
                if (facts.rating != null) total += 20.dp.toPx()
            }
            return total
        }
        var count = facts.genres.size
        while (count > 0 && width(count) > max) count--
        facts.genres.take(count).joinToString(", ").ifEmpty { null }
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        var any = false
        @Composable
        fun dot() {
            if (any) {
                Canvas(Modifier.size(DOT_GAP_FACTS * 2 + 4.dp, 4.dp)) {
                    drawCircle(style.color.copy(alpha = 0.55f), radius = 2.dp.toPx(), center = center)
                }
            }
            any = true
        }
        listOfNotNull(facts.kind, facts.year, genres).forEach {
            dot()
            Text(it, style = style, maxLines = 1, softWrap = false)
        }
        facts.length?.let {
            dot()
            facts.progress?.let { share ->
                val ink = style.color
                val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                Spacer(
                    Modifier.size(64.dp, 4.dp).drawBehind {
                        val r = CornerRadius(size.height / 2f)
                        drawRoundRect(ink.copy(alpha = 0.3f), cornerRadius = r)
                        val filled = size.width * share
                        drawRoundRect(ink, Offset(if (rtl) size.width - filled else 0f, 0f), Size(filled, size.height), r)
                    },
                )
                Spacer(Modifier.width(10.dp))
            }
            Text(it, style = style, maxLines = 1, softWrap = false)
        }
        facts.rating?.let {
            dot()
            val spoken = facts.ratingSpoken ?: it
            Row(Modifier.clearAndSetSemantics { contentDescription = spoken }, verticalAlignment = Alignment.CenterVertically) {
                Icon(TmIcons.Star, contentDescription = null, tint = style.color, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
                Text(it, style = style, maxLines = 1, softWrap = false)
            }
        }
    }
}
