package com.tmplayer.ui.browse

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tmplayer.ui.components.Haptic
import com.tmplayer.ui.components.IndeterminateSpinner
import com.tmplayer.ui.components.Micro
import com.tmplayer.ui.components.PlayPress
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.components.pressScale
import com.tmplayer.ui.components.rememberHaptics
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.Tv
import com.tmplayer.ui.theme.collectIsFocusVisibleAsState
import com.tmplayer.ui.theme.focusRingOnHighContrast

/**
 * The one bright primary action pill shared by Home's carousel, empty-state hero cards and title
 * detail pages (T0.12): filled in [Tone.primaryAction] with [Tone.onPrimaryAction] ink (near-white
 * `#F2F4F5` on dark and pure black, near-black on light, whatever the accent).
 *
 * - [compact]: phone hero size (`160..200.dp` wide, `48.dp` tall, `24.dp` total horizontal side
 *   room = `12.dp` each side, single-line ellipsis even at 1.3x system font scale).
 * - [large]: wide desktop/tablet detail stance (`56.dp` tall, `minWidth = 176.dp`).
 * - [calm]: TV banner rest state (calm tinted fill so [Tone.focusFill] is the sole bright signal
 *   when focused; ring added only under High contrast focus).
 * - [onLongClick]: optional long-press action (opening the phone hero quick-actions sheet).
 */
@Composable
fun HeroPill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    stretch: Boolean = false,
    focus: FocusRequester? = null,
    icon: ImageVector? = TmIcons.Play,
    calm: Boolean = false,
    compact: Boolean = false,
    large: Boolean = false,
    showBusy: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    /** A pill at the end of a one line card on a television: only as wide as its word, [Tv.CompactPill] tall. */
    small: Boolean = false,
    /** The television Home hero's pill: 52 dp high, 148 to 300 wide, a see-through fill at rest. */
    hero: Boolean = false,
    /** Play in the television detail page's one row: as tall as the pills beside it, as wide as its word. */
    inRow: Boolean = false,
) {
    val tv = !isTouch()
    val interactions = remember { MutableInteractionSource() }
    val play = rememberHaptics()
    val focused by interactions.collectIsFocusVisibleAsState()
    val hovered by interactions.collectIsHoveredAsState()
    // On a television a white button at rest beside a white focused one read as two focused buttons
    // (2026-12-23): at rest the main button wears the Home banner's see-through fill there.
    val quiet = hero || (!calm && LocalFocusStyle.current.tv)
    val fill by animateColorAsState(
        when {
            focused -> Tone.focusFill
            quiet -> Tone.text.copy(alpha = HERO_PLAY_ALPHA)
            calm -> Tone.primaryAction.copy(alpha = CALM_TINT).compositeOver(Tone.surfaceHigh)
            hovered && !tv -> Tone.primaryAction.copy(alpha = 0.88f)
            else -> Tone.primaryAction
        },
        Motion.standard(Motion.Fast),
        label = "heroPillFill",
    )
    val ink by animateColorAsState(
        when {
            focused -> Tone.onFocusFill
            quiet -> Tone.text
            calm -> Tone.text
            else -> Tone.onPrimaryAction
        },
        Motion.standard(Motion.Fast),
        label = "heroPillInk",
    )
    // Television: the bigger pill for 10 feet, sized in layout so focus never changes it.
    val tvLarge = tv && !compact && !inRow
    val widthModifier = when {
        small || inRow -> Modifier
        hero -> Modifier.widthIn(min = HERO_HOME_MIN_WIDTH, max = HERO_HOME_MAX_WIDTH)
        stretch -> Modifier.widthIn(max = HERO_PILL_MAX).fillMaxWidth()
        compact -> Modifier.widthIn(min = HERO_COMPACT_MIN, max = HERO_COMPACT_MAX)
        tvLarge -> Modifier.widthIn(min = HERO_TV_MIN_WIDTH, max = HERO_PILL_MAX)
        large -> Modifier.widthIn(min = 176.dp, max = HERO_PILL_MAX)
        else -> Modifier.widthIn(min = 160.dp, max = HERO_PILL_MAX)
    }
    val minHeight = when {
        small -> Tv.CompactPill
        hero -> HERO_PILL_HEIGHT
        compact || inRow -> HERO_COMPACT_HEIGHT
        tv || large -> HERO_LARGE_HEIGHT
        else -> HERO_PILL_HEIGHT
    }
    val horizontalPad = when {
        small -> 16.dp
        inRow -> if (LocalSqueezedPill.current) HERO_COMPACT_SIDE_PAD else 20.dp
        hero -> HERO_HOME_SIDE_PAD
        (compact || large) && LocalSqueezedPill.current -> HERO_SQUEEZED_SIDE_PAD
        compact -> HERO_COMPACT_SIDE_PAD
        tvLarge -> HERO_TV_SIDE_PAD
        large -> 26.dp
        else -> 24.dp
    }
    val indication = if (!tv) LocalIndication.current else null
    val clickModifier = if (onLongClick != null) {
        // press: on the pill below
        Modifier.combinedClickable(
            interactionSource = interactions,
            indication = indication,
            role = Role.Button,
            onClick = { play(Haptic.Tap); onClick() },
            onLongClickLabel = onLongClickLabel,
            onLongClick = { play(Haptic.LongPress); onLongClick() },
        )
    } else {
        // press: on the pill below
        Modifier.clickable(
            interactionSource = interactions,
            indication = indication,
            role = Role.Button,
            onClick = { play(Haptic.Tap); onClick() },
        )
    }
    val iconSize = when {
        inRow -> 22.dp
        compact -> COMPACT_ICON
        hero -> 22.dp
        tvLarge -> HERO_TV_ICON
        large -> 24.dp
        else -> 22.dp
    }
    val textStyle = when {
        inRow -> MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold)
        small -> MaterialTheme.typography.labelLarge
        hero -> MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold)
        compact -> MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
        tvLarge -> MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)
        large -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
        else -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
    }

    Row(
        modifier
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .then(widthModifier)
            .heightIn(min = minHeight)
            .pressScale(interactions, Micro.PillPressScale)
            .clip(CircleShape)
            .background(fill)
            .focusRingOnHighContrast(focused, CircleShape)
            .then(clickModifier)
            .padding(horizontal = horizontalPad, vertical = if (compact || small || inRow) 6.dp else 8.dp),
        horizontalArrangement = Arrangement.spacedBy(if (compact) COMPACT_ICON_GAP else 8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            if (showBusy) {
                Crossfade(PlayPress.starting, label = "heroPillBusy") { busy ->
                    if (busy) {
                        Box(Modifier.size(iconSize), contentAlignment = Alignment.Center) {
                            IndeterminateSpinner(color = ink, strokeWidth = 2.5.dp, modifier = Modifier.size(iconSize - 2.dp))
                        }
                    } else {
                        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(iconSize))
                    }
                }
            } else {
                Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(iconSize))
            }
        }
        val density = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(HERO_PILL_MAX_SCALE)),
        ) {
            Text(
                text = label,
                style = textStyle,
                color = ink,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                onTextLayout = onTextLayout ?: {},
            )
        }
    }
}

/** The width a compact pill with an icon needs to show [label] whole. */
@Composable
internal fun compactHeroPillWidth(label: String): Dp {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
    return remember(label, style, density) {
        val capped = Density(density.density, density.fontScale.coerceAtMost(HERO_PILL_MAX_SCALE))
        val words = measurer.measure(label, style, maxLines = 1, softWrap = false, density = capped).size.width
        // A pixel to spare for rounding.
        with(density) { (words + 1).toDp() } + HERO_COMPACT_SIDE_PAD * 2 + COMPACT_ICON + COMPACT_ICON_GAP
    }
}

private val COMPACT_ICON = 20.dp
private val COMPACT_ICON_GAP = 6.dp

/** The most the pill's words grow with the system font. */
private const val HERO_PILL_MAX_SCALE = 1.3f

/** Standard touch height for primary pills. */
val HERO_PILL_HEIGHT = 52.dp

/** Compact touch height for the phone hero carousel's Play and Resume pill (and TV 48 dp height). */
val HERO_COMPACT_HEIGHT = 48.dp

/** Wide-window detail page pill height. */
val HERO_LARGE_HEIGHT = 56.dp

/** Television pill: minimum width, side padding and icon size (height is [HERO_LARGE_HEIGHT]). */
val HERO_TV_MIN_WIDTH = 180.dp
val HERO_TV_SIDE_PAD = 28.dp
val HERO_TV_ICON = 26.dp

/** The television Home hero's pills (Play, Details): widths, side padding and their fills at rest. */
val HERO_HOME_MIN_WIDTH = 148.dp
val HERO_HOME_MAX_WIDTH = 300.dp
val HERO_HOME_SIDE_PAD = 24.dp
const val HERO_PLAY_ALPHA = 0.30f
const val HERO_DETAILS_ALPHA = 0.15f

/** Compact phone hero width bounds: 160 to 200 dp wide, 24 dp total side room (12 dp each side). */
internal val HERO_COMPACT_MIN = 160.dp
internal val HERO_COMPACT_MAX = 200.dp
internal val HERO_COMPACT_SIDE_PAD = 12.dp
internal val HERO_SQUEEZED_SIDE_PAD = 8.dp

/** Set by a row too narrow for its buttons (DR-1): Play gives up side padding before a button leaves. */
internal val LocalSqueezedPill = androidx.compose.runtime.compositionLocalOf { false }

/** On a tablet or a phone on its side, a full-width pill would be a bar; this is its widest. */
private val HERO_PILL_MAX = 420.dp

/** How much of [Tone.primaryAction] tints a calm pill over the raised surface. */
private const val CALM_TINT = 0.2f
