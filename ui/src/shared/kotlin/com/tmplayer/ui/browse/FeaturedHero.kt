package com.tmplayer.ui.browse

import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Rect
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FeaturedPick
import com.tmplayer.data.SeriesShelf
import com.tmplayer.i18n.Messages
import com.tmplayer.online.MetaExtras
import com.tmplayer.online.MetaInfo
import com.tmplayer.online.MetaScore
import com.tmplayer.online.withProviderScore
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.online.RatingLine
import com.tmplayer.ui.online.StarRating
import com.tmplayer.ui.online.rememberMetaExtras
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Space
import com.tmplayer.ui.theme.boundedRedraw
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.rememberMotionAllowed
import com.tmplayer.ui.theme.rememberReducedMotion

/*
 * What the Home carousel says under a page's name on every device, after Reelbox's hero: a line of
 * facts (Film or Series, the year, two genres, the length or the seasons), the first few sites'
 * scores with their marks, and a few lines of the overview, and the row of dots that says which
 * page is up.
 */

/**
 * "Film  ·  2026  ·  Drama, Thriller  ·  2h 02m", or "Series  ·  2024  ·  Crime  ·  3 seasons":
 * the kind, the year (the provider's, else the name's), up to two genres and a film's length or a
 * show's seasons where the provider's [extras] know them. A film with no answer still has its
 * length from Telegram. With [leftSec] (a video or a show's episode being watched,
 * [SeriesWatch.leftSec]) the time left stands in place of the length or seasons:
 * "Film  ·  2021  ·  1h 56m left".
 */
fun featuredFactsLine(pick: FeaturedPick, meta: MetaInfo?, extras: MetaExtras?, s: Messages, leftSec: Long? = null): String {
    val facts = featuredFacts(pick, meta, extras, s, leftSec)
    return listOfNotNull(facts.kind, facts.year, facts.genres.joinToString(", ").ifEmpty { null }, facts.length)
        .joinToString(FACTS_SEPARATOR)
}

/** The parts of [featuredFactsLine], apart so a row with no room for all of them can drop some. */
private class FeaturedFacts(val kind: String, val year: String?, val genres: List<String>, val length: String?)

private fun featuredFacts(pick: FeaturedPick, meta: MetaInfo?, extras: MetaExtras?, s: Messages, leftSec: Long?): FeaturedFacts {
    val series = pick.series
    val item = pick.item
    val year = meta?.year ?: item.titleYear ?: SeriesShelf.episodeOf(item).year
    val length = if (leftSec != null && leftSec > 0) {
        s.browseTimeLeft(s.formatter.duration(leftSec))
    } else if (series != null) {
        (extras?.seasons ?: series.seasons.count { it.number > 0 }.takeIf { it > 1 })?.let { s.metadataSeasons(it) }
    } else {
        (extras?.runtimeMin?.let { it * 60L } ?: item.durationSec.toLong().takeIf { it > 0 })?.let { s.formatter.duration(it) }
    }
    return FeaturedFacts(
        if (pick.isShow) s.homeFeaturedSeries else s.homeFeaturedFilm,
        year?.toString(),
        extras?.genres.orEmpty().take(2).filter { it.isNotBlank() },
        length,
    )
}

/**
 * A phone's facts and score on one line: the star and the figure, the year, Film or Series, up to
 * two genres and the length. Where that is too wide the second genre goes, then the first, then
 * Film or Series; never the score, the year or the length. Only a line that still does not fit
 * (very large text on a narrow phone) goes on to a second one.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScoredFacts(facts: FeaturedFacts, score: MetaScore?, textAlign: TextAlign) {
    val s = LocalStrings.current
    val style = MaterialTheme.typography.bodyMedium
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val room = constraints.maxWidth
        fun parts(genres: Int, kind: Boolean) = listOfNotNull(
            facts.year,
            facts.kind.takeIf { kind },
            facts.genres.take(genres).joinToString(", ").ifEmpty { null },
            facts.length,
        )
        fun width(text: String) = measurer.measure(text, style, softWrap = false).size.width
        fun fits(parts: List<String>): Boolean {
            val value = score?.outOfTen
            var total = parts.sumOf { width(it) }
            var count = parts.size
            if (value != null) {
                total += with(density) { style.fontSize.roundToPx() + Space.X1.roundToPx() } + width(s.formatter.decimal(value, 1))
                count++
            }
            // A pixel a part of slack: each is rounded on its own.
            return total + (count - 1).coerceAtLeast(0) * width(FACTS_SEPARATOR) + count <= room
        }
        val line = (facts.genres.size downTo 0).map { parts(it, kind = true) }.firstOrNull(::fits)
            ?: parts(genres = 0, kind = false)
        FlowRow(
            Modifier.fillMaxWidth().testTag(FEATURED_FACTS_TAG).semantics(mergeDescendants = true) {},
            horizontalArrangement = if (textAlign == TextAlign.Center) Arrangement.Center else Arrangement.Start,
        ) {
            val scored = score?.outOfTen != null
            if (score != null && scored) StarRating(score, style = style)
            line.forEachIndexed { i, part ->
                // The separator goes with the part after it, so a break never leaves one behind.
                Row {
                    if (scored || i > 0) Text(FACTS_SEPARATOR, style = style, color = Tone.text, maxLines = 1, softWrap = false)
                    Text(part, style = style, color = Tone.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/**
 * The facts line and, where the provider has one, the overview cut to [overviewLines] lines, under
 * a carousel page's name. The words stand on the page's own ground, so they take the page's
 * text colours in either theme. The extras are asked for here, once per title, and kept with the
 * rest of the answers; until they arrive the line has what the name and Telegram say. With
 * [scoreOnFacts] (a phone) the score opens the facts line ([ScoredFacts]) instead of taking a row
 * of its own, so nothing under it moves when it arrives.
 */
@Composable
fun FeaturedInfo(
    pick: FeaturedPick,
    meta: MetaInfo?,
    modifier: Modifier = Modifier,
    overviewLines: Int = 3,
    textAlign: TextAlign = TextAlign.Start,
    /** The time left of a film being watched, in seconds ([SeriesWatch.leftSec]); null for none. */
    leftSec: Long? = null,
    /** What the provider has beyond the name; only a test gives it, the page asks for it here. */
    extras: MetaExtras? = rememberMetaExtras(meta),
    scoreOnFacts: Boolean = false,
) {
    val s = LocalStrings.current
    val provider = meta?.provider ?: com.tmplayer.online.MetaProvider.Tmdb
    val overview = meta?.overview?.trim().orEmpty()
    // No spacedBy: a gap above a part that is not drawn would be a gap with nothing under it, so
    // each part carries its own gap above it.
    Column(
        modifier,
        horizontalAlignment = when (textAlign) {
            TextAlign.Center -> Alignment.CenterHorizontally
            else -> Alignment.Start
        },
    ) {
        if (scoreOnFacts) {
            val facts = remember(pick, meta, extras, s, leftSec) { featuredFacts(pick, meta, extras, s, leftSec) }
            val score = remember(extras, provider) { extras?.let { MetaScore.rating(it.withProviderScore(provider).scores) } }
            ScoredFacts(facts, score, textAlign)
        } else {
            val facts = remember(pick, meta, extras, s, leftSec) { featuredFactsLine(pick, meta, extras, s, leftSec) }
            Text(
                facts,
                style = MaterialTheme.typography.bodyMedium,
                color = Tone.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = textAlign,
            )
            extras?.let { RatingLine(it, Modifier.padding(top = INFO_GAP), provider) }
        }
        if (overview.isNotEmpty() && overviewLines > 0) {
            val style = MaterialTheme.typography.bodyMedium
            Text(
                overview,
                style = style,
                color = Tone.muted,
                maxLines = overviewLines,
                overflow = TextOverflow.Ellipsis,
                textAlign = textAlign,
                modifier = Modifier.wholeLinesOnly(style, INFO_GAP),
            )
        }
    }
}

/** The gap between the facts, the scores and the overview. */
private val INFO_GAP = 6.dp

/**
 * Shows only as many whole lines of the text as the height left over holds, under a gap of [gap]:
 * the text is asked for exactly that height, so Compose ends the last line it has room for with its
 * ellipsis, and nothing at all, gap included, is drawn when not even one line fits. A text given a
 * height shorter than one line otherwise draws that line with the bottom of its glyphs cut off.
 * With no limit on the height the text is as long as its own line count says.
 */
@Composable
internal fun Modifier.wholeLinesOnly(style: androidx.compose.ui.text.TextStyle, gap: androidx.compose.ui.unit.Dp): Modifier {
    // The height of one line as the text itself will have it, at the font scale in force.
    val measurer = rememberTextMeasurer()
    val line = remember(style, measurer) { measurer.measure("Ag", style).size.height.toFloat() }
    return layout { measurable, constraints ->
        val gapPx = gap.roundToPx()
        if (!constraints.hasBoundedHeight || line <= 0f) {
            val placeable = measurable.measure(constraints.copy(minHeight = 0))
            return@layout layout(placeable.width, placeable.height + gapPx) { placeable.place(0, gapPx) }
        }
        // One pixel of slack, so a line that fits to the pixel is not lost to rounding.
        val lines = ((constraints.maxHeight - gapPx + 1) / line).toInt()
        if (lines <= 0) return@layout layout(0, 0) {}
        val room = kotlin.math.ceil(lines * line).toInt().coerceAtMost(constraints.maxHeight - gapPx)
        val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = room))
        layout(placeable.width, placeable.height + gapPx) { placeable.place(0, gapPx) }
    }
}

/**
 * Which page is up, as Reelbox draws it: the page up a short pill, the others small dots, the pill
 * sliding from one to the next as the pages turn. With [onPick] each mark is a button for its page
 * (a pointer's click, and the keyboard on a desktop where [focusable]); without it the row is only
 * a picture, the page's own description saying which page it is.
 *
 * With [progress] (0 to 1, read in the draw pass only, so a step of it recomposes nothing) the pill
 * of the page up holds the share of its time that has passed, and keeps it while the carousel is
 * paused. Without it, or where motion is off, that pill is whole.
 *
 * With [stretch] (the pager's position, read in the draw pass only) the marks are a picture that
 * follows the finger, as the intro draws them ([StretchDots]): 8 dp between every pair of
 * neighbours, the pill stretching across to the next slot mid swipe. [offAlpha] is the dots' ink
 * off the page up (0.32 on a phone, 0.5 on a television and the intro).
 */
@Composable
fun CarouselDots(
    count: Int,
    current: Int,
    modifier: Modifier = Modifier,
    onPick: ((Int) -> Unit)? = null,
    focusable: Boolean = true,
    /** Ten-foot marks for a television, where a 6 dp dot is lost: 8 dp dots and a 28 dp pill. */
    large: Boolean = false,
    progress: (() -> Float)? = null,
    offAlpha: Float = if (large) TV_OFF_ALPHA else OFF_ALPHA,
    stretch: (() -> Float)? = null,
) {
    if (count < 2) return
    if (stretch != null) {
        StretchedDots(count, stretch, offAlpha, modifier)
        return
    }
    val s = LocalStrings.current
    val size = if (large) TV_DOT_SIZE else DOT_SIZE
    val pill = if (large) TV_HERO_DOT_PILL_WIDTH else PILL_WIDTH
    val still = rememberReducedMotion() || Motion.reduced
    val moving = rememberMotionAllowed()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val track = Tone.text.copy(alpha = offAlpha)
    val half = if (large) TV_DOT_GAP / 2 else DOT_GAP / 2
    // Animation states read only while drawing: a frame of a turn redraws the row and
    // neither recomposes nor lays out anything.
    val marks = List(count) { page -> rememberDotMark(on = page == current, still = still, offAlpha = offAlpha, large = large) }
    Row(
        modifier
            .then(if (onPick == null) Modifier.clearAndSetSemantics { } else Modifier)
            // A layer of its own: a step of the fill records these marks again and nothing round them.
            .graphicsLayer { }
            .drawBehind {
                val gap = half.roundToPx()
                val dot = size.roundToPx()
                val grow = pill.roundToPx() - dot
                // Centred as the targets are: the caller may give the row more height than a mark needs.
                val top = ((this.size.height.toInt() - dot) / 2).toFloat()
                val corner = CornerRadius(dot / 2f)
                var x = 0f
                marks.forEachIndexed { page, mark ->
                    val w = dot + grow * mark.share.value
                    val left = if (rtl) this.size.width - x - gap - w else x + gap
                    // Under a filling pill only the track: the fill is a layer of its own ([Dot]).
                    val ink = if (page == current && progress != null) track else mark.ink.value
                    drawRoundRect(ink, Offset(left, top), Size(w, dot.toFloat()), corner)
                    x += w + gap * 2
                }
            },
        horizontalArrangement = Arrangement.spacedBy(0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        marks.forEachIndexed { page, mark ->
            val on = page == current
            Dot(
                on = on,
                label = s.homeFeaturedPage(page + 1, count),
                onClick = onPick?.let { pick -> { pick(page) } },
                focusable = focusable,
                interactions = mark.interactions,
                width = if (on) pill else size,
                height = size,
                fill = progress?.takeIf { on }?.let { p -> { dotFill(p(), moving) } },
                ink = { mark.ink.value },
                side = half,
            )
        }
    }
}

/** What one mark is drawn from: how far it is a pill (0 a dot, 1 the pill) and its ink. */
private class DotMark(val interactions: MutableInteractionSource, val share: State<Float>, val ink: State<Color>)

@Composable
private fun rememberDotMark(on: Boolean, still: Boolean, offAlpha: Float, large: Boolean): DotMark {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val share = animateFloatAsState(
        if (on) 1f else 0f,
        Motion.settle(if (still) 0 else Motion.Short),
        label = "dotWidth",
    )
    val ink = animateColorAsState(
        when {
            on -> Tone.text
            focused -> Tone.text.copy(alpha = 0.7f)
            else -> Tone.text.copy(alpha = offAlpha)
        },
        Motion.standard(Motion.Fast),
        label = "dotInk",
    )
    return DotMark(interactions, share, ink)
}

/** [CarouselDots] with a stretch position: one Canvas, laid out by [StretchDots], mirrored in RTL. */
@Composable
private fun StretchedDots(count: Int, position: () -> Float, offAlpha: Float, modifier: Modifier) {
    val ink = Tone.text
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Spacer(
        modifier
            .clearAndSetSemantics { }
            .size(StretchDots.width(count).dp, StretchDots.HEIGHT.dp)
            .drawWithCache {
                val xs = FloatArray(count + 2)
                val u = 1.dp.toPx()
                val dot = StretchDots.DOT * u
                val top = (size.height - dot) / 2f
                val corner = CornerRadius(dot / 2f)
                onDrawBehind {
                    StretchDots.layout(count, position(), xs)
                    scale(if (rtl) -1f else 1f, 1f, pivot = center) {
                        for (k in 0 until count) {
                            drawRoundRect(ink, Offset(xs[k] * u, top), Size(dot, dot), corner, alpha = offAlpha)
                        }
                        val trail = xs[count] * u
                        drawRoundRect(ink, Offset(trail, top), Size(xs[count + 1] * u - trail, dot), corner)
                    }
                }
            },
    )
}

/**
 * The stretching marks' layout in dp (UR-10 row 14): 6 dp dots, a 24 dp pill, 8 dp between every
 * pair of neighbours (66 dp for four). From page i to i + 1 at share f the pill's trailing edge
 * moves 14 x max(0, 2f - 1) and its leading edge 14 x min(1, 2f) from its slot, and dots i and
 * i + 1 slide from their page i places to their page i + 1 places; the others never move.
 */
internal object StretchDots {
    const val DOT = 6f
    const val PILL = 24f
    const val GAP = 8f
    const val HEIGHT = 24f

    fun width(count: Int): Float = PILL + (count - 1) * (DOT + GAP)

    /**
     * Writes each dot's left edge to [out] 0 until [count], the pill's left edge to [out] at [count]
     * and its right edge at [count] + 1, for [position] held to 0..count - 1 (NaN reads as 0).
     */
    fun layout(count: Int, position: Float, out: FloatArray) {
        val last = (count - 1).toFloat()
        val p = if (position.isNaN()) 0f else position.coerceIn(0f, last)
        val i = kotlin.math.min(count - 2, kotlin.math.floor(p).toInt())
        val f = p - i
        for (k in 0 until count) {
            val from = centre(k, i)
            out[k] = from + (centre(k, i + 1) - from) * f - DOT / 2f
        }
        val slot = centre(i, i) - PILL / 2f
        out[count] = slot + (DOT + GAP) * kotlin.math.max(0f, 2f * f - 1f)
        out[count + 1] = slot + PILL + (DOT + GAP) * kotlin.math.min(1f, 2f * f)
    }

    /** Mark [k]'s centre with page [active] up. */
    private fun centre(k: Int, active: Int): Float {
        val before = k * (DOT + GAP) + if (active < k) PILL - DOT else 0f
        return before + (if (k == active) PILL else DOT) / 2f
    }
}

/**
 * One mark's place in the row: its target for a tap, focus and a screen reader. It takes the width
 * it will end at at once and draws nothing; the row draws every mark.
 */
@Composable
private fun Dot(
    on: Boolean,
    label: String,
    onClick: (() -> Unit)?,
    focusable: Boolean,
    interactions: MutableInteractionSource,
    width: Dp,
    height: Dp,
    /** The share of this mark filled right now; only the page up's, while the dwell runs. */
    fill: (() -> Float)?,
    ink: () -> Color,
    side: Dp,
) {
    Box(
        Modifier
            // The mark is small; the target round it is not.
            .then(
                if (onClick == null) {
                    Modifier
                } else {
                    Modifier
                        .focusProperties { canFocus = focusable }
                        .clip(CircleShape)
                        // no-press: a carousel dot
                        .clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onClick)
                        .semantics {
                            contentDescription = label
                            selected = on
                            role = Role.Button
                        }
                },
            )
            .padding(horizontal = side, vertical = TARGET_PAD),
        contentAlignment = Alignment.Center,
    ) {
        if (fill == null) {
            Spacer(Modifier.width(width).height(height))
        } else {
            PillFill(width, height, fill, ink)
        }
    }
}

/**
 * The page up's fill: a pill-shaped window with a whole pill inside it, slid in from the start as
 * the time passes. A step changes one layer's place and records nothing again, so it redraws
 * neither the marks nor the page round them (on Android 9 a layer recorded again costs a second
 * frame), and the leading end of a short fill keeps the pill's round shape. The step redraws the pill
 * alone, not the window ([boundedRedraw]). The window's corners are wiped by drawing, in a buffer of
 * its own: a layer's outline clip has hard edges, and the start of the fill looked squarer than the dots.
 */
@Composable
private fun PillFill(width: Dp, height: Dp, fill: () -> Float, ink: () -> Color) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(
        Modifier
            .width(width)
            .height(height)
            .testTag(DOT_FILL_TAG)
            .semantics { this[DotFillFraction] = fill }
            .boundedRedraw()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                val outside = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(Rect(Offset.Zero, size))
                    addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(size.height / 2f)))
                }
                onDrawWithContent {
                    drawContent()
                    drawPath(outside, Color.Black, blendMode = BlendMode.DstOut)
                }
            },
    ) {
        Spacer(
            Modifier
                .fillMaxSize()
                .graphicsLayer { translationX = (if (rtl) 1f else -1f) * (1f - fill()) * size.width }
                .drawBehind { drawRoundRect(ink(), cornerRadius = CornerRadius(size.height / 2f)) },
        )
    }
}

/** The share of the active pill that is filled: all of it where motion is off or [progress] is not a number, else [progress] held to 0..1. */
internal fun dotFill(progress: Float, moving: Boolean): Float =
    if (!moving || progress.isNaN()) 1f else progress.coerceIn(0f, 1f)

const val DOT_FILL_TAG = "carouselDotFill"

/** The share of the active pill filled right now, read lazily so a test sees it without a layout pass. */
val DotFillFraction = androidx.compose.ui.semantics.SemanticsPropertyKey<() -> Float>("dotFillFraction")

private const val FACTS_SEPARATOR = "  ·  "

internal const val FEATURED_FACTS_TAG = "featuredFacts"

/** A page not up: a quiet mark, still visible over a picture's fade. */
private const val OFF_ALPHA = 0.32f

private val DOT_SIZE = 6.dp
private val PILL_WIDTH get() = HERO_DOT_PILL_WIDTH

/** The page up's pill, which the dwell fills; [heroDwellStepMs] steps it a pixel or two at a time. */
internal val HERO_DOT_PILL_WIDTH = 24.dp

/** [HERO_DOT_PILL_WIDTH] on a television. */
internal val TV_HERO_DOT_PILL_WIDTH = 28.dp
private val DOT_GAP = 6.dp

/** The television's marks, larger to be seen from the sofa. */
private val TV_DOT_SIZE = 8.dp
private val TV_DOT_GAP = 8.dp
private const val TV_OFF_ALPHA = 0.55f

/** Above and below each mark, so a pointer or a finger has something to hit. */
private val TARGET_PAD = 8.dp
