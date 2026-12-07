package com.tmplayer.player

import kotlin.math.abs

/**
 * The numbers behind the phone's picture drags (HX106), in dp so a thumb means the same on every
 * screen and in both orientations; [PlayerGestures] converts. Pure so each is tested.
 *
 * Before HX106 the dead zone was 4 per cent of the picture's height (about 15 dp held sideways but
 * 35 dp upright on a 6.7 inch phone), a full-height drag moved a level by 143 per cent, and a
 * sideways drag across the width covered 3 minutes whatever the width (0.2 s per dp sideways,
 * 0.46 s per dp upright).
 */
object GestureTuning {

    /** How far a finger travels before a drag is read as one: just past the system's 8 dp touch slop. */
    const val ARM_DP = 12f

    /** A drag has to be this much taller than it is wide to count as vertical. */
    const val VERTICAL_RATIO = 2f

    /** A drag the full height of the picture moves brightness or volume by the whole range. */
    const val LEVEL_FULL_TRAVEL = 1f

    /** Each dp of a sideways drag moves this many milliseconds: a 48 dp flick is about the 10 s of a double tap. */
    const val SEEK_MS_PER_DP = 200f

    /** What a drag is, once it has gone [ARM_DP]; [Undecided] before then. */
    enum class Drag { Undecided, Vertical, Sideways }

    /** Reads a drag from its travel since the finger went down, in dp. */
    fun classify(travelXDp: Float, travelYDp: Float): Drag = when {
        abs(travelXDp) < ARM_DP && abs(travelYDp) < ARM_DP -> Drag.Undecided
        abs(travelYDp) > abs(travelXDp) * VERTICAL_RATIO -> Drag.Vertical
        else -> Drag.Sideways
    }

    /** The change of a level, as a fraction of its range, for [travelUpPx] up a picture [heightPx] tall. */
    fun levelChange(travelUpPx: Float, heightPx: Int): Float =
        if (heightPx <= 0) 0f else travelUpPx / (heightPx * LEVEL_FULL_TRAVEL)

    /** The milliseconds a sideways drag of [travelDp] covers. */
    fun seekMs(travelDp: Float): Long = (travelDp * SEEK_MS_PER_DP).toLong()
}
