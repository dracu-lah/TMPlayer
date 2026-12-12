package com.tmplayer.player

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.graphics.PathParser
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.systemAnimatorsEnabled

/**
 * The player's big centre play and pause: Hugeicons' own Play and Pause, filled with their
 * rounded stroke (TmIcons.PlaySolid and PauseSolid), so the button matches the rest of the set.
 *
 * A change crossfades the two glyphs, the outgoing one shrinking a little and the incoming one
 * growing into place, which tells a thumb the press worked. Reduce motion, or animators off,
 * snaps instead.
 */
class PlayPauseIcon @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL_AND_STROKE
        strokeWidth = STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val play: Path = PathParser.createPathFromPathData(PLAY_PATH)
    private val pause: Path = Path().apply {
        addPath(PathParser.createPathFromPathData(PAUSE_LEFT))
        addPath(PathParser.createPathFromPathData(PAUSE_RIGHT))
    }

    /** 0 is pause, 1 is play. */
    private var progress = 0f
    private var animator: ValueAnimator? = null

    /** What the glyph currently shows: true for play. */
    var showsPlay: Boolean = false
        private set

    /**
     * Shows play or pause. [animate] false snaps, for the first draw and for anything that is
     * not the viewer's own doing, like the row coming up over a paused video.
     */
    fun setShowsPlay(play: Boolean, animate: Boolean) {
        if (play == showsPlay && animator == null) return
        showsPlay = play
        val target = if (play) 1f else 0f
        animator?.cancel()
        animator = null
        if (!animate || !isAttachedToWindow || Motion.reduced || !systemAnimatorsEnabled(context)) {
            progress = target
            invalidate()
            return
        }
        animator = ValueAnimator.ofFloat(progress, target).apply {
            duration = SWAP_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    animator = null
                }
            })
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val scale = minOf(width, height) / VIEWPORT
        val dx = (width - VIEWPORT * scale) / 2f
        val dy = (height - VIEWPORT * scale) / 2f
        draw(canvas, pause, 1f - progress, scale, dx, dy)
        draw(canvas, play, progress, scale, dx, dy)
    }

    private fun draw(canvas: Canvas, glyph: Path, share: Float, scale: Float, dx: Float, dy: Float) {
        if (share <= 0f) return
        val grow = MIN_SCALE + (1f - MIN_SCALE) * share
        val save = canvas.save()
        canvas.translate(dx, dy)
        canvas.scale(scale, scale)
        canvas.scale(grow, grow, VIEWPORT / 2f, VIEWPORT / 2f)
        paint.alpha = (255 * share).toInt().coerceIn(0, 255)
        canvas.drawPath(glyph, paint)
        canvas.restoreToCount(save)
    }

    private companion object {
        const val SWAP_MS = 200L
        const val VIEWPORT = 24f
        const val STROKE = 1.5f
        const val MIN_SCALE = 0.6f

        // Hugeicons Play, nudged right as in TmIcons (its weight sits toward the flat side).
        const val PLAY_PATH = "M20.1406 12.846C19.7871 14.189 18.1167 15.138 14.7757 17.0361C11.546 18.8709 9.9312 19.7884 8.6298 19.4196C8.0918 19.2671 7.6016 18.9776 7.2062 18.5787C6.25 17.6139 6.25 15.7426 6.25 12C6.25 8.2574 6.25 6.3861 7.2062 5.42132C7.6016 5.02245 8.0918 4.73288 8.6298 4.58042C9.9312 4.21165 11.546 5.12907 14.7757 6.96393C18.1167 8.86197 19.7871 9.811 20.1406 11.154C20.2865 11.7084 20.2865 12.2916 20.1406 12.846Z"
        const val PAUSE_LEFT = "M4 7C4 5.58579 4 4.87868 4.43934 4.43934C4.87868 4 5.58579 4 7 4C8.41421 4 9.12132 4 9.56066 4.43934C10 4.87868 10 5.58579 10 7V17C10 18.4142 10 19.1213 9.56066 19.5607C9.12132 20 8.41421 20 7 20C5.58579 20 4.87868 20 4.43934 19.5607C4 19.1213 4 18.4142 4 17V7Z"
        const val PAUSE_RIGHT = "M14 7C14 5.58579 14 4.87868 14.4393 4.43934C14.8787 4 15.5858 4 17 4C18.4142 4 19.1213 4 19.5607 4.43934C20 4.87868 20 5.58579 20 7V17C20 18.4142 20 19.1213 19.5607 19.5607C19.1213 20 18.4142 20 17 20C15.5858 20 14.8787 20 14.4393 19.5607C14 19.1213 14 18.4142 14 17V7Z"
    }
}
