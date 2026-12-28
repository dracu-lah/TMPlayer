package com.tmplayer.desktop.os

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class DeviceLossTest {

    private val calls = mutableListOf<String>()
    private val session = DeviceLoss.Session()
    private var reason = 0
    private var device = 1L

    private class Lost(message: String) : RuntimeException(message)

    private inner class Chain(private val needed: Boolean = true, private val fresh: Boolean = true) : SwapChain {
        var loseOnResize = false
        override fun needsSurfaces(width: Int, height: Int) = needed.also { calls += "size ${width}x$height" }
        override fun closeSurfaces() { calls += "close" }
        override fun flushContext() { calls += "flush" }
        override fun resize(width: Int, height: Int): Boolean {
            calls += "resize"
            if (loseOnResize) reason = LOST
            return fresh
        }
        override fun makeSurface(index: Int, width: Int, height: Int) { calls += "surface $index" }
        override fun initFence() { calls += "fence" }
        override fun useBackBuffer() { calls += "use" }
        override fun lost(message: String): RuntimeException = Lost(message)
    }

    private fun loss() = DeviceLoss({ reason }, { device }, { calls += "direct3d" }, session)

    private fun draw(chain: Chain = Chain()) = loss().draw(chain, 8, 6, 2)

    @Test
    fun aHealthyDeviceDrawsAsSkikoDoes() {
        draw()
        assertEquals(listOf("size 8x6", "close", "flush", "resize", "surface 0", "surface 1", "fence", "use"), calls)
        calls.clear()
        draw(Chain(needed = false))
        assertEquals(listOf("size 8x6", "use"), calls)
    }

    @Test
    fun aLossBeforeTheFrameThrowsBeforeTheSwapChainIsTouched() {
        reason = LOST
        assertThrows(Lost::class.java) { draw() }
        assertEquals(listOf("direct3d"), calls)
        assertEquals(LOST, session.lastReason)
    }

    @Test
    fun aLossDuringTheResizeThrowsBeforeABufferIsAsked() {
        assertThrows(Lost::class.java) { draw(Chain().apply { loseOnResize = true }) }
        assertEquals(listOf("size 8x6", "close", "flush", "resize", "direct3d"), calls)
    }

    @Test
    fun direct3dIsAskedForAtMostTwice() {
        reason = LOST
        repeat(3) {
            device = it + 1L
            assertThrows(Lost::class.java) { draw() }
        }
        assertEquals(listOf("direct3d", "direct3d"), calls)
    }

    @Test
    fun theSameLostDeviceHandedOutAgainIsNotAskedForTwice() {
        reason = LOST
        repeat(2) { assertThrows(Lost::class.java) { draw() } }
        assertEquals(listOf("direct3d"), calls)
    }

    private companion object {
        const val LOST = 0x887a0005.toInt()
    }
}
