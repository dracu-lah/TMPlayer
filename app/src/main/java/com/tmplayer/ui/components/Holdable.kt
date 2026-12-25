package com.tmplayer.ui.components

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import com.tmplayer.data.FormFactor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics

/**
 * OK opens the thing; holding OK opens its menu.
 *
 * On the remote this is written out of key events: `combinedClickable`'s long press does not fire
 * for a D-pad hold on the target device, and it swallows the ordinary click as well. Auto-repeat is
 * the signal used instead, since the first repeat arrives exactly at the system's own long-press
 * interval and needs no timer of ours. Click therefore fires on key up, not key down, so that a
 * hold does not also count as a press. The press is told to [interactionSource] as `clickable` would,
 * so the shared press sink (`pressScale`) answers it; a hold lets it go as the menu opens.
 *
 * A finger sends no key events, and the semantics below describe the gestures without performing
 * them, so touch goes to `combinedClickable`: its long press does work on a real screen, and it
 * brings the press ripple that focus colour alone cannot stand in for.
 *
 * With no [onHold] (a card being ticked) OK alone is left. It stays this modifier rather than a
 * plain clickable: swapping one for the other makes a new focus node, and the remote standing on
 * the card was thrown to the first card of the list.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun Modifier.holdable(
    interactionSource: MutableInteractionSource,
    onClick: () -> Unit,
    onHold: (() -> Unit)?,
): Modifier {
    if (!FormFactor.isTv(LocalContext.current)) {
        // no-press: the shared wrapper: its callers answer the press
        return secondaryPress(onHold).combinedClickable(
            interactionSource = interactionSource,
            indication = LocalIndication.current,
            role = Role.Button,
            onLongClick = onHold,
            onClick = onClick,
        )
    }

    // Not Compose state: nothing renders from it, and it is written from inside a key callback
    // whose only job is to remember, until the key comes back up, that this press was a hold.
    val held = remember { booleanArrayOf(false) }
    val pressed = remember { arrayOfNulls<PressInteraction.Press>(1) }
    fun letGo() {
        pressed[0]?.let { interactionSource.tryEmit(PressInteraction.Release(it)) }
        pressed[0] = null
    }

    return this
        // Merged (WP-90): a screen reader names the tile by what is in it (title, facts, progress),
        // not as an empty button.
        .semantics(mergeDescendants = true) {
            role = Role.Button
            onClick { onClick(); true }
            if (onHold != null) onLongClick { onHold(); true }
        }
        .onKeyEvent { event ->
            // The remote's info key, where it has one, is the same request as a hold: tell me
            // about this. One press, on the way down; the release lands in the window it opened.
            if (event.key in INFO_KEYS) {
                if (onHold == null) return@onKeyEvent false
                if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) onHold()
                return@onKeyEvent true
            }
            if (event.key !in OK_KEYS) return@onKeyEvent false
            when (event.type) {
                KeyEventType.KeyDown -> {
                    // A hold opens a menu in its own window, which takes the key up with it, so
                    // the release below may never arrive here to clear this. Every fresh press
                    // starts at repeat zero, and that is the reliable place to start again.
                    if (event.nativeKeyEvent.repeatCount == 0) {
                        held[0] = false
                        letGo()
                        pressed[0] = PressInteraction.Press(Offset.Zero).also { interactionSource.tryEmit(it) }
                    }
                    if (onHold != null && !held[0] && event.nativeKeyEvent.repeatCount > 0) {
                        held[0] = true
                        letGo()
                        onHold()
                    }
                    true
                }

                KeyEventType.KeyUp -> {
                    letGo()
                    if (!held[0]) onClick()
                    held[0] = false
                    true
                }

                else -> false
            }
        }
        .focusable(interactionSource = interactionSource)
}

/**
 * What a long press does, from a mouse or a keyboard on a tablet or a phone: a right click, the
 * keyboard's menu key, or Shift+F10, as on every other app with a pointer. A finger keeps its long
 * press ([combinedClickable], which also gives the long press its buzz).
 *
 * Goes before the clickable in the chain: the right click is taken on the way in, so the
 * clickable never sees it as the start of a press.
 */
@Composable
fun Modifier.secondaryPress(onSecondary: (() -> Unit)?): Modifier {
    if (onSecondary == null) return this
    val action = rememberUpdatedState(onSecondary)
    return this
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                        event.changes.forEach { it.consume() }
                        action.value()
                    }
                }
            }
        }
        .onKeyEvent { event ->
            val menu = event.key == Key.Menu || (event.key == Key.F10 && event.isShiftPressed)
            if (!menu) return@onKeyEvent false
            if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) action.value()
            true
        }
}

/**
 * A plain press, with the feedback each device understands.
 *
 * A television already marks the focused thing with a border and a colour, so a ripple there is
 * noise. A phone has no focus to show, and without the ripple a tap has no visible answer until
 * whatever it started finishes.
 */
@Composable
fun Modifier.pressable(
    interactionSource: MutableInteractionSource,
    onClick: () -> Unit,
    // no-press: the shared wrapper
): Modifier = clickable(
    interactionSource = interactionSource,
    indication = if (FormFactor.isTv(LocalContext.current)) null else LocalIndication.current,
    role = Role.Button,
    onClick = onClick,
)

/**
 * Ignores the release of an OK that was already down when this window appeared.
 *
 * A window opened by [holdable] arrives while the viewer is still holding OK. The release then
 * goes to the new window, where it would land on whatever has just taken focus and choose it: a
 * hold would open a menu and pick its first line in one gesture. Only a release that follows a
 * press seen here is a press by the viewer, so that is the only one let through.
 *
 * Preview rather than ordinary key handling: the stray release has to be stopped before it
 * reaches the focused row, not after.
 */
@Composable
fun Modifier.ignoreStrayRelease(): Modifier {
    val pressed = remember { booleanArrayOf(false) }
    return onPreviewKeyEvent { event ->
        if (event.key !in OK_KEYS) return@onPreviewKeyEvent false
        when (event.type) {
            KeyEventType.KeyDown -> {
                // Only the start of a press counts. The hold that opened this window keeps
                // repeating into it, and treating a repeat as a press would arm the release
                // this exists to stop.
                if (event.nativeKeyEvent.repeatCount == 0) pressed[0] = true
                !pressed[0]
            }

            KeyEventType.KeyUp -> !pressed[0]
            else -> false
        }
    }
}

/**
 * What "OK" arrives as.
 *
 * D-pad centre is the remote's own button. Enter comes from remotes that report their centre key
 * as a keyboard Enter, and from anything plugged into the stick's USB port.
 */
private val OK_KEYS = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

/**
 * What "tell me about this" arrives as: the info key most remotes carry (an "i", or a Guide key
 * on some), and the keyboard's context menu key on anything with a keyboard plugged in.
 */
private val INFO_KEYS = setOf(Key.Info, Key.Menu)

/**
 * The hold, Menu and info keys for a card that handles its own OK ([holdable] is for one that does
 * not): read on the way down to it, so a held OK or Menu opens [onHold] and never also presses it.
 */
@Composable
fun Modifier.holdKeys(onHold: () -> Unit): Modifier {
    val held = remember { booleanArrayOf(false) }
    return onPreviewKeyEvent { event ->
        val down = event.type == KeyEventType.KeyDown
        when {
            event.key in INFO_KEYS -> {
                if (down && event.nativeKeyEvent.repeatCount == 0) onHold()
                true
            }
            event.key !in OK_KEYS -> false
            down && event.nativeKeyEvent.repeatCount == 0 -> {
                held[0] = false
                false
            }
            down -> {
                if (!held[0]) {
                    held[0] = true
                    onHold()
                }
                true
            }
            else -> held[0].also { held[0] = false }
        }
    }
}
