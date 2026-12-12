package com.tmplayer.ui.browse

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import kotlin.math.roundToInt
import com.tmplayer.data.FeaturedPick
import com.tmplayer.data.SeriesShelf
import com.tmplayer.i18n.Messages
import com.tmplayer.online.MetaExtras
import com.tmplayer.online.MetaInfo
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.online.MetaScoresRow
import com.tmplayer.ui.online.rememberMetaExtras
import com.tmplayer.ui.theme.Motion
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
    val series = pick.series
    val item = pick.item
    val year = meta?.year ?: SeriesShelf.episodeOf(item).year
    val genres = extras?.genres?.take(2)?.joinToString(", ")?.ifBlank { null }
    val length = if (leftSec != null && leftSec > 0) {
        s.browseTimeLeft(s.formatter.duration(leftSec))
    } else if (series != null) {
        (extras?.seasons ?: series.seasons.count { it.number > 0 }.takeIf { it > 1 })?.let { s.metadataSeasons(it) }
    } else {
        (extras?.runtimeMin?.let { it * 60L } ?: item.durationSec.toLong().takeIf { it > 0 })?.let { s.formatter.duration(it) }
    }
    return listOfNotNull(
        if (pick.isShow) s.homeFeaturedSeries else s.homeFeaturedFilm,
        year?.toString(),
        genres,
        length,
    ).joinToString(FACTS_SEPARATOR)
}

/**
 * The facts line and, where the provider has one, the overview cut to [overviewLines] lines, under
 * a carousel page's name. The words stand on the page's own ground, so they take the page's
 * text colours in either theme. The extras are asked for here, once per title, and kept with the
 * rest of the answers; until they arrive the line has what the name and Telegram say.
 */
@Composable
fun FeaturedInfo(
    pick: FeaturedPick,
    meta: MetaInfo?,
    modifier: Modifier = Modifier,
    overviewLines: Int = 3,
    textAlign: TextAlign = TextAlign.Start,
    scoreLogoHeight: androidx.compose.ui.unit.Dp = 16.dp,
    scoreLines: Int = 1,
    /** The time left of a film being watched, in seconds ([SeriesWatch.leftSec]); null for none. */
    leftSec: Long? = null,
    /** What the provider has beyond the name; only a test gives it, the page asks for it here. */
    extras: MetaExtras? = rememberMetaExtras(meta),
) {
    val s = LocalStrings.current
    val facts = remember(pick, meta, extras, s, leftSec) { featuredFactsLine(pick, meta, extras, s, leftSec) }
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
        Text(
            facts,
            style = MaterialTheme.typography.bodyMedium,
            color = Tone.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = textAlign,
        )
        // The first three sites' scores, on one line, each with its mark.
        extras?.let {
            MetaScoresRow(
                it,
                Modifier.padding(top = INFO_GAP),
                maxLines = scoreLines,
                limit = 3,
                centered = textAlign == TextAlign.Center,
                logoHeight = scoreLogoHeight,
            )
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
 * With [progress] (0 to 1, read as the marks are laid out, so a frame of it recomposes nothing) the
 * page up is a pill whose fill grows with the time the hero has held it. Without it, or where motion
 * is off, the pill is whole.
 */
@Composable
fun CarouselDots(
    count: Int,
    current: Int,
    modifier: Modifier = Modifier,
    onPick: ((Int) -> Unit)? = null,
    focusable: Boolean = true,
    /** Ten-foot marks for a television, where a 6 dp dot is lost: 10 dp dots, a 36 dp pill, the others clearer. */
    large: Boolean = false,
    progress: (() -> Float)? = null,
) {
    if (count < 2) return
    val s = LocalStrings.current
    Row(
        modifier.then(if (onPick == null) Modifier.clearAndSetSemantics { } else Modifier),
        horizontalArrangement = Arrangement.spacedBy(0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (page in 0 until count) {
            Dot(
                on = page == current,
                label = s.homeFeaturedPage(page + 1, count),
                onClick = onPick?.let { pick -> { pick(page) } },
                focusable = focusable,
                large = large,
                progress = progress.takeIf { page == current },
            )
        }
    }
}

@Composable
private fun Dot(on: Boolean, label: String, onClick: (() -> Unit)?, focusable: Boolean, large: Boolean, progress: (() -> Float)?) {
    val size = if (large) TV_DOT_SIZE else DOT_SIZE
    val pill = if (large) TV_PILL_WIDTH else PILL_WIDTH
    val still = rememberReducedMotion() || Motion.reduced
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val width by animateDpAsState(
        if (on) pill else size,
        Motion.standard(if (still) 0 else Motion.Slow),
        label = "dotWidth",
    )
    val ink by animateColorAsState(
        when {
            on -> Tone.text
            focused -> Tone.text.copy(alpha = 0.7f)
            else -> Tone.text.copy(alpha = if (large) TV_OFF_ALPHA else OFF_ALPHA)
        },
        Motion.standard(Motion.Fast),
        label = "dotInk",
    )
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
                        .clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onClick)
                        .semantics {
                            contentDescription = label
                            selected = on
                            role = Role.Button
                        }
                },
            )
            .padding(horizontal = DOT_GAP / 2, vertical = TARGET_PAD),
        contentAlignment = Alignment.Center,
    ) {
        val moving = rememberMotionAllowed()
        if (progress != null) {
            Box(
                Modifier
                    .width(width)
                    .height(size)
                    .clip(CircleShape)
                    .background(Tone.text.copy(alpha = if (large) TV_OFF_ALPHA else OFF_ALPHA)),
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(
                    Modifier
                        .testTag(DOT_FILL_TAG)
                        .fillAmount { dotFill(progress(), moving) }
                        .height(size)
                        .background(ink),
                )
            }
        } else {
            Box(
                Modifier
                    .width(width)
                    .height(size)
                    .clip(CircleShape)
                    .background(ink),
            )
        }
    }
}

/** The share of the active pill that is filled: all of it where motion is off or [progress] is not a number, else [progress] held to 0..1. */
internal fun dotFill(progress: Float, moving: Boolean): Float =
    if (!moving || progress.isNaN()) 1f else progress.coerceIn(0f, 1f)

internal const val DOT_FILL_TAG = "carouselDotFill"

private fun Modifier.fillAmount(fraction: () -> Float): Modifier = layout { measurable, constraints ->
    val w = (constraints.maxWidth * fraction()).roundToInt()
    val placeable = measurable.measure(constraints.copy(minWidth = w, maxWidth = w))
    layout(w, placeable.height) { placeable.place(0, 0) }
}

private const val FACTS_SEPARATOR = "  ·  "

/** A page not up: a quiet mark, still visible over a picture's fade. */
private const val OFF_ALPHA = 0.32f

private val DOT_SIZE = 6.dp
private val PILL_WIDTH = 24.dp
private val DOT_GAP = 6.dp

/** The television's marks, seen from the sofa. */
private val TV_DOT_SIZE = 10.dp
private val TV_PILL_WIDTH = 36.dp
private const val TV_OFF_ALPHA = 0.5f

/** Above and below each mark, so a pointer or a finger has something to hit. */
private val TARGET_PAD = 8.dp
