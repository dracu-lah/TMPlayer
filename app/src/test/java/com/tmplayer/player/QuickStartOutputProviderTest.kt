package com.tmplayer.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A PCM track starts at a tenth of a second of sound, not at a full buffer (seek freeze, 2026-12-12). */
class QuickStartOutputProviderTest {
    private fun frames(
        isPcm: Boolean = true,
        offloadOrTunnel: Boolean = false,
        sampleRate: Int = 48_000,
        bufferFrames: Long = 72_000,
    ) = QuickStartOutputProvider.startThresholdFrames(isPcm, offloadOrTunnel, sampleRate, bufferFrames)

    @Test
    fun aPcmTrackStartsAtATenthOfASecond() {
        assertEquals(4_800, frames())
        assertEquals(4_410, frames(sampleRate = 44_100))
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
}
