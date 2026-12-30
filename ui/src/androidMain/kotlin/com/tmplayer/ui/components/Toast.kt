package com.tmplayer.ui.components

import com.tmplayer.ui.theme.rememberMotion
import com.tmplayer.ui.components.ToastKind
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlin.math.max

/**
 * A short confirmation, for an action whose result the viewer cannot see happen.
 *
 * Deliberately rare. Most of this app answers for itself: a card that vanishes, a pill that
 * changes its label, a list that redraws. A message about something already on screen is just
 * noise. What earns one is the opposite case: the effect lands somewhere the viewer is not
 * looking, on a screen they are about to leave, or nowhere visible at all.
 *
 * Shown by [TopMessageHost] as a [ToastCard] standing [ToastLayout.Gap] above the floating bar
 * (by its measured top edge, [ToastFloor]), the keyboard or the system bar, so it never covers
 * any of them. Called with a [ToastKind] it takes that kind's colour and icon. The system's own
 * toast, which sits at the bottom and cannot be moved on Android 11 and later, is only the
 * fallback for a message raised while no host is on screen.
 */
@Composable
fun rememberToast(): Toaster {
    val context = LocalContext.current
    return remember(context) {
        Toaster(
            post = { message: String, kind: ToastKind -> showMessage(context, message, kind) },
            postByPress = { message: String, kind: ToastKind -> showMessage(context, message, kind, byPress = true) },
        )
    }
}

/**
 * [rememberToast] for code outside composition: in the card while a host is showing, else the system's toast.
 * [byPress]: the viewer's own press caused this message, so the card also buzzes ([pressHaptic]) when
 * it shows. False (the default) for anything that arrives by itself; it never buzzes.
 */
fun showMessage(context: Context, message: String, kind: ToastKind = ToastKind.Info, byPress: Boolean = false) {
    if (TopMessages.hosts > 0 && TopMessages.flow.tryEmit(TopMessage(message, kind = kind, byPress = byPress))) return
    systemToast(context, message)
}

/**
 * A buzz for a press whose result is not a message (a download started): played by the host, so it
 * has the same gates as every haptic. Dropped when no host is showing.
 */
fun pressHaptic(haptic: Haptic) {
    TopMessages.buzz.tryEmit(haptic)
}

/**
 * The system's toast, made on the main thread whatever thread asks. A coroutine that wrote to the
 * disk can resume on the writer's thread, and Toast there throws (no Looper): Forget all in the
 * remembered languages crashed so when the settings store answered from its own thread.
 */
private fun systemToast(context: Context, message: String) {
    val main = Looper.getMainLooper()
    if (Looper.myLooper() == main) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    } else {
        Handler(main).post { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
    }
}

/**
 * [rememberToast] with one action on the card, for a change that is easy to make by mistake (a
 * chat hidden from its menu): "Undo" beside the words on a touch screen, held a little longer.
 * Under a remote the action is a pill the remote can walk to (it takes no focus on its own, so a
 * message never steals the viewer's place), held 12 s, and Back closes the message.
 */
@Composable
fun rememberActionToast(): ActionToaster {
    val context = LocalContext.current
    return remember(context) {
        ActionToaster { message: String, action: String, kind: ToastKind, byPress: Boolean, onAction: () -> Unit ->
            if (!(TopMessages.hosts > 0 && TopMessages.flow.tryEmit(TopMessage(message, action, onAction, kind, byPress)))) {
                systemToast(context, message)
            }
        }
    }
}

internal class TopMessage(
    val text: String,
    val action: String? = null,
    val onAction: (() -> Unit)? = null,
    val kind: ToastKind = ToastKind.Info,
    val byPress: Boolean = false,
)

private object TopMessages {
    val flow = MutableSharedFlow<TopMessage>(extraBufferCapacity = 8)

    /** Haptics asked for from code with no view of its own; the host plays them. */
    val buzz = MutableSharedFlow<Haptic>(extraBufferCapacity = 8)

    @Volatile
    var hosts = 0
}

/**
 * Where [showMessage] draws. A phone: a [ToastCard] at the foot, centred, [ToastLayout.Gap] over the
 * floating bar, the keyboard or the system bar, whichever stands highest; it fills the width less
 * 16 dp at each side up to 560 dp, and a swipe sends it away. A television: a [TvNoticeCard] in the
 * notice slot under the screen header, at the end, inside the 5 per cent margin; Back closes it
 * and the remote walking its pills holds the timer. How long it stays is [ToastTiming] (4 s, 8 s
 * with an action, 10 s at most, longer on a television), a newer message replacing the one
 * showing, except while the remote is in it: then the new one waits its turn. A line with no
 * button and no fault to tell never replaces one that has a button (Undo): the newest such line
 * waits until that card has gone. Put once over the whole app.
 */
@Composable
fun BoxScope.TopMessageHost(
    /** True while nothing of the open profile may show (its PIN, the picker): a message waiting goes unseen. */
    suppressed: Boolean = false,
) {
    var shown by remember { mutableStateOf<TopMessage?>(null) }
    // Messages that arrived while the remote was in the card: replacing it would lose its action.
    val waiting = remember { mutableStateListOf<TopMessage>() }
    // The plain line waiting behind a card with a button: one at most.
    var later by remember { mutableStateOf<TopMessage?>(null) }
    LaunchedEffect(suppressed) {
        if (suppressed) {
            shown = null
            later = null
            waiting.clear()
        }
    }
    var serial by remember { mutableIntStateOf(0) }
    var last by remember { mutableStateOf(TopMessage("")) }
    val touch = isTouch()
    // Counted only while its screen is at least STARTED: the shell stays composed behind the player,
    // and a message sent to that hidden host would be lost; the system toast shows over any screen.
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        var counted = false
        fun sync() {
            val visible = owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
            if (visible && !counted) { counted = true; TopMessages.hosts++ }
            if (!visible && counted) { counted = false; TopMessages.hosts-- }
        }
        val observer = androidx.lifecycle.LifecycleEventObserver { _, _ -> sync() }
        owner.lifecycle.addObserver(observer)
        sync()
        onDispose {
            owner.lifecycle.removeObserver(observer)
            if (counted) TopMessages.hosts--
        }
    }
    val play = rememberHaptics()
    val suppressedNow by androidx.compose.runtime.rememberUpdatedState(suppressed)
    // The remote walking the card's pills holds the timer; leaving starts the full length again.
    var held by remember { mutableStateOf(false) }
    val show: (TopMessage) -> Unit = { message ->
        // A newer plain line makes the waiting one old news.
        if (message.action == null) later = null
        shown = message
        last = message
        serial++
        // The hand feels what the press led to, as the card shows it; not under a PIN or the picker.
        if (message.byPress && !suppressedNow) play(message.kind.pressHaptic())
    }
    LaunchedEffect(Unit) {
        TopMessages.flow.collect { message ->
            val plain = message.action == null && message.kind != ToastKind.Error
            when {
                held || waiting.isNotEmpty() -> waiting.add(message)
                plain && shown?.action != null -> later = message
                else -> show(message)
            }
        }
    }
    LaunchedEffect(Unit) {
        TopMessages.buzz.collect { haptic -> if (!suppressedNow) play(haptic) }
    }
    LaunchedEffect(shown == null) { if (shown == null) held = false }
    LaunchedEffect(serial, held) {
        val message = shown ?: return@LaunchedEffect
        if (held) return@LaunchedEffect
        delay(ToastTiming.durationMs(message.text, message.action != null, message.kind, remote = !touch))
        shown = null
    }
    // A remote has no swipe to send a message away: Back closes it (the next Back leaves as usual).
    // Composed only while a message shows, so it is the newest handler and wins over the screen's:
    // registered once at start-up it would sit under every handler a screen adds later.
    if (!touch && shown != null && !suppressed) com.tmplayer.ui.nav.BackHandler(enabled = true) { shown = null }
    val still = rememberLessMotion()
    val motion = rememberMotion()
    // The next waiting message comes once the card before it has left the screen, so the remote
    // is already back where it was.
    var cardUp by remember { mutableStateOf(false) }
    LaunchedEffect(shown == null, cardUp, waiting.size) {
        if (shown != null || cardUp) return@LaunchedEffect
        if (waiting.isNotEmpty()) show(waiting.removeAt(0)) else later?.let { later = null; show(it) }
    }
    if (!touch) {
        // A television: the notice slot under the header, end aligned, inside the safe area.
        AnimatedVisibility(
            visible = shown != null && !suppressed,
            modifier = Modifier.tvNoticePlacement(TvNoticeStack.Priority.Toast),
            enter = ToastMotion.enterFromTop(motion),
            exit = ToastMotion.exit(motion, fromTop = true),
        ) {
            DisposableEffect(Unit) {
                cardUp = true
                onDispose { cardUp = false }
            }
            val message = last
            val action = message.action
            val onAction = message.onAction
            TvNoticeCard(
                kind = message.kind,
                message = message.text,
                actions = if (action == null || onAction == null) emptyList() else listOf(TvNoticeAction(action, onAction)),
                onDismiss = { shown = null },
                animateIcon = !still,
                onHeld = { held = it },
            )
        }
        return
    }
    val density = LocalDensity.current
    val inset = max(WindowInsets.ime.getBottom(density), WindowInsets.navigationBars.getBottom(density))
    val bottom = with(density) { ToastLayout.clearancePx(ToastFloor.px, inset, 0, ToastLayout.Gap.roundToPx()).toDp() }
    AnimatedVisibility(
        visible = shown != null && !suppressed,
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = bottom),
        enter = ToastMotion.enter(motion),
        exit = ToastMotion.exit(motion),
    ) {
        val message = last
        val action = message.action
        val onAction = message.onAction
        ToastCard(
            kind = message.kind,
            message = message.text,
            modifier = Modifier.padding(horizontal = ToastLayout.PhoneMargin).widthIn(max = ToastLayout.PhoneMax).fillMaxWidth(),
            large = false,
            fillWidth = true,
            animateIcon = !still,
            dismiss = ToastDismiss.Swipe,
            onDismiss = { shown = null },
            action = if (action == null || onAction == null) {
                null
            } else {
                {
                    ToastActionButton(action, message.kind) {
                        onAction()
                        shown = null
                    }
                }
            },
        )
    }
}
