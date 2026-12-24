package com.tmplayer.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.tmplayer.data.PerfLog
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.collectIsFocusVisibleAsState
import com.tmplayer.ui.theme.focusDrawn
import com.tmplayer.ui.theme.focusRingColor
import kotlinx.coroutines.launch

/** The tag of [CardCloseButton], for tests. */
const val CARD_CLOSE_TAG = "card_close"

/** The tag of [DismissibleCard]'s box, for tests. */
const val DISMISSIBLE_CARD_TAG = "dismissible_card"

/** Room kept at the end of a card's content for [CardCloseButton] laid over its corner. */
private val CLOSE_ROOM = 40.dp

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
 * cause can come back calls [SettingsStore.reviveCard] when it does. [refocus] is the direction the
 * remote moves before the card goes (null: the caller does it).
 */
@Composable
fun rememberCardDismissal(
    id: String,
    settings: SettingsStore,
    onDismissed: () -> Unit = {},
    refocus: FocusDirection? = FocusDirection.Up,
): CardDismissal {
    // The last answer, saved: a page coming back draws the card in its first frame, so a list scrolled
    // to its very end is not pulled up by the card's height. Never read yet counts as closed.
    var known by rememberSaveable("known-$id") { mutableStateOf(true) }
    val answered by settings.cardDismissed(id).collectAsState(initial = null)
    val stored = answered ?: known
    SideEffect { answered?.let { known = it } }
    // Saved, so a lazy item scrolled off and back (or a rotation) stays closed before the write lands.
    var closed by rememberSaveable(id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val after by rememberUpdatedState(onDismissed)
    return CardDismissal(shown = !stored && !closed) {
        if (refocus != null) focus.moveFocus(refocus)
        closed = true
        scope.launch {
            runCatchingCancellable { settings.dismissCard(id) }.onFailure { PerfLog.note("card $id: dismiss not saved: ${it.message}") }
            after()
        }
    }
}

/**
 * [content] with a [CardCloseButton] laid over the card's top end corner, inside [modifier]'s
 * bounds (so inside the card's own background), for as long as the card [id] is not dismissed. The
 * content keeps [CLOSE_ROOM] clear at its end, which is the right side in a mirrored layout too.
 */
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
    Box(modifier.testTag(DISMISSIBLE_CARD_TAG)) {
        Box(Modifier.padding(end = CLOSE_ROOM), content = content)
        CardCloseButton(onClick = card.dismiss, modifier = Modifier.align(Alignment.TopEnd))
    }
}

/**
 * The store a [DismissibleNote] keeps its close in. Every app theme provides it through
 * [ProvideNotes]; without one (a preview, a test) a note is closed for the visit only, and that is
 * logged once.
 */
val LocalNoteStore = staticCompositionLocalOf<SettingsStore?> { null }

/** Card shape as the root read it (true is Landscape): null until the store has answered. */
val LocalCardShapeRead = staticCompositionLocalOf<Boolean?> { null }

/** The closed note ids as the root read them from [LocalNoteStore]: null until the store has answered. */
private val LocalClosedNotes = staticCompositionLocalOf<State<Set<String>?>?> { null }

/**
 * Provides [settings] as the [LocalNoteStore] and reads the closed notes once here, at the root, so
 * by the time a screen with notes is composed the answer is already in hand and a note's slot is
 * decided in its first frame (a list or grid never jumps when a closed note would have shown).
 */
@Composable
fun ProvideNotes(settings: SettingsStore, content: @Composable () -> Unit) {
    val closed = settings.closedCards.collectAsState(initial = null)
    // Card shape is read here too: this is the one root the phone, the television and the desktop share.
    val landscapeCards by settings.cardsLandscape.collectAsState(initial = null as Boolean?)
    CompositionLocalProvider(
        LocalNoteStore provides settings,
        LocalClosedNotes provides closed,
        LocalCardShapeRead provides landscapeCards,
        LocalLandscapeCards provides (landscapeCards == true),
        content = content,
    )
}

private var loggedNoStore = false

/**
 * [CardDismissal] for the note [id] (one of [com.tmplayer.data.CardIds]), kept in [LocalNoteStore].
 * Not [CardDismissal.shown] until the store has answered, so a closed note never flashes in. A
 * screen whose layout depends on whether a note shows (a grid's header slot and index offset)
 * reads [CardDismissal.shown] from this and hands it to [DismissibleNote], so both agree.
 */
@Composable
fun rememberNoteDismissal(id: String): CardDismissal {
    val store = LocalNoteStore.current
    var closedHere by rememberSaveable(id) { mutableStateOf(false) }
    var known by rememberSaveable("known-note-$id") { mutableStateOf<Boolean?>(null) }
    val scope = rememberCoroutineScope()
    val rooted = LocalClosedNotes.current
    // Without a provider above (a test), the store is read here instead.
    val own = if (rooted == null && store != null) store.closedCards.collectAsState(initial = null) else null
    val stored = (rooted ?: own)?.value
    if (store == null && !loggedNoStore) {
        loggedNoStore = true
        PerfLog.note("notes: no store provided, a closed note comes back next visit")
    }
    val closedThere = stored?.let { id in it }
    SideEffect { closedThere?.let { known = it } }
    val shown = !closedHere && (if (store == null) true else !(closedThere ?: known ?: true))
    return CardDismissal(shown = shown) {
        closedHere = true
        if (store != null) {
            scope.launch { runCatchingCancellable { store.dismissCard(id) }.onFailure { PerfLog.note("note $id: dismiss not saved: ${it.message}") } }
        }
    }
}

/**
 * A thin variant of [DismissibleCard]: an explanatory line with the same [CardCloseButton] at its
 * end, gone for good once closed. The button is a normal focus target the D-pad reaches, takes no
 * first focus of its own, and when it holds the focus as it is pressed the focus moves on first.
 */
@Composable
fun DismissibleNote(
    id: String,
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodySmall,
    dismissal: CardDismissal = rememberNoteDismissal(id),
) {
    if (!dismissal.shown) return
    val focus = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = style, color = Tone.muted, modifier = Modifier.weight(1f))
        CardCloseButton(
            onClick = {
                if (focused) focus.moveFocus(FocusDirection.Next)
                dismissal.dismiss()
            },
            modifier = Modifier.onFocusChanged { focused = it.hasFocus },
        )
    }
}
