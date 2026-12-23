package com.tmplayer.data

/**
 * When a video stream or a download last received bytes (TMP-DZU6, BG-1d). A line check that finds no line while bytes
 * still arrive is wrong: the session is alive, so a new client would only kill the playing stream.
 * One volatile write per file update, no locks.
 */
object StreamPulse {
    const val STREAM_ALIVE_MS = 15_000L

    // Keyed by account owner: bytes on account A must not hold back account B's fresh client.
    // Copy on write: a few accounts at most, written once per file update, read without locks.
    @kotlin.concurrent.Volatile
    private var lastBytesAtMs: Map<AccountStamp, Long> = emptyMap()

    fun note(nowMs: Long, owner: AccountStamp) {
        if (nowMs > 0) lastBytesAtMs = lastBytesAtMs + (owner to nowMs)
    }

    /** Whether bytes arrived for [owner] within [windowMs] before [nowMs]; garbage times give false. */
    fun flowing(nowMs: Long, owner: AccountStamp, windowMs: Long = STREAM_ALIVE_MS): Boolean {
        val last = lastBytesAtMs[owner] ?: 0L
        if (last <= 0L || nowMs <= 0L || windowMs <= 0L) return false
        val age = nowMs - last
        return age in 0..windowMs
    }

    internal fun resetForTest() {
        lastBytesAtMs = emptyMap()
    }
}

/** Whether a failed stream may ask Telegram for its video again (once per client, same profile). */
object ReSource {
    /**
     * [spentGeneration] is the client generation a re-source was last spent on (null: none yet);
     * [spentOwner] and [currentOwner] are the profiles then and now.
     */
    fun allowed(
        spentGeneration: Long?,
        currentGeneration: Long?,
        spentOwner: AccountStamp? = null,
        currentOwner: AccountStamp? = null,
    ): Boolean {
        if (currentGeneration == null || currentGeneration < 0) return false
        if (spentGeneration == null) return true
        if (spentOwner != currentOwner) return false
        return currentGeneration != spentGeneration
    }
}
