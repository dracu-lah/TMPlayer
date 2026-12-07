package com.tmplayer.player

import kotlin.math.abs

/**
 * The held finger's speed rail (HX105): a finger held on the picture plays fast, and sliding it up
 * or down while it is held steps through [SPEEDS] on a rail at the right of the picture, one step
 * per [STEP_DP] of travel. Letting go returns to the viewer's own speed.
 *
 * Pure, so the arming rules and the step arithmetic are tested rather than felt for: the phone
 * ([PlayerGestures]), the desktop's mouse hold and the web app (its copy is `holdRail.ts`) all read
 * the same numbers.
 */
object HoldRail {

    /** The rail, slowest at the bottom. */
    val SPEEDS = listOf(1.5f, 2f, 3f, 4f)

    /**
     * How long a still finger waits before the hold arms. Shorter than the system's long press
     * (400 ms from Android 12, 500 ms before), which was most of the felt lag after the press;
     * long enough that a tap (about 100 ms) or the first half of a double tap never arms it.
     */
    const val ARM_MS = 250L

    /** A mouse button waits longer: a slow click is still a click (play and pause on the desktop). */
    const val ARM_MOUSE_MS = 400L

    /** Vertical travel per step of the rail. */
    const val STEP_DP = 48f

    /** The step a hold starts on: the viewer's hold speed, or the nearest rail speed to it; -1 when the hold is off. */
    fun startIndex(holdSpeed: Float): Int {
        if (holdSpeed <= 0f) return -1
        return SPEEDS.indices.minBy { abs(SPEEDS[it] - holdSpeed) }
    }

    /**
     * Whether a finger that has been down [heldMs] and wandered [movedDp] from where it went down
     * arms the hold now. Never while the hold is off ([holdSpeed] zero), during a pinch or a drag
     * that has already taken the touch, on the bezel or the system's gesture strip ([inEdge]), or
     * inside a run of double taps ([tapRun]); and never once the finger has moved past [slopDp],
     * since by then it is a drag (volume, brightness, a scrub) that the hold must not steal.
     */
    fun arms(
        holdSpeed: Float,
        heldMs: Long,
        movedDp: Float,
        slopDp: Float,
        busy: Boolean,
        inEdge: Boolean,
        tapRun: Boolean,
        armMs: Long = ARM_MS,
    ): Boolean = holdSpeed > 0f && heldMs >= armMs && movedDp <= slopDp && !busy && !inEdge && !tapRun

    /**
     * Follows one hold's vertical travel and says which step of the rail it is on.
     *
     * The travel is measured from where the hold armed, up positive. A step is taken each time the
     * finger has gone a full [STEP_DP] from the point the current step was reached, so going back
     * needs a full step too (no flicker at a boundary). Past either end of the rail the anchor
     * moves with the finger, so the first movement back takes effect at once instead of paying
     * back the travel spent beyond the end.
     */
    class Tracker(startIndex: Int) {
        var index: Int = startIndex.coerceIn(0, SPEEDS.lastIndex)
            private set

        val speed: Float get() = SPEEDS[index]

        private var anchorDp = 0f

        /** The finger is [travelUpDp] above where the hold armed; true when that changed the step. */
        fun move(travelUpDp: Float): Boolean {
            val steps = ((travelUpDp - anchorDp) / STEP_DP).toInt()
            if (steps == 0) return false
            val wanted = index + steps
            val next = wanted.coerceIn(0, SPEEDS.lastIndex)
            anchorDp = if (next != wanted) travelUpDp else anchorDp + steps * STEP_DP
            if (next == index) return false
            index = next
            return true
        }
    }
}
