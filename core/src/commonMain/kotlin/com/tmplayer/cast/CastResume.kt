package com.tmplayer.cast

/**
 * Whether a cast that stopped part way is started again by itself, at the place it had reached.
 *
 * Only when this device's own source broke under the TV's request. A TV that stops by itself
 * gives the same state its own remote's Stop button does, so that is never started again: it
 * would fight the viewer.
 */
object CastResume {

    /** A break older than this is not what the TV stopped for. */
    const val RECENT_BREAK_MS = 30_000L

    /** The span the tries are counted over, and how many it allows. */
    const val WINDOW_MS = 10 * 60_000L
    const val MAX_RELOADS = 3

    fun reload(
        reason: IdleReason?,
        stoppedHere: Boolean,
        placeMs: Long,
        durationMs: Long,
        sourceBrokeAgoMs: Long?,
        reloadsInLast10Min: Int,
    ): Boolean {
        if (reason != IdleReason.Interrupted && reason != IdleReason.Error) return false
        if (stoppedHere || reloadsInLast10Min >= MAX_RELOADS) return false
        if (sourceBrokeAgoMs == null || sourceBrokeAgoMs !in 0..RECENT_BREAK_MS) return false
        // The last 2 percent is the end, not a break.
        return durationMs <= 0 || placeMs < durationMs - durationMs / 50
    }
}

/** The tries one cast has used, for [CastResume.reload]. */
class CastResumeTries(private val clock: () -> Long) {
    private val at = ArrayList<Long>()

    val count: Int
        get() {
            val now = clock()
            at.removeAll { now - it >= CastResume.WINDOW_MS }
            return at.size
        }

    fun used() {
        at += clock()
    }
}
