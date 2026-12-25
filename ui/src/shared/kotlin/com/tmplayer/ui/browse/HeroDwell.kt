package com.tmplayer.ui.browse

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.platform.LocalDensity
import com.tmplayer.data.DeviceForm
import com.tmplayer.ui.components.deviceForm
import com.tmplayer.ui.theme.Motion
import kotlinx.coroutines.delay
import kotlin.math.roundToLong

/** The quickest the hero's pill steps, however many pixels its fill has. */
private const val MIN_DWELL_STEP_MS = 33L

/** The same on a weak device ([Motion.lowEnd]): at most a dozen redraws a second. */
private const val WEAK_DWELL_STEP_MS = 80L

/**
 * A phone's pixels are a third of a dp, so two of them a step still reads as a filling and draws half
 * as often. Not on a television: with half the steps a weak one drew the turn's fade at 28 pictures
 * a second instead of 33 (measured on a Mi TV), likely as its clocks sink further between the steps
 * and are not back up when the page turns.
 */
private const val WIDE_STEP_PX = 2

/** How long the pill's fill takes to move [stepPx] of its [fillPx] pixels, so it looks smooth and draws no more than that. */
fun heroDwellStepMs(fillPx: Int, dwellMs: Long = Motion.HeroAdvanceMs, weak: Boolean = false, stepPx: Int = 1): Long =
    (dwellMs * stepPx / fillPx.coerceAtLeast(1)).coerceAtLeast(if (weak) WEAK_DWELL_STEP_MS else MIN_DWELL_STEP_MS)

/** [heroDwellStepMs] for the Home hero's pill on this screen's density; [large] is the television's. */
@Composable
fun rememberHeroDwellStepMs(large: Boolean = false): Long {
    val density = LocalDensity.current
    val pill = if (large) TV_HERO_DOT_PILL_WIDTH else HERO_DOT_PILL_WIDTH
    val wide = !large && deviceForm() == DeviceForm.Phone
    val stepPx = if (wide) WIDE_STEP_PX else 1
    return heroDwellStepMs(with(density) { pill.roundToPx() }, weak = Motion.lowEnd, stepPx = stepPx)
}

/**
 * The hero's dwell: the fill goes from where it stands to 1 one step at a time, with one change and
 * so one drawn frame a step. The steps wait for no frame: a frame wait asked for one of its own, so
 * every step drew twice. A frame's time is read only as the dwell starts and as it is held, to keep
 * the part of a step already passed, and never counts for more than one step, so a computer waking
 * from sleep carries on from the fill on screen.
 */
class HeroDwell {
    // The frame time the running dwell would have started from empty; NOT_RUNNING while stopped.
    private var since = NOT_RUNNING

    /** A new page: its time starts from empty. */
    fun reset() {
        since = NOT_RUNNING
    }

    /** Stops the dwell where it is, the time passed since the last step included. */
    suspend fun hold(progress: MutableFloatState, stepMs: Long, dwellMs: Long = Motion.HeroAdvanceMs) {
        if (since == NOT_RUNNING) return
        catchUp(progress, withFrameMillis { it }, stepMs, dwellMs)
        since = NOT_RUNNING
    }

    /** Runs what is left of the dwell and returns when it is full. Cancelling it leaves the fill where it is. */
    suspend fun run(progress: MutableFloatState, stepMs: Long, dwellMs: Long = Motion.HeroAdvanceMs) {
        val now = withFrameMillis { it }
        // A hold too short to have been noted leaves the dwell running through it.
        if (since == NOT_RUNNING) since = now - (progress.floatValue.coerceIn(0f, 1f) * dwellMs).toLong() else catchUp(progress, now, stepMs, dwellMs)
        var left = ((1f - progress.floatValue.coerceIn(0f, 1f)) * dwellMs).roundToLong()
        while (left > 0) {
            val step = minOf(left, stepMs.coerceAtLeast(1L))
            delay(step)
            left -= step
            progress.floatValue = 1f - left.toFloat() / dwellMs
        }
        progress.floatValue = 1f
        since = NOT_RUNNING
    }

    private fun catchUp(progress: MutableFloatState, now: Long, stepMs: Long, dwellMs: Long) {
        val from = progress.floatValue.coerceIn(0f, ALMOST_FULL)
        val most = (from + stepMs.toFloat() / dwellMs).coerceAtMost(ALMOST_FULL)
        progress.floatValue = ((now - since).toFloat() / dwellMs).coerceIn(from, most)
    }

    private companion object {
        const val NOT_RUNNING = Long.MIN_VALUE

        /** The most a stopped dwell holds: a full one would start over instead of turning. */
        const val ALMOST_FULL = 0.999f
    }
}

/**
 * What is drawn over Home in Home's own window (search, the tablet's account card, the profile
 * panels): a window of its own takes the focus, these do not, and the carousel holds under them.
 */
object HomeCover {
    internal var count by mutableIntStateOf(0)
    val up: Boolean get() = count > 0
}

/** Counts its caller as covering Home while [on] and composed. */
@Composable
fun CoversHome(on: Boolean) {
    if (on) {
        DisposableEffect(Unit) {
            HomeCover.count++
            onDispose { HomeCover.count-- }
        }
    }
}
