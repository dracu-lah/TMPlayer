package com.tmplayer.player

import com.tmplayer.data.PlayerEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A switch of engine that never reaches Ready goes back to the engine before it ([EngineStartWatch]). */
class EngineStartWatchTest {

    private val timeout = EngineStartWatch.READY_TIMEOUT_MS

    @Test
    fun `VLC not ready in 15 s gives way to ExoPlayer, and the other way round`() {
        assertEquals(15_000L, timeout)
        assertEquals(PlayerEngine.ExoPlayer, EngineStartWatch.fallBack(PlayerEngine.ExoPlayer, PlayerEngine.Vlc, EngineReason.VideoPick, readySeen = false, waitedMs = timeout))
        assertEquals(PlayerEngine.Vlc, EngineStartWatch.fallBack(PlayerEngine.Vlc, PlayerEngine.ExoPlayer, EngineReason.UserChoice, readySeen = false, waitedMs = timeout + 1))
        assertEquals(PlayerEngine.ExoPlayer, EngineStartWatch.fallBack(PlayerEngine.ExoPlayer, PlayerEngine.System, EngineReason.DevicePick, readySeen = false, waitedMs = Long.MAX_VALUE))
    }

    @Test
    fun `an engine that started, or is still in time, stays`() {
        assertNull(EngineStartWatch.fallBack(PlayerEngine.ExoPlayer, PlayerEngine.Vlc, EngineReason.VideoPick, readySeen = true, waitedMs = timeout * 10))
        assertNull(EngineStartWatch.fallBack(PlayerEngine.ExoPlayer, PlayerEngine.Vlc, EngineReason.VideoPick, readySeen = false, waitedMs = timeout - 1))
        // Garbage waits: a clock gone backwards is still in time.
        assertNull(EngineStartWatch.fallBack(PlayerEngine.ExoPlayer, PlayerEngine.Vlc, EngineReason.VideoPick, readySeen = false, waitedMs = -5))
        assertNull(EngineStartWatch.fallBack(PlayerEngine.ExoPlayer, PlayerEngine.Vlc, EngineReason.VideoPick, readySeen = false, waitedMs = Long.MIN_VALUE))
    }

    @Test
    fun `never back to an engine that failed, never ping pong, never to itself`() {
        // ExoPlayer failed to decode, so VLC was tried: ExoPlayer is no way back.
        assertFalse(EngineStartWatch.watched(PlayerEngine.ExoPlayer, PlayerEngine.Vlc, EngineReason.SwitchedAfterFailure))
        assertNull(EngineStartWatch.fallBack(PlayerEngine.ExoPlayer, PlayerEngine.Vlc, EngineReason.SwitchedAfterFailure, readySeen = false, waitedMs = timeout))
        // The way back is not watched itself, so two slow engines never take turns.
        assertFalse(EngineStartWatch.watched(PlayerEngine.Vlc, PlayerEngine.ExoPlayer, EngineReason.StartTimedOut))
        assertNull(EngineStartWatch.fallBack(PlayerEngine.Vlc, PlayerEngine.ExoPlayer, EngineReason.StartTimedOut, readySeen = false, waitedMs = timeout))
        // No engine before, or the same one (a decoder change inside ExoPlayer).
        assertNull(EngineStartWatch.fallBack(null, PlayerEngine.Vlc, EngineReason.VideoPick, readySeen = false, waitedMs = timeout))
        assertNull(EngineStartWatch.fallBack(PlayerEngine.ExoPlayer, PlayerEngine.ExoPlayer, EngineReason.VideoPick, readySeen = false, waitedMs = timeout))
        assertTrue(EngineStartWatch.watched(PlayerEngine.ExoPlayer, PlayerEngine.Vlc, EngineReason.UserChoice))
    }

    @Test
    fun `libVLC starts again once with the other audio output before the engine gives way`() {
        val vlc = PlayerEngine.Vlc
        val exo = PlayerEngine.ExoPlayer
        fun step(waited: Long, retried: Boolean = false, ready: Boolean = false) =
            EngineStartWatch.step(exo, vlc, EngineReason.VideoPick, ready, waited, retried)
        assertEquals(EngineStartWatch.Step.Wait, step(EngineStartWatch.OUTPUT_RETRY_MS - 1))
        assertEquals(EngineStartWatch.Step.RetryOtherOutput, step(EngineStartWatch.OUTPUT_RETRY_MS))
        // Only once, and the end stays at 15 s whatever happened before.
        assertEquals(EngineStartWatch.Step.Wait, step(EngineStartWatch.OUTPUT_RETRY_MS + 1, retried = true))
        assertEquals(EngineStartWatch.Step.BackTo(exo), step(timeout, retried = true))
        assertEquals(EngineStartWatch.Step.BackTo(exo), step(timeout))
        assertEquals(EngineStartWatch.Step.Wait, step(timeout * 4, ready = true))
        assertTrue(EngineStartWatch.OUTPUT_RETRY_MS < timeout)
    }

    @Test
    fun `only libVLC retries its audio output, the other engines wait for the end`() {
        val system = EngineStartWatch.step(PlayerEngine.ExoPlayer, PlayerEngine.System, EngineReason.VideoPick, false, EngineStartWatch.OUTPUT_RETRY_MS, false)
        assertEquals(EngineStartWatch.Step.Wait, system)
        // Back to VLC from the system player: nothing to retry in ExoPlayer.
        val exo = EngineStartWatch.step(PlayerEngine.Vlc, PlayerEngine.ExoPlayer, EngineReason.UserChoice, false, EngineStartWatch.OUTPUT_RETRY_MS, false)
        assertEquals(EngineStartWatch.Step.Wait, exo)
        assertEquals(EngineStartWatch.Step.BackTo(PlayerEngine.Vlc), EngineStartWatch.step(PlayerEngine.Vlc, PlayerEngine.ExoPlayer, EngineReason.UserChoice, false, timeout, false))
    }

    @Test
    fun `a first VLC start, or one after ExoPlayer failed, ends on the failure sheet instead of spinning`() {
        val vlc = PlayerEngine.Vlc
        assertEquals(EngineStartWatch.Step.RetryOtherOutput, EngineStartWatch.step(null, vlc, EngineReason.DevicePick, false, EngineStartWatch.OUTPUT_RETRY_MS, false))
        assertEquals(EngineStartWatch.Step.Fail, EngineStartWatch.step(null, vlc, EngineReason.DevicePick, false, timeout, true))
        assertEquals(EngineStartWatch.Step.Fail, EngineStartWatch.step(PlayerEngine.ExoPlayer, vlc, EngineReason.SwitchedAfterFailure, false, timeout, true))
        // The way back is never watched, so two engines never take turns.
        assertEquals(EngineStartWatch.Step.Wait, EngineStartWatch.step(PlayerEngine.Vlc, PlayerEngine.ExoPlayer, EngineReason.StartTimedOut, false, timeout * 2, true))
        // Garbage waits.
        assertEquals(EngineStartWatch.Step.Wait, EngineStartWatch.step(null, vlc, EngineReason.DevicePick, false, Long.MIN_VALUE, false))
        assertEquals(EngineStartWatch.Step.Fail, EngineStartWatch.step(null, vlc, EngineReason.DevicePick, false, Long.MAX_VALUE, true))
    }
}
