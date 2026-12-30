package com.tmplayer.player

/**
 * A button that comes up over the picture by itself (Skip, Next up, an offer) stands where thumbs
 * already are, so a finger does not press it in its first [WAIT_MS]: the second tap of a double tap
 * would land on it. A remote, a keyboard or a screen reader presses it at once.
 */
object EarlyTouch {
    const val WAIT_MS = 500L

    fun mayPress(shownAtMs: Long, nowMs: Long, touch: Boolean): Boolean = !touch || nowMs - shownAtMs >= WAIT_MS
}
