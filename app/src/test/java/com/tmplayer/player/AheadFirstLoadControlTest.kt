package com.tmplayer.player

import androidx.media3.common.AdPlaybackState
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.common.util.StuckPlayerException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.upstream.DefaultAllocator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@UnstableApi
class AheadFirstLoadControlTest {

    private val playerId = PlayerId.UNSET
    private val periodUid = Any()
    private val windowUid = Any()
    private val periodId = MediaSource.MediaPeriodId(periodUid)
    private val streamTimeline = object : Timeline() {
        override fun getWindowCount(): Int = 1
        override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window =
            window.set(
                windowUid,
                MediaItem.fromUri("tdfile://42"),
                null,
                C.TIME_UNSET,
                C.TIME_UNSET,
                C.TIME_UNSET,
                true,
                false,
                null,
                0L,
                C.TIME_UNSET,
                0,
                0,
                0L,
            )

        override fun getPeriodCount(): Int = 1
        override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean): Period =
            period.set(if (setIds) 0 else null, if (setIds) periodUid else null, 0, C.TIME_UNSET, 0L, AdPlaybackState.NONE, false)

        override fun getIndexOfPeriod(uid: Any): Int = if (uid === periodUid) 0 else C.INDEX_UNSET
        override fun getUidOfPeriod(periodIndex: Int): Any = periodUid
    }

    private fun params(
        bufferedMs: Long,
        rebuffering: Boolean = false,
        speed: Float = 1f,
    ) = LoadControl.Parameters(
        playerId,
        streamTimeline,
        periodId,
        /* playbackPositionUs = */ 0L,
        /* bufferedDurationUs = */ bufferedMs * 1000L,
        /* playbackSpeed = */ speed,
        /* playWhenReady = */ true,
        /* rebuffering = */ rebuffering,
        /* targetLiveOffsetUs = */ C.TIME_UNSET,
        /* lastRebufferRealtimeMs = */ C.TIME_UNSET,
    )

    private fun buildControl(
        initialMs: Int,
        targetBufferBytes: Int = 32 * 1024 * 1024,
        ceilingBytes: Long = 64L * 1024 * 1024,
        allocator: DefaultAllocator = DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
    ): AheadFirstLoadControl {
        val delegate = DefaultLoadControl.Builder()
            .setAllocator(allocator)
            // As the player builds it: the delegate asks for the least wait, the control decides the rest.
            .setBufferDurationsMs(15_000, 50_000, initialMs, RebufferTarget.LEAST_MS.toInt())
            .setBufferDurationsMsForLocalPlayback(15_000, 50_000, initialMs, RebufferTarget.LEAST_MS.toInt())
            .setTargetBufferBytes(targetBufferBytes)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
        delegate.onPrepared(playerId)
        delegate.onTracksSelected(params(0), TrackGroupArray.EMPTY, emptyArray())
        return AheadFirstLoadControl(
            delegate = delegate,
            playbackUs = AheadFirstLoadControl.PLAYBACK_MS * 1000L,
            rebufferUs = AheadFirstLoadControl.REBUFFER_MS * 1000L,
            ceilingBytes = ceilingBytes,
            initialPlaybackUs = initialMs * 1000L,
        )
    }

    @Test
    fun aRaisedCeilingLoadsOnAndTheNextVideoStartsFromTheUsualOne() {
        val allocator = DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE)
        val control = buildControl(AheadFirstLoadControl.INITIAL_PHONE_MS, targetBufferBytes = 64 * 1024, ceilingBytes = 64L * 1024, allocator = allocator)
        control.getAllocator(playerId).allocate()
        assertFalse(control.shouldContinueLoading(params(0)))
        control.raiseCeiling(1024 * 1024)
        assertTrue(control.shouldContinueLoading(params(0)))
        assertEquals(C.DEFAULT_BUFFER_SEGMENT_SIZE, control.heldBytes)
        control.resetForNewItem()
        assertFalse(control.shouldContinueLoading(params(0)))
    }

    @Test
    fun mostWaitedIsTheLargestWaitAStartMayAskFor() {
        val control = buildControl(AheadFirstLoadControl.INITIAL_PHONE_MS)
        control.rebufferTarget(1_500_000)
        assertEquals(4_000_000L, control.mostWaitedUs)
        control.rebufferTarget(8_000_000)
        assertEquals(8_000_000L, control.mostWaitedUs)
        control.waitForMore(12_000_000)
        assertEquals(12_000_000L, control.mostWaitedUs)
    }

    @Test
    fun initialTierMatchesPhoneLocalWarmedAndTv() {
        assertEquals(250, AheadFirstLoadControl.initialPlaybackMs(isTv = false, localOrWarmed = false))
        assertEquals(100, AheadFirstLoadControl.initialPlaybackMs(isTv = false, localOrWarmed = true))
        assertEquals(100, AheadFirstLoadControl.initialPlaybackMs(isTv = true, localOrWarmed = true))
        assertEquals(400, AheadFirstLoadControl.initialPlaybackMs(isTv = true, localOrWarmed = false))
    }

    @Test
    fun phoneStartsAt250MsThenStepsUpTo1000MsAfterFirstFrameAndResetsOnNewItem() {
        val control = buildControl(AheadFirstLoadControl.initialPlaybackMs(isTv = false, localOrWarmed = false))

        // Pre-first-frame: 250 ms tier.
        assertFalse(control.shouldStartPlayback(params(bufferedMs = 249)))
        assertTrue(control.shouldStartPlayback(params(bufferedMs = 250)))

        // Post-first-frame seek: steps up to 1,000 ms.
        control.onFirstFrameRendered()
        assertFalse(control.shouldStartPlayback(params(bufferedMs = 250)))
        assertFalse(control.shouldStartPlayback(params(bufferedMs = 999)))
        assertTrue(control.shouldStartPlayback(params(bufferedMs = 1_000)))

        // Opening a new media item resets back to the pre-first-frame 250 ms tier.
        control.resetForNewItem()
        assertFalse(control.shouldStartPlayback(params(bufferedMs = 249)))
        assertTrue(control.shouldStartPlayback(params(bufferedMs = 250)))
    }

    @Test
    fun localOrWarmedStartsAt100MsThenStepsUpTo1000Ms() {
        val control = buildControl(AheadFirstLoadControl.initialPlaybackMs(isTv = false, localOrWarmed = true))

        assertFalse(control.shouldStartPlayback(params(bufferedMs = 99)))
        assertTrue(control.shouldStartPlayback(params(bufferedMs = 100)))

        control.onFirstFrameRendered()
        assertFalse(control.shouldStartPlayback(params(bufferedMs = 100)))
        assertFalse(control.shouldStartPlayback(params(bufferedMs = 999)))
        assertTrue(control.shouldStartPlayback(params(bufferedMs = 1_000)))
    }

    @Test
    fun tvStartsAt400MsThenStepsUpTo1000Ms() {
        val control = buildControl(AheadFirstLoadControl.initialPlaybackMs(isTv = true, localOrWarmed = false))

        assertFalse(control.shouldStartPlayback(params(bufferedMs = 250)))
        assertFalse(control.shouldStartPlayback(params(bufferedMs = 399)))
        assertTrue(control.shouldStartPlayback(params(bufferedMs = 400)))

        control.onFirstFrameRendered()
        assertFalse(control.shouldStartPlayback(params(bufferedMs = 400)))
        assertFalse(control.shouldStartPlayback(params(bufferedMs = 999)))
        assertTrue(control.shouldStartPlayback(params(bufferedMs = 1_000)))
    }

    @Test
    fun starvationRebufferAlwaysWaits4000Ms() {
        val control = buildControl(AheadFirstLoadControl.INITIAL_PHONE_MS)

        // Even before first frame, a rebuffer requires 4,000 ms.
        assertFalse(control.shouldStartPlayback(params(bufferedMs = 1_000, rebuffering = true)))
        assertFalse(control.shouldStartPlayback(params(bufferedMs = 3_999, rebuffering = true)))
        assertTrue(control.shouldStartPlayback(params(bufferedMs = 4_000, rebuffering = true)))

        // And after first frame, a starvation rebuffer still requires 4,000 ms.
        control.onFirstFrameRendered()
        assertFalse(control.shouldStartPlayback(params(bufferedMs = 1_000, rebuffering = true)))
        assertFalse(control.shouldStartPlayback(params(bufferedMs = 3_999, rebuffering = true)))
        assertTrue(control.shouldStartPlayback(params(bufferedMs = 4_000, rebuffering = true)))
    }

    @Test
    fun onPreparedResetsBackToPreFirstFrameTier() {
        val control = buildControl(AheadFirstLoadControl.INITIAL_PHONE_MS)
        control.onFirstFrameRendered()
        assertFalse(control.shouldStartPlayback(params(bufferedMs = 300)))

        control.onPrepared(playerId)
        assertTrue(control.shouldStartPlayback(params(bufferedMs = 300)))
    }

    @Test
    fun byteTargetAloneWaitsForTimeWhileBelowCeilingAndYieldsAtCeiling() {
        val segment = C.DEFAULT_BUFFER_SEGMENT_SIZE
        val allocator = DefaultAllocator(true, segment)
        val byteReadyDelegate = object : LoadControl {
            override fun onPrepared(playerId: PlayerId) = Unit
            override fun onTracksSelected(
                parameters: LoadControl.Parameters,
                trackGroups: TrackGroupArray,
                trackSelections: Array<out androidx.media3.exoplayer.trackselection.ExoTrackSelection?>,
            ) = Unit
            override fun onStopped(playerId: PlayerId) = Unit
            override fun onReleased(playerId: PlayerId) = Unit
            override fun getAllocator(playerId: PlayerId) = allocator
            override fun getBackBufferDurationUs(playerId: PlayerId) = 0L
            override fun retainBackBufferFromKeyframe(playerId: PlayerId) = false
            override fun shouldContinueLoading(parameters: LoadControl.Parameters) =
                allocator.totalBytesAllocated < segment
            override fun shouldStartPlayback(parameters: LoadControl.Parameters) =
                allocator.totalBytesAllocated >= segment || parameters.bufferedDurationUs >= 250_000L
        }
        val control = AheadFirstLoadControl(
            delegate = byteReadyDelegate,
            playbackUs = AheadFirstLoadControl.PLAYBACK_MS * 1000L,
            rebufferUs = AheadFirstLoadControl.REBUFFER_MS * 1000L,
            ceilingBytes = segment * 2L,
            initialPlaybackUs = AheadFirstLoadControl.INITIAL_PHONE_MS * 1000L,
        )
        // Reach the delegate's byte target (1 segment) while still below ceiling (2 segments).
        val first = allocator.allocate()
        assertTrue("continues loading past byte target up to ceiling", control.shouldContinueLoading(params(bufferedMs = 50)))
        assertFalse("waits for 250 ms while room below ceiling remains", control.shouldStartPlayback(params(bufferedMs = 50)))

        // Reach ceiling (2 segments): starts rather than sticking forever.
        val second = allocator.allocate()
        assertFalse("stops loading at ceiling", control.shouldContinueLoading(params(bufferedMs = 50)))
        assertTrue("yields once allocator hits ceiling", control.shouldStartPlayback(params(bufferedMs = 50)))
        allocator.release(first)
        allocator.release(second)

        // waitForMore raises the start target for one start only.
        control.waitForMore(2_000_000L)
        assertFalse(control.shouldStartPlayback(params(bufferedMs = 500)))
        assertTrue(control.shouldStartPlayback(params(bufferedMs = 2_000)))
        assertTrue("spent after one start", control.shouldStartPlayback(params(bufferedMs = 250)))
    }

    @Test
    fun aStallSetsTheTargetAndANewItemSetsItBack() {
        val control = buildControl(AheadFirstLoadControl.INITIAL_PHONE_MS)
        control.onFirstFrameRendered()

        assertEquals(1_500L, control.onStall(1_000, 2_000_000, 1_000_000, 1f))
        assertFalse(control.shouldStartPlayback(params(bufferedMs = 1_499, rebuffering = true)))
        assertTrue(control.shouldStartPlayback(params(bufferedMs = 1_500, rebuffering = true)))

        assertEquals(4_000L, control.onStall(2_000, 2_000_000, 1_000_000, 1f))
        assertEquals(8_000L, control.onStall(3_000, 2_000_000, 1_000_000, 1f))
        assertFalse(control.shouldStartPlayback(params(bufferedMs = 7_999, rebuffering = true)))

        // waitForMore still wins.
        control.waitForMore(10_000_000L)
        assertFalse(control.shouldStartPlayback(params(bufferedMs = 8_000, rebuffering = true)))
        assertTrue(control.shouldStartPlayback(params(bufferedMs = 10_000, rebuffering = true)))

        control.resetForNewItem()
        assertFalse(control.shouldStartPlayback(params(bufferedMs = 3_999, rebuffering = true)))
        assertTrue(control.shouldStartPlayback(params(bufferedMs = 4_000, rebuffering = true)))
        assertEquals("the count starts again", 1_500L, control.onStall(4_000, 2_000_000, 1_000_000, 1f))
    }

    @Test
    fun fasterThanNormalWaitsAsLongAsBeforeWhenNothingIsKnown() {
        val control = buildControl(AheadFirstLoadControl.INITIAL_PHONE_MS)
        assertEquals(8_000L, control.onStall(1_000, 0, 0, 2f))
        control.resetForNewItem()
        // A line twice the video's rate is only just enough at twice the speed.
        assertEquals(8_000L, control.onStall(2_000, 2_000_000, 1_000_000, 2f))
        control.resetForNewItem()
        assertEquals(4_000L, control.onStall(3_000, 0, 0, Float.NaN))
    }

    /** The small TV buffers: the byte target is full long before the time target, and playback still goes on. */
    @Test
    fun aSmallBufferLoadsOnToTheTargetOrStartsAtItsCeiling() {
        // Media3 warns about a full byte target here, and its log needs an Android this test has not.
        androidx.media3.common.util.Log.setLogLevel(androidx.media3.common.util.Log.LOG_LEVEL_OFF)
        val allocator = DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE)
        val target = com.tmplayer.data.MemoryBudget.PLAYER_BUFFER_SMALLEST
        val ceiling = com.tmplayer.data.MemoryBudget.playerBufferCeiling(target, 160L * 1024 * 1024)
        val control = buildControl(
            AheadFirstLoadControl.INITIAL_TV_MS,
            targetBufferBytes = target,
            ceilingBytes = ceiling,
            allocator = allocator,
        )
        control.onFirstFrameRendered()
        control.onStall(1_000, 0, 0, 1f)
        control.onStall(2_000, 0, 0, 1f)
        assertEquals(8_000L, control.onStall(3_000, 0, 0, 1f))

        // Filled as the player fills it: Media3 counts each player's bytes through its own allocator.
        val mine = control.getAllocator(playerId)
        val held = ArrayList<androidx.media3.exoplayer.upstream.Allocation>()
        fun fill(bytes: Long) {
            while (mine.totalBytesAllocated < bytes) held.add(mine.allocate())
        }
        fill(target.toLong())
        for (ms in 0L..9_000L step 500L) {
            val p = params(bufferedMs = ms, rebuffering = true)
            assertTrue("stuck at $ms ms", control.shouldStartPlayback(p) || control.shouldContinueLoading(p))
        }
        fill(ceiling)
        assertTrue(control.shouldStartPlayback(params(bufferedMs = 1_500, rebuffering = true)))
        held.forEach(mine::release)
    }

    @Test
    fun stuckAtCeilingRecognizesStuckBufferingNotLoading() {
        val stuck = RuntimeException(StuckPlayerException(StuckPlayerException.STUCK_BUFFERING_NOT_LOADING, 4_000))
        assertTrue(AheadFirstLoadControl.isStuckAtCeiling(stuck))
        assertFalse(AheadFirstLoadControl.isStuckAtCeiling(RuntimeException("other")))
        assertFalse(AheadFirstLoadControl.isStuckAtCeiling(null))
    }
}
