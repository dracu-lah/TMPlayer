package com.tmplayer.ui.browse

import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import com.tmplayer.ui.theme.Motion

/**
 * How a bar page leaves as another slides in: the same fade over [Motion.Fast] as ever, then held
 * unseen until the slide has ended. The page is thrown away when its exit ends, and disposing Home
 * and Chats takes long enough to drop a frame of a slide still under way.
 */
internal fun barPageExit(): ExitTransition {
    val fade = Motion.duration(Motion.Fast)
    val whole = if (fade == 0) 0 else Motion.Normal + DISPOSE_AFTER_SLIDE_MS
    val easing = Easing { share -> Motion.Standard.transform(if (fade == 0) 1f else (share * whole / fade).coerceAtMost(1f)) }
    return fadeOut(tween(whole, easing = easing))
}

/** Takes every touch from a page while [leaving], so one already faded out cannot be pressed. */
internal fun Modifier.deafWhile(leaving: () -> Boolean): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (leaving()) event.changes.forEach { it.consume() }
        }
    }
}

/** Past [Motion.Normal], the slide's own time: the frame or two the slide may run late. */
private const val DISPOSE_AFTER_SLIDE_MS = 50
