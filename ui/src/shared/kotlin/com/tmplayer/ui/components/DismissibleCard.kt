package com.tmplayer.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.tmplayer.data.SettingsStore
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.collectIsFocusVisibleAsState
import com.tmplayer.ui.theme.focusDrawn
import com.tmplayer.ui.theme.focusRingColor
import kotlinx.coroutines.launch

/** The tag of [CardCloseButton], for tests. */
const val CARD_CLOSE_TAG = "card_close"

/**
 * The close button of an informational card: a 48 dp round target with an X, named "Dismiss" for a
 * screen reader. A touch screen taps it, a remote reaches it with the D-pad like any button and
 * presses OK. Back is not bound to it (docs/agents/tv-keys.md): Back keeps its own job.
 */
@Composable
fun CardCloseButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = LocalStrings.current.commonDismiss
    val interactions = remember { MutableInteractionSource() }
    Box(
        modifier
            .testTag(CARD_CLOSE_TAG)
            .size(48.dp)
            .pressScale(interactions)
            .focusDrawn(interactions.collectIsFocusVisibleAsState(), focusRingColor(), CircleShape)
            .clip(CircleShape)
            .clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(TmIcons.Close, contentDescription = null, tint = Tone.muted, modifier = Modifier.size(20.dp))
    }
}

/** Whether a card is drawn, and how to close it for good: see [rememberCardDismissal]. */
class CardDismissal(val shown: Boolean, val dismiss: () -> Unit)

/**
 * The state behind a closable card whose layout is its own (it draws [CardCloseButton] itself). It is
 * not [CardDismissal.shown] until the store has answered, so a closed card never flashes up; once
 * [CardDismissal.dismiss] ran the card is gone at once and [SettingsStore.dismissCard] keeps it gone
 * across restarts. [id] is one of [com.tmplayer.data.CardIds]. A remote that was on the button is
 * moved up first, so it is not left on nothing; [onDismissed] runs after the write. A card whose
 * cause can come back calls [SettingsStore.reviveCard] when it does.
 */
@Composable
fun rememberCardDismissal(id: String, settings: SettingsStore, onDismissed: () -> Unit = {}): CardDismissal {
    val stored by settings.cardDismissed(id).collectAsState(initial = true)
    var closed by remember(id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val after by rememberUpdatedState(onDismissed)
    return CardDismissal(shown = !stored && !closed) {
        focus.moveFocus(FocusDirection.Up)
        closed = true
        scope.launch {
            val _ = runCatching { settings.dismissCard(id) }
            after()
        }
    }
}

/** [content] with a [CardCloseButton] at its end, for as long as the card [id] is not dismissed. */
@Composable
fun DismissibleCard(
    id: String,
    settings: SettingsStore,
    modifier: Modifier = Modifier,
    onDismissed: () -> Unit = {},
    content: @Composable BoxScope.() -> Unit,
) {
    val card = rememberCardDismissal(id, settings, onDismissed)
    if (!card.shown) return
    Row(modifier, verticalAlignment = Alignment.Top) {
        Box(Modifier.weight(1f), content = content)
        CardCloseButton(onClick = card.dismiss)
    }
}
