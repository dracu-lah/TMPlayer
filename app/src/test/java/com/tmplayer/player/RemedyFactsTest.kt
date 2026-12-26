package com.tmplayer.player

import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.ExoPlayer
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What [RemedyFacts.sample] reads off a fake ExoPlayer: the watches judge only what it really says. */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RemedyFactsTest {

    private var counters: DecoderCounters? = null

    private val exo = Proxy.newProxyInstance(ExoPlayer::class.java.classLoader, arrayOf(ExoPlayer::class.java)) { _, method, _ ->
        when (method.name) {
            "getVideoDecoderCounters" -> counters
            "getCurrentTracks" -> Tracks.EMPTY
            "getPlaybackParameters" -> PlaybackParameters.DEFAULT
            "getPlaybackState" -> Player.STATE_READY
            "isPlaying", "getPlayWhenReady" -> true
            else -> when (method.returnType) {
                java.lang.Boolean.TYPE -> false
                Integer.TYPE -> 0
                java.lang.Long.TYPE -> 0L
                java.lang.Float.TYPE -> 0f
                else -> null
            }
        }
    } as ExoPlayer

    private fun sample() = RemedyFacts.sample(exo, hidden = false, nowMs = 1_000)

    @Test
    fun noCountersMeansNotCountedRatherThanNoFrames() {
        assertFalse(sample().framesCounted)
    }

    @Test
    fun countersGiveTheirTotals() {
        counters = DecoderCounters().apply {
            renderedOutputBufferCount = 30
            droppedBufferCount = 2
            skippedOutputBufferCount = 1
        }
        val sample = sample()
        assertTrue(sample.framesCounted)
        assertEquals(30L, sample.rendered)
        assertEquals(2L, sample.dropped)
        assertEquals(1L, sample.skipped)
    }
}
