package com.tmplayer.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.rememberMotion
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * The one mark of a fixed row of choices (a chip's pill, a tab's underline) that travels from the
 * choice left to the one chosen, rather than one going out as another comes on: the row shows where
 * the choice went. The chosen item reports where it is ([glideSlot]); the row ([glideMark]) draws
 * the mark there. Only Full travels; Subtle fades it in at the new place, Off puts it there. The
 * choice itself is made on the press: the mark only follows.
 */
@Stable
class GlideMark {
    private var row: LayoutCoordinates? = null
    private var item: LayoutCoordinates? = null
    /** Which item reports [target]. */
    internal var owner: Any? = null
        private set

    /** The chosen item's bounds within the row, or null while none is chosen. */
    var target by mutableStateOf<Rect?>(null)
        private set

    fun attach(coordinates: LayoutCoordinates) {
        row = coordinates
        update()
    }

    fun place(token: Any, coordinates: LayoutCoordinates) {
        owner = token
        item = coordinates
        update()
    }

    fun release(token: Any) {
        if (owner !== token) return
        owner = null
        item = null
        target = null
    }

    private fun update() {
        val row = row ?: return
        val at = item ?: return
        if (!row.isAttached || !at.isAttached) return
        target = row.localBoundingBoxOf(at, clipBounds = false)
    }
}

/** Reports this item's place to [mark] while [selected]. A null [mark] is no row: nothing. */
fun Modifier.glideSlot(mark: GlideMark?, selected: Boolean): Modifier {
    if (mark == null) return this
    return composed {
        val token = remember { Any() }
        DisposableEffect(mark, selected) { onDispose { mark.release(token) } }
        if (selected) Modifier.onGloballyPositioned { mark.place(token, it) } else Modifier
    }
}

/**
 * On the row the choices stand in (inside whatever scrolls, so the mark scrolls with them): draws
 * [mark] with [draw], behind the row, or over it with [over]. [followScroll] is for a list that
 * scrolls under the row's own node: the chosen item moving is then a scroll, and the mark keeps up
 * with it instead of gliding after it.
 */
@Composable
fun Modifier.glideMark(mark: GlideMark, over: Boolean = false, followScroll: Boolean = false, draw: DrawScope.(rect: Rect, alpha: Float) -> Unit): Modifier {
    val motion = rememberMotion()
    val x = remember { Animatable(0f) }
    val width = remember { Animatable(0f) }
    // A list's choices stand one under another: down as well as across.
    val y = remember { Animatable(0f) }
    val height = remember { Animatable(0f) }
    val shown = remember { Animatable(0f) }
    LaunchedEffect(mark, motion) {
        var placed = false
        var last: Any? = null
        val fade = Motion.enter<Float>(Motion.Role.Fade, motion)
        snapshotFlow { mark.target }.collectLatest { rect ->
            if (rect == null) {
                // The old choice lets go before the new one is placed: wait for it, or the mark
                // would start afresh there instead of travelling.
                repeat(2) { withFrameNanos {} }
                placed = false
                shown.animateTo(0f, fade)
                return@collectLatest
            }
            val scrolled = followScroll && last === mark.owner
            last = mark.owner
            if (!placed || scrolled || motion != Effects.Full) {
                // The first choice (or any, with less motion): the mark is simply there.
                placed = true
                if (motion == Effects.Subtle) shown.snapTo(0f)
                x.snapTo(rect.left)
                width.snapTo(rect.width)
                y.snapTo(rect.top)
                height.snapTo(rect.height)
                shown.animateTo(1f, fade)
            } else {
                coroutineScope {
                    launch { x.animateTo(rect.left, Motion.highlight(motion)) }
                    launch { width.animateTo(rect.width, Motion.highlight(motion)) }
                    launch { y.animateTo(rect.top, Motion.highlight(motion)) }
                    launch { height.animateTo(rect.height, Motion.highlight(motion)) }
                    launch { shown.animateTo(1f, fade) }
                }
            }
        }
    }
    return onGloballyPositioned { mark.attach(it) }
        .drawWithContent {
            if (over) drawContent()
            val alpha = shown.value
            if (alpha > 0f && width.value > 0f) draw(Rect(x.value, y.value, x.value + width.value, y.value + height.value), alpha)
            if (!over) drawContent()
        }
}
