package com.tmplayer.player

import android.view.View
import kotlinx.coroutines.Job

/** The sums of the pull down from the middle of the picture: pixels of pull in, the picture's place out. */
internal object PullMath {
    /** The point of the swipe, as a share of the screen's height. */
    const val REACH = 0.25f

    /** How small the picture is once the pull is at its point. */
    const val SCALE_AT_REACH = 0.7f

    /** How far ahead a throw is heading, in seconds. */
    private const val THROW_S = 0.15f

    fun reach(height: Int): Float = height * REACH

    /** Where the picture stands for [pull] pixels: with the finger to the point, then giving way. */
    fun offset(pull: Float, height: Int): Float {
        val reach = reach(height)
        return when {
            reach <= 0f || pull <= 0f -> 0f
            pull <= reach -> pull
            else -> reach + (pull - reach) / 3f
        }
    }

    fun scale(offset: Float, height: Int): Float {
        val reach = reach(height)
        if (reach <= 0f) return 1f
        return 1f - (1f - SCALE_AT_REACH) * (offset / reach).coerceIn(0f, 1f)
    }

    /** Where the throw is heading decides, not where the finger left. */
    fun commits(pull: Float, velocity: Float, height: Int): Boolean =
        height > 0 && pull + velocity * THROW_S >= reach(height)
}

/**
 * The swipe down from the middle: the picture shrinks with the finger and, let go past its point,
 * goes to the system's small window, playing on. Turned back or let go early it returns. Only
 * place and scale of [view] move, so no frame of the video waits.
 */
internal class PlayerPull(
    private val view: () -> View?,
    /** The pull met its point: one buzz. */
    private val onReached: () -> Unit,
    /** Into the small window; false when the system would not. */
    private val enter: () -> Boolean,
) {
    private var back: Job? = null
    private var from = 0f
    private var dragging = false
    private var reached = false

    fun drag(pull: Float) {
        val view = view() ?: return
        if (!dragging) {
            // Caught on its way back: it goes on from where it is.
            back?.cancel()
            from = view.translationY
            dragging = true
        }
        val total = from + pull
        place(view, PullMath.offset(total, view.height))
        val now = view.height > 0 && total >= PullMath.reach(view.height)
        if (now && !reached) onReached()
        reached = now
    }

    fun release(pull: Float, velocity: Float, cancelled: Boolean) {
        if (!dragging) return
        dragging = false
        reached = false
        val view = view() ?: return
        if (!cancelled && PullMath.commits(from + pull, velocity, view.height) && enter()) return
        back = view.letGo(view.translationY, 0f, velocity) { place(view, it) }
    }

    /** At rest at once: the small window is up, or a sheet took the screen. */
    fun reset() {
        back?.cancel()
        dragging = false
        reached = false
        view()?.let { place(it, 0f) }
    }

    private fun place(view: View, offset: Float) {
        val scale = PullMath.scale(offset, view.height)
        view.translationY = offset
        view.scaleX = scale
        view.scaleY = scale
    }
}
