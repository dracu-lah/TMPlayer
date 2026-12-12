package com.tmplayer.player

import androidx.media3.common.C
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The AudioTrack keeps the 1.5 s PCM buffer when the speed goes to the track (HX105): Media3 sized
 * it for its 8x top, 12 s, which AudioFlinger would not start until full, so every seek on a phone
 * froze the picture for one to two seconds (2026-12-12).
 */
class OneSpeedTrackBufferTest {
    private val stock = DefaultAudioTrackBufferSizeProvider.Builder()
        .setTargetPcmBufferDurationUs(1_500_000)
        .build()

    private fun pcmBytes(provider: DefaultAudioSink.AudioTrackBufferSizeProvider, maxSpeed: Double): Int =
        provider.getBufferSizeInBytes(
            /* minBufferSizeInBytes = */ 15_360,
            C.ENCODING_PCM_16BIT,
            DefaultAudioSink.OUTPUT_MODE_PCM,
            /* pcmFrameSize = */ 4,
            /* sampleRate = */ 48_000,
            /* bitrate = */ C.RATE_UNSET_INT,
            maxSpeed,
        )

    @Test
    fun media3SizesATrackWithItsSpeedForItsTopSpeed() {
        // What the phone got: 576,000 frames, 12 s of 48 kHz sound, seen in dumpsys media.audio_flinger.
        assertEquals(576_000 * 4, pcmBytes(stock, 8.0))
    }

    @Test
    fun theTrackIsSizedAtOneSpeedWhateverItsTop() {
        val sized = OneSpeedTrackBuffer(stock)
        assertEquals(72_000 * 4, pcmBytes(sized, 8.0))
        assertEquals(pcmBytes(stock, 1.0), pcmBytes(sized, 8.0))
        assertEquals(pcmBytes(stock, 1.0), pcmBytes(sized, 1.0))
    }

    @Test
    fun aBitstreamIsLeftAsTheStockProviderSizesIt() {
        val sized = OneSpeedTrackBuffer(stock)
        fun passthrough(p: DefaultAudioSink.AudioTrackBufferSizeProvider) = p.getBufferSizeInBytes(
            4_096, C.ENCODING_AC3, DefaultAudioSink.OUTPUT_MODE_PASSTHROUGH, C.LENGTH_UNSET, 48_000, 640_000, 1.0,
        )
        assertEquals(passthrough(stock), passthrough(sized))
    }
}
