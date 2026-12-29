package com.tmplayer.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.tmplayer.data.PerfLog
import com.tmplayer.ui.theme.Motion
import kotlin.math.exp

/**
 * The start's numbers (SL-1): the logo's own slider is the loader. 0 is the knob at the left of the
 * bar, 1 at the right. Real steps of the start take it on, and once there is something to show it
 * fills while the ground fades. Nothing waits for any of it. The web's splash takes it to
 * [SPLASH_TO] in [SPLASH_MS] (startLoader.ts holds the same figures). Android's splash ends on the logo's own slider place
 * ([StartArt.sliderFrom]), and its loader goes on from there.
 */
object StartFill {
    const val SPLASH_TO = 0.15f
    const val SPLASH_MS = 700
    const val FILL_MS = Motion.Short
    const val FADE_FROM = 120
    const val FADE_MS = Motion.Short
    const val TOTAL_MS = FADE_FROM + FADE_MS

    private const val STEP = 0.15f
    private const val TELEGRAM = 0.20f
    private const val AHEAD = 0.10f
    private const val MAX_DT_MS = 64f
    private const val FAST_MS = 80f
    private const val SLOW_MS = 2_500f
    const val REST = 0.002f

    /** The least the slider shows for what is done. A sum, so the order does not matter; at most 0.80. */
    fun floor(steps: StartSteps): Float = STEP +
        (if (steps.settingsRead) STEP else 0f) +
        (if (steps.accountKnown) STEP else 0f) +
        (if (steps.savedHomeRead) STEP else 0f) +
        (if (steps.telegramReached) TELEGRAM else 0f)

    fun goal(floor: Float): Float = floor + AHEAD

    /** One frame of the wait: quickly up to [floor], then ever more slowly a little past it. */
    fun chase(shown: Float, floor: Float, dtMs: Float): Float {
        val dt = if (dtMs > 0f) dtMs.coerceAtMost(MAX_DT_MS) else 0f
        // Near enough counts as there: an exponential never arrives, and the wait would not rest.
        val (target, tau) = if (floor - shown > REST) floor to FAST_MS else goal(floor) to SLOW_MS
        return if (shown >= target) shown else shown + (target - shown) * (1f - exp(-dt / tau))
    }

    /** The slider and the ground's alpha [ms] into the fill that began at [from]. */
    fun at(ms: Float, from: Float): Frame {
        val t = if (ms > 0f) ms else 0f
        val fill = Motion.Settle.transform((t / FILL_MS).coerceAtMost(1f))
        val fade = ((t - FADE_FROM) / FADE_MS).coerceIn(0f, 1f)
        return Frame(
            slider = if (t >= FILL_MS) 1f else from + (1f - from) * fill,
            alpha = if (fade >= 1f) 0f else 1f - Motion.Settle.transform(fade),
        )
    }

    data class Frame(val slider: Float, val alpha: Float)
}

/** What of the start is really done. Each host fills it from state it already has. */
data class StartSteps(
    val settingsRead: Boolean = false,
    val accountKnown: Boolean = false,
    val savedHomeRead: Boolean = false,
    val telegramReached: Boolean = false,
)

/**
 * The one start loader of this process. It lives outside any composition, so a recreated activity
 * goes on from the same value, and a warm start finds it over and shows nothing.
 */
object StartLoader {
    /** True from the start of the process until the start's loader has filled, or was not needed. */
    var up by mutableStateOf(true)
        private set

    /** True once the first fill has run: never a loader held over Home after that. */
    var done by mutableStateOf(false)
        private set

    /**
     * The disk was looked at for a saved Home. Kept here and not as a state of the Android root:
     * one more local there made R8 write a method ART refuses to load (VerifyError at start).
     */
    var savedHomeRead by mutableStateOf(false)

    internal var value by mutableFloatStateOf(0f)
    internal var alpha by mutableFloatStateOf(1f)

    fun finish() {
        value = 1f
        alpha = 0f
        up = false
        if (!done) PerfLog.sinceStart("start uncovered")
        done = true
    }

    /** For tests: a new process. */
    fun reset() {
        value = 0f
        alpha = 1f
        up = true
        done = false
        savedHomeRead = false
    }
}

/**
 * What only the host knows about its splash: the ground it was drawn on, the status bar's icons over
 * that ground, where its slider stood (the start's loader never goes back from there), and whether a
 * start with content in its first frame still shows the loader over it.
 * Null where there is no splash to go on from: the theme's own ground. A null [ground] is that ground too,
 * for a host whose splash leaves only the slider to go on from.
 */
class StartArt(
    val ground: Color? = null,
    val whileUp: @Composable () -> Unit = {},
    val fillOverContent: Boolean = true,
    val sliderFrom: Float = 0f,
)

val LocalStartArt = staticCompositionLocalOf<StartArt?> { null }
