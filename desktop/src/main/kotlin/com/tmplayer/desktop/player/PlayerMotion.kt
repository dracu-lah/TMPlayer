package com.tmplayer.desktop.player

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.Motion

/**
 * The desktop player's moves, each a role of docs/agents/motion.md: the controls and the side
 * panels are [Motion.Role.Part], the chips and toasts [Motion.Role.Small]. Full moves and fades,
 * Subtle only fades, Off is there at once.
 */
internal object PlayerMotion {
    /** How far the bars travel as the controls come and go. */
    const val ControlsRiseDp = 10

    fun fadeIn(role: Motion.Role, shown: Effects): EnterTransition =
        if (shown == Effects.Off) EnterTransition.None else fadeIn(Motion.enter(role, shown))

    fun fadeOut(role: Motion.Role, shown: Effects): ExitTransition =
        if (shown == Effects.Off) ExitTransition.None else fadeOut(Motion.leave(role, shown))

    /** A panel from the end edge ([rtl]: the left one), and back to it. */
    fun panelIn(shown: Effects, rtl: Boolean): EnterTransition =
        if (shown == Effects.Full) slideInHorizontally(Motion.enter(Motion.Role.Part, shown)) { if (rtl) -it else it }
        else fadeIn(Motion.Role.Part, shown)

    fun panelOut(shown: Effects, rtl: Boolean): ExitTransition =
        if (shown == Effects.Full) slideOutHorizontally(Motion.leave(Motion.Role.Part, shown)) { if (rtl) -it else it }
        else fadeOut(Motion.Role.Part, shown)

    /** A bar of the controls: [rise] pixels from its edge, negative for the top one. Its fade is the whole overlay's. */
    fun barIn(shown: Effects, rise: Int): EnterTransition =
        if (shown == Effects.Full) slideInVertically(Motion.enter(Motion.Role.Part, shown)) { rise } else EnterTransition.None

    fun barOut(shown: Effects, rise: Int): ExitTransition =
        if (shown == Effects.Full) slideOutVertically(Motion.leave(Motion.Role.Part, shown)) { rise } else ExitTransition.None

    /** A chip or a toast growing out of its own corner. */
    fun chipIn(shown: Effects, from: TransformOrigin): EnterTransition =
        fadeIn(Motion.Role.Small, shown) +
            if (shown == Effects.Full) scaleIn(Motion.enter(Motion.Role.Small, shown), Motion.SmallFrom, from) else EnterTransition.None

    fun chipOut(shown: Effects, from: TransformOrigin): ExitTransition =
        fadeOut(Motion.Role.Small, shown) +
            if (shown == Effects.Full) scaleOut(Motion.leave(Motion.Role.Small, shown), Motion.SmallFrom, from) else ExitTransition.None
}

/** The last value that was not null, so what is leaving still has its words. */
@Composable
internal fun <T : Any> rememberLast(value: T?): T? {
    val last = remember { arrayOfNulls<Any>(1) }
    if (value != null) last[0] = value
    @Suppress("UNCHECKED_CAST")
    return last[0] as T?
}

/** What is on its way out takes no pointer any more (motion.md, rule 1). */
internal fun Modifier.inert(leaving: Boolean): Modifier =
    if (!leaving) this else pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }

/** A right click on the controls opens the player's menu, as one on the picture does. */
internal fun Modifier.menuOnRightClick(open: () -> Unit): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                event.changes.forEach { it.consume() }
                open()
            }
        }
    }
}
