package com.tmplayer.player

import androidx.media3.common.Timeline
import androidx.media3.common.util.StuckPlayerException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator

/**
 * The player's byte budget, kept from starving the playback it is there to protect.
 *
 * [DefaultLoadControl][androidx.media3.exoplayer.DefaultLoadControl] stops loading once the bytes
 * it holds reach its target, however little of them can play, and it lets playback start on that
 * target alone. Two ways that left a video stuck:
 *
 * - A soundtrack that starts late in the file. A 2160p MKV kept in a ZIP had its chosen Hindi
 *   track begin 13.9 s in, 141 MB into an 80 Mbps file: 64 MB of picture filled the budget with
 *   nothing to play it against, loading stopped, and Media3 failed it four seconds later as
 *   "stuck buffering and not loading", every time.
 * - The back buffer. Ten seconds behind the position of a high rate stream is more than a 64 MB
 *   budget, so what had already played left a second or two ahead, and a start on the byte target
 *   alone handed the sound a fraction of a second, which never got going.
 *
 * So while less than [aheadFloorUs] is buffered ahead, loading goes on past the target up to
 * [ceilingBytes], and playback starts on a two-tier time target: [initialPlaybackUs] until the
 * first frame is rendered (250 ms on phone, 100 ms when local or warmed, 400 ms on TV), then
 * [playbackUs] (1 s) for post-start seeks and, after a starvation stall, the [RebufferTarget] set by
 * [onStall] ([rebufferUs], 4 s, until then), while there is still room to load it. With enough ahead, or at the ceiling, the delegate decides as
 * before; a video stuck at the ceiling is one this device cannot hold enough of to start
 * ([isStuckAtCeiling]).
 *
 * The ceiling is on the allocator alone, not on the heap as the runtime reports it: Media3's
 * allocator keeps what it frees for the next load, so its high mark is the most the buffer ever
 * takes, while the runtime counts garbage not yet collected as used. A heap check refused a seek
 * back to the start while the allocator was only reusing what it already held, and the player
 * stuck there.
 */
@UnstableApi
class AheadFirstLoadControl(
    private val delegate: LoadControl,
    private val playbackUs: Long,
    private val rebufferUs: Long,
    private val ceilingBytes: Long,
    private val aheadFloorUs: Long = rebufferUs,
    initialPlaybackUs: Long = playbackUs,
) : LoadControl {

    private val defaultInitialPlaybackUs = initialPlaybackUs.coerceIn(0L, playbackUs)

    @Volatile
    private var currentInitialPlaybackUs = defaultInitialPlaybackUs

    @Volatile
    private var firstFrameRendered = false

    /** A larger ceiling for this video only ([raiseCeiling]); 0 for none. */
    @Volatile
    private var raisedBytes = 0L

    /** Bytes the allocator held when room was last looked at, for the log line of a stuck stop. */
    @Volatile
    var heldBytes = 0
        private set

    /** The ceiling a video starts with. */
    val usualCeilingBytes: Long get() = ceilingBytes

    /** More room for the video on screen, once it stuck at the ceiling. */
    fun raiseCeiling(bytes: Long) {
        raisedBytes = bytes
    }

    /** What the next start after a stall waits for. */
    @Volatile
    private var targetUs = rebufferUs

    private val stalls = RebufferTarget.Stalls()

    /** Told by the player what it does, so only a real stall reaches [onStall]. */
    val stallGate = RebufferTarget.StallGate()

    /** A larger start target for the next start only ([waitForMore]); 0 for none. Set on the main thread, read on the playback thread. */
    @Volatile
    private var moreUs = 0L

    /**
     * The next start waits for [us] buffered instead of the usual target, still no further than the
     * ceiling: a stream that stopped for bytes (TMP-9USY) plays on with room to spare. Once only.
     */
    fun waitForMore(us: Long) {
        moreUs = us.coerceAtLeast(0L)
    }

    /** The most a start may wait for now: with this much ahead, what holds a start is not the line. */
    val mostWaitedUs: Long get() = maxOf(REBUFFER_MS * 1000L, targetUs, moreUs)

    fun rebufferTarget(us: Long) {
        targetUs = us.coerceAtLeast(0L)
    }

    /**
     * A stall began at [nowMs]: sets what has to be buffered before playing on, from the line and
     * the video's average rate (0 for not known), and returns it in ms. Faster than normal speed
     * takes that much more of both. The inner control counted played time, so this does too.
     */
    fun onStall(nowMs: Long, lineBytesPerSec: Long, videoBytesPerSec: Long, playbackSpeed: Float): Long {
        val faster = if (playbackSpeed > 1f) playbackSpeed.coerceAtMost(MAX_SPEED) else 1f
        val video = (videoBytesPerSec * faster.toDouble()).toLong()
        val ms = (RebufferTarget.ms(lineBytesPerSec, video, stalls.add(nowMs)) * faster.toDouble()).toLong()
        rebufferTarget(ms * 1000)
        return ms
    }

    /** Steps up from the pre-first-frame start tier to [playbackUs] for post-start seeks. */
    fun onFirstFrameRendered() {
        firstFrameRendered = true
    }

    /** Resets back to the pre-first-frame start tier when opening a new media item. */
    fun resetForNewItem(initialPlaybackUs: Long = defaultInitialPlaybackUs) {
        currentInitialPlaybackUs = initialPlaybackUs.coerceIn(0L, playbackUs)
        firstFrameRendered = false
        moreUs = 0L
        raisedBytes = 0L
        targetUs = rebufferUs
        stalls.clear()
        stallGate.clear()
    }

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        if (delegate.shouldContinueLoading(parameters)) return true
        return parameters.bufferedDurationUs < maxOf(aheadFloorUs, targetUs, moreUs) && roomFor(parameters.playerId)
    }

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
        if (!delegate.shouldStartPlayback(parameters)) return false
        val tierUs = when {
            parameters.rebuffering -> targetUs
            firstFrameRendered -> playbackUs
            else -> currentInitialPlaybackUs
        }
        val needed = maxOf(tierUs, moreUs)
        // Ready on the byte target alone: wait for time buffered while it can still be loaded.
        val start = parameters.bufferedDurationUs >= needed || !roomFor(parameters.playerId)
        if (start) moreUs = 0L
        return start
    }

    private fun roomFor(playerId: PlayerId): Boolean {
        val held = delegate.getAllocator(playerId).totalBytesAllocated
        heldBytes = held
        return held < maxOf(ceilingBytes, raisedBytes)
    }

    override fun onPrepared(playerId: PlayerId) {
        firstFrameRendered = false
        delegate.onPrepared(playerId)
    }

    override fun onTracksSelected(
        parameters: LoadControl.Parameters,
        trackGroups: TrackGroupArray,
        trackSelections: Array<out ExoTrackSelection?>,
    ) = delegate.onTracksSelected(parameters, trackGroups, trackSelections)

    override fun onStopped(playerId: PlayerId) {
        firstFrameRendered = false
        delegate.onStopped(playerId)
    }

    override fun onReleased(playerId: PlayerId) {
        firstFrameRendered = false
        delegate.onReleased(playerId)
    }

    override fun getAllocator(playerId: PlayerId): Allocator = delegate.getAllocator(playerId)

    override fun getBackBufferDurationUs(playerId: PlayerId): Long = delegate.getBackBufferDurationUs(playerId)

    override fun retainBackBufferFromKeyframe(playerId: PlayerId): Boolean = delegate.retainBackBufferFromKeyframe(playerId)

    override fun shouldContinuePreloading(
        playerId: PlayerId,
        timeline: Timeline,
        mediaPeriodId: MediaSource.MediaPeriodId,
        bufferedDurationUs: Long,
    ): Boolean = delegate.shouldContinuePreloading(playerId, timeline, mediaPeriodId, bufferedDurationUs)

    companion object {
        const val INITIAL_LOCAL_OR_WARMED_MS = 100
        const val INITIAL_PHONE_MS = 250
        const val INITIAL_TV_MS = 400
        const val PLAYBACK_MS = 1_000
        const val REBUFFER_MS = 4_000

        /**
         * Initial `bufferForPlaybackMs` before the first frame is drawn: 100 ms when the opening
         * bytes are already local or warmed on disk, 400 ms on a television, and 250 ms elsewhere.
         */
        fun initialPlaybackMs(isTv: Boolean, localOrWarmed: Boolean): Int = when {
            localOrWarmed -> INITIAL_LOCAL_OR_WARMED_MS
            isTv -> INITIAL_TV_MS
            else -> INITIAL_PHONE_MS
        }

        /**
         * Whether a failure is Media3 giving up on a player that waited with nothing to play and
         * would not load more: with this control in place, one that reached its ceiling.
         */
        fun isStuckAtCeiling(error: Throwable?): Boolean =
            generateSequence(error) { it.cause }.take(MAX_CAUSE_HOPS)
                .any { it is StuckPlayerException && it.stuckType == StuckPlayerException.STUCK_BUFFERING_NOT_LOADING }

        private const val MAX_CAUSE_HOPS = 8

        private const val MAX_SPEED = 8f
    }
}
