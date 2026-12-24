package com.tmplayer.ui.components

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics

/**
 * A click on the dim behind a panel closes it. Pointer only: the dim is no Tab stop (a screen
 * sized, markless stop that Enter would close the panel from) and no ripple floods the picture;
 * Esc and Back are the keyboard's and the remote's way, as every panel says. The one scrim helper
 * for the phone, the television and the desktop, so no dim is a hand-rolled `clickable`.
 *
 * Never a `clickable`: that also takes the Space and Enter a focused child did not spend, so a
 * space typed into a field in the panel closed it. A screen reader still has the click.
 */
@Composable
fun Modifier.scrimDismiss(onClose: () -> Unit): Modifier {
    val close by rememberUpdatedState(onClose)
    return this
        .pointerInput(Unit) { detectTapGestures { close() } }
        .semantics(mergeDescendants = true) { onClick { close(); true } }
}

/**
 * A card that sits on a [scrimDismiss] dim: a click inside it is not a click on the dim. A tap
 * handler rather than a clickable, so the card is no Tab stop with nothing on it and a screen
 * reader hears no button that does nothing.
 */
fun Modifier.swallowClicks(): Modifier = this.pointerInput(Unit) { detectTapGestures { } }
