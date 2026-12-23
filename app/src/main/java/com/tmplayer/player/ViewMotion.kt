package com.tmplayer.player

import android.animation.ValueAnimator
import android.view.View
import android.view.ViewPropertyAnimator
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.ui.platform.AndroidUiDispatcher
import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.systemAnimatorsEnabled
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The player's Views on the one motion system (docs/agents/motion.md): the lengths and the curve
 * are [Motion]'s.
 */
private val Settle = PathInterpolator(0.24f, 0.18f, 0.16f, 0.95f)

/** What this view may do: the setting, or nothing where the system's animations are off. */
fun View.shownMotion(): Effects = Motion.shown(Motion.level, !systemAnimatorsEnabled(context))

/**
 * This view's animator set to [role], from where the view is now: name the targets and `start()`.
 * Under Subtle name only alpha, and set place and scale outright.
 */
fun View.moveTo(role: Motion.Role, entering: Boolean, shown: Effects = shownMotion()): ViewPropertyAnimator =
    animate()
        .setStartDelay(0)
        .setDuration(Motion.length(role, shown, entering).toLong())
        .setInterpolator(Settle)

/** Whether this view may travel, grow or sink, rather than only fade. */
fun View.fullMotion(): Boolean = shownMotion() == Effects.Full

/** [offset] where this view may travel, else 0: under Subtle and Off it stands in its place at once. */
fun View.travel(offset: Float): Float = if (fullMotion()) offset else 0f

/** [scale] where this view may grow or sink, else its own size at once. */
fun View.growFrom(scale: Float): Float = if (fullMotion()) scale else 1f

/**
 * To the height [y]: on [role] at Full, at once elsewhere. Alpha, where it changes too, is named on
 * [moveTo] by the caller.
 */
fun View.riseTo(y: Float, role: Motion.Role, entering: Boolean) {
    if (fullMotion()) moveTo(role, entering).translationY(y).start() else translationY = y
}

/** An animator of a figure drawn by hand, on [role]'s length and the one curve. */
fun <T : ValueAnimator> T.on(view: View, role: Motion.Role, entering: Boolean = true): T {
    duration = Motion.length(role, view.shownMotion(), entering).toLong()
    interpolator = Settle
    return this
}

/** What shows time or work, not a change ([Motion.Loops]): linear. */
fun <T : ValueAnimator> T.linear(): T {
    interpolator = LinearInterpolator()
    return this
}

/**
 * After a finger: [set] is fed from [from] to [to], starting at the finger's [velocity] (the same
 * unit a second). Cancel the job to catch the view again.
 */
fun View.letGo(
    from: Float,
    to: Float,
    velocity: Float,
    shown: Effects = shownMotion(),
    set: (Float) -> Unit,
): Job? {
    val ms = Motion.length(Motion.Role.LetGo, shown, entering = true)
    if (ms == 0) {
        set(to)
        return null
    }
    return CoroutineScope(AndroidUiDispatcher.Main).launch {
        animate(from, to, velocity, spring(1f, Motion.stiffness(ms))) { value, _ -> set(value) }
    }
}
