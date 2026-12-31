package com.tmplayer.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.data.CoverSize

/*
 * The layout tokens of the polish run (UX1, 2026-12-06), beside the colour ([Tone]), radius
 * ([Corner]) and motion ([Motion]) ones: spacing, screen gutters, shapes, icon and card sizes.
 * docs/agents/layout.md says how they are used; the web app has the same figures as CSS custom
 * properties in webapp/src/styles.css. Read these instead of writing a dp figure into a screen,
 * so the phone, the television and the desktop stay symmetric and agree with each other.
 */

/**
 * The spacing scale: a 4 dp grid. Gaps, paddings and insets are one of these steps, so two things
 * that should line up do and the space between groups reads as a rhythm.
 */
/** Between the facts of one line: size, length, date. */
const val DOT_SEPARATOR = "  ·  "

object Space {
    /** The grid itself. */
    val Grid = 4.dp
    val X1 = 4.dp
    val X2 = 8.dp
    val X3 = 12.dp
    val X4 = 16.dp
    val X5 = 20.dp
    val X6 = 24.dp
    val X8 = 32.dp
    val X10 = 40.dp
    val X12 = 48.dp

    /** [steps] of [Grid]; a negative count is none. */
    fun of(steps: Int): Dp = Grid * steps.coerceAtLeast(0)
}

/**
 * A grouped card (`Modifier.groupedCard`): rows apart by a gap, no lines between them; the group's
 * outside corners large and the ones between small. A television's settings rows keep their own
 * cards and gap; [Tv] and [InnerTv] are for its two lists (Add chats and Storage use).
 */
object GroupGap {
    /** Between the rows of a group on touch and the desktop. */
    val Between = 2.dp

    /** Between the rows of a television's list. */
    val Tv = 4.dp

    /** Between two groups of one menu or list, on touch and the desktop. */
    val BetweenGroups = 12.dp

    /** The same on a television. */
    val BetweenGroupsTv = 16.dp

    /** The group's outside corners. */
    val Outer = Corner.Large

    /** The corners between two rows. */
    val Inner = Corner.ExtraSmall

    /** The same in a television's list. */
    val InnerTv = Corner.Small

    /** The corners of a row under a finger, and under a resting pointer: shape only. */
    val Pressed = Corner.Large
    val Hovered = Corner.Medium
}

/** `ChoiceGroup`'s figures, and the ones a television's tabs take. */
object ChoiceTokens {
    val Gap = 2.dp
    val GapTv = 4.dp

    /** Least heights: a finger, a pointer, a remote, and with the icon over the word. */
    val Height = 48.dp
    val HeightDesktop = 40.dp
    val HeightTv = 48.dp
    val HeightIconOver = 56.dp

    /** The group's outside corners are half the height, up to this on touch. */
    val OuterMax = 24.dp
    val OuterTv = 12.dp

    /** The corners between two cells at rest and under a finger. */
    val Inner = Corner.Small
    val InnerPressed = Corner.ExtraSmall

    val PaddingSide = 12.dp
    val PaddingEnd = 8.dp
    val Icon = 18.dp

    /** Between an icon or a check mark and the word beside it. */
    val IconGap = 6.dp

    /** A cell this wide or wider has its icon beside the word, a narrower one over it. */
    val IconBesideFrom = 120.dp
}

/** Material 3's window width classes, by the window's width in dp. */
enum class WidthClass {
    /** Under 600 dp: a phone held upright. */
    Compact,

    /** 600 to 839 dp: a phone on its side, a small tablet, a fold open. */
    Medium,

    /** 840 dp and over: a tablet on its side, a desktop window. */
    Expanded,
    ;

    companion object {
        /** Material's breakpoints. */
        val MediumFrom = 600.dp
        val ExpandedFrom = 840.dp

        /** The class of a window [width] wide; a width that is not a number is [Compact]. */
        fun of(width: Dp): WidthClass = when {
            width.value.isNaN() -> Compact
            width >= ExpandedFrom -> Expanded
            width >= MediumFrom -> Medium
            else -> Compact
        }
    }
}

/**
 * The space between a screen's content and its left and right edges, the same both sides, by
 * width class on a touch screen and the desktop, and the overscan safe area on a television.
 */
object Gutter {
    val Compact = 16.dp
    val Medium = 24.dp
    val Expanded = 32.dp

    /** A television's side and top margins: 5 per cent of a 960 by 540 dp screen ([Tv]). */
    val TvHorizontal = Tv.SafeH
    val TvVertical = Tv.SafeV

    /** The side gutter for a screen [width] wide; a television always takes [TvHorizontal]. */
    fun of(width: Dp, tv: Boolean = false): Dp = when {
        tv -> TvHorizontal
        else -> when (WidthClass.of(width)) {
            WidthClass.Compact -> Compact
            WidthClass.Medium -> Medium
            WidthClass.Expanded -> Expanded
        }
    }
}

/**
 * The shapes, made once from [Corner] so a screen does not make a new one each composition. A
 * poster's corner is [Corner.Medium]: the same radius as a tile, never a sixth one.
 */
object TmShape {
    val ExtraSmall: Shape = RoundedCornerShape(Corner.ExtraSmall)
    val Small: Shape = RoundedCornerShape(Corner.Small)
    val Medium: Shape = RoundedCornerShape(Corner.Medium)
    val Large: Shape = RoundedCornerShape(Corner.Large)
    val ExtraLarge: Shape = RoundedCornerShape(Corner.ExtraLarge)

    /** A poster's or a card's art: [Corner.Medium], 12 dp. */
    val PosterCorner: Dp = Corner.Medium
    val Poster: Shape = Medium
}

/** Icon sizes: Material's 24 dp at the centre, a step either way, and the television's larger one. */
object IconSize {
    /** Inside a chip, a badge or a line of facts. */
    val Small = 16.dp

    /** Inside a dense row or a text button. */
    val Medium = 20.dp

    /** Material's standard: an app bar, a list row, a menu. */
    val Standard = 24.dp

    /** On a television, read from the sofa; a large empty state's picture on a phone. */
    val Large = 32.dp

    /** An empty state or a hero's centre picture. */
    val Hero = 48.dp
}

/**
 * The cards of the Home rows and every row like them, on a phone (touch) and a television, and
 * the shared shape of their captions, so a real card and its skeleton are the same size. The
 * television's widths follow the viewer's [CoverSize]; a phone's never change. The desktop sizes
 * its cards to its window (CardSizes in :desktop) and passes the width it chose.
 */
object CardSize {
    /** A film's or a show's 2:3 poster: 126 x 189 dp on both, which shows about 2.8 across a phone held upright. */
    val Poster = 126.dp

    /** Any other video's 16:9 card. */
    val WideTouch = 200.dp
    val WideTv = 176.dp

    /** A Continue watching card, a little wider, as it carries its name on the art. */
    val ContinueTouch = 247.dp
    val ContinueTv = 208.dp

    /** The gap between the art and the caption under it. */
    val CaptionGapTouch = 8.dp
    val CaptionGapTv = 10.dp

    /** The gap between the caption's name and its line of facts. */
    val CaptionLineGap = 2.dp

    /** A phone's caption reserves two lines of name, so a short name and a long one stand as tall. */
    const val NAME_LINES_TOUCH = 2
    const val NAME_LINES_TV = 1

    /** Shared 16:9 wide title card proportions (T0.10): logo box bounds and desktop hover scale. */
    const val WideAspect = 16f / 9f
    const val WideLogoMaxWidthShare = 0.60f
    const val WideLogoMaxHeightShare = 0.36f
    const val WideHoverScale = 1.03f
    val WideMarkInset = 12.dp

    /** [width] at the television's [cover] size; a phone's is [width] as it is. */
    fun covered(width: Dp, touch: Boolean, cover: CoverSize): Dp = if (touch) width else width * cover.factor

    fun poster(touch: Boolean, cover: CoverSize = CoverSize.DEFAULT): Dp = covered(Poster, touch, cover)

    fun wide(touch: Boolean, cover: CoverSize = CoverSize.DEFAULT): Dp =
        covered(if (touch) WideTouch else WideTv, touch, cover)

    fun continueWidth(touch: Boolean, cover: CoverSize = CoverSize.DEFAULT): Dp =
        covered(if (touch) ContinueTouch else ContinueTv, touch, cover)
}
