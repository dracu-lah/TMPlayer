package com.tmplayer.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/*
 * The three motion modifiers of the polish run (UX1, 2026-12-06): a press, an entrance and a
 * television's focus. Each reads [rememberMotionAllowed] and moves nothing where it is false, and
 * each reads its animated value in the layer or draw phase only, so a frame of motion redraws the
 * element and composes nothing (a TV stick felt every composition, HX76). The rules are in
 * docs/agents/motion.md.
 */

/**
 * A thing under a finger or a click sinks to [Motion.PressScale] over [Motion.Fast] and takes a
 * tonal layer ([Tone.pressOverlay]) in [shape], and comes back when let go.
 *
 * Pass the same [interactionSource] the `clickable` uses. On a phone the clickable's ripple stays:
 * then pass [overlay] false, since the ripple is the tonal layer already. On a television nothing
 * happens here at all: the focus ring and [focusScale] say where the remote is, and a press that
 * shrinks the focused tile reads as the focus jumping. Where motion is not allowed the scale stays
 * at 1 and the layer, which is colour rather than motion, still shows.
 */
@Composable
fun Modifier.pressFeedback(
    interactionSource: InteractionSource,
    shape: Shape = TmShape.Medium,
    overlay: Boolean = true,
    enabled: Boolean = true,
): Modifier {
    if (!enabled || LocalFocusStyle.current.tv) return this
    val pressed by interactionSource.collectIsPressedAsState()
    val allowed = rememberMotionAllowed()
    val scale = animateFloatAsState(
        targetValue = if (pressed && allowed) Motion.PressScale else 1f,
        animationSpec = tween(Motion.duration(Motion.Fast, allowed), easing = Motion.Standard),
        label = "pressScale",
    )
    val tint = if (overlay) Tone.pressOverlay else Color.Unspecified
    val shown = rememberUpdatedPressed(pressed)
    return this
        .graphicsLayer {
            val s = scale.value
            scaleX = s
            scaleY = s
        }
        .then(
            if (!tint.isSpecified) {
                Modifier
            } else {
                Modifier.drawWithCache {
                    val outline = shape.createOutline(size, layoutDirection, this)
                    onDrawWithContent {
                        drawContent()
                        if (shown.value) drawOutline(outline, tint)
                    }
                }
            },
        )
}

/** [pressed] as a State the draw phase reads, so the layer comes and goes without a new drawWithCache. */
@Composable
private fun rememberUpdatedPressed(pressed: Boolean): State<Boolean> {
    val state = remember { mutableStateOf(pressed) }
    state.value = pressed
    return state
}

/**
 * One screen's first entrance: the items composed while it is open fade in and rise, the ones
 * composed after (scrolled to, paged in, come back to) are simply there. Remembered across a
 * rotation, so turning the phone does not play it again.
 *
 * Make one per screen with [rememberEnterOnce] and pass it to each item's [enterFade].
 */
@Stable
class EnterOnce internal constructor(open: Boolean) {
    /** True until the first entrance is over; never true again. */
    var open: Boolean by mutableStateOf(open)
        internal set
}

/**
 * The [EnterOnce] of a screen. It closes [Motion.MaxMs] after the screen's first frame, the time
 * the longest stagger takes ([Motion.staggerDelay] plus [Motion.Normal]); [key] starts a new one
 * (a different chat, a different account). Where motion is not allowed it is closed from the start.
 */
@Composable
fun rememberEnterOnce(key: Any? = Unit): EnterOnce {
    val allowed = rememberMotionAllowed()
    var played by rememberSaveable(key) { mutableStateOf(!allowed) }
    val once = remember(key) { EnterOnce(open = !played) }
    LaunchedEffect(once) {
        if (!once.open) return@LaunchedEffect
        delay(Motion.MaxMs.toLong())
        once.open = false
        played = true
    }
    return once
}

/**
 * Item [index] of a screen's first entrance fades in over [Motion.Normal] and rises
 * [Motion.EnterRiseDp], [Motion.staggerDelay] after the item before it (only the first
 * [Motion.StaggerMax] stagger). Only while [once] is open: an item composed later, by a scroll or
 * a page coming in, is drawn as it is, and so is everything where motion is not allowed.
 */
@Composable
fun Modifier.enterFade(once: EnterOnce, index: Int = 0): Modifier {
    val allowed = rememberMotionAllowed()
    // Decided once, when the item first composes: a scroll that brings it back never animates.
    val animate = remember { once.open && allowed }
    if (!animate) return this
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(Motion.staggerDelay(index).toLong())
        progress.animateTo(1f, tween(Motion.Normal, easing = Motion.Decelerate))
    }
    val rise = with(LocalDensity.current) { Motion.EnterRiseDp * density }
    return graphicsLayer {
        val p = progress.value
        alpha = p
        translationY = (1f - p) * rise
    }
}

/**
 * A tile the remote or the keyboard is on grows to this device's [focusScale] (the television's
 * [FocusStyle.TvScale], the desktop's [Motion.FocusScale]) over [Motion.Fast], with the focus
 * ring in [ring] (the existing ring colour, [focusRingColor], unless given) round [shape]. The
 * ring is drawn inside the scaled layer, so it grows with the tile. Where motion is not allowed
 * the tile keeps its size and the ring alone says where focus is. [focused] is read in the draw
 * and layer phases only.
 */
@Composable
fun Modifier.focusScale(
    focused: State<Boolean>,
    shape: Shape = TmShape.Medium,
    ring: Color = focusRingColor(),
    fill: Color = Color.Unspecified,
): Modifier {
    val allowed = rememberMotionAllowed()
    val target = focusScale
    val scale = remember { Animatable(1f) }
    // Followed outside composition: a focus move animates the layer and composes nothing.
    LaunchedEffect(focused, allowed, target) {
        snapshotFlow { focused.value }.collectLatest { on ->
            val to = if (on && allowed) target else 1f
            if (allowed) scale.animateTo(to, tween(Motion.Fast, easing = Motion.Standard)) else scale.snapTo(to)
        }
    }
    return this
        .graphicsLayer {
            val s = scale.value
            scaleX = s
            scaleY = s
        }
        .focusDrawn(focused, ring, shape, fill)
}
