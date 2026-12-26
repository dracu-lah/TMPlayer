package com.tmplayer.player

/**
 * Sound without a picture (RL3, research 5.1, class C2): the decoder started and no frame came.
 * Media3 raises no error for it, so this counts the time the player has been READY with the
 * sound playing and no first frame, and says [RemedyEvidence.NoFirstFrame] once that reaches
 * [limitMs]: [HARDWARE_MS] on a hardware decoder, [SOFTWARE_MS] on software, [AFTER_SEEK_MS] more
 * after a seek. Pure; the player feeds it a sample a second from its existing sampler.
 *
 * Only qualifying time counts: ready, the sound playing, not buffering, not waiting for the bytes
 * (that is the source, not the decoder), the picture not hidden on purpose (background audio, PiP
 * hiding it) and not a cover art track. A gap between samples longer than [MAX_GAP_MS] (the app
 * away) is not counted. It fires once per [arm]; [firstFrame] ends it.
 *
 * ExoPlayer is not READY before the first frame, so a decoder that gives nothing shows as
 * BUFFERING for ever. The caller says `heldUp` when that buffering is not the line (enough is
 * already buffered): that time counts towards [HELD_UP_MS] on any decoder. A rise in `decoded`
 * starts the count again (a slow device catching up is not silent), up to [HELD_UP_MAX_MS] of held
 * up time in all. Moving between the two rules starts from nothing.
 */
class FirstFrameWatch {

    private var countedMs = 0L
    private var lastMs = -1L
    private var extraMs = 0L
    private var heldTotalMs = 0L
    private var lastDecoded = 0L

    /** The rule the count belongs to: held up in BUFFERING, or READY with sound. */
    private var countingHeld = false

    /** True once the first frame came or the watch fired: nothing more is counted until [arm]. */
    var done = false
        private set

    /** A new video, a hop or a re-prepare: count from nothing. [afterSeek] adds [AFTER_SEEK_MS]. */
    fun arm(afterSeek: Boolean = false) {
        done = false
        countedMs = 0L
        lastMs = -1L
        heldTotalMs = 0L
        countingHeld = false
        extraMs = if (afterSeek) AFTER_SEEK_MS else 0L
    }

    /** A seek before the first frame: the wait gets [AFTER_SEEK_MS] more, the count goes on. */
    fun seeked() {
        if (!done) extraMs = AFTER_SEEK_MS
    }

    /** `onRenderedFirstFrame`: the picture is there. */
    fun firstFrame() {
        done = true
    }

    /** The wait in force for a decoder that is [software] or not. */
    fun limitMs(software: Boolean): Long = (if (software) SOFTWARE_MS else HARDWARE_MS) + extraMs

    /** One sample; true once, when the qualifying wait reached [limitMs]. */
    fun sample(
        nowMs: Long,
        ready: Boolean,
        audioPlaying: Boolean,
        buffering: Boolean = false,
        sourceWaiting: Boolean = false,
        software: Boolean = false,
        hidden: Boolean = false,
        coverArt: Boolean = false,
        heldUp: Boolean = false,
        decoded: Long = 0L,
    ): Boolean {
        if (done) return false
        if (coverArt) {
            done = true
            return false
        }
        val playingBlind = ready && audioPlaying && !buffering && !sourceWaiting && !hidden
        val held = !playingBlind && heldUp && !hidden
        if (!playingBlind && !held) {
            lastMs = -1L
            return false
        }
        if (held != countingHeld) {
            countingHeld = held
            countedMs = 0L
            lastMs = -1L
        }
        val step = if (lastMs < 0) 0L else nowMs - lastMs
        val moved = held && lastMs >= 0 && decoded > lastDecoded
        lastDecoded = decoded
        lastMs = nowMs
        if (step in 1..MAX_GAP_MS) {
            countedMs += step
            if (held) heldTotalMs += step
        }
        if (moved) countedMs = 0L
        val due = if (held) countedMs >= HELD_UP_MS + extraMs || heldTotalMs >= HELD_UP_MAX_MS else countedMs >= limitMs(software)
        if (!due) return false
        done = true
        return true
    }

    companion object {
        /** Held up in BUFFERING with enough to play, and the decoder doing nothing. */
        const val HELD_UP_MS = 8_000L

        /** Held up in all, however busy the decoder looks. */
        const val HELD_UP_MAX_MS = 30_000L
        const val HARDWARE_MS = 4_000L
        const val SOFTWARE_MS = 10_000L
        const val AFTER_SEEK_MS = 3_000L

        /** Samples further apart than this are a gap (the app away), not waiting. */
        const val MAX_GAP_MS = 2_500L
    }
}
