package com.tmplayer.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import com.tmplayer.ui.components.Deeper
import com.tmplayer.ui.components.Origin
import com.tmplayer.ui.components.deeperWindow
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.desktop.os.WindowChromeMode
import com.tmplayer.ui.components.scrimDismiss
import com.tmplayer.ui.components.LocalBottomChrome
import com.tmplayer.ui.theme.rememberMotion
import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.FloatingTone
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.floatingBorder

/** The panel's size inside a window; [full] when it takes the whole window. */
internal data class ModalSize(val width: Dp, val height: Dp, val full: Boolean)

private val MODAL_MAX_WIDTH = 1040.dp
private val MODAL_MAX_HEIGHT = 820.dp
private val MODAL_MARGIN = 40.dp

/** Below this window the panel would be a thin ring of scrim, so it fills the window (as the detail sheet does). */
private val MODAL_FULL_BELOW_WIDTH = 1100.dp
private val MODAL_FULL_BELOW_HEIGHT = 700.dp

internal fun modalSize(windowWidth: Dp, windowHeight: Dp): ModalSize =
    if (windowWidth < MODAL_FULL_BELOW_WIDTH || windowHeight < MODAL_FULL_BELOW_HEIGHT) {
        ModalSize(windowWidth, windowHeight, full = true)
    } else {
        ModalSize(
            minOf(MODAL_MAX_WIDTH, windowWidth - MODAL_MARGIN * 2),
            minOf(MODAL_MAX_HEIGHT, windowHeight - MODAL_MARGIN * 2),
            full = false,
        )
    }

/**
 * Settings and Downloads (the destinations [Destination.isModal] names) as a centred panel over a
 * scrim, with the page they were opened from still drawn under it. The routing is unchanged: the
 * panel is open exactly while [ShellState.destination] is one of them. Esc, Back, a click on the
 * scrim, the panel's X and the page's own Back close it ([ShellState.closeModal], through Shell's
 * back handler), Tab stays inside it, and focus goes back to the page on the way out. A video
 * playing draws over it and takes the keys; the panel (and what was picked in it) waits underneath.
 *
 * Not used in the big-screen mode, where the TV's bar must stay reachable ([ShellState.modalOpen]).
 */
@Composable
fun ModalPageHost(state: ShellState, content: @Composable () -> Unit) {
    val open = state.modalOpen
    val shown = rememberMotion()
    val entry = remember { FocusRequester() }
    // The button that opened the panel, which it grows out of ([Deeper]); with none it fades.
    val card = remember(open) { if (open) Origin.take()?.pressed else null }.takeIf { shown == Effects.Full }
    var place by remember { mutableStateOf(Offset.Zero) }

    // Focus back on the page the panel was opened from, once it has gone.
    var wasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(open) {
        if (wasOpen && !open && state.openChat == null && !state.playerUp) {
            androidx.compose.runtime.withFrameNanos { }
            state.focusPage()
        }
        wasOpen = open
    }

    AnimatedVisibility(
        visible = open,
        modifier = Modifier.fillMaxSize(),
        enter = EnterTransition.None,
        // No exit: the content (Settings behind its PIN, Downloads' lists) is gone with the destination.
        exit = ExitTransition.None,
    ) {
        val share = transition.animateFloat(
            transitionSpec = { Motion.caught(Motion.Role.Deeper, shown, entering = true) },
            label = "modalShare",
        ) { if (it == EnterExitState.Visible) 1f else 0f }
        BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer { alpha = Deeper.alpha(share.value, card != null) }) {
            val size = modalSize(maxWidth, maxHeight)
            Box(
                Modifier
                    .fillMaxSize()
                    .background(FloatingTone.scrim)
                    .scrimDismiss { state.closeModal() },
            )
            Surface(
                shape = if (size.full) RoundedCornerShape(0.dp) else RoundedCornerShape(24.dp),
                color = Tone.background,
                border = if (size.full) null else floatingBorder(),
                modifier = Modifier
                    .align(Alignment.Center)
                    .width(size.width)
                    .height(size.height)
                    .onPlaced { place = it.positionInWindow() }
                    .deeperWindow({ share.value }, { card?.translate(-place.x, -place.y) })
                    .focusRequester(entry)
                    // Tab and the arrows stay in the panel; a video on top takes the keys, so then focus may leave.
                    .focusProperties { onExit = { if (!state.playerUp) cancelFocusChange() } }
                    .focusGroup(),
            ) {
                // The pages clear the floating bar by this; the panel has no bar under it.
                // The window's buttons would minimize, maximize or quit the app from inside a panel: it gets a close of its own.
                val outer = LocalWindowChrome.current
                // A panel that fills the window carries its own close, so the window's three buttons (drawn on
                // their own where the page under has no header) would stand beside it as a second, overlapping set. A
                // centred card leaves the window's corner free, so they stay there.
                if (size.full && outer != null) {
                    DisposableEffect(outer) {
                        outer.headers++
                        onDispose { outer.headers-- }
                    }
                }
                // With the system's own title bar too: a panel that fills the window covers the bar, and this X is the way out.
                val panelChrome = remember(outer, state) {
                    WindowChrome(outer?.mode ?: WindowChromeMode.System, null, null, {}, { state.closeModal() }, { false }, closeOnly = true)
                }
                CompositionLocalProvider(LocalBottomChrome provides 0.dp, LocalWindowChrome provides panelChrome) {
                    Box {
                        content()
                        // Once the page's header has scrolled away, or on a page without one, the X stands on its own.
                        WindowControlsFallback(Modifier.align(Alignment.TopEnd))
                    }
                }
            }
            LaunchedEffect(Unit) {
                androidx.compose.runtime.withFrameNanos { }
                val _ = runCatching { entry.requestFocus(FocusDirection.Enter) }
            }
        }
    }
}
