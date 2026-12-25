package com.tmplayer.player

/**
 * How much has to be buffered before playback goes on after a stall: less than the usual 4 s on a
 * line that is well ahead of the video, more when the stalls keep coming. Pure, so it is tested alone.
 */
object RebufferTarget {

    /** False gives [USUAL_MS] always. */
    const val ON = true

    /** The shortest wait, and so the most the delegate load control may ask for on its own. */
    const val LEAST_MS = 1_500L

    const val USUAL_MS = 4_000L
    private const val SOME_AHEAD_MS = 2_500L
    private const val REPEATED_MS = 8_000L
    private const val MINUTE_MS = 60_000L

    /** A reading above this is not a speed ([SpeedMeter.MAX_PLAUSIBLE_BYTES_PER_SEC]): taken as not known. */
    private const val WILD = SpeedMeter.MAX_PLAUSIBLE_BYTES_PER_SEC

    /**
     * The wait in ms for a stall with [stallsInLastMinute] others in the minute before it.
     * [videoBytesPerSec] is what the video takes on average; either reading may be unknown (0).
     */
    fun ms(lineBytesPerSec: Long, videoBytesPerSec: Long, stallsInLastMinute: Int): Long = when {
        !ON -> USUAL_MS
        stallsInLastMinute >= 2 -> REPEATED_MS
        stallsInLastMinute == 1 -> USUAL_MS
        lineBytesPerSec !in 1..WILD || videoBytesPerSec !in 1..WILD -> USUAL_MS
        lineBytesPerSec >= videoBytesPerSec * 2 -> LEAST_MS
        lineBytesPerSec * 10 >= videoBytesPerSec * 13 -> SOME_AHEAD_MS
        else -> USUAL_MS
    }

    /** How long after the tracks change a wait is still the switch's own. */
    private const val TRACK_SWITCH_MS = 2_000L

    /**
     * Whether a wait is a stall: only one that interrupts the same source while it played. The
     * opening, a new prepare after a failure and a track switch are not.
     */
    class StallGate {
        private var played = false
        private var tracksAtMs: Long? = null

        fun playing() {
            played = true
        }

        /** Another source, a player gone idle or a pause. */
        fun clear() {
            played = false
            tracksAtMs = null
        }

        fun tracksChanged(nowMs: Long) {
            tracksAtMs = nowMs
        }

        /** Asked as a wait begins at [nowMs]; playing has to be seen again before the next one counts. */
        fun isStall(nowMs: Long): Boolean {
            val switching = tracksAtMs?.let { nowMs - it < TRACK_SWITCH_MS } == true
            return played.also { played = false } && !switching
        }
    }

    /** When the latest stalls began. One per video. */
    class Stalls {
        private val at = ArrayList<Long>()

        /** Notes a stall at [nowMs] and returns how many others the minute before it had. */
        @Synchronized
        fun add(nowMs: Long): Int {
            at.removeAll { nowMs - it >= MINUTE_MS }
            val before = at.size
            // Two are enough to know it is the third.
            if (at.size >= 2) at.removeAt(0)
            at.add(nowMs)
            return before
        }

        @Synchronized
        fun clear() = at.clear()
    }
}
