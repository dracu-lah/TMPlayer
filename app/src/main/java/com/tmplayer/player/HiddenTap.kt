package com.tmplayer.player

/**
 * A tap on the picture where a button of the transport row stood a moment ago, with the row
 * hidden (T5). The row goes after [PlayerControls.TIMEOUT_MS] and a tap on its old place used to
 * only bring it back, so a button pressed a second late felt dead. Now the tap brings the row back
 * and does what the button does, but only for a button that is safe to press unseen:
 *
 * - **Acts:** the ones that open a list or a panel (subtitles, audio, speed, copies, episodes,
 *   More) and the picture shape, which shows its new name over the picture.
 * - **Never acts:** anything that moves the position or leaves (the jumps, the episode steps, the
 *   scrub bar, the way back), the play disc, the lock (a locked screen the viewer did not mean to
 *   ask for), the rotate button and cast. Those only raise the row, as every tap did.
 *
 * Pure: a list of remembered places and a point, so the rule and the timing are testable without a
 * screen.
 */
object HiddenTap {

    /** The buttons a tap on their hidden place may press. Every other button is [neverActs]. */
    enum class Target { Subtitles, Audio, Speed, Shape, Copies, Episodes, More }

    /** The buttons that must never be pressed by a tap on a hidden row: named for the test and the docs. */
    val neverActs: Set<String> = setOf(
        "SeekBack", "SeekForward", "Previous", "Next", "TimeBar", "Back", "Play", "Lock", "Rotate", "Cast",
    )

    /** Where [target] stood, in window pixels, when the row went. */
    data class Spot(val target: Target, val left: Int, val top: Int, val right: Int, val bottom: Int)

    /**
     * The spot [x], [y] falls in, widened by [slop] pixels all round (a thumb is bigger than the
     * button it aims at); the one whose centre is nearest when two overlap. Null when none.
     */
    fun targetAt(spots: List<Spot>, x: Float, y: Float, slop: Float): Target? =
        spots.filter { x >= it.left - slop && x < it.right + slop && y >= it.top - slop && y < it.bottom + slop }
            .minByOrNull { spot ->
                val dx = x - (spot.left + spot.right) / 2f
                val dy = y - (spot.top + spot.bottom) / 2f
                dx * dx + dy * dy
            }?.target

    /**
     * Whether the places remembered for a window of [then] still describe a window of [now]: a
     * turn or a split screen moves every button, so a tap after one only raises the row.
     */
    fun stillValid(then: Pair<Int, Int>?, now: Pair<Int, Int>): Boolean = then != null && then == now && now.first > 0 && now.second > 0
}
