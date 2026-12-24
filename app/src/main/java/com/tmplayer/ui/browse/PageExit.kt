package com.tmplayer.ui.browse

import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import com.tmplayer.ui.theme.Motion

/**
 * How a bar page leaves as another slides in: a plain fade, then held unseen until the slide has
 * ended. The page is thrown away when its exit ends, and disposing Home and Chats takes long enough
 * to drop a frame of a slide still under way.
 */
internal fun barPageExit(): ExitTransition =
    // The unseen step of one pixel only holds the page for as long as a Beside move takes.
    fadeOut(Motion.leave(Motion.Role.Fade, Motion.level)) +
        slideOutHorizontally(Motion.leave(Motion.Role.Beside, Motion.level)) { 1 }

/** Takes every touch from a page while [leaving], so one already faded out cannot be pressed. */
internal fun Modifier.deafWhile(leaving: () -> Boolean): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (leaving()) event.changes.forEach { it.consume() }
        }
    }
}
