package com.tmplayer.player

import android.os.SystemClock
import android.view.MotionEvent

/**
 * [EarlyTouch] for a view: a finger that comes down too soon after [shownAtMs] is swallowed whole,
 * lift and all, so nothing under it takes it either. Clicks that are not touches never pass here.
 */
internal class EarlyTouchGate(private val shownAtMs: () -> Long) {
    private var deaf = false

    fun swallows(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            deaf = !EarlyTouch.mayPress(shownAtMs(), SystemClock.uptimeMillis(), touch = true)
        }
        return deaf
    }
}
