package com.tmplayer.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.ui.platform.LocalDensity
import com.tmplayer.ui.theme.Motion
import kotlinx.coroutines.delay
import kotlin.math.roundToLong

/** The quickest the hero's dot steps, however many pixels its fill has. */
private const val MIN_DWELL_STEP_MS = 33L

/** How long the dot's fill takes to move one of its [fillPx] pixels, so it looks smooth and draws no more than that. */
fun heroDwellStepMs(fillPx: Int, dwellMs: Long = Motion.HeroAdvanceMs): Long =
    (dwellMs / fillPx.coerceAtLeast(1)).coerceAtLeast(MIN_DWELL_STEP_MS)

/** [heroDwellStepMs] for the Home hero's dot on this screen's density. */
@Composable
fun rememberHeroDwellStepMs(): Long {
    val density = LocalDensity.current
    return heroDwellStepMs(with(density) { HERO_DOT_PILL_WIDTH.roundToPx() })
}

/**
 * Runs what is left of the hero's dwell, from where [progress] stands to 1, one [stepMs] at a time,
 * with one change and so one drawn frame a step. It waits for no frame: a frame wait asked for one
 * of its own, so every step drew twice. The steps are counted rather than read off a clock, so a
 * computer waking from sleep carries on from the fill on screen. Cancelling it leaves the fill where
 * it is.
 */
suspend fun runHeroDwell(progress: MutableFloatState, stepMs: Long, dwellMs: Long = Motion.HeroAdvanceMs) {
    var left = ((1f - progress.floatValue.coerceIn(0f, 1f)) * dwellMs).roundToLong()
    while (left > 0) {
        val step = minOf(left, stepMs.coerceAtLeast(1L))
        delay(step)
        left -= step
        progress.floatValue = 1f - left.toFloat() / dwellMs
    }
    progress.floatValue = 1f
}
