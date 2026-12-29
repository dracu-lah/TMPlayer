package com.tmplayer.ui.components

import kotlin.math.sin
import kotlin.math.PI
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import com.tmplayer.ui.theme.rememberMotion
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.Motion
import com.tmplayer.data.Effects
import android.view.ViewConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.DisposableEffect
import androidx.compose.animation.core.Animatable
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
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics

/**
 * The focused [holdable] on a television: the activity tells it when an arrow was pressed and nothing
 * took it, which is the end of a row. It never sees the key itself, so focus and keys are untouched.
 */
object RowEnd {
    internal var target: ((Int) -> Unit)? = null

    /** An arrow nothing took: [keyCode] left or right, on its first press only. */
    fun onUnhandled(keyCode: Int, repeat: Int) {
        if (repeat != 0) return
        when (keyCode) {
            android.view.KeyEvent.KEYCODE_DPAD_LEFT -> target?.invoke(-1)
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> target?.invoke(1)
        }
    }
}

private val NUDGE = 6.dp
private val HOLD_BAR = 3.dp
private const val HOLD_SHOWS_AFTER_MS = 120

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
    /** A phone's own menu where [onHold] starts selecting instead ([pickPress]); a television ignores it. */
    onMenu: (() -> Unit)? = null,
): Modifier {
    if (!FormFactor.isTv(LocalContext.current)) {
        return pickPress(interactionSource, LocalIndication.current, onClick, onHold, onMenu)
    }

    // Not Compose state: nothing renders from it, and it is written from inside a key callback
    // whose only job is to remember, until the key comes back up, that this press was a hold.
    val held = remember { booleanArrayOf(false) }
    val pressed = remember { arrayOfNulls<PressInteraction.Press>(1) }
    // Both drawn only (IX-1), so no frame composes or lays out: how much of the hold has passed, and
    // the small push when the remote presses past the last thing that way.
    val full = rememberMotion() == Effects.Full
    val scope = rememberCoroutineScope()
    val filled = remember { Animatable(0f) }
    val pushed = remember { Animatable(0f) }
    val filling = remember { arrayOfNulls<Job>(1) }
    val way = remember { floatArrayOf(0f) }
    val nudge = remember(full) {
        { direction: Int ->
            if (full) {
                way[0] = direction.toFloat()
                scope.launch {
                    pushed.snapTo(0f)
                    pushed.animateTo(1f, Motion.Loops.own(Motion.Medium))
                    pushed.snapTo(0f)
                }
            }
        }
    }
    val focused = remember { booleanArrayOf(false) }
    DisposableEffect(nudge) {
        if (focused[0]) RowEnd.target = nudge
        onDispose { if (RowEnd.target === nudge) RowEnd.target = null }
    }
    fun fill(on: Boolean) {
        filling[0]?.cancel()
        filling[0] = scope.launch {
            filled.snapTo(0f)
            if (!on) return@launch
            // A plain press is over before this, so it never flashes.
            val wait = ViewConfiguration.getLongPressTimeout() - HOLD_SHOWS_AFTER_MS
            filled.animateTo(1f, Motion.Loops.own(wait.coerceAtLeast(1), delayMs = HOLD_SHOWS_AFTER_MS))
            // The key up can be taken by another window: the bar never stays.
            delay(HOLD_SHOWS_AFTER_MS.toLong())
            filled.snapTo(0f)
        }
    }
    val bar = Tone.accent
    fun letGo() {
        if (filling[0] != null) fill(false)
        pressed[0]?.let { interactionSource.tryEmit(PressInteraction.Release(it)) }
        pressed[0] = null
    }

    return this
        .onFocusChanged {
            focused[0] = it.isFocused
            if (it.isFocused) {
                RowEnd.target = nudge
            } else {
                if (RowEnd.target === nudge) RowEnd.target = null
                if (filling[0] != null) fill(false)
            }
        }
        .drawWithContent {
            val push = sin(pushed.value * PI).toFloat() * way[0] * NUDGE.toPx()
            translate(left = push) { this@drawWithContent.drawContent() }
            val share = filled.value
            if (share > 0f) {
                // From the reading side: the right in a right to left language.
                val width = size.width * share
                val x = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
                drawRect(bar, topLeft = Offset(x + push, 0f), size = Size(width, HOLD_BAR.toPx()))
            }
        }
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
                        if (onHold != null && full) fill(true)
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
 * A finger's press on a card or row whose videos can be ticked: the one behaviour they all share.
 * Outside a selection: [onClick] opens, [onHold] ticks at once, [onMenu] is the card's own menu (right
 * click, menu key, TalkBack's "More options"), and the hold is then announced as "Select".
 * While ticking: pass [selected] (ticked or not) and no hold or menu; a tap or a hold runs [onClick].
 * The bar over it is [com.tmplayer.ui.browse.VideoPickBar] over [com.tmplayer.ui.browse.VideoPicks].
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun Modifier.pickPress(
    interactionSource: MutableInteractionSource?,
    indication: androidx.compose.foundation.Indication?,
    onClick: () -> Unit,
    onHold: (() -> Unit)?,
    onMenu: (() -> Unit)? = null,
    selected: Boolean? = null,
): Modifier {
    val s = com.tmplayer.ui.i18n.LocalStrings.current
    val tick = rememberToggleTick()
    val press: () -> Unit = if (selected == null) onClick else ({
        tick(!selected)
        onClick()
    })
    return secondaryPress(onMenu ?: onHold)
        .then(
            if (selected == null && onMenu == null) {
                Modifier
            } else {
                Modifier.semantics {
                    if (selected != null) this.selected = selected
                    if (onMenu != null) {
                        customActions = listOf(CustomAccessibilityAction(s.commonMoreOptions) { onMenu(); true })
                    }
                }
            },
        )
        // no-press: the shared wrapper: its callers answer the press
        .combinedClickable(
            interactionSource = interactionSource,
            indication = indication,
            role = Role.Button,
            onLongClickLabel = s.browseSelect.takeIf { onMenu != null },
            onLongClick = onHold,
            onClick = press,
        )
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
