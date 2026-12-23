package com.tmplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.nav.BackHandler
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.Tv
import kotlin.math.roundToInt

/**
 * Where a television's notices stand: one slot under the screen header, at the end (the start in
 * right-to-left), inside the 5 per cent safe area, and one stack of them by [Priority], each
 * under the one before. Nothing here does anything on a phone, a tablet or a desktop.
 */
object TvNoticeStack {
    /** Highest first: the connection line, then a question, then a toast. */
    enum class Priority { Connection, Question, Toast }

    /** The widest a notice grows. */
    val Max: Dp = 440.dp

    private val heights = mutableStateMapOf<Priority, Int>()

    internal fun report(priority: Priority, height: Int) {
        if (heights[priority] != height) heights[priority] = height
    }

    internal fun clear(priority: Priority) {
        heights.remove(priority)
    }

    /** The height reported by [priority] now, zero if none stands. */
    fun heightOf(priority: Priority): Int = heights[priority] ?: 0

    /**
     * The top edge, in pixels, of the notice at [priority]: under the header ([edge], or [safeTop]
     * with none reported), then under every higher notice that stands, each with [gap] between.
     */
    fun topPx(priority: Priority, edge: Int, safeTop: Int, gap: Int, heightOf: (Priority) -> Int): Int {
        var y = if (edge > 0) edge + gap else safeTop
        for (p in Priority.entries) {
            if (p.ordinal >= priority.ordinal) break
            val h = heightOf(p)
            if (h > 0) y += h + gap
        }
        return y
    }
}

/**
 * The bottom edge of the screen's header (the bar of tabs, a settings title) in window pixels, so a
 * notice stands under it. Each header reports itself with [tvHeaderEdge]; the lowest of the
 * notice's own window counts (a dialog is not under the header behind it); one that leaves the
 * screen takes itself out.
 */
object TvHeaderEdge {
    /** By owner: the window the header is in (null: it counts in every window) and its bottom. */
    private val bottoms = mutableStateMapOf<Any, Pair<Any?, Int>>()

    /** The lowest reported bottom of any window, zero with nothing reported. */
    val px: Int get() = bottoms.values.maxOfOrNull { it.second } ?: 0

    /** The lowest reported bottom in [window], zero with nothing reported there. */
    fun pxIn(window: Any?): Int = bottoms.values.filter { it.first == null || it.first === window }.maxOfOrNull { it.second } ?: 0

    fun report(owner: Any, bottom: Int, window: Any? = null) {
        val entry = window to bottom
        if (bottoms[owner] != entry) bottoms[owner] = entry
    }

    fun clear(owner: Any) {
        bottoms.remove(owner)
    }
}

/** Reports this element's bottom edge to [TvHeaderEdge] while it is on screen. Put it on a screen's header. Nothing off a TV. */
@Composable
fun Modifier.tvHeaderEdge(): Modifier {
    if (isTouch()) return this
    val owner = remember { Any() }
    val window = LocalWindowInfo.current
    DisposableEffect(owner) { onDispose { TvHeaderEdge.clear(owner) } }
    return onGloballyPositioned { coordinates ->
        val bottom = coordinates.boundsInWindow().bottom
        if (bottom.isFinite()) TvHeaderEdge.report(owner, bottom.roundToInt().coerceAtLeast(0), window)
    }
}

/**
 * Stands this notice in the TV slot: at the end of a parent that fills the window, under the
 * header and under the higher notices, at most [TvNoticeStack.Max] wide, and reports its height
 * for the notices under it. Nothing off a TV (the modifier is then a no-op).
 */
@Composable
fun Modifier.tvNoticePlacement(priority: TvNoticeStack.Priority): Modifier {
    if (isTouch()) return this
    DisposableEffect(priority) { onDispose { TvNoticeStack.clear(priority) } }
    val window = LocalWindowInfo.current
    return this
        .layout { measurable, constraints ->
            val safeH = Tv.SafeH.roundToPx()
            val room = if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE
            val maxW = minOf(TvNoticeStack.Max.roundToPx(), (room - safeH * 2).coerceAtLeast(0))
            val placeable = measurable.measure(Constraints(maxWidth = maxW, maxHeight = constraints.maxHeight))
            val top = TvNoticeStack.topPx(
                priority = priority,
                edge = TvHeaderEdge.pxIn(window),
                safeTop = Tv.SafeV.roundToPx(),
                gap = ToastLayout.Gap.roundToPx(),
                heightOf = TvNoticeStack::heightOf,
            )
            val width = if (constraints.hasBoundedWidth) constraints.maxWidth else placeable.width + safeH * 2
            val x = if (layoutDirection == LayoutDirection.Rtl) safeH else width - placeable.width - safeH
            layout(width, top + placeable.height) { placeable.place(x, top) }
        }
        .onSizeChanged { TvNoticeStack.report(priority, it.height) }
}

/** What one of a notice's buttons says and does. */
class TvNoticeAction(val label: String, val onClick: () -> Unit)

/** A notice's button on a television: a pill in the notice's colour that fills under the remote, as every pill does. */
@Composable
fun TvNoticePill(label: String, kind: ToastKind, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val tint = kind.tint()
    Box(
        modifier
            .padding(start = 4.dp)
            .pressScale(interactions, Micro.PillPressScale)
            .clip(RoundedCornerShape(50))
            .background(if (focused) Tone.focusFill else tint.copy(alpha = 0.22f))
            .clickable(interactionSource = interactions, indication = null, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 6.dp),
    ) {
        Text(label, color = if (focused) Tone.onFocusFill else tint, style = MaterialTheme.typography.labelLarge.copy(fontSize = ToastLayout.TvText))
    }
}

/**
 * A notice's card on a television: the large [ToastCard], its [actions] as pills and, with any
 * action, a Dismiss pill. It never takes the remote: Up from the header goes in ([tvReachable]),
 * Left and Right walk the pills, Back closes it. [onHeld] says while the remote is inside, so a
 * timer can wait. An action runs, then [onDismiss] closes the card. Place it with [tvNoticePlacement].
 * A card with no [actions] has nothing to press, so the remote cannot go into it at all.
 */
@Composable
fun TvNoticeCard(
    kind: ToastKind,
    message: String,
    actions: List<TvNoticeAction>,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    animateIcon: Boolean = true,
    onHeld: (Boolean) -> Unit = {},
    priority: TvNoticeStack.Priority = TvNoticeStack.Priority.Toast,
) {
    var held by remember { mutableStateOf(false) }
    val latestHeld = rememberUpdatedState(onHeld)
    val reach = if (actions.isEmpty()) {
        Modifier
    } else {
        Modifier.tvReachable(TvReach.Edge.Top, priority) {
            held = it
            latestHeld.value(it)
        }
    }
    // After tvReachable's own Back, so this one wins: Back inside closes the notice, and the
    // card going away gives the remote back where it was.
    BackHandler(enabled = held, onBack = onDismiss)
    val dismissLabel = LocalStrings.current.commonDismiss
    ToastCard(
        kind = kind,
        message = message,
        modifier = modifier.then(reach),
        large = true,
        animateIcon = animateIcon,
        action = if (actions.isEmpty()) {
            null
        } else {
            {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (a in actions) {
                        TvNoticePill(a.label, kind, onClick = {
                            a.onClick()
                            onDismiss()
                        })
                    }
                    TvNoticePill(dismissLabel, kind, onClick = onDismiss)
                }
            }
        },
    )
}
