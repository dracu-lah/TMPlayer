package com.tmplayer.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onPlaced
import com.tmplayer.data.runCatchingInterruptible
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.rememberMotionAllowed
import kotlinx.coroutines.delay

/**
 * A Settings row another screen can send the viewer to, as Setup choices' "Also in" does: brought
 * into view, given the focus on a remote or a keyboard, and lit for a moment so the eye finds it.
 * Hand it to the row with [jumpTarget] and go there with [arrive].
 */
@Stable
class JumpTarget {
    internal val focus = FocusRequester()
    internal val bring = BringIntoViewRequester()
    internal var placed by mutableStateOf(false)

    /** The copy of the row [placed] speaks for: one on its way out must not clear it for the next. */
    internal var holder: Any? = null
    internal var flashes by mutableIntStateOf(0)

    /** The scroll that shows the row; a test stands in for one the viewer interrupts. */
    internal var bringRow: suspend () -> Unit = { bring.bringIntoView() }

    /**
     * Brings the row into view, focuses it when [focus] and lights it. In a lazy [list] the row
     * may not be composed yet, so the list is walked down a screen at a time until it is.
     */
    suspend fun arrive(list: LazyListState? = null, focus: Boolean = true) {
        repeat(MAX_TRIES) {
            withFrameNanos { }
            if (placed) {
                val _ = runCatchingInterruptible { bringRow() }
                if (focus) { val _ = runCatching { this.focus.requestFocus() } }
                flashes++
                return
            }
            val lazy = list ?: return@repeat
            if (!lazy.canScrollForward) return@repeat
            lazy.scrollBy(lazy.layoutInfo.viewportSize.height * 0.7f)
        }
    }

    private companion object {
        const val MAX_TRIES = 40
    }
}

/** Marks this row as [target]'s; null leaves the row as it is. */
fun Modifier.jumpTarget(target: JumpTarget?): Modifier = if (target == null) {
    this
} else {
    composed {
        val self = remember { Any() }
        DisposableEffect(target) { onDispose { if (target.holder === self) { target.holder = null; target.placed = false } } }
        val glow = remember { Animatable(0f) }
        LaunchedEffect(target.flashes) {
            if (target.flashes == 0) return@LaunchedEffect
            glow.snapTo(FLASH_ALPHA)
            delay(FLASH_HOLD_MS)
            glow.animateTo(0f, Motion.Loops.own(FLASH_FADE_MS, FastOutSlowInEasing))
        }
        // The found-row ring (MI6): the web's `.set-found`. Phone, tablet and desktop only: a remote
        // already has its focus ring on the row, which `arrive` gave it.
        val ringShown = !LocalFocusStyle.current.tv
        val motion = rememberMotionAllowed()
        val ring = remember { Animatable(0f) }
        LaunchedEffect(target.flashes, ringShown, motion) {
            if (target.flashes == 0 || !ringShown) return@LaunchedEffect
            ring.snapTo(1f)
            if (motion) {
                delay(FoundRing.HOLD_MS - FoundRing.FADE_MS)
                ring.animateTo(0f, Motion.Loops.own(FoundRing.FADE_MS, Motion.Settle))
            } else {
                // Reduce motion: the ring stands for the same time and is gone at once.
                delay(FoundRing.HOLD_MS)
                ring.snapTo(0f)
            }
        }
        val color = Tone.accent
        this
            .onPlaced { target.holder = self; target.placed = true }
            .bringIntoViewRequester(target.bring)
            .focusRequester(target.focus)
            .drawWithContent {
                drawContent()
                val alpha = glow.value
                if (alpha > 0f) {
                    val r = 12f * density
                    drawRoundRect(color.copy(alpha = alpha), cornerRadius = CornerRadius(r, r))
                }
                val ringAlpha = ring.value
                if (ringAlpha > 0f) {
                    // Inside the row's bounds, like the web's `outline-offset: -2px`: the stroke is never cut by a parent's clip.
                    val w = FoundRing.WIDTH_DP * density
                    val r = 12f * density
                    drawRoundRect(
                        color = color.copy(alpha = ringAlpha),
                        topLeft = Offset(w / 2f, w / 2f),
                        size = Size(size.width - w, size.height - w),
                        cornerRadius = CornerRadius(r - w / 2f, r - w / 2f),
                        style = Stroke(w),
                    )
                }
            }
    }
}

/**
 * The ring round a settings row that a search (or an "Also in" link) landed on, in the accent: 2 dp
 * for [HOLD_MS], the last [FADE_MS] fading out, or, with Reduce motion, the whole time at full and
 * then gone. The web's `.set-found`. Not on a television (its focus ring does it).
 */
object FoundRing {
    const val WIDTH_DP = 2f
    const val HOLD_MS = 1_500L
    const val FADE_MS = 200
}

private const val FLASH_ALPHA = 0.28f
private const val FLASH_HOLD_MS = 500L
private const val FLASH_FADE_MS = 900
