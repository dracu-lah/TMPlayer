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
    fun `VLC not ready in 20 s gives way to ExoPlayer, and the other way round`() {
        assertEquals(20_000L, timeout)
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
}
