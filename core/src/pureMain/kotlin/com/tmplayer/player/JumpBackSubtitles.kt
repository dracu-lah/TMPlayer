package com.tmplayer.player

/**
 * Subtitles for a moment after a jump back, for the viewer who watches without them and missed a
 * sentence. The rule only: each player turns its own track on and off as told. Positions are the
 * video's, in milliseconds.
 *
 * A jump back of up to [MAX_JUMP_MS] turns them on until the place the jump was made from, plus
 * [TAIL_MS]. Jumps in a row push that place no earlier. They go off again there, on a jump past it,
 * on a jump further back than [MAX_JUMP_MS], and when the position lands before the jump by any
 * other road (the seek bar, a held scan).
 */
class JumpBackSubtitles {

    enum class Turn { On, Off }

    private var until: Long? = null
    private var floor = 0L
    private val jumps = ArrayList<Long>()

    /** Whether the track now showing is this rule's doing, not the viewer's choice. */
    val showing: Boolean get() = until != null

    /**
     * A jump from [fromMs] to [toMs]. [canShow] is true when the viewer's subtitles are off and
     * there is a track to show; it is not asked while they are showing already. Null: nothing changes.
     */
    fun jumped(fromMs: Long, toMs: Long, canShow: Boolean): Turn? {
        val back = fromMs - toMs
        val end = until
        if (end != null) {
            if (back > MAX_JUMP_MS || toMs >= end) return off()
            if (back > 0) {
                until = maxOf(end, fromMs + TAIL_MS)
                floor = minOf(floor, toMs)
            }
            return null
        }
        if (!canShow || back !in 1..MAX_JUMP_MS) return null
        until = fromMs + TAIL_MS
        floor = toMs
        return Turn.On
    }

    /** The video is at [positionMs]: [Turn.Off] once, when the moment is over. */
    fun at(positionMs: Long): Turn? {
        val end = until ?: return null
        return if (positionMs >= end || positionMs < floor - SLACK_MS) off() else null
    }

    /** The viewer chose subtitles themselves (the CC key, the picker): the rule lets the track be. */
    fun keep() {
        until = null
    }

    /** The video is over or changed: [Turn.Off] when a track is showing by this rule. */
    fun stop(): Turn? {
        jumps.clear()
        return if (until != null) off() else null
    }

    /**
     * Counts a jump made with subtitles off while the switch is off, at wall clock [nowMs]. True
     * on the [HINT_JUMPS]th short jump back inside [HINT_WINDOW_MS]: the time to offer the switch.
     */
    fun offerDue(nowMs: Long, fromMs: Long, toMs: Long): Boolean {
        if (fromMs - toMs !in 1..MAX_JUMP_MS) return false
        jumps.removeAll { nowMs - it > HINT_WINDOW_MS || it > nowMs }
        jumps.add(nowMs)
        if (jumps.size < HINT_JUMPS) return false
        jumps.clear()
        return true
    }

    private fun off(): Turn {
        until = null
        return Turn.Off
    }

    companion object {
        const val MAX_JUMP_MS = 30_000L
        const val TAIL_MS = 5_000L
        const val HINT_JUMPS = 3
        const val HINT_WINDOW_MS = 60_000L

        /** How far before the jump's target a seek may land (a key frame) and still be that jump. */
        private const val SLACK_MS = 10_000L
    }
}
