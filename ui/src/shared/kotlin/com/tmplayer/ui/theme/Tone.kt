package com.tmplayer.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme as M3
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance

/**
 * A colour by the job it does, rather than by its hex.
 *
 * Both devices draw from the same Material scheme, in light or dark, and on Android 12 and later a
 * phone can take that scheme from the viewer's wallpaper, so no screen may name a fixed colour.
 * This is the list of jobs to ask for instead.
 *
 * Read at the point of use. These are cheap: one composition-local lookup and a branch.
 */
private const val SOFT_TEXT_ALPHA = 0.86f

/** How strong a border at rest is on a television, against the phone's full outline. */
internal const val TV_REST_OUTLINE_ALPHA = 0.5f

object Tone {
    /** Behind everything. */
    val background: Color
        @Composable @ReadOnlyComposable get() =
            M3.colorScheme.background

    /** A card, a sheet, a row that is meant to read as sitting on the background. */
    val surface: Color
        @Composable @ReadOnlyComposable get() =
            M3.colorScheme.surfaceContainerLow

    /** The step above [surface]: a control inside a card, a track, a chip at rest. */
    val surfaceHigh: Color
        @Composable @ReadOnlyComposable get() =
            M3.colorScheme.surfaceContainerHigh

    /** A grouped card of rows: one step stronger than [surface], so its gaps read without a line. */
    val groupCard: Color
        @Composable @ReadOnlyComposable get() =
            groupCardOf(M3.colorScheme, LocalDarkTheme.current)

    /** A choice at rest, on a [groupCard]; the chosen one is [accent]. */
    val choiceRest: Color
        @Composable @ReadOnlyComposable get() =
            choiceRestOf(M3.colorScheme, LocalDarkTheme.current)

    /** A card inside a sheet of choices, which is already filled with [FloatingTone.sheet]. */
    val cardOnSheet: Color
        @Composable @ReadOnlyComposable get() =
            cardOnSheetOf(M3.colorScheme, LocalDarkTheme.current)

    /** A card inside a dialog ([FloatingTone.dialog]): in the dark one step above [cardOnSheet]. */
    val cardOnDialog: Color
        @Composable @ReadOnlyComposable get() =
            cardOnDialogOf(M3.colorScheme, LocalDarkTheme.current)

    fun cardOnSheetOf(scheme: ColorScheme, dark: Boolean): Color =
        if (dark) scheme.surfaceContainerHigh else scheme.surfaceContainerLowest

    fun cardOnDialogOf(scheme: ColorScheme, dark: Boolean): Color =
        if (dark) scheme.surfaceContainerHighest else scheme.surfaceContainerLowest

    fun groupCardOf(scheme: ColorScheme, dark: Boolean): Color =
        if (dark) scheme.surfaceContainer else scheme.surfaceContainerHigh

    /**
     * White in daylight. In the dark the strongest step that still leaves the accent 3:1 against it,
     * since a chosen answer has to stand out from its neighbour: a deep accent (Red) takes a step down.
     */
    fun choiceRestOf(scheme: ColorScheme, dark: Boolean): Color {
        if (!dark) return scheme.surfaceContainerLowest
        return listOf(scheme.surfaceContainerHighest, scheme.surfaceContainerHigh)
            .firstOrNull { contrastRatio(it, scheme.primary) >= 3f } ?: scheme.surfaceContainer
    }

    /** Text and icons that carry the meaning. */
    val text: Color
        @Composable @ReadOnlyComposable get() =
            M3.colorScheme.onSurface

    /** Second-line text: still readable, never competing. */
    val muted: Color
        @Composable @ReadOnlyComposable get() =
            M3.colorScheme.onSurfaceVariant

    /** A hero's description: [text] at 86 per cent over the ground, between [text] and [muted]. */
    val soft: Color
        @Composable @ReadOnlyComposable get() =
            M3.colorScheme.onSurface.copy(alpha = SOFT_TEXT_ALPHA).compositeOver(M3.colorScheme.background)

    /** The app's own colour, or the wallpaper's, wherever something is selected or live. */
    val accent: Color
        @Composable @ReadOnlyComposable get() =
            M3.colorScheme.primary

    /** What to write on top of [accent]. */
    val onAccent: Color
        @Composable @ReadOnlyComposable get() =
            M3.colorScheme.onPrimary

    /**
     * A whole row, card or pill filled in to say "this is where the remote is".
     *
     * Not [accent]: the light theme's primary is tone 40, dark enough to carry white text, so a
     * row filled with it puts a black bar across a light screen. The container roles are the pair
     * Material means for a large area and sit near the background in both themes, pale blue on
     * white and deep blue on black, so focus is a block of colour either way.
     */
    val focusFill: Color
        @Composable @ReadOnlyComposable get() =
            FocusPalette.fill(M3.colorScheme, LocalDarkTheme.current, LocalFocusStyle.current.tv)

    /** What to write on [focusFill]. */
    val onFocusFill: Color
        @Composable @ReadOnlyComposable get() =
            FocusPalette.onFill(M3.colorScheme, LocalDarkTheme.current, LocalFocusStyle.current.tv)

    /**
     * The colour every long gradient fades into: the background itself, at full alpha, so a
     * picture melts into the page in either theme. [Scrims] builds its brushes from it.
     */
    val scrim: Color
        @Composable @ReadOnlyComposable get() =
            M3.colorScheme.background

    /**
     * Text and icons that sit on a picture, under a scrim. White in both themes: a picture is
     * dark under the scrims drawn here whether the page around it is light or dark.
     */
    val onArt: Color
        @Composable @ReadOnlyComposable get() =
            OnArt

    /** Second-line text on a picture, under the same scrim as [onArt]. */
    val onArtMuted: Color
        @Composable @ReadOnlyComposable get() =
            OnArtMuted

    /** The unfilled part of a progress line drawn over a picture. */
    val track: Color
        @Composable @ReadOnlyComposable get() =
            Track

    /**
     * The one primary action on a screen (Play, Resume): a near-white pill on the dark theme and a
     * near-black one in daylight, at 15:1 or better against its label either way.
     *
     * The text colour and the background, swapped, rather than the scheme's inverse pair: the
     * inverse surface in daylight is a softened black, only 11:1 against its label, and the point
     * of this pill is that nothing else on the screen is as loud.
     */
    val hero: Color
        @Composable @ReadOnlyComposable get() =
            M3.colorScheme.onSurface

    /** What to write on [hero]. */
    val onHero: Color
        @Composable @ReadOnlyComposable get() =
            M3.colorScheme.background

    /**
     * Primary action fill (Play, Resume, primary CTA): near-white (`#F2F4F5`, non-glaring even on
     * pure black) in dark themes and near-black (`#171C1F`) in daylight, whatever the accent, while
     * preserving neutral roles on Material You wallpaper schemes.
     */
    val primaryAction: Color
        @Composable @ReadOnlyComposable get() =
            primaryActionOf(M3.colorScheme)

    /** Ink on [primaryAction]: near-black in dark and pure black themes, near-white in daylight. */
    val onPrimaryAction: Color
        @Composable @ReadOnlyComposable get() =
            onPrimaryActionOf(M3.colorScheme, LocalPureBlack.current)

    /** Selected chip, pill or switch fill: near-white on dark, near-black on light, whatever the accent. */
    val selectedFill: Color
        @Composable @ReadOnlyComposable get() =
            selectedFillOf(M3.colorScheme)

    /** Ink on [selectedFill]. */
    val onSelected: Color
        @Composable @ReadOnlyComposable get() =
            onSelectedOf(M3.colorScheme, LocalPureBlack.current)

    fun primaryActionOf(scheme: ColorScheme): Color = scheme.onSurface

    fun onPrimaryActionOf(scheme: ColorScheme, pureBlack: Boolean = false): Color =
        if (pureBlack) TmSchemes.Dark.background else scheme.background

    fun selectedFillOf(scheme: ColorScheme): Color = scheme.onSurface

    fun onSelectedOf(scheme: ColorScheme, pureBlack: Boolean = false): Color =
        onPrimaryActionOf(scheme, pureBlack)

    /**
     * Hairlines and borders. On a television a border at rest is a faint 1 dp line, half as strong
     * (user, 2026-11-25: "thick borders everywhere"): the surface tone already separates a card,
     * a row or a dialog from the page, and the focus indicator is the thing that must stand out.
     */
    val outline: Color
        @Composable @ReadOnlyComposable get() =
            if (LocalFocusStyle.current.tv) M3.colorScheme.outlineVariant.copy(alpha = TV_REST_OUTLINE_ALPHA)
            else M3.colorScheme.outlineVariant

    /**
     * The edge of a button whose fill is only a step off the page (a secondary, tonal or outlined button, a TV control at
     * rest): the scheme's `outline`, 3:1 or better against every ground a button sits on in light and dark. The fills
     * themselves are 1.1 to 1.3:1 against the page, so without this edge a light theme drew them as bare words (Downloads,
     * Download a season, 2026-12-15). [outline] is the faint hairline for cards and dividers, not for a control.
     */
    val buttonEdge: Color
        @Composable @ReadOnlyComposable get() = buttonEdgeOf(M3.colorScheme)

    fun buttonEdgeOf(scheme: ColorScheme): Color = scheme.outline

    /** Something failed, or the press about to happen cannot be taken back. */
    val danger: Color
        @Composable @ReadOnlyComposable get() =
            M3.colorScheme.error

    /**
     * What to write on a background this list has no "on" role for.
     *
     * Prefer [onAccent] wherever the background is [accent], since the scheme tuned that pair.
     * This is for the few places carrying a colour of their own, the amber update item among them.
     * The threshold is where black and white come out equally readable under the WCAG contrast
     * formula.
     */
    fun readableOn(background: Color): Color =
        if (background.luminance() > 0.1791f) Color(0xFF10131A) else Color.White

    /**
     * Worth noticing, nothing has gone wrong.
     *
     * Amber on a white background is close to unreadable, so the light theme takes it several
     * tones down.
     */
    val caution: Color
        @Composable @ReadOnlyComposable get() =
            if (LocalDarkTheme.current) Caution else Color(0xFF8A5300)

    /** It worked: a saved, copied or up to date confirmation. Green, tuned for both themes. */
    val success: Color
        @Composable @ReadOnlyComposable get() =
            if (LocalDarkTheme.current) Success else Color(0xFF1B7A43)

    /*
     * The tonal steps (UX polish, 2026-12-06): Material 3's surface containers by job, so a screen
     * lifts a thing by a tone rather than a shadow. They come from the same scheme as the rest, so
     * light, dark, pure black and the wallpaper's Material You scheme (Android 12 and later, the
     * brand scheme of TmSchemes below that or when the viewer prefers it) all have them.
     * Lowest to highest: [surfaceLowest], [surface], [surfaceMid], [surfaceHigh], [surfaceHighest].
     */

    /** Below [surface]: a well a list sits in, the ground of a pure black page. */
    val surfaceLowest: Color
        @Composable @ReadOnlyComposable get() =
            M3.colorScheme.surfaceContainerLowest

    /** Between [surface] and [surfaceHigh]: a card inside a sheet, a selected row at rest. */
    val surfaceMid: Color
        @Composable @ReadOnlyComposable get() =
            M3.colorScheme.surfaceContainer

    /** The top step: a chip or a control on a [surfaceHigh] panel, a skeleton's sweep. */
    val surfaceHighest: Color
        @Composable @ReadOnlyComposable get() =
            M3.colorScheme.surfaceContainerHighest

    /**
     * The tonal layer laid over a thing under a finger or a click: the text
     * colour at Material's pressed state-layer opacity, so it darkens a light card and lightens a
     * dark one by the same step.
     */
    val pressOverlay: Color
        @Composable @ReadOnlyComposable get() =
            M3.colorScheme.onSurface.copy(alpha = PRESS_OVERLAY_ALPHA)

    /** The same for a pointer resting on a thing (desktop and web): Material's hover opacity. */
    val hoverOverlay: Color
        @Composable @ReadOnlyComposable get() =
            M3.colorScheme.onSurface.copy(alpha = HOVER_OVERLAY_ALPHA)
}

/** Material 3's pressed state layer: 10 per cent of the content colour. */
const val PRESS_OVERLAY_ALPHA = 0.10f

/** Material 3's hover state layer: 8 per cent of the content colour. */
const val HOVER_OVERLAY_ALPHA = 0.08f

/** [Tone.onArt], as a constant for code that draws outside composition. */
internal val OnArt = Color.White

/** [Tone.onArtMuted]: white at 72 per cent. */
internal val OnArtMuted = Color.White.copy(alpha = 0.72f)

/** [Tone.track]: white at 30 per cent. */
internal val Track = Color.White.copy(alpha = 0.30f)
