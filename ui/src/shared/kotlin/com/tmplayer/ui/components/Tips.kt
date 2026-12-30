package com.tmplayer.ui.components

import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.rememberMotion
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.FloatingTone
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.floatingBorder

/**
 * Where a tooltip stands against the control it names: over it, under it (for a control near the
 * top of the screen), or past its end edge (a folded rail's item).
 */
enum class TipSide { Above, Below, End }

/**
 * The name of an icon-only control, shown where the viewer is looking for it: on a hover on the
 * desktop, on focus on a television, on a long press on a phone. [IconTip] (one per platform, in
 * androidMain and jvmMain) picks the trigger; this is the words, in the floating look, with the
 * key that does the same beside them where there is one.
 *
 * It fades in ([Motion.Role.Fade]), and appears at once under reduced motion.
 */
@Composable
fun TipBubble(label: String, shortcut: String? = null, modifier: Modifier = Modifier) {
    Row(
        modifier
            .tipFadeIn()
            .shadow(com.tmplayer.ui.theme.Floating.Shadow, RoundedCornerShape(8.dp))
            .clip(RoundedCornerShape(8.dp))
            .background(FloatingTone.dialog)
            .border(floatingBorder(), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // A long name (German, Finnish) wraps to a second line at 240 dp rather than running off the screen's edge.
        Text(label, style = MaterialTheme.typography.labelMedium, color = Tone.text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 240.dp))
        if (shortcut != null) Text(shortcut, style = MaterialTheme.typography.labelMedium, color = Tone.muted, maxLines = 1)
    }
}

/**
 * A tooltip's fade as it arrives: from clear to solid ([Motion.Role.Fade]), or solid at once under
 * reduced motion. For a tooltip whose host shows and hides it without an animation of its own.
 */
@Composable
fun Modifier.tipFadeIn(): Modifier {
    val still = rememberLessMotion()
    val alpha = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(still) {
        if (still) alpha.snapTo(1f) else alpha.animateTo(1f, Motion.enter(Motion.Role.Fade, Effects.Full))
    }
    return graphicsLayer { this.alpha = alpha.value }
}

/**
 * The television's tooltip: [label] (and [badge], a count or a version, where there is one) in a
 * pill beside the control the remote is on, on the [side] given. It never takes focus, so the
 * remote stays where it was, and it grows out of that side as it fades in, so the eye
 * follows it there, and goes back the same way. Subtle keeps only the fade.
 *
 * Place it inside the box of the control it names: the popup is anchored to its parent.
 */
@Composable
fun FocusTip(visible: Boolean, label: String, badge: String? = null, side: TipSide = TipSide.Below, maxLines: Int = 1) {
    val shown = remember { MutableTransitionState(false) }
    shown.targetState = visible
    if (!shown.currentState && !shown.targetState && shown.isIdle) return
    val gap = with(LocalDensity.current) { (if (side == TipSide.End) FOCUS_TIP_SIDE_GAP else FOCUS_TIP_GAP).roundToPx() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val safe = with(LocalDensity.current) { FOCUS_TIP_SAFE.roundToPx() }
    Popup(
        popupPositionProvider = remember(gap, safe, rtl, side) { FocusTipPosition(side, gap, safe, rtl) },
        properties = PopupProperties(focusable = false),
    ) {
        val motion = rememberMotion()
        // Grows from the edge that faces its control.
        val edge = when (side) {
            TipSide.End -> TransformOrigin(if (rtl) 1f else 0f, 0.5f)
            TipSide.Below -> TransformOrigin(0.5f, 0f)
            else -> TransformOrigin(0.5f, 1f)
        }
        val moves = motion == Effects.Full
        val fadeIn = fadeIn(Motion.enter(Motion.Role.Small, motion))
        val fadeOut = fadeOut(Motion.leave(Motion.Role.Small, motion))
        AnimatedVisibility(
            visibleState = shown,
            enter = if (moves) fadeIn + scaleIn(Motion.enter(Motion.Role.Small, motion), initialScale = Motion.SmallFrom, transformOrigin = edge) else fadeIn,
            exit = if (moves) fadeOut + scaleOut(Motion.leave(Motion.Role.Small, motion), targetScale = Motion.SmallFrom, transformOrigin = edge) else fadeOut,
        ) {
            Row(
                Modifier
                    // A sentence wraps in a rounded box; a name stays a pill.
                    .then(if (maxLines > 1) Modifier.widthIn(max = 320.dp) else Modifier)
                    .clip(if (maxLines > 1) RoundedCornerShape(Corner.Large) else CircleShape)
                    .background(Tone.surfaceHigh)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(label, style = MaterialTheme.typography.titleSmall, color = Tone.text, maxLines = maxLines)
                if (badge != null) Text(badge, style = MaterialTheme.typography.bodyMedium, color = Tone.muted, maxLines = 1)
            }
        }
    }
}

/**
 * [content] with a [FocusTip] naming it while focus is anywhere inside it: for a control that
 * does not show its own name. [modifier] is the control's place in its parent (an `align`, a
 * padding), since the tip's box is what the parent lays out.
 */
@Composable
fun FocusTipBox(
    label: String,
    modifier: Modifier = Modifier,
    side: TipSide = TipSide.Below,
    content: @Composable () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Box(modifier.onFocusChanged { focused = it.hasFocus }) {
        content()
        FocusTip(visible = focused, label = label, side = side)
    }
}

/**
 * Centred over or under the anchor and kept inside the window, flipped to the other side when
 * there is no room; or level with it past its end edge.
 */
private class FocusTipPosition(private val side: TipSide, private val gap: Int, private val safe: Int, private val rtl: Boolean) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        if (side == TipSide.End) {
            val x = if (rtl) anchorBounds.left - gap - popupContentSize.width else anchorBounds.right + gap
            return IntOffset(x, anchorBounds.top + (anchorBounds.height - popupContentSize.height) / 2)
        }
        // Inside the screen's safe margins: the name under the last button of a line ran into the overscan.
        val maxX = (windowSize.width - safe - popupContentSize.width).coerceAtLeast(0)
        val x = (anchorBounds.left + (anchorBounds.width - popupContentSize.width) / 2).coerceIn(safe.coerceAtMost(maxX), maxX)
        val below = anchorBounds.bottom + gap
        val above = anchorBounds.top - gap - popupContentSize.height
        val y = when (side) {
            TipSide.Below -> if (below + popupContentSize.height > windowSize.height && above >= 0) above else below
            else -> if (above < 0) below else above
        }
        return IntOffset(x, y)
    }
}

private val FOCUS_TIP_GAP = 10.dp
// A television's side safe margin (Tv.SafeH).
private val FOCUS_TIP_SAFE = 48.dp
private val FOCUS_TIP_SIDE_GAP = 20.dp
