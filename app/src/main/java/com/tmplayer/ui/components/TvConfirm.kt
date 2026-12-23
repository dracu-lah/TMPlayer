package com.tmplayer.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon as M3Icon
import androidx.compose.material3.MaterialTheme as M3MaterialTheme
import androidx.compose.material3.Text as M3Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tmplayer.ui.components.TmAlertDialog
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Danger
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.floatingSurface

/**
 * The one prompt shape used everywhere something is about to be deleted, signed out of, or
 * otherwise made hard to undo.
 *
 * Focus starts on Cancel. On a remote the confirm button is one careless press away, and the
 * cheap mistake should be the default.
 */
@Composable
fun TvConfirm(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    detail: String? = null,
    cancelLabel: String = LocalStrings.current.commonCancel,
    destructive: Boolean = true,
    icon: ImageVector = if (destructive) TmIcons.Warning else TmIcons.Info,
    /** Drawn under the message and detail, for a choice that belongs to the question, such as a tick box. */
    extra: (@Composable () -> Unit)? = null,
    /** Focus starts on confirm instead, for an invitation where the confirm is the safe press. */
    focusConfirm: Boolean = false,
    /** The outside service the question is about (HX93): its badge replaces the icon, drawn only. */
    service: Service? = null,
    /**
     * A field in [extra] that takes the remote first (WP-11): a key to type. The question is the
     * field, so the remote starts there instead of on a button.
     */
    focusField: FocusRequester? = null,
) {
    val cancelFocus = remember { FocusRequester() }
    val confirmFocus = remember { FocusRequester() }
    val touch = isTouch()

    // A phone gets Material's own dialog, which brings for nothing what the panel below cannot: a
    // tap on the scrim dismisses it, the predictive-back animation works, and a screen reader
    // announces it as a dialog rather than as a column of text that appeared.
    if (touch) {
        TmAlertDialog(
            onDismissRequest = onDismiss,
            // No colours stated: the scheme already answers the container, the title, the body and
            // the error red a destructive press is entitled to.
            icon = {
                if (service != null) {
                    ServiceBadge(service, size = ServiceBadgeSize.Row)
                } else {
                    M3Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (destructive) {
                            M3MaterialTheme.colorScheme.error
                        } else {
                            M3MaterialTheme.colorScheme.primary
                        },
                    )
                }
            },
            title = { M3Text(title) },
            text = {
                // Scrolls when it has to. Material's dialog does not scroll its text by itself, so
                // a phone on its side (about 360 dp tall) clipped the detail line under the icon,
                // the title and the message, and at a large font size the message as well.
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    M3Text(message, style = M3MaterialTheme.typography.bodyMedium)
                    if (detail != null) {
                        M3Text(
                            detail,
                            style = M3MaterialTheme.typography.bodySmall,
                            color = M3MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    extra?.invoke()
                }
            },
            // A press that cannot be taken back stays a text button in the error colour: filling
            // it would make the loud option the one the thumb lands on by habit.
            confirmButton = {
                if (destructive) {
                    TextButton(
                        onClick = onConfirm,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = M3MaterialTheme.colorScheme.error,
                        ),
                    ) { M3Text(confirmLabel) }
                } else {
                    PressButton(onClick = onConfirm) { M3Text(confirmLabel) }
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { M3Text(cancelLabel) }
            },
        )
        return
    }

    // The field's way to the buttons (WP-11 keys, Mi TV 2026-12-07), handed to [extra]'s field.
    val keyboard = LocalSoftwareKeyboardController.current
    val field = remember(confirmFocus) { ConfirmField(confirmFocus) }
    field.keyboard = keyboard

    // In its own window, so every prompt sits over the whole app, the navigation rail included.
    // A prompt with a field asks the window to make room for the keyboard where the keyboard says
    // how much it covers; one that says nothing is answered by the panel moving up (below).
    FloatingWindow(onDismiss = onDismiss, resizeForKeyboard = focusField != null) {
        // Sized to the words, not to the screen. These prompts carry one line of question and
        // two buttons; a panel wide enough for a paragraph just leaves the viewer's eye
        // travelling across empty space to find the answer.
        val panel = min(maxWidth - PhonePad.Side * 2, PANEL_MAX)
        // While the keyboard is up the panel stands at the top of the screen with only its title,
        // the field and the buttons: the TV keyboard covered the lower half, Cancel and OK with it,
        // and the remote's Down moved inside the keyboard (Mi TV, 2026-12-07).
        val typing = focusField != null && field.typing

        Column(
            Modifier
                .then(if (typing) Modifier.align(Alignment.TopCenter).padding(top = TYPING_TOP) else Modifier)
                .width(panel)
                .floatingSurface()
                .padding(horizontal = 32.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (service != null) {
                    ServiceBadge(service, size = ServiceBadgeSize.Credit)
                } else {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (destructive) Danger else Tone.accent,
                        modifier = Modifier.size(28.dp),
                    )
                }
                // A Material dialog's headline, as the pickers' (ChoiceSheet) is.
                Text(title, style = MaterialTheme.typography.headlineSmall, color = Tone.text)
            }
            if (!typing) {
                Text(message, style = MaterialTheme.typography.bodyMedium, color = Tone.text)
                if (detail != null) {
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = Tone.muted)
                }
            }
            CompositionLocalProvider(LocalConfirmField provides field.takeIf { focusField != null }) { extra?.invoke() }

            // Cancel is the quiet one and confirm the loud one, stated by which button is used
            // rather than by a colour table each caller passes in. At the bottom end, where a
            // Material dialog keeps its actions and the pickers keep Close.
            PromptButtons(Modifier.fillMaxWidth().padding(top = 4.dp), spacing = 12.dp) {
                // 48 dp targets: the buttons alone are 40 dp (F-17).
                TmSecondaryButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp).focusRequester(cancelFocus),
                ) {
                    Text(cancelLabel)
                }
                // Red only while the remote is on it: at rest both buttons look alike, so the filled one is the one
                // that OK presses, plain from the sofa.
                TmButton(onClick = onConfirm, destructive = destructive, quietAtRest = true, modifier = Modifier.heightIn(min = 48.dp).focusRequester(confirmFocus)) {
                    Text(confirmLabel)
                }
            }
        }

        LaunchedEffect(Unit) { val _ = runCatching { (focusField ?: if (focusConfirm) confirmFocus else cancelFocus).requestFocus() } }
    }
}

/** As wide as this prompt ever gets, on any screen. */
private val PANEL_MAX = 520.dp

/** The panel's distance from the top of the screen while the keyboard is up: the TV's safe area. */
private val TYPING_TOP = 27.dp

/**
 * What a television [TvConfirm] with a field (its `focusField`) hands that field: the keyboard
 * opened on the release of OK and never on its press, so the keyboard that comes up does not take
 * the same press as a key of its own (the Mi TV's typed a "q"); Done on the keyboard, or Enter,
 * closing it and putting the remote on the confirm button; and whether the keyboard is up, which
 * moves the panel above it.
 */
@Stable
class ConfirmField internal constructor(private val confirm: FocusRequester) {
    /** The keyboard is up, or was asked for, and the field still has the remote. */
    var typing: Boolean by mutableStateOf(false)
        private set

    internal var keyboard: SoftwareKeyboardController? = null

    /** Text arrived in the field: a keyboard is typing into it. */
    fun typed() {
        typing = true
    }

    internal fun openKeyboard() {
        typing = true
        keyboard?.show()
    }

    /** Done or Enter: the keyboard goes and the remote is on the confirm button. */
    fun done() {
        keyboard?.hide()
        typing = false
        val _ = runCatching { confirm.requestFocus() }
    }

    internal fun left() {
        typing = false
    }
}

/** The [ConfirmField] of the television prompt drawing this field; null elsewhere (a phone's dialog, any other field). */
val LocalConfirmField = staticCompositionLocalOf<ConfirmField?> { null }

/**
 * The keys of a field inside a television [TvConfirm] (see [ConfirmField]): OK opens the keyboard
 * when it is let go, Enter is Done. Put it on the field's outermost modifier, so it hears the keys
 * before the text field does. Nothing outside such a prompt.
 */
@Composable
fun Modifier.confirmFieldKeys(): Modifier {
    val field = LocalConfirmField.current ?: return this
    return this
        .onFocusChanged { if (!it.hasFocus) field.left() }
        .onPreviewKeyEvent { event ->
            when (event.key) {
                Key.DirectionCenter -> {
                    if (event.type == KeyEventType.KeyUp) field.openKeyboard()
                    true
                }
                Key.Enter, Key.NumPadEnter -> {
                    if (event.type == KeyEventType.KeyUp) field.done()
                    true
                }
                else -> false
            }
        }
}

/** The keyboard's Done for a field inside a television [TvConfirm]: to the confirm button. Default elsewhere. */
@Composable
fun confirmFieldActions(): KeyboardActions {
    val field = LocalConfirmField.current ?: return KeyboardActions.Default
    return KeyboardActions(onDone = { field.done() })
}


