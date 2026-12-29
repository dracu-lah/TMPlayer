package com.tmplayer.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PcmBufferSizeTest {
    private fun target(sdk: Int, tv: Boolean = false, lowEnd: Boolean = false, bluetooth: Boolean = false) =
        PcmBufferSize.targetUs(sdk, tv, lowEnd, bluetooth)

    @Test
    fun `half a second only on a capable phone before Android 12`() {
        for (sdk in listOf(23, 28, 30)) assertEquals(500_000, target(sdk))
        for (sdk in listOf(31, 34, 36)) assertEquals(1_500_000, target(sdk))
    }

    @Test
    fun `TVs, weak devices and Bluetooth sound keep a second and a half`() {
        assertEquals(1_500_000, target(28, tv = true))
        assertEquals(1_500_000, target(28, lowEnd = true))
        assertEquals(1_500_000, target(28, bluetooth = true))
    }
}
