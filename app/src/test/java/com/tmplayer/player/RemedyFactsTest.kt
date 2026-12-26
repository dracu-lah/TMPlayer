package com.tmplayer.player

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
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
    private var state = Player.STATE_READY
    private var asked = true
    private var suppression = Player.PLAYBACK_SUPPRESSION_REASON_NONE
    private var positionMs = 10_000L
    private var bufferedMs = 14_000L
    private var durationMs = 600_000L
    private var picture: Format? = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_AV1).build()

    private val exo = Proxy.newProxyInstance(ExoPlayer::class.java.classLoader, arrayOf(ExoPlayer::class.java)) { _, method, _ ->
        when (method.name) {
            "getVideoDecoderCounters" -> counters
            "getCurrentTracks" -> Tracks.EMPTY
            "getPlaybackParameters" -> PlaybackParameters.DEFAULT
            "getPlaybackState" -> state
            "getPlayWhenReady" -> asked
            "isPlaying" -> asked && state == Player.STATE_READY
            "getPlaybackSuppressionReason" -> suppression
            "getCurrentPosition" -> positionMs
            "getBufferedPosition" -> bufferedMs
            "getDuration" -> durationMs
            "getVideoFormat" -> picture
            else -> when (method.returnType) {
                java.lang.Boolean.TYPE -> false
                Integer.TYPE -> 0
                java.lang.Long.TYPE -> 0L
                java.lang.Float.TYPE -> 0f
                else -> null
            }
        }
    } as ExoPlayer

    private fun sample(enoughUs: Long = 4_000_000) = RemedyFacts.sample(exo, hidden = false, nowMs = 1_000, enoughUs = enoughUs)

    private fun buffering() {
        state = Player.STATE_BUFFERING
        counters = DecoderCounters()
    }

    @Test
    fun bufferingWithEnoughAheadWaitsForThePicture() {
        buffering()
        assertTrue(sample().waitingForPicture)
        bufferedMs = 13_900
        assertFalse("may be the line", sample().waitingForPicture)
    }

    @Test
    fun aRaisedTargetNeedsThatMuch() {
        buffering()
        assertFalse(sample(enoughUs = 8_000_000).waitingForPicture)
        bufferedMs = 18_000
        assertTrue(sample(enoughUs = 8_000_000).waitingForPicture)
    }

    @Test
    fun nearTheEndLessIsEnough() {
        buffering()
        bufferedMs = 11_000
        durationMs = 11_000
        assertTrue(sample().waitingForPicture)
    }

    @Test
    fun pausedSuppressedSoundAloneReadyOrUncountedNeverWaits() {
        buffering()
        asked = false
        assertFalse("paused", sample().waitingForPicture)
        asked = true
        suppression = Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS
        assertFalse("suppressed", sample().waitingForPicture)
        suppression = Player.PLAYBACK_SUPPRESSION_REASON_NONE
        picture = null
        assertFalse("sound alone", sample().waitingForPicture)
        picture = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_AV1).build()
        state = Player.STATE_READY
        assertFalse("ready", sample().waitingForPicture)
        state = Player.STATE_BUFFERING
        counters = null
        assertFalse("uncounted", sample().waitingForPicture)
    }

    @Test
    fun theSoftwareDecodersInputCountsAsWork() {
        // FFmpeg keeps its skipped pre-roll count to itself until the first real frame, so input is all that moves.
        val catchingUp = DecoderCounters().apply { queuedInputBufferCount = 120 }
        assertEquals(120L, RemedyFacts.decoded(catchingUp, software = true))
        assertEquals("a silent device decoder takes input too", 0L, RemedyFacts.decoded(catchingUp, software = false))
    }

    @Test
    fun decodedSumsWhatTheDecoderTookAndGave() {
        counters = DecoderCounters().apply {
            renderedOutputBufferCount = 3
            droppedBufferCount = 2
            skippedOutputBufferCount = 1
            skippedInputBufferCount = 4
        }
        assertEquals(10L, sample().decoded)
    }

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
