package com.tmplayer.player

import androidx.media3.common.PlaybackException
import androidx.media3.common.util.StuckPlayerException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlaybackException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * TMP-8H4B: a player Media3 found playing with no progress is the render path's failure, so the
 * engine choice tries or offers the other engine; every other stuck kind keeps its code's verdict.
 */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EngineStuckFailureTest {

    /** As ExoPlayerImpl reports it: unexpected, with Media3's timeout code. */
    private fun stuck(type: Int, timeoutMs: Int) =
        ExoPlaybackException.createForUnexpected(StuckPlayerException(type, timeoutMs), PlaybackException.ERROR_CODE_TIMEOUT)

    @Test
    fun `playing with no progress counts as the decoder's failure`() {
        val error = stuck(StuckPlayerException.STUCK_PLAYING_NO_PROGRESS, 10_000)
        assertTrue(EngineFailures.isStuckPlaying(error))
        assertEquals(EngineFailure.Decoder, EngineFailures.of(error))
        // Wrapped once more, as a recovery that rethrows it would.
        assertTrue(EngineFailures.isStuckPlaying(RuntimeException(error)))
    }

    @Test
    fun `the other stuck kinds and plain errors keep their code's verdict`() {
        for (type in listOf(
            StuckPlayerException.STUCK_BUFFERING_NOT_LOADING,
            StuckPlayerException.STUCK_BUFFERING_NO_PROGRESS,
            StuckPlayerException.STUCK_PLAYING_NOT_ENDING,
            StuckPlayerException.STUCK_SUPPRESSED,
        )) {
            val error = stuck(type, 4_000)
            assertFalse("type $type", EngineFailures.isStuckPlaying(error))
            assertEquals("type $type", EngineFailure.Other, EngineFailures.of(error))
        }
        val network = ExoPlaybackException.createForSource(
            java.io.IOException("Telegram did not respond in time"),
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        )
        assertEquals(EngineFailure.Source, EngineFailures.of(network))
        assertFalse(EngineFailures.isStuckPlaying(null))
    }
}
