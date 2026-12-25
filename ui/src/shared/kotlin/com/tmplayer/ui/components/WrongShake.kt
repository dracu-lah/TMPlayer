package com.tmplayer.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.rememberMotion
import kotlin.math.PI
import kotlin.math.sin

/**
 * One light shake for a wrong PIN, code or password: each new value of [wrong] shakes once, null is
 * nothing wrong. Only the layer moves, so nothing is laid out, and only at [Effects.Full]. The
 * words that say what was wrong stay the answer; this only points at them.
 */
@Composable
fun Modifier.wrongShake(wrong: Any?): Modifier {
    val full = rememberMotion() == Effects.Full
    val share = remember { Animatable(0f) }
    LaunchedEffect(wrong, full) {
        share.snapTo(0f)
        if (wrong == null || !full) return@LaunchedEffect
        share.animateTo(1f, Motion.Loops.own(Motion.Long))
        share.snapTo(0f)
    }
    return graphicsLayer { translationX = shakeAt(share.value) * SHAKE.toPx() }
}

/** Where the shake stands, -1 to 1: three swings, each smaller, at rest at both ends. */
internal fun shakeAt(share: Float): Float = if (share <= 0f || share >= 1f) 0f else (sin(share * 3 * PI) * (1 - share)).toFloat()

private val SHAKE = 10.dp
