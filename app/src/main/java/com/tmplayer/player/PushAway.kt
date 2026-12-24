package com.tmplayer.player

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.rememberMotion
import kotlinx.coroutines.launch

/** How far ahead a throw is read: where it is heading decides, not where the finger left. */
private const val THROW_SECONDS = 0.2f

/** Whether a panel let go at [share] of its width, moving at [velocity] widths a second, goes. */
internal fun pushedAway(share: Float, velocity: Float): Boolean = share + velocity * THROW_SECONDS > 0.5f

/**
 * A side panel pushed off its edge by a finger: one to one under it, and on letting go it leaves
 * ([onAway]) or settles back at the finger's speed. [open] true again brings a pushed panel home.
 * A list inside keeps its upright scroll, and a slider its own drag.
 */
internal fun Modifier.pushAway(open: Boolean, onAway: () -> Unit): Modifier = composed {
    val level = rememberMotion()
    val end = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    val share = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var width by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(open) { if (open && share.value > 0f) Motion.letGo(share, 0f, 0f, level) }
    this
        .onSizeChanged { width = it.width.toFloat() }
        .graphicsLayer { translationX = share.value * size.width * end }
        .draggable(
            state = rememberDraggableState { delta ->
                if (width > 0f) scope.launch { share.snapTo((share.value + delta * end / width).coerceIn(0f, 1f)) }
            },
            orientation = Orientation.Horizontal,
            enabled = open,
            startDragImmediately = share.isRunning,
            onDragStopped = { velocity ->
                if (width <= 0f) return@draggable
                val speed = velocity * end / width
                val away = pushedAway(share.value, speed)
                scope.launch {
                    Motion.letGo(share, if (away) 1f else 0f, speed, level)
                }
                if (away) onAway()
            },
        )
}
