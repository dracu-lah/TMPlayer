package com.tmplayer.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A PCM track starts at a tenth of a second of sound, not at a full buffer (seek freeze, 2026-12-12). */
class QuickStartOutputProviderTest {
    private fun frames(
        isPcm: Boolean = true,
        offloadOrTunnel: Boolean = false,
        speedOnTrack: Boolean = false,
        sampleRate: Int = 48_000,
        bufferFrames: Long = 72_000,
    ) = QuickStartOutputProvider.startThresholdFrames(isPcm, offloadOrTunnel, speedOnTrack, sampleRate, bufferFrames)

    @Test
    fun aPcmTrackStartsAtATenthOfASecond() {
        assertEquals(4_800, frames())
        assertEquals(4_410, frames(sampleRate = 44_100))
    }

    @Test
    fun aTrackPlayingTheSpeedItselfWaitsForATenthOfASecondAtTheTopSpeed() {
        // 4x a tenth: a seek during a held 4x does not start the track on 25 ms of playing time.
        assertEquals(19_200, frames(speedOnTrack = true))
        assertNull("a buffer too short for it keeps the full buffer", frames(speedOnTrack = true, bufferFrames = 19_200))
    }

    @Test
    fun aBitstreamOffloadOrTunnelKeepsThePlatformsFullBuffer() {
        assertNull(frames(isPcm = false))
        assertNull(frames(offloadOrTunnel = true))
    }

    @Test
    fun aBufferNoLongerThanTheStartIsLeftAlone() {
        assertNull(frames(bufferFrames = 4_800))
        assertNull(frames(bufferFrames = 1_000))
    }

    @Test
    fun nonsenseFromTheConfigLeavesTheTrackAlone() {
        assertNull(frames(sampleRate = 0))
        assertNull(frames(sampleRate = -1))
        assertNull(frames(bufferFrames = 0))
    }

    @Test
    fun gatedOnLowEndRatherThanTvSoModernTvsBenefitAndLowEndSticksKeepFullBuffer() {
        val raw = object : androidx.media3.exoplayer.audio.AudioOutputProvider {
            override fun getFormatSupport(formatConfig: androidx.media3.exoplayer.audio.AudioOutputProvider.FormatConfig) =
                throw UnsupportedOperationException()
            override fun getOutputConfig(formatConfig: androidx.media3.exoplayer.audio.AudioOutputProvider.FormatConfig) =
                throw UnsupportedOperationException()
            override fun getAudioOutput(config: androidx.media3.exoplayer.audio.AudioOutputProvider.OutputConfig) =
                throw UnsupportedOperationException()
            override fun addListener(listener: androidx.media3.exoplayer.audio.AudioOutputProvider.Listener) = Unit
            override fun removeListener(listener: androidx.media3.exoplayer.audio.AudioOutputProvider.Listener) = Unit
            override fun release() = Unit
        }
        org.junit.Assert.assertSame(raw, QuickStartOutputProvider.of(raw, lowEnd = true))
        org.junit.Assert.assertTrue(QuickStartOutputProvider.of(raw, lowEnd = false) is QuickStartOutputProvider)
    }
}
