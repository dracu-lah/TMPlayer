package com.tmplayer.player

/**
 * What leaving the player's screen (Home, sleep, a screen saver) does, and what coming back does.
 * Every television behaves as a weak one always did: the decoder is let go and the video waits
 * paused, unless the viewer is back within [SHORT_AWAY_MS]. A phone keeps what it did.
 */
internal object LeavingRule {

    const val SHORT_AWAY_MS = 5_000L

    /**
     * Whether leaving lets go of the player and its decoders. [weak] is the device that always did
     * ([WarmPlayerPool.shouldReleaseOnStop]). A strong television also does, but not while it
     * closes (the player goes back to the pool) nor on the end screen.
     */
    fun releases(weak: Boolean, tv: Boolean, finishing: Boolean, ended: Boolean): Boolean =
        weak || (tv && !finishing && !ended)

    /** Whether a video that [wasPlaying] plays on by itself after [awayMs] out of sight. */
    fun playsOnReturn(tv: Boolean, wasPlaying: Boolean, awayMs: Long): Boolean =
        wasPlaying && (!tv || awayMs in 0..SHORT_AWAY_MS)
}
