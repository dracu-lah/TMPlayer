package com.tmplayer.desktop.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.openani.mediamp.mpv.MPVHandle

class FramePacingTest {

    private val pacing = FramePacing().apply { timing(24000.0 / 1001, 60.0) }
    private var now = 0L

    private fun state(serial: Int, ring: Int = 1, index: Int = 0): Long =
        (ring.toLong() shl 48) or (index.toLong() shl 44) or (1920L shl 30) or (1080L shl 16) or (serial and 0xFFFF).toLong()

    /** Draws [serial] [afterMs] after the last draw. */
    private fun draw(serial: Int, afterMs: Double = 41.7, running: Boolean = true, ring: Int = 1) {
        now += (afterMs * 1_000_000).toLong()
        pacing.drawn(state(serial, ring), now, running)
    }

    @Test
    fun evenThreeToTwoIsNotUneven() {
        repeat(21) { draw(it, if (it % 2 == 0) 50.0 else 33.4) }
        assertEquals("shown=20 skipped=0 uneven=0 longest hold=50 ms", pacing.line())
    }

    @Test
    fun oneLateFrameCountsOnce() {
        draw(0)
        draw(1)
        draw(2, 66.7)
        draw(3, 33.4)
        draw(4)
        assertEquals("shown=4 skipped=0 uneven=1 longest hold=66 ms", pacing.line())
    }

    @Test
    fun aFramePublishedButNeverDrawnIsSkippedAndARedrawAddsNothing() {
        draw(0)
        draw(1)
        draw(1, 10.0)
        draw(3, 73.4)
        assertEquals("shown=2 skipped=1 uneven=1 longest hold=83 ms", pacing.line())
    }

    @Test
    fun theSerialWrapsAt65536() {
        draw(65534)
        draw(65535)
        draw(65536)
        draw(65537)
        assertEquals("shown=3 skipped=0 uneven=0 longest hold=41 ms", pacing.line())
    }

    @Test
    fun aPauseASeekANewRingAndAHiddenWindowAddNothing() {
        draw(0)
        draw(1)
        draw(1, 500.0, running = false)
        draw(40, 900.0)
        pacing.cut()
        draw(900, 700.0)
        draw(3, 500.0, ring = 2)
        draw(600, 9_000.0, ring = 2)
        draw(601, ring = 2)
        assertEquals("shown=2 skipped=0 uneven=0 longest hold=41 ms", pacing.line())
    }

    @Test
    fun aNewVideoStartsClean() {
        draw(0)
        draw(1, 300.0)
        pacing.reset()
        draw(2)
        assertEquals("shown=unknown skipped=unknown uneven=unknown longest hold=unknown", pacing.line())
    }

    @Test
    fun speedShortensTheFrameTimeAndAnUnknownRateJudgesNothing() {
        pacing.speed(2f)
        draw(0)
        draw(1, 20.9)
        draw(2, 41.7)
        assertEquals("shown=2 skipped=0 uneven=1 longest hold=41 ms", pacing.line())
        pacing.reset()
        draw(0)
        draw(1, 300.0)
        assertEquals("shown=1 skipped=0 uneven=unknown longest hold=300 ms", pacing.line())
    }

    @Test
    fun theSpeedOfTheVideoBeingOpenedOutlivesTheLastOnesCounts() {
        // As the engine opens a video: the new speed is set, then the last video's line is taken.
        pacing.speed(0.5f)
        pacing.reset()
        pacing.timing(24000.0 / 1001, 60.0)
        repeat(5) { draw(it, 83.4) }
        assertEquals("shown=4 skipped=0 uneven=0 longest hold=83 ms", pacing.line())
    }

    @Test
    fun noBufferYetAndAnyGarbageCountNothingOdd() {
        for (value in listOf(0L, -1L, state(1, index = 0xF))) pacing.drawn(value, ++now, true)
        assertEquals("shown=unknown skipped=unknown uneven=unknown longest hold=unknown", pacing.line())
        val random = java.util.Random(7)
        repeat(10_000) { pacing.drawn(random.nextLong(), random.nextLong(), random.nextBoolean()) }
        pacing.line()
    }

    @Test
    fun everySurfaceNameHasItsCall() {
        assertEquals(FrameState.OPENGL, FrameState.pathOf("OpenGL/GLX"))
        assertEquals(FrameState.WGL, FrameState.pathOf("OpenGL/WGL readback"))
        assertEquals(FrameState.D3D11, FrameState.pathOf("D3D12"))
        assertEquals(FrameState.D3D11, FrameState.pathOf("D3D11 readback"))
        assertEquals(FrameState.METAL, FrameState.pathOf("Metal readback"))
        assertEquals(FrameState.NONE, FrameState.pathOf("OpenGLSurfaceRingBackend"))
        assertEquals(FrameState.NONE, FrameState.pathOf(null))
        assertEquals(0L, FrameState(0L).apply { surface("D3D12") }.read())
    }

    /** mediamp keeps the id internal; a version that renames it must fail here. */
    @Test
    fun mediampStillHasTheHandleId() {
        assertNotEquals(
            emptyList<String>(),
            MPVHandle::class.java.methods.filter { it.name.startsWith("getPtr") && it.parameterCount == 0 }.map { it.name },
        )
    }
}
