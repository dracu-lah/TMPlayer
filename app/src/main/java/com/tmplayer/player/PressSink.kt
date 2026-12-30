package com.tmplayer.player

import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import com.tmplayer.data.Effects
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.systemAnimatorsEnabled

/** How long a television's press stays down with no release before it comes back by itself. */
private const val HELD_MS = 600L

/**
 * The shared press sink (`pressScale`) for the player's buttons, which are Views: down over
 * [Motion.Role.Press] while OK or a finger holds it, back without a bounce, all the way down and back even
 * when the press and release land in one frame. [Motion.PressScale] on a television, else the round
 * button's [Motion.IconPressScale]. It listens only: the click happens exactly as before. Nothing at
 * Subtle or Off, or with the system's animations off.
 */
internal fun View.pressSinks(swallows: (MotionEvent) -> Boolean = { false }) {
    val sink = PressSink(this)
    setOnKeyListener { _, code, event ->
        if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            when (event.action) {
                KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) sink.down()
                KeyEvent.ACTION_UP -> sink.up()
            }
        }
        false
    }
    setOnTouchListener { _, event ->
        if (swallows(event)) return@setOnTouchListener true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> sink.down()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> sink.up()
        }
        false
    }
}

private class PressSink(private val view: View) {
    private val tv = FormFactor.isTv(view.context)
    private var downAt = 0L
    private var pressed = false
    private val back = Runnable { rise() }

    fun down() {
        if (Motion.level != Effects.Full || !systemAnimatorsEnabled(view.context)) return
        pressed = true
        downAt = SystemClock.uptimeMillis()
        view.removeCallbacks(back)
        val to = if (tv) Motion.PressScale else Motion.IconPressScale
        view.moveTo(Motion.Role.Press, entering = true).scaleX(to).scaleY(to).start()
        if (tv) view.postDelayed(back, HELD_MS)
    }

    fun up() {
        if (!pressed) return
        view.removeCallbacks(back)
        // After the way down has finished, so a short press plays in full.
        view.postDelayed(back, (downAt + Motion.Role.Press.inMs - SystemClock.uptimeMillis()).coerceAtLeast(0L))
    }

    private fun rise() {
        pressed = false
        view.moveTo(Motion.Role.Press, entering = false).scaleX(1f).scaleY(1f).start()
    }
}
