package com.tmplayer.player

import android.view.View
import android.view.ViewPropertyAnimator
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
private fun View.shownMotion(): Effects = Motion.shown(Motion.level, !systemAnimatorsEnabled(context))

/**
 * This view's animator set to [role], from where the view is now: name the targets and `start()`.
 * Under Subtle name only alpha, and set place and scale outright.
 */
fun View.moveTo(role: Motion.Role, entering: Boolean, shown: Effects = shownMotion()): ViewPropertyAnimator =
    animate()
        .setStartDelay(0)
        .setDuration(Motion.length(role, shown, entering).toLong())
        .setInterpolator(Settle)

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
