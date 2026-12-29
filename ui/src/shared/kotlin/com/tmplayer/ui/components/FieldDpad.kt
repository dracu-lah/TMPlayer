package com.tmplayer.ui.components

import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardActionScope
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreInterceptKeyBeforeSoftKeyboard
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import com.tmplayer.ui.nav.BackHandler

/**
 * A text field under a remote is either closed or typing (the TV keyboard that would not close,
 * 2026-12-29). Closed, the field is read only: focus alone starts no text input session, so no
 * keyboard app (nor the "type on your phone" banner of a phone used as the remote) comes up or
 * stays up. OK opens it; Back, Done, Search, the arrows and losing the focus close it, which ends
 * the session. On a touch screen and the desktop the field is always typing.
 *
 * The field takes it as `readOnly = !state.typing`, `Modifier.tvField(state)` and, for its
 * keyboard's own keys, [tvFieldActions]. The arrows are part of it: a one line field keeps the
 * D-pad for its cursor, so a remote would otherwise be trapped in it (Raju pass 2, sign in).
 */
@Stable
class TvFieldState internal constructor(private val touch: Boolean, openAtFirst: Boolean) {
    var typing: Boolean by mutableStateOf(touch || openAtFirst)
        private set

    fun open() {
        typing = true
    }

    fun close() {
        if (!touch) typing = false
    }
}

/** [openOnce] for a sheet whose only purpose is typing: the first focus opens the keyboard. */
@Composable
fun rememberTvFieldState(openOnce: Boolean = false): TvFieldState {
    val touch = isTouch()
    return remember(touch) { TvFieldState(touch, openOnce) }
}

/**
 * The remote's keys and Back for a field following [state]. [onDone] is Enter from a real keyboard
 * while typing (the keyboard's own Done is the field's `keyboardActions`, which must call
 * [TvFieldState.close] too); null leaves Enter to the field, a new line in a message box.
 * Nothing on a touch screen.
 */
@Composable
fun Modifier.tvField(state: TvFieldState, onDone: (() -> Unit)? = null): Modifier {
    if (isTouch()) return this
    val focusManager = LocalFocusManager.current
    // Read here, beside the field, so that in a dialog it is the dialog's window that is asked.
    val keyboard = LocalSoftwareKeyboardController.current
    val own = remember { FocusRequester() }
    // [0] OK's press was seen here, [1] Back's was taken before the keyboard.
    val seen = remember { BooleanArray(2) }
    var focused by remember { mutableStateOf(false) }
    // Letters typed on a closed field, held until it is writable: read only, it would drop them.
    val held = remember { mutableListOf<() -> Unit>() }
    val replay = rememberKeyReplay()
    LaunchedEffect(state.typing) {
        val keys = held.toList()
        held.clear()
        if (state.typing) keys.forEach { it() }
    }
    // Back where it comes through the window's dispatcher (Android 13 and newer, or keyboard down).
    // Only with the focus: a field waiting to open once (the country guess) must not take the Back.
    BackHandler(enabled = state.typing && focused) { state.close() }
    // A keyboard that closed itself leaves the session open behind it: end it.
    KeyboardClosedItself { if (focused) state.close() }

    fun key(event: KeyEvent): Boolean {
        val direction = when (event.key) {
            Key.DirectionUp -> FocusDirection.Up
            Key.DirectionDown -> FocusDirection.Down
            Key.DirectionLeft -> FocusDirection.Left
            Key.DirectionRight -> FocusDirection.Right
            else -> null
        }
        if (direction != null) {
            if (event.type == KeyEventType.KeyDown) {
                state.close()
                focusManager.moveFocus(direction)
            }
            return true
        }
        val enter = event.key == Key.Enter || event.key == Key.NumPadEnter
        if (enter && state.typing && onDone == null) return false
        if (enter || event.key == Key.DirectionCenter) {
            if (event.type == KeyEventType.KeyDown) {
                if (platformKeyRepeats(event) == 0) seen[0] = true
            } else if (seen[0]) {
                // On the release, never the press: the keyboard would take the release as a key.
                seen[0] = false
                when {
                    !state.typing -> state.open()
                    enter -> {
                        state.close()
                        onDone?.invoke()
                    }
                    else -> keyboard?.show()
                }
            }
            return true
        }
        // A letter from a real keyboard opens the field and is typed once it has; so are those
        // that arrive before then, in their order.
        if ((!state.typing || held.isNotEmpty()) && event.type == KeyEventType.KeyDown &&
            event.utf16CodePoint >= ' '.code && event.utf16CodePoint != DELETE
        ) {
            held += replay(event)
            state.open()
            return true
        }
        return false
    }

    return this
        .focusRequester(own)
        .onFocusChanged {
            if (it.hasFocus) {
                if (!focused && handedOn) state.open()
                focused = true
            } else if (focused) {
                focused = false
                seen[0] = false
                state.close()
            }
        }
        // Back while the keyboard is up (Android 12 and older): taken before the keyboard, so one
        // press both closes it and ends the session.
        .onPreInterceptKeyBeforeSoftKeyboard { event ->
            noteTypingKey(event)
            if (event.key != Key.Back) return@onPreInterceptKeyBeforeSoftKeyboard false
            if (event.type == KeyEventType.KeyDown) {
                if (state.typing) seen[1] = true
                seen[1]
            } else {
                val ours = seen[1]
                seen[1] = false
                if (ours) state.close()
                ours
            }
        }
        .onPreviewKeyEvent(::key)
        // A screen reader's click and a mouse or finger on a television box open it too.
        .semantics {
            onClick {
                val _ = runCatching { own.requestFocus() }
                state.open()
                true
            }
        }
        .pointerInput(state) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                state.open()
            }
        }
}

private const val DELETE = 127

/**
 * Calls [onClosed] when the on screen keyboard goes away, where the window is told its size. Not
 * while a real keyboard is in use: a television (Android 11) may then hide its own at the first
 * key, and closing the field there drops the letters that follow. Back and the arrows still close it.
 */
@Composable
fun KeyboardClosedItself(onClosed: () -> Unit) {
    val shown = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val attached = hardKeyboardAttached()
    val wasShown = remember { BooleanArray(1) }
    LaunchedEffect(shown) {
        if (wasShown[0] && !shown && !attached && !lastKeyHard) onClosed()
        wasShown[0] = shown
    }
}

/** Whether the last key a field saw came from a real keyboard. */
private var lastKeyHard = false

/** For a field's key handler that runs before the on screen keyboard, see [KeyboardClosedItself]. */
fun noteTypingKey(event: KeyEvent) {
    lastKeyHard = platformHardKey(event)
}

/** True only while [handKeyboardOn] is moving the focus. */
private var handedOn = false

/** Typing goes on in the field [move] takes the focus to: the keyboard's Next, a paste that flows on. */
fun handKeyboardOn(move: () -> Unit) {
    handedOn = true
    try {
        move()
    } finally {
        handedOn = false
    }
}

/**
 * [actions] for a field following [state]: Done, Search and Go close it before they act, and Next
 * opens the field it lands on. A touch screen's [actions] are left as they are.
 */
@Composable
fun tvFieldActions(state: TvFieldState, actions: KeyboardActions = KeyboardActions.Default): KeyboardActions {
    if (isTouch()) return actions
    fun KeyboardActionScope.closing(own: (KeyboardActionScope.() -> Unit)?, action: ImeAction) {
        state.close()
        if (own != null) own() else defaultKeyboardAction(action)
    }
    return KeyboardActions(
        onDone = { closing(actions.onDone, ImeAction.Done) },
        onSearch = { closing(actions.onSearch, ImeAction.Search) },
        onGo = { closing(actions.onGo, ImeAction.Go) },
        onSend = actions.onSend,
        onPrevious = actions.onPrevious,
        onNext = {
            handKeyboardOn { actions.onNext?.invoke(this) ?: defaultKeyboardAction(ImeAction.Next) }
        },
    )
}
