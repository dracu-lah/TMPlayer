package com.tmplayer.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DeviceForm
import com.tmplayer.data.Effects
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.ChoiceTokens
import com.tmplayer.ui.theme.LocalHighContrast
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.collectIsFocusVisibleAsState
import com.tmplayer.ui.theme.rememberMotion

/** A [ChoiceGroup]'s colours: the app's by default; the player's panel passes its own. */
data class ChoiceColors(
    val rest: Color,
    val onRest: Color,
    val chosen: Color,
    val onChosen: Color,
    val disabledChosen: Color,
    val onDisabledChosen: Color,
    val hover: Color,
    val press: Color,
    /** A line round every cell, under High contrast only. */
    val line: Color = Color.Unspecified,
)

object ChoiceDefaults {
    @Composable
    fun colors(): ChoiceColors = ChoiceColors(
        rest = Tone.choiceRest,
        onRest = Tone.text,
        chosen = Tone.accent,
        onChosen = Tone.onAccent,
        disabledChosen = Tone.muted.copy(alpha = DISABLED_CHOSEN_FILL).compositeOver(Tone.groupCard),
        onDisabledChosen = Tone.text.copy(alpha = DISABLED_CHOSEN_WORDS),
        hover = Tone.hoverOverlay,
        press = Tone.pressOverlay,
        line = if (LocalHighContrast.current) Tone.outline else Color.Unspecified,
    )
}

/**
 * How many answers stand on a line: all of them when every label [fits] its equal share, else two
 * lines for four to six answers, else one answer per line.
 */
internal fun choicesPerLine(count: Int, fits: (perLine: Int) -> Boolean): Int {
    if (count <= 1 || fits(count)) return count.coerceAtLeast(1)
    val half = (count + 1) / 2
    return if (count in 4..6 && fits(half)) half else 1
}

/**
 * One of two to six answers, as buttons a small gap apart: the chosen one a solid accent pill,
 * round and semi bold, with a check mark when the choices have no icons. For a finger or a pointer;
 * a television keeps [TabSwitch].
 *
 * The words are measured at the reader's own font size. Where one would break inside a word, or
 * need more than two lines, the answers take two lines (four to six of them) or one line each; the
 * check mark's room is counted for every cell, so picking never changes the layout. It reads its
 * own width, so it cannot sit under an intrinsic measurement (`IntrinsicSize`).
 *
 * [label] names the group for a screen reader (the row's title); each answer is a radio button.
 * [icon] leads each answer: over the word, or beside it from [ChoiceTokens.IconBesideFrom] a cell.
 */
@Composable
fun <T> ChoiceGroup(
    choices: List<T>,
    selected: T?,
    title: (T) -> String,
    onPick: (T) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    icon: ((T) -> ImageVector)? = null,
    tag: ((T) -> String)? = null,
    enabled: Boolean = true,
    colors: ChoiceColors = ChoiceDefaults.colors(),
    form: DeviceForm = deviceForm(),
    /** What a screen reader says for an answer whose word alone is not enough. */
    spoken: ((T) -> String)? = null,
) {
    val desktop = form == DeviceForm.Desktop
    val style = MaterialTheme.typography.labelLarge
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val tick = rememberStepTick()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val whole = maxWidth
        fun cell(perLine: Int): Dp = (whole - ChoiceTokens.Gap * (perLine - 1)) / perLine
        fun beside(perLine: Int) = perLine == 1 || cell(perLine) >= ChoiceTokens.IconBesideFrom
        val words = choices.map(title)
        val perLine = remember(words, whole, style, density.density, density.fontScale, icon != null) {
            choicesPerLine(choices.size) { n ->
                // The longest state: semi bold, with the mark beside the word where there is one.
                val mark = if (icon == null || beside(n)) ChoiceTokens.Icon + ChoiceTokens.IconGap else 0.dp
                val room = with(density) { (cell(n) - ChoiceTokens.PaddingSide * 2 - mark).roundToPx() }
                room > 0 && words.all {
                    val laid = measurer.measure(it, style.copy(fontWeight = FontWeight.SemiBold), constraints = Constraints(maxWidth = room))
                    laid.lineCount <= 2 && !breaksInsideAWord(laid)
                }
            }
        }
        val lines = choices.chunked(perLine)
        val single = perLine == 1 && choices.size > 1
        val over = icon != null && !beside(perLine)
        val least = when {
            over -> ChoiceTokens.HeightIconOver
            desktop && !single -> ChoiceTokens.HeightDesktop
            else -> ChoiceTokens.Height
        }
        Column(
            Modifier
                .fillMaxWidth()
                .selectableGroup()
                .then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier),
            verticalArrangement = Arrangement.spacedBy(ChoiceTokens.Gap),
        ) {
            lines.forEachIndexed { line, row ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(ChoiceTokens.Gap)) {
                    row.forEachIndexed { at, choice ->
                        val corners = OuterCorners(
                            topStart = line == 0 && at == 0,
                            topEnd = line == 0 && at == row.lastIndex,
                            bottomStart = line == lines.lastIndex && at == 0,
                            bottomEnd = line == lines.lastIndex && at == row.lastIndex,
                        )
                        ChoiceCell(
                            words = title(choice),
                            on = choice == selected,
                            icon = icon?.invoke(choice),
                            over = over,
                            atStart = single,
                            corners = corners,
                            outerMax = if (desktop) Dp.Infinity else ChoiceTokens.OuterMax,
                            enabled = enabled,
                            colors = colors,
                            onClick = {
                                if (choice != selected) {
                                    tick()
                                    onPick(choice)
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .heightIn(min = least)
                                .then(if (tag != null) Modifier.testTag(tag(choice)) else Modifier)
                                .then(if (spoken != null) Modifier.semantics { contentDescription = spoken(choice) } else Modifier),
                        )
                    }
                }
            }
        }
    }
}

/** Which of a cell's corners are corners of the whole group. */
private data class OuterCorners(val topStart: Boolean, val topEnd: Boolean, val bottomStart: Boolean, val bottomEnd: Boolean)

@Composable
private fun ChoiceCell(
    words: String,
    on: Boolean,
    icon: ImageVector?,
    over: Boolean,
    atStart: Boolean,
    corners: OuterCorners,
    outerMax: Dp,
    enabled: Boolean,
    colors: ChoiceColors,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val pressed by interactions.collectIsPressedAsState()
    val hovered by interactions.collectIsHoveredAsState()
    val motion = rememberMotion()
    // Colour changes at Subtle too; corners only move at Full.
    val shapeMotion = if (motion == Effects.Full) motion else Effects.Off
    val chosenShare = animateFloatAsState(if (on) 1f else 0f, Motion.enter(Motion.Role.Highlight, shapeMotion), label = "round")
    val inner = animateDpAsState(
        if (pressed && !on) ChoiceTokens.InnerPressed else ChoiceTokens.Inner,
        Motion.enter(Motion.Role.Highlight, shapeMotion),
        label = "corner",
    )
    val fill = animateColorAsState(
        when {
            on && !enabled -> colors.disabledChosen
            on -> colors.chosen
            else -> colors.rest
        },
        Motion.enter(Motion.Role.Fade, motion),
        label = "fill",
    )
    val ink = animateColorAsState(
        when {
            on && !enabled -> colors.onDisabledChosen
            on -> colors.onChosen
            !enabled -> colors.onRest.copy(alpha = colors.onRest.alpha * DISABLED_REST_WORDS)
            else -> colors.onRest
        },
        Motion.enter(Motion.Role.Fade, motion),
        label = "ink",
    )
    Box(
        modifier
            // no-press: the cell answers the finger itself, with its corners and a press layer (below).
            .selectable(
                selected = on,
                interactionSource = interactions,
                indication = null,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick,
            )
            // Read while drawing, so a move redraws and lays nothing out.
            .drawBehind {
                val outer = minOf(size.height / 2, if (outerMax == Dp.Infinity) size.height else outerMax.toPx())
                val round = size.height / 2
                fun radius(isOuter: Boolean): Float {
                    val rest = if (isOuter) outer else inner.value.toPx()
                    return rest + (round - rest) * chosenShare.value
                }
                drawCell(corners, ::radius, fill.value)
                // Nothing is laid over the chosen answer: its fill stays pure.
                if (!on && enabled && (pressed || hovered)) drawCell(corners, ::radius, if (pressed) colors.press else colors.hover)
                if (colors.line.isSpecified) drawCell(corners, ::radius, colors.line, stroke = 1.dp.toPx())
                if (focused) drawCell(corners, ::radius, if (on) colors.onChosen else colors.chosen, stroke = 2.dp.toPx())
            }
            .padding(horizontal = ChoiceTokens.PaddingSide, vertical = ChoiceTokens.PaddingEnd),
        contentAlignment = if (atStart) Alignment.CenterStart else Alignment.Center,
    ) {
        val style = MaterialTheme.typography.labelLarge
        val text: @Composable () -> Unit = {
            Text(
                words,
                style = if (on) style.copy(fontWeight = FontWeight.SemiBold) else style,
                color = ink.value,
                textAlign = if (atStart) TextAlign.Start else TextAlign.Center,
            )
        }
        val mark = icon ?: TmIcons.Check.takeIf { on }
        if (over && mark != null) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(mark, contentDescription = null, tint = ink.value, modifier = Modifier.size(ChoiceTokens.Icon))
                text()
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (mark != null) {
                    Icon(mark, contentDescription = null, tint = ink.value, modifier = Modifier.size(ChoiceTokens.Icon))
                    Spacer(Modifier.width(ChoiceTokens.IconGap))
                }
                text()
            }
        }
    }
}

/** A cell's outline filled, or with [stroke] drawn just inside it, mirrored right to left. */
private fun DrawScope.drawCell(corners: OuterCorners, radius: (Boolean) -> Float, color: Color, stroke: Float = 0f) {
    val rtl = layoutDirection == LayoutDirection.Rtl
    fun corner(outer: Boolean) = CornerRadius(maxOf(0f, radius(outer) - stroke / 2))
    val path = Path().apply {
        addRoundRect(
            RoundRect(
                Rect(Offset(stroke / 2, stroke / 2), Offset(size.width - stroke / 2, size.height - stroke / 2)),
                topLeft = corner(if (rtl) corners.topEnd else corners.topStart),
                topRight = corner(if (rtl) corners.topStart else corners.topEnd),
                bottomRight = corner(if (rtl) corners.bottomStart else corners.bottomEnd),
                bottomLeft = corner(if (rtl) corners.bottomEnd else corners.bottomStart),
            ),
        )
    }
    if (stroke > 0f) drawPath(path, color, style = Stroke(stroke)) else drawPath(path, color)
}

private const val DISABLED_REST_WORDS = 0.38f
private const val DISABLED_CHOSEN_FILL = 0.24f
private const val DISABLED_CHOSEN_WORDS = 0.6f
