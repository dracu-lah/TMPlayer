package com.tmplayer.player

import kotlin.math.roundToInt

/**
 * The volume swipe's one scale: the device's volume from silent to its maximum, then, on the same
 * finger travel, the Volume boost ([VolumeBoostProcessor]) from 100 up to [BOOST_MAX] per cent.
 *
 * The swipe works in a position from 0 to [POSITION_MAX]: 0 to 1 is the device's volume (a fraction
 * of its steps) and 1 to [POSITION_MAX] is the boost zone, where each unit of travel is worth two
 * (a finger would need two heights of screen to reach 200 per cent otherwise). The figure the
 * viewer reads is the level, 0 to 2: the device's fraction plus what the boost adds over 100 per
 * cent, so 150 per cent is the device at its maximum and the boost half way. Dragging back down
 * leaves the boost first and only then lowers the device's volume, because it is the same line
 * walked back.
 *
 * One boost, not two: [BOOST_MAX] is the Volume boost switch in More options and Settings (on is
 * [BOOST_MAX], off is [BOOST_OFF]), so there is no second gain behind the swipe. Pure, so every
 * edge is tested without a device.
 */
object VolumeSwipe {
    /** Boost off: the sound as the file has it, under the device's volume. */
    const val BOOST_OFF = 100

    /** The top of the boost zone, and what the Volume boost switch means by "on". */
    const val BOOST_MAX = 200

    /** The end of the swipe's scale: the device's 1 plus the boost zone at half speed. */
    const val POSITION_MAX = 1.5f

    /** Where the swipe stands: the device's volume as a fraction and the boost in per cent. */
    data class Spot(val system: Float, val boostPercent: Int) {
        /** What the gauge and the figure show, 0 to 2: 1.5 is 150 per cent. */
        val level: Float get() = system + (boostPercent - BOOST_OFF) / 100f
    }

    /** A stored or reported boost as one the player can use: garbage and out of range land in [BOOST_OFF]..[BOOST_MAX]. */
    fun sanitise(percent: Int?): Int = (percent ?: BOOST_OFF).coerceIn(BOOST_OFF, BOOST_MAX)

    /** The same, for a figure that may not be a number. */
    fun sanitise(percent: Float): Int = if (percent.isNaN()) BOOST_OFF else sanitise(percent.roundToInt())

    /**
     * Where a drag that starts with the device at [system] (0 to 1) and the boost at [boostPercent]
     * begins on the swipe's scale. With the device below its maximum the boost is parked (the
     * hardware keys lowered the device and left it), so the drag starts on the device's own range.
     */
    fun positionOf(system: Float, boostPercent: Int): Float {
        val s = if (system.isNaN()) 0f else system.coerceIn(0f, 1f)
        val boost = sanitise(boostPercent)
        return if (s >= 1f) 1f + (boost - BOOST_OFF) / 200f else s
    }

    /**
     * What a drag [position] means: the device's fraction and the boost. Without [boostAllowed] (the
     * sound is a Dolby or DTS bitstream, the video plays through an engine without the boost, the
     * device has no steps) the scale ends at 1 and the boost is [BOOST_OFF].
     */
    fun spotAt(position: Float, boostAllowed: Boolean): Spot {
        val p = if (position.isNaN()) 0f else position.coerceIn(0f, if (boostAllowed) POSITION_MAX else 1f)
        if (p <= 1f) return Spot(p, BOOST_OFF)
        return Spot(1f, sanitise(BOOST_OFF + ((p - 1f) * 200f).roundToInt()))
    }
}
