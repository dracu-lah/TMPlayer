package com.tmplayer.ui.components

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import com.tmplayer.ui.browse.DetailRowSpec
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.theme.CardSize
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Space
import com.tmplayer.ui.theme.TmShape
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.delay

/*
 * The skeleton shapes of the polish run (UX1, 2026-12-06): a card (poster or wide), a detail row,
 * a chip, lines of text and a hero, each exactly the size of the real thing it stands for, taken
 * from the same tokens ([CardSize], [DetailRowSpec], the typography's line heights), so nothing
 * moves when the content arrives. All of them draw with one [Shimmer] a screen makes once
 * ([rememberShimmer]), which stands still where motion is not allowed. A skeleton is only for a
 * screen with nothing cached to show; after [SkeletonTimeouts.STILL_LOADING_AFTER_MS] the screen
 * swaps it for [StillLoadingLine] ([rememberSkeletonStalled]). Rules: docs/agents/layout.md.
 */

/** The caption under a card, as each device's real card draws it. */
enum class CardCaption {
    /** A phone or a tablet: two lines of name (titleSmall) and a line of facts (labelMedium), 8 dp under the art. */
    Touch,

    /** A television: one line of name (titleMedium) and a line of facts (labelMedium), 10 dp under the art. */
    Tv,

    /**
     * The desktop's Poster: 8 dp under the art, then for a poster two lines of name (bodyMedium)
     * and a line of facts (labelSmall), for a wide card one line (titleSmall) and labelMedium,
     * 4 dp apart.
     */
    Desktop,

    /** Art alone: a Continue watching card, whose name is on the art. */
    None,
}

/** A [line] count of [style], [gapBefore] above them. */
private class CaptionPart(val style: TextStyle, val lines: Int, val gapBefore: Dp, val fraction: Float)

@Composable
private fun captionParts(caption: CardCaption, poster: Boolean): List<CaptionPart> {
    val type = MaterialTheme.typography
    return when (caption) {
        CardCaption.Touch -> listOf(
            CaptionPart(type.titleSmall, CardSize.NAME_LINES_TOUCH, CardSize.CaptionGapTouch, 0.9f),
            CaptionPart(type.labelMedium, 1, CardSize.CaptionLineGap, 0.45f),
        )
        CardCaption.Tv -> listOf(
            CaptionPart(type.titleMedium, CardSize.NAME_LINES_TV, CardSize.CaptionGapTv, 0.86f),
            CaptionPart(type.labelMedium, 1, CardSize.CaptionLineGap, 0.5f),
        )
        CardCaption.Desktop -> if (poster) {
            listOf(
                CaptionPart(type.bodyMedium, 2, DESKTOP_ART_GAP, 0.9f),
                CaptionPart(type.labelSmall, 1, DESKTOP_LINE_GAP, 0.5f),
            )
        } else {
            listOf(
                CaptionPart(type.titleSmall, 1, DESKTOP_ART_GAP, 0.86f),
                CaptionPart(type.labelMedium, 1, DESKTOP_LINE_GAP, 0.45f),
            )
        }
        CardCaption.None -> emptyList()
    }
}

/**
 * One card [width] wide: its art (2:3 for a [poster], 16:9 otherwise) in the poster shape, and the
 * [caption] the real card has under it. [width] is the real card's: [CardSize.poster],
 * [CardSize.wide] or [CardSize.continueWidth] on a phone and a television (they follow the
 * television's cover size), the window-fitted width on the desktop. [index] varies the bars'
 * lengths so a row does not read as a barcode.
 */
@Composable
fun CardSkeleton(
    shimmer: Shimmer,
    width: Dp,
    poster: Boolean,
    caption: CardCaption,
    modifier: Modifier = Modifier,
    index: Int = 0,
) {
    Column(modifier.width(width)) {
        // Card shape set to Landscape: a poster card is 16:9 and has no name line under it.
        val onArt = poster && LocalLandscapeCards.current
        SkeletonBox(shimmer, Modifier.fillMaxWidth().aspectRatio(if (poster && !onArt) 2f / 3f else 16f / 9f), TmShape.Poster)
        captionParts(caption, poster).forEachIndexed { at, part ->
            if (onArt && at == 0) return@forEachIndexed
            Spacer(Modifier.height(part.gapBefore))
            val share = if (at == 0) NAME_FRACTIONS[index.mod(NAME_FRACTIONS.size)] else part.fraction
            TextLineSkeleton(shimmer, part.style, lines = part.lines, fraction = share)
        }
    }
}

/**
 * Placeholder for a [WideTitleCard] (T0.10): exact 16:9 [TmShape.Poster] frame at [width] (or
 * filling the parent's width when [width] is unspecified), matching [WideTitleCard] at every
 * form factor and font scale because the title mark and chips live inside the 16:9 frame.
 */
@Composable
fun WideCardSkeleton(
    shimmer: Shimmer,
    width: Dp = Dp.Unspecified,
    modifier: Modifier = Modifier,
) {
    val sized = if (width.isSpecified) modifier.width(width) else modifier.fillMaxWidth()
    SkeletonBox(shimmer, sized.aspectRatio(CardSize.WideAspect), TmShape.Poster)
}

/**
 * [lines] lines of [style] as bars, the block exactly as tall as that many lines of real text: it
 * is measured by an invisible line of the same style (as HomePane's placeholder tiles are), so a
 * font's own metrics and the font scale come out the same as the words that replace it. The bar
 * is [fraction] of the width, the last of several lines shorter, as a wrapped name is. A count
 * under one draws one line, a huge one [MAX_TEXT_LINES].
 */
@Composable
fun TextLineSkeleton(
    shimmer: Shimmer,
    style: TextStyle,
    modifier: Modifier = Modifier,
    lines: Int = 1,
    fraction: Float = 1f,
) {
    val share = fraction.takeIf { it.isFinite() }?.coerceIn(0.05f, 1f) ?: 1f
    val count = lines.coerceIn(1, MAX_TEXT_LINES)
    Box(modifier.fillMaxWidth()) {
        // The room the words will take, drawn in no colour and silent to a screen reader.
        Text(
            " ",
            style = style,
            color = Color.Transparent,
            minLines = count,
            maxLines = count,
            modifier = Modifier.clearAndSetSemantics { },
        )
        Column(Modifier.matchParentSize()) {
            repeat(count) { at ->
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.CenterStart) {
                    val bar = if (count > 1 && at == count - 1) share * 0.6f else share
                    SkeletonBox(shimmer, Modifier.fillMaxWidth(bar).height(maxHeight * BAR_SHARE), RoundedCornerShape(Corner.ExtraSmall))
                }
            }
        }
    }
}

/**
 * A [com.tmplayer.ui.browse.DetailListRow] as a placeholder: the same frame (a [Corner.Medium]
 * card on [Tone.surface] with its hairline), the same 10 dp padding, the same poster width
 * ([DetailRowSpec]: 72 dp on a phone, 56 at a very large font, 96 where [large]) at 2:3, and the
 * Play button's room where [play]. The row is as tall as its poster, the height of a real row whose
 * words fit beside the poster, which is most of them.
 */
@Composable
fun DetailRowSkeleton(
    /** A raised one by default ([rememberShimmer]), since the row is a card of [Tone.surface]. */
    shimmer: Shimmer = rememberShimmer(raised = true),
    modifier: Modifier = Modifier,
    large: Boolean = !isTouch(),
    play: Boolean = true,
    index: Int = 0,
) {
    val bigFont = LocalDensity.current.fontScale >= DetailRowSpec.BIG_FONT
    val poster = when {
        large -> DetailRowSpec.PosterWidthLarge
        bigFont -> DetailRowSpec.PosterWidthBigFont
        else -> DetailRowSpec.PosterWidthPhone
    }
    val type = MaterialTheme.typography
    val shape = TmShape.Medium
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Tone.surface)
            .border(1.dp, Tone.outline, shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .padding(start = DETAIL_PAD, top = DETAIL_PAD, bottom = DETAIL_PAD, end = if (play) 4.dp else DETAIL_PAD)
                // As tall as the poster and no taller, at any font: the bars beside it are cut.
                .height(poster * 1.5f),
            horizontalArrangement = Arrangement.spacedBy(if (large) 16.dp else 12.dp),
        ) {
            SkeletonBox(shimmer, Modifier.width(poster).aspectRatio(2f / 3f), TmShape.Small)
            Column(Modifier.weight(1f).clipToBounds(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TextLineSkeleton(shimmer, if (large) type.titleLarge else type.titleMedium, fraction = NAME_FRACTIONS[index.mod(NAME_FRACTIONS.size)])
                TextLineSkeleton(shimmer, type.labelMedium, fraction = 0.4f)
                TextLineSkeleton(
                    shimmer,
                    type.bodySmall,
                    lines = if (large) DetailRowSpec.STORY_LINES_LARGE else DetailRowSpec.STORY_LINES_PHONE,
                    fraction = 0.92f,
                )
            }
        }
        if (play) {
            Box(Modifier.size(DetailRowSpec.PlaySize), contentAlignment = Alignment.Center) {
                SkeletonBox(shimmer, Modifier.size(DetailRowSpec.PlayDisc), CircleShape)
            }
            Spacer(Modifier.width(6.dp))
        }
    }
}

/**
 * A short list on its way (sessions, search hits, the videos behind a link): [rows] rows of a name
 * and a line of facts, with [leading]'s room at the start where the real rows have a picture.
 * [card] draws each row on its own card, as a signed in device is drawn.
 */
@Composable
fun RowSkeletons(
    rows: Int,
    modifier: Modifier = Modifier,
    leading: DpSize? = null,
    leadingShape: Shape = TmShape.Small,
    card: Boolean = false,
    label: String? = null,
) {
    val shimmer = rememberShimmer(raised = card)
    val words = rememberSkeletonLabel(label)
    val type = MaterialTheme.typography
    Column(modifier.fillMaxWidth().skeletonSemantics(words), verticalArrangement = Arrangement.spacedBy(Space.X3)) {
        repeat(rows.coerceIn(1, MAX_ROW_SKELETONS)) { index ->
            Row(
                if (card) {
                    Modifier.fillMaxWidth().clip(TmShape.Large).background(Tone.surface).padding(horizontal = 14.dp, vertical = 12.dp) // size-ok: the height of what it stands for
                } else {
                    Modifier.fillMaxWidth()
                },
                horizontalArrangement = Arrangement.spacedBy(Space.X3),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (leading != null) SkeletonBox(shimmer, Modifier.size(leading), leadingShape)
                Column(Modifier.weight(1f)) {
                    TextLineSkeleton(shimmer, type.titleSmall, fraction = NAME_FRACTIONS[index.mod(NAME_FRACTIONS.size)])
                    TextLineSkeleton(shimmer, type.bodySmall, fraction = 0.4f)
                }
            }
        }
    }
}

/** The height of a chip: Material 3's filter and assist chips, which every chip row here uses. */
val ChipHeight: Dp = 32.dp

/** A chip [width] wide in a chip's shape ([Corner.Small]) and [ChipHeight]. */
@Composable
fun ChipSkeleton(shimmer: Shimmer, modifier: Modifier = Modifier, width: Dp = 72.dp) {
    SkeletonBox(shimmer, modifier.width(width).height(ChipHeight), TmShape.Small)
}

/**
 * A hero (the featured carousel, a page's header art) as a placeholder, filling what the caller
 * sizes it to (the real hero's own box, so the rows under it do not move): the art as a still
 * [Tone.surfaceLowest], then from the start edge, [Space.X6] in, a title, a line of facts and the
 * Play button's pill. RTL mirrors it.
 */
@Composable
fun HeroSkeleton(shimmer: Shimmer, modifier: Modifier = Modifier, pillHeight: Dp = 48.dp) {
    Box(modifier.background(Tone.surfaceLowest)) {
        // The art is a still, deeper tone and only the words' bars sweep: bars swept in the same
        // band as the art behind them could not be told from it.
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth(0.6f).padding(Space.X6),
            verticalArrangement = Arrangement.spacedBy(Space.X2),
        ) {
            // A shade of the art's own tone stands out from it, the way the real words do.
            SkeletonBox(shimmer, Modifier.fillMaxWidth(0.8f).height(30.dp), TmShape.Small) // size-ok: the height of what it stands for
            SkeletonBox(shimmer, Modifier.fillMaxWidth(0.5f).height(14.dp), TmShape.ExtraSmall) // size-ok: the height of what it stands for
            SkeletonBox(shimmer, Modifier.padding(top = Space.X1).width(160.dp).height(pillHeight), CircleShape)
        }
    }
}

/** When a skeleton gives way to plain words. */
object SkeletonTimeouts {
    /**
     * After this long a skeleton has stopped feeling like "almost there": the screen shows
     * [StillLoadingLine] instead, which says so and offers Retry. Never an endless shimmer.
     */
    const val STILL_LOADING_AFTER_MS = 3_000L
}

/**
 * True once a skeleton for [key] has been up for [afterMs] ([SkeletonTimeouts.STILL_LOADING_AFTER_MS]): the
 * screen then draws [StillLoadingLine] in its place. A new [key] (a retry, another chat) starts
 * the wait again. One delayed effect; nothing runs after it.
 */
@Composable
fun rememberSkeletonStalled(key: Any?, afterMs: Long = SkeletonTimeouts.STILL_LOADING_AFTER_MS): Boolean {
    var stalled by remember(key) { mutableStateOf(false) }
    LaunchedEffect(key, afterMs) {
        delay(afterMs)
        stalled = true
    }
    return stalled
}

/**
 * The plain line a stalled skeleton turns into: "Still loading" and a Retry button, read out once
 * by a screen reader. The button takes focus like any other on a television; where [onRetry] is
 * null (nothing to try again) the words stand alone.
 */
@Composable
fun StillLoadingLine(onRetry: (() -> Unit)?, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = Space.X4),
        horizontalArrangement = Arrangement.spacedBy(Space.X3, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            s.commonStillLoading,
            style = MaterialTheme.typography.bodyLarge,
            color = Tone.muted,
            modifier = Modifier.liveMessage(),
        )
        if (onRetry != null) {
            TextButton(onClick = onRetry) { Text(s.commonTryAgain) }
        }
    }
}

/** The bar's share of its line, the rest being the space a line of text has above and below its letters. */
private const val BAR_SHARE = 0.62f

/** More lines than any real text block has: the cap on a count from outside. */
private const val MAX_TEXT_LINES = 8

private const val MAX_ROW_SKELETONS = 12

private val DETAIL_PAD = 10.dp
private val DESKTOP_ART_GAP = 8.dp
private val DESKTOP_LINE_GAP = 4.dp

/** Name bars as a share of the card, so a row of them reads as different names. */
private val NAME_FRACTIONS: List<Float> = listOf(0.9f, 0.7f, 0.82f, 0.6f, 0.76f)
