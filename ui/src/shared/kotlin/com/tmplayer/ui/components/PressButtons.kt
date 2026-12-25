package com.tmplayer.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonElevation
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.theme.Tone

/*
 * The native buttons with the one press feel (MI5, owner 2026-12-08): Material's own filled, tonal
 * and outlined button sink to [Micro.PillPressScale] (0.98) over 100 ms and a round icon button to
 * [Micro.PressScale] (0.92), with no bounce and the ripple kept. The scale is [pressScale], so it is
 * off on a television and where motion is not allowed, and it is a graphics layer only: the button's
 * layout, and so every screenshot of it, is the same as Material's.
 *
 * Same parameters and defaults as Material's, so a call site changes its name and nothing more.
 * Pass [interactionSource] where the caller reads it too (a keyboard ring); it is made here
 * otherwise.
 */

/**
 * A television's button for a dialog the shared screens draw: its words, their glyph if any, what OK
 * does, and the modifier. The app fills it with its own TV button, so focus looks as it does everywhere else.
 * Null on a phone and the desktop, where the buttons below serve.
 */
val LocalTvDialogButton = staticCompositionLocalOf<(@Composable (String, ImageVector?, () -> Unit, Modifier) -> Unit)?> { null }

/** The glyph before a button's words, at Material's size and gap. Decorative: the words name the button. */
@Composable
fun ButtonGlyph(icon: ImageVector, tint: Color = LocalContentColor.current) {
    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(ButtonDefaults.IconSize))
    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
}

/** [Button] that sinks under a press. */
@Composable
fun PressButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.shape,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    elevation: ButtonElevation? = ButtonDefaults.buttonElevation(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        modifier = modifier.pressScale(source, Micro.PillPressScale),
        enabled = enabled,
        shape = shape,
        colors = colors,
        elevation = elevation,
        border = border,
        contentPadding = contentPadding,
        interactionSource = source,
        content = content,
    )
}

/** [FilledTonalButton] that sinks under a press. */
@Composable
fun PressTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.filledTonalShape,
    colors: ButtonColors = ButtonDefaults.filledTonalButtonColors(),
    elevation: ButtonElevation? = ButtonDefaults.filledTonalButtonElevation(),
    border: BorderStroke? = ButtonEdge.stroke(enabled),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier.pressScale(source, Micro.PillPressScale),
        enabled = enabled,
        shape = shape,
        colors = colors,
        elevation = elevation,
        border = border,
        contentPadding = contentPadding,
        interactionSource = source,
        content = content,
    )
}

/** [OutlinedButton] that sinks under a press. */
@Composable
fun PressOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.outlinedShape,
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(),
    elevation: ButtonElevation? = null,
    border: BorderStroke? = ButtonEdge.stroke(enabled),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.pressScale(source, Micro.PillPressScale),
        enabled = enabled,
        shape = shape,
        colors = colors,
        elevation = elevation,
        border = border,
        contentPadding = contentPadding,
        interactionSource = source,
        content = content,
    )
}

/** [TextButton] that sinks under a press, for a sheet whose words are its buttons. */
@Composable
fun PressTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    TextButton(
        onClick = onClick,
        modifier = modifier.pressScale(source, Micro.PillPressScale),
        enabled = enabled,
        interactionSource = source,
        content = content,
    )
}

/** [IconButton] that sinks under a press, deeper than a pill ([Micro.PressScale]). */
@Composable
fun PressIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    IconButton(
        onClick = onClick,
        modifier = modifier.pressScale(source, Micro.PressScale),
        enabled = enabled,
        colors = colors,
        interactionSource = source,
        content = content,
    )
}

/** The 1 dp edge of a secondary, tonal or outlined button ([Tone.buttonEdge]), faint when disabled like the control itself. */
object ButtonEdge {
    @Composable
    fun stroke(enabled: Boolean = true): BorderStroke =
        BorderStroke(1.dp, if (enabled) Tone.buttonEdge else Tone.buttonEdge.copy(alpha = DISABLED_ALPHA))

    private const val DISABLED_ALPHA = 0.38f
}
