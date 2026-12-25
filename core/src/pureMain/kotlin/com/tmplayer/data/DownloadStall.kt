package com.tmplayer.data

/**
 * The download's own watchdog (BG-1b): a line that dies silently is not noticed by TDLib for more
 * than two minutes, so a running download with no new byte has its connections reopened. 20 s
 * after the last byte, again 60 s later, then every 2 minutes; any byte starts it over. One per
 * fetch, not thread safe.
 */
class DownloadStall(nowMs: Long) {
    private var quietSinceMs = nowMs
    private var firedAtMs = 0L
    private var fired = 0

    /** New bytes landed. */
    fun byte(nowMs: Long) {
        quietSinceMs = nowMs
        fired = 0
    }

    /**
     * Whether to reopen the connections now. [watching] is false while the network cannot carry the
     * download, the row is not running or a player streams: nothing fires, and the count starts
     * over when it is true again.
     */
    fun due(nowMs: Long, watching: Boolean): Boolean {
        if (!watching || nowMs < quietSinceMs) {
            byte(nowMs)
            return false
        }
        val since = if (fired == 0) quietSinceMs else firedAtMs
        val wait = when (fired) {
            0 -> FIRST_MS
            1 -> SECOND_MS
            else -> LATER_MS
        }
        if (nowMs - since < wait) return false
        fired++
        firedAtMs = nowMs
        return true
    }

    companion object {
        const val FIRST_MS = 20_000L
        const val SECOND_MS = 60_000L
        const val LATER_MS = 120_000L
    }
}
