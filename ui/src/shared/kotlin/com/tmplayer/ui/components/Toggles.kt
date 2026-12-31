package com.tmplayer.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.collectIsFocusVisibleAsState
import com.tmplayer.ui.theme.contrastRatio
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.rememberMotion

/*
 * The one motion of switches, ticks, radios and chips (docs/agents/motion.md). Material's own
 * controls keep their look; what differs by the "Animations and effects" setting is how they
 * change state. Full: Material's own movement (the thumb slides, the tick draws in, the dot grows).
 * Subtle: a short cross-fade, nothing moves. Off and the system's animations off: at once.
 * Every fade is read in the draw or layer phase, and nothing asks for frames at rest.
 */

/** [content] for [state]: itself at Full, so Material moves it, and otherwise the old faded into the new. */
@Composable
private fun <T> StateSwap(state: T, motion: Effects, modifier: Modifier, content: @Composable (T) -> Unit) {
    if (motion == Effects.Full) {
        Box(modifier) { content(state) }
    } else {
        // A newly composed control shows its state settled, so nothing inside it travels.
        Crossfade(state, modifier, Motion.enter(Motion.Role.Fade, motion), label = "stateSwap") { content(it) }
    }
}

/*
 * Below Full a control is composed anew for each state, which would drop a keyboard's focus. So one
 * that takes presses itself takes them on a holder that stays, and Material's part only draws.
 */

@Composable
private fun holderRipple() = ripple(bounded = false, radius = 20.dp)

/** Material's [Switch] with the shared motion: at every level the track's colour fades. */
@Composable
fun TmSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val motion = rememberMotion()
    val colors = SwitchDefaults.colors()
    // Material swaps the track's colour at once, so its track is left clear and drawn here instead.
    val clear = SwitchDefaults.colors(
        checkedTrackColor = Color.Transparent,
        checkedBorderColor = Color.Transparent,
        uncheckedTrackColor = Color.Transparent,
        uncheckedBorderColor = Color.Transparent,
        disabledCheckedTrackColor = Color.Transparent,
        disabledCheckedBorderColor = Color.Transparent,
        disabledUncheckedTrackColor = Color.Transparent,
        disabledUncheckedBorderColor = Color.Transparent,
    )
    val on = animateFloatAsState(if (checked) 1f else 0f, Motion.enter(Motion.Role.Fade, motion), label = "switchOn")
    val track = Modifier.drawWithCache {
        // Made with the size, not on every draw of the fade.
        val line = SWITCH_LINE.toPx()
        val stroke = Stroke(line)
        onDrawBehind {
            val t = on.value
            val fill = lerp(
                if (enabled) colors.uncheckedTrackColor else colors.disabledUncheckedTrackColor,
                if (enabled) colors.checkedTrackColor else colors.disabledCheckedTrackColor,
                t,
            )
            val edge = lerp(
                if (enabled) colors.uncheckedBorderColor else colors.disabledUncheckedBorderColor,
                if (enabled) colors.checkedBorderColor else colors.disabledCheckedBorderColor,
                t,
            )
            val box = Size(SWITCH_WIDTH.toPx(), SWITCH_HEIGHT.toPx())
            val at = Offset((size.width - box.width) / 2, (size.height - box.height) / 2)
            val round = CornerRadius(box.height / 2)
            drawRoundRect(fill, at, box, round)
            drawRoundRect(edge, at + Offset(line / 2, line / 2), Size(box.width - line, box.height - line), CornerRadius((box.height - line) / 2), stroke)
        }
    }
    val holds = motion != Effects.Full && onCheckedChange != null
    val holder = if (holds) {
        // no-press: the holder of a control at Off, where nothing moves
        modifier.toggleable(checked, remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, holderRipple(), enabled, Role.Switch) { onCheckedChange?.invoke(it) }
            .minimumInteractiveComponentSize()
    } else {
        modifier
    }
    StateSwap(checked, motion, holder.then(track)) { state ->
        Switch(checked = state, onCheckedChange = if (holds) null else onCheckedChange, enabled = enabled, colors = clear)
    }
}

/** Material 3's switch track. */
private val SWITCH_WIDTH = 52.dp
private val SWITCH_HEIGHT = 32.dp
private val SWITCH_LINE = 2.dp

/** Material's [Checkbox] with the shared motion. */
@Composable
fun TmCheckbox(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val motion = rememberMotion()
    val holds = motion != Effects.Full && onCheckedChange != null
    val holder = if (holds) {
        // no-press: the holder at Off
        modifier.toggleable(checked, remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, holderRipple(), enabled, Role.Checkbox) { onCheckedChange?.invoke(it) }
            .minimumInteractiveComponentSize()
    } else {
        modifier
    }
    StateSwap(checked, motion, holder) { state ->
        Checkbox(checked = state, onCheckedChange = if (holds) null else onCheckedChange, enabled = enabled)
    }
}

/** Material's [TriStateCheckbox] with the shared motion. */
@Composable
fun TmTriStateCheckbox(
    state: ToggleableState,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val motion = rememberMotion()
    val holds = motion != Effects.Full && onClick != null
    val holder = if (holds) {
        // no-press: the holder at Off
        modifier.triStateToggleable(state, remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, holderRipple(), enabled, Role.Checkbox) { onClick?.invoke() }
            .minimumInteractiveComponentSize()
    } else {
        modifier
    }
    StateSwap(state, motion, holder) { shown ->
        TriStateCheckbox(state = shown, onClick = if (holds) null else onClick, enabled = enabled)
    }
}

/** Material's [RadioButton] with the shared motion. */
@Composable
fun TmRadioButton(
    selected: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val motion = rememberMotion()
    val holds = motion != Effects.Full && onClick != null
    val holder = if (holds) {
        // no-press: the holder at Off
        modifier.selectable(selected, remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, holderRipple(), enabled, Role.RadioButton) { onClick?.invoke() }
            .minimumInteractiveComponentSize()
    } else {
        modifier
    }
    StateSwap(selected, motion, holder) { state ->
        RadioButton(selected = state, onClick = if (holds) null else onClick, enabled = enabled)
    }
}

/**
 * Material's [FilterChip] whose chosen fill fades in and out, with a press that sinks. Material's
 * chip swaps its fill at once, so its own is left clear ([colors]) and [selectedFill] is drawn here,
 * behind it, at the chip's own height rather than its 48 dp touch target's.
 */
@Composable
fun TmFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    shape: Shape = FilterChipDefaults.shape,
    selectedFill: Color = Tone.selectedFill,
    colors: SelectableChipColors = tmChipColors(selectedFill),
) {
    val interactions = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    // A television's chip answers the remote with the focus fill, as its other pills do: the chosen
    // chip is solid at rest, so Material's faint focus layer would leave the two looking the wrong way round.
    val focused by interactions.collectIsFocusVisibleAsState()
    val underRemote = focused && LocalFocusStyle.current.tv
    val focusFill = Tone.focusFill
    val focusInk = Tone.onFocusFill
    val ring = lookalikeRing().takeOrElse { if (LocalFocusStyle.current.highContrast) focusInk else Color.Unspecified }
    val fill = animateColorAsState(
        when {
            underRemote -> focusFill
            selected -> selectedFill
            else -> selectedFill.copy(alpha = 0f)
        },
        Motion.enter(Motion.Role.Fade, rememberMotion()),
        label = "chipFill",
    )
    // The label's line grows a chip past 32 dp at a large font, and the fill with it.
    val line = MaterialTheme.typography.labelLarge.lineHeight
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = label,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        shape = shape,
        colors = if (underRemote) {
            FilterChipDefaults.filterChipColors(
                containerColor = Color.Transparent,
                selectedContainerColor = Color.Transparent,
                labelColor = focusInk,
                iconColor = focusInk,
                selectedLabelColor = focusInk,
                selectedLeadingIconColor = focusInk,
                selectedTrailingIconColor = focusInk,
            )
        } else {
            colors
        },
        // The focus fill needs no edge round it, and Material's would cross the focus line.
        border = if (underRemote) null else FilterChipDefaults.filterChipBorder(enabled = true, selected = selected),
        interactionSource = interactions,
        modifier = modifier
            .pressScale(interactions, Micro.PillPressScale)
            .drawWithCache {
                val height = maxOf(FilterChipDefaults.Height.toPx(), line.toPx()).coerceAtMost(size.height)
                val top = (size.height - height) / 2
                val outline = shape.createOutline(Size(size.width, height), layoutDirection, this)
                // Inside the fill, so it follows the chip's own height as the fill does.
                val inner = lineInside(shape, Size(size.width, height))
                onDrawBehind {
                    drawContext.transform.translate(0f, top)
                    drawOutline(outline, fill.value)
                    if (underRemote && ring.isSpecified) drawLineInside(inner, ring)
                    drawContext.transform.translate(0f, -top)
                }
            },
    )
}

/**
 * [TmFilterChip]'s colours over [selectedFill]. Material writes a chosen chip in the ink of its own
 * container colour, which is light on the app's near-white [Tone.selectedFill] (white on white,
 * 2026-12-25): over that fill the words and both glyphs take [Tone.onSelected].
 */
@Composable
fun tmChipColors(selectedFill: Color): SelectableChipColors {
    val ink = if (selectedFill == Tone.selectedFill) Tone.onSelected else MaterialTheme.colorScheme.onSecondaryContainer
    return FilterChipDefaults.filterChipColors(
        containerColor = Color.Transparent,
        selectedContainerColor = Color.Transparent,
        selectedLabelColor = ink,
        selectedLeadingIconColor = ink,
        selectedTrailingIconColor = ink,
    )
}

/**
 * The ring of a focused chip on a television where the focus fill looks like a chosen chip's fill
 * (Monochrome: both near white, or near black): a line in the focus ink, so the chip under the remote
 * is never taken for the chosen one. [Color.Unspecified], the plain fill swap, otherwise.
 */
@Composable
@ReadOnlyComposable
fun lookalikeRing(): Color =
    if (LocalFocusStyle.current.tv && contrastRatio(Tone.focusFill, Tone.selectedFill) < LOOKALIKE) Tone.onFocusFill else Color.Unspecified

/** The focus line's width on a chip. */
private val RING = 2.dp

private fun CacheDrawScope.lineInside(shape: Shape, box: Size): Outline {
    val line = RING.toPx()
    return shape.createOutline(Size(box.width - 2 * line, box.height - 2 * line), layoutDirection, this)
}

/** A rim of the fill stays outside the line, so it reads on a page of the line's own colour. */
private fun DrawScope.drawLineInside(inner: Outline, color: Color) {
    val line = RING.toPx()
    drawContext.transform.translate(line, line)
    drawOutline(inner, color, style = Stroke(line))
    drawContext.transform.translate(-line, -line)
}

/** [lookalikeRing] drawn just inside [shape]; nothing while [color] is unspecified. */
fun Modifier.focusLineInside(shape: Shape, color: Color): Modifier =
    if (!color.isSpecified) this else drawWithCache {
        val inner = lineInside(shape, size)
        onDrawWithContent {
            drawContent()
            drawLineInside(inner, color)
        }
    }

/** Two fills closer than this in contrast read as one. */
internal const val LOOKALIKE = 1.2f

/** A fill behind a button's face that fades between its states, read in the draw phase only. */
@Composable
fun Modifier.fadingFill(color: Color, shape: Shape): Modifier {
    val shown = animateColorAsState(color, Motion.enter(Motion.Role.Fade, rememberMotion()), label = "fadingFill")
    return drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        onDrawBehind { drawOutline(outline, shown.value) }
    }
}

/**
 * The television's switch, drawn rather than dispatched (the row is the control). The knob slides
 * at Full and only fades at Subtle; the track and knob colours fade. All read in the draw phase.
 */
@Composable
fun PillSwitch(
    checked: Boolean,
    track: Color,
    knob: Color,
    modifier: Modifier = Modifier,
    width: Dp = 64.dp,
    height: Dp = 34.dp,
    knobSize: Dp = 26.dp,
) {
    val motion = rememberMotion()
    val at = animateFloatAsState(if (checked) 1f else 0f, if (motion == Effects.Full) Motion.caught(Motion.Role.Small, motion, entering = true) else snap(), label = "knobAt")
    val trackColor = animateColorAsState(track, Motion.enter(Motion.Role.Fade, motion), label = "switchTrack")
    val knobColor = animateColorAsState(knob, Motion.enter(Motion.Role.Fade, motion), label = "switchKnob")
    // Subtle: the knob is at its new end at once and fades in there.
    val shown = remember { androidx.compose.animation.core.Animatable(1f) }
    val first = remember { booleanArrayOf(true) }
    androidx.compose.runtime.LaunchedEffect(checked) {
        if (first[0]) {
            first[0] = false
        } else if (motion == Effects.Subtle) {
            shown.snapTo(0f)
            shown.animateTo(1f, Motion.enter(Motion.Role.Fade, motion))
        }
    }
    Spacer(
        modifier
            // The row is the switch for a screen reader (Role.Switch on the row): this only draws it.
            .clearAndSetSemantics {}
            .size(width, height)
            .drawBehind {
                drawRoundRect(trackColor.value, cornerRadius = CornerRadius(size.height / 2))
                val radius = knobSize.toPx() / 2
                val edge = 4.dp.toPx() + radius
                val along = edge + (size.width - 2 * edge) * at.value
                val x = if (layoutDirection == LayoutDirection.Rtl) size.width - along else along
                drawCircle(knobColor.value, radius, Offset(x, size.height / 2), alpha = shown.value)
            },
    )
}
