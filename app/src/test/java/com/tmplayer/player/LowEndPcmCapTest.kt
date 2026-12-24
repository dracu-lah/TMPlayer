package com.tmplayer.player

import androidx.media3.common.C
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider
import org.junit.Assert.assertEquals
import org.junit.Test

/** A low-memory TV refused the 1.5 s 5.1 track at every start (2026-12-24). */
class LowEndPcmCapTest {
    private val stock = DefaultAudioTrackBufferSizeProvider.Builder()
        .setTargetPcmBufferDurationUs(1_500_000)
        .build()
    private val capped = LowEndPcmCap(stock)

    private fun bytes(provider: DefaultAudioSink.AudioTrackBufferSizeProvider, frame: Int, min: Int = 15_360) =
        provider.getBufferSizeInBytes(
            min, C.ENCODING_PCM_16BIT, DefaultAudioSink.OUTPUT_MODE_PCM, frame, 48_000, C.RATE_UNSET_INT, 1.0,
        )

    @Test
    fun fiveOneIsCutToWhatFits() {
        assertEquals(65_536 * 12, bytes(capped, 12))
    }

    @Test
    fun stereoKeepsItsSecondAndAHalf() {
        assertEquals(72_000 * 4, bytes(capped, 4))
    }

    @Test
    fun aLayoutThatWouldHoldUnderASecondIsLeftToMedia3() {
        assertEquals(bytes(stock, 16), bytes(capped, 16))
    }

    @Test
    fun theMinimumWins() {
        assertEquals(900_000, bytes(capped, 12, min = 900_000))
    }

    @Test
    fun passthroughIsUntouched() {
        fun passthrough(p: DefaultAudioSink.AudioTrackBufferSizeProvider) = p.getBufferSizeInBytes(
            4_096, C.ENCODING_E_AC3, DefaultAudioSink.OUTPUT_MODE_PASSTHROUGH, C.LENGTH_UNSET, 48_000, 6_144_000, 1.0,
        )
        assertEquals(passthrough(stock), passthrough(capped))
    }
}
