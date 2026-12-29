package com.tmplayer.ui.components

import com.tmplayer.ui.theme.focusEdge
import androidx.activity.compose.BackHandler

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreInterceptKeyBeforeSoftKeyboard
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Focus
import com.tmplayer.ui.theme.Floating
import com.tmplayer.ui.theme.Tone

/**
 * A search box sized for a remote and a sofa.
 *
 * It is an ordinary focusable target, so the D-pad reaches it like any other control and the TV's
 * on-screen keyboard opens on click. The border turns accent on focus because on a 10-foot screen
 * a cursor alone is not a visible enough "you are typing here".
 */
@Composable
fun TvSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onSubmit: (() -> Unit)? = null,
    /**
     * Raised by one each time something other than a press asks for the keyboard: the voice
     * button on Fire OS, where dictation is the keyboard's (see [rememberVoiceSearch]).
     */
    editRequests: Int = 0,
    /**
     * Whether the system keyboard is the one in use. The search page hides its own keys while it
     * is, so a box that reports like a phone never shows two keyboards at once, and puts the remote
     * back on its keys when editing ends.
     */
    onEditingChange: (Boolean) -> Unit = {},
) {
    // Fire TV's remote microphone dictates into the system keyboard while it is up, and nothing
    // on screen says so; the empty field says it instead.
    val context = androidx.compose.ui.platform.LocalContext.current
    val dictationHint = if (com.tmplayer.data.DeviceQuirks.isFireTv(context)) {
        com.tmplayer.ui.i18n.LocalStrings.current.tvVoiceHintFire
    } else {
        null
    }
    // Focus alone must not start editing. On a remote the D-pad passes through this box on the
    // way to everything below it, and a keyboard that throws itself over the screen each time
    // makes the row impossible to move past. Editing begins on a deliberate press.
    var editing by remember { mutableStateOf(false) }
    // Raised by every press on the box, so OK reopens the keyboard even when editing is already on.
    var openCount by remember { mutableStateOf(0) }
    // Set around the deliberate clear-and-reclaim focus dance below (HX49), so the field's own
    // onFocusChanged does not read that blip as the viewer leaving and close editing.
    var reclaimingFocus by remember { mutableStateOf(false) }
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val field = remember { FocusRequester() }
    val box = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    val active = focused || editing
    LaunchedEffect(editing) { onEditingChange(editing) }

    LaunchedEffect(editRequests) {
        if (editRequests > 0) editing = true
    }

    // Focus must never be left on a node that is about to leave composition. When it is, Compose
    // clears focus from the whole window, and the window hands it to the first thing on screen:
    // the top of the side rail. So the box stays focusable while the text field is up (the
    // field's focus sits inside it), and on the way out the box takes focus back before the field
    // is removed: press Back and then Down and the remote carries on from here.
    // OK's press was seen by the open field: a release alone must not raise the keyboard.
    val okPressed = remember { booleanArrayOf(false) }
    fun stopEditing() {
        keyboard?.hide()
        val _ = runCatching { box.requestFocus() }
        editing = false
    }

    Row(
        modifier
            .focusRequester(box)
            .height(56.dp)
            .pressScale(interactions, Micro.PillPressScale)
            .clip(CircleShape)
            // Focus has to be as loud here as everywhere else on this screen, where a focused
            // control either fills with Accent or draws a 3dp border.
            .background(if (active) Tone.surfaceHigh else Tone.surface)
            .then(if (active) Modifier else Modifier.border(Floating.Border, Tone.outline, CircleShape))
            .focusEdge(active, CircleShape)
            .clickable(
                interactionSource = interactions,
                indication = null,
                // A role for a screen reader (WP-90): the box opens the field, as a button does.
                role = Role.Button,
            ) {
                editing = true
                openCount++
            }
            .padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MagnifierGlyph(if (active) Tone.accent else Tone.muted)
        Spacer(Modifier.width(14.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (editing) {
                // Each edit starts fresh: a flag left from the last one closed the new field on the
                // "not focused" it reports as it is composed, before its focus request landed.
                var everFocused by remember { mutableStateOf(false) }
                // The field keeps its own text and caret. The owner (a view model flow, a
                // debounce) answers a moment later, and that late echo of an earlier keystroke
                // must not rewind the field or read as a text from elsewhere (issue 4, 2026-12-21:
                // the keyboard closed mid-word and the next letter was lost).
                val held = remember { OwnText(value) }
                held.sync(value)
                // HX49: a text from elsewhere (Clear, a recent search tapped) can shrink the field
                // while the IME still holds a focus-rect query built for the old, longer text, a
                // known class of Compose foundation crash. Asking for focus again gives the IME a
                // fresh layout to ask about; it never clears focus, which hid the keyboard.
                LaunchedEffect(held.externalCount) {
                    if (held.externalCount > 0 && focused) {
                        reclaimingFocus = true
                        val _ = runCatching { field.requestFocus() }
                        reclaimingFocus = false
                    }
                }
                BasicTextField(
                    value = held.value,
                    onValueChange = { held.edit(it, onValueChange) },
                    singleLine = true,
                    // BasicTextField does not read LocalContentColor: without an explicit colour
                    // it paints black, which is invisible on this background.
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = Tone.text),
                    cursorBrush = SolidColor(Tone.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            stopEditing()
                            onSubmit?.invoke()
                        },
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(field)
                        .onPreInterceptKeyBeforeSoftKeyboard { event ->
                            noteTypingKey(event)
                            false
                        }
                        // While the TV keyboard is up it takes the remote's keys before the app
                        // sees them, so a key that arrives here means the keyboard is down (Back
                        // closed it). A text field keeps the D-pad for its cursor, which in an
                        // empty single line field goes nowhere: focus was trapped, with Back and
                        // OK eaten too. The arrows leave the field, OK brings the keyboard back
                        // and Back ends editing.
                        .onPreviewKeyEvent { event ->
                            val direction = when (event.key) {
                                Key.DirectionUp -> FocusDirection.Up
                                Key.DirectionDown -> FocusDirection.Down
                                Key.DirectionLeft -> FocusDirection.Left
                                Key.DirectionRight -> FocusDirection.Right
                                else -> null
                            }
                            when {
                                direction != null -> {
                                    if (event.type == KeyEventType.KeyDown) focusManager.moveFocus(direction)
                                    true
                                }
                                event.key == Key.Back -> {
                                    if (event.type == KeyEventType.KeyUp) stopEditing()
                                    true
                                }
                                event.key == Key.DirectionCenter -> {
                                    if (event.type == KeyEventType.KeyDown) {
                                        if (platformKeyRepeats(event) == 0) okPressed[0] = true
                                    } else if (okPressed[0]) {
                                        okPressed[0] = false
                                        keyboard?.show()
                                    }
                                    true
                                }
                                else -> false
                            }
                        }
                        .onFocusChanged { state ->
                            // onFocusChanged fires once with isFocused = false as the field is
                            // first composed, before the focus request lands. Acting on that
                            // would close editing again and the keyboard would never appear.
                            if (state.isFocused) {
                                everFocused = true
                            } else if (everFocused && !reclaimingFocus) {
                                editing = false
                            }
                        },
                )
                if (value.isEmpty() && dictationHint != null) {
                    Text(
                        dictationHint,
                        style = MaterialTheme.typography.bodyLarge,
                        color = Tone.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                LaunchedEffect(openCount) {
                    everFocused = false
                    val _ = runCatching { field.requestFocus() }
                    keyboard?.show()
                }
                BackHandler { stopEditing() }
                // A keyboard that closed itself ends the editing, and with it the input session.
                KeyboardClosedItself { stopEditing() }
            } else {
                Text(
                    value.ifEmpty { placeholder },
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (value.isEmpty()) Tone.muted else Tone.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The search field's magnifier, the same glyph as every other search in the app. */
@Composable
private fun MagnifierGlyph(color: androidx.compose.ui.graphics.Color) {
    Icon(TmIcons.Search, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
}

/**
 * The search field's text and caret, held by the field. The owner's answers are read back, but an
 * answer equal to something the field typed a moment ago is a late echo and is ignored; only a
 * text the field never made (Clear, a recent search, voice) replaces the field's own.
 */
private class OwnText(initial: String) {
    var value by mutableStateOf(TextFieldValue(initial, TextRange(initial.length)))
        private set

    /** How many texts from elsewhere have arrived; the field reclaims focus on each. */
    var externalCount by mutableStateOf(0)
        private set

    private val recent = ArrayDeque<String>()

    /** The owner's text as last read: only a change in it is news. */
    private var lastOwner = initial

    fun sync(text: String) {
        if (text == lastOwner) return
        lastOwner = text
        if (text == value.text) {
            recent.clear()
            return
        }
        // A late echo: it also retires every older text the owner skipped over, so a later recent search
        // or Clear that equals one of those is read as news, not as a stale echo.
        val seen = recent.indexOf(text)
        if (seen >= 0) {
            repeat(seen + 1) { recent.removeFirst() }
            return
        }
        recent.clear()
        value = TextFieldValue(text, TextRange(text.length))
        externalCount++
    }

    fun edit(next: TextFieldValue, onText: (String) -> Unit) {
        val changed = next.text != value.text
        value = next
        if (changed) {
            recent.addLast(next.text)
            if (recent.size > 8) recent.removeFirst()
            onText(next.text)
        }
    }
}
