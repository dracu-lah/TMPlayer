package com.tmplayer.desktop.os

import com.tmplayer.desktop.os.LinuxDisplayRate.Crtc
import org.jetbrains.skiko.SkiaLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.awt.Rectangle

class LinuxDisplayRateTest {

    private fun display(x: Int, hz: Int, width: Int = 1920) =
        Crtc(x, 0, width, 1080, dotClock = hz * 2000L * 1125, hTotal = 2000, vTotal = 1125)

    private fun pick(crtcs: List<Crtc>, window: Rectangle) = LinuxDisplayRate.pick(crtcs, window)

    private val onLeft = Rectangle(100, 100, 800, 600)
    private val onRight = Rectangle(2020, 100, 800, 600)

    @Test
    fun oneDisplay() {
        assertEquals(144.0, pick(listOf(display(0, 144)), onLeft)!!, 0.001)
    }

    @Test
    fun theWindowsDisplayWinsInEitherOrder() {
        val fast = display(0, 144)
        val slow = display(1920, 60)
        for (list in listOf(listOf(fast, slow), listOf(slow, fast))) {
            assertEquals(144.0, pick(list, onLeft)!!, 0.001)
            assertEquals(60.0, pick(list, onRight)!!, 0.001)
        }
    }

    @Test
    fun aWindowAcrossTwoFollowsItsCentre() {
        val list = listOf(display(0, 144), display(1920, 60))
        assertEquals(144.0, pick(list, Rectangle(1500, 100, 800, 600))!!, 0.001)
        assertEquals(60.0, pick(list, Rectangle(1700, 100, 800, 600))!!, 0.001)
    }

    @Test
    fun aCentreOffEveryDisplayTakesTheLargestOverlapElseTheFastest() {
        val list = listOf(display(0, 60), display(1920, 144))
        assertEquals(60.0, pick(list, Rectangle(100, 900, 800, 600))!!, 0.001)
        assertEquals(144.0, pick(list, Rectangle(9000, 9000, 800, 600))!!, 0.001)
    }

    @Test
    fun noDisplayOrGarbageIsNull() {
        assertNull(pick(emptyList(), onLeft))
        val good = display(0, 60)
        val garbage = listOf(
            good.copy(dotClock = 0),
            good.copy(dotClock = -1),
            good.copy(dotClock = Long.MAX_VALUE),
            good.copy(hTotal = 0),
            good.copy(vTotal = 0),
            good.copy(hTotal = -2000),
            display(0, 10),
            display(0, 5000),
        )
        garbage.forEach { assertNull(it.toString(), pick(listOf(it), onLeft)) }
        assertNull(pick(listOf(good.copy(width = 0)), onLeft))
    }

    @Test
    fun doubleScanAndInterlaceCountTheirLines() {
        val good = display(0, 120)
        assertEquals(60.0, LinuxDisplayRate.rate(good.copy(flags = 1L shl 5))!!, 0.001)
        assertEquals(240.0, LinuxDisplayRate.rate(good.copy(flags = 1L shl 4))!!, 0.001)
    }

    private class Limiter(@Suppress("unused") private val frameMillis: () -> Long) {
        fun millis() = javaClass.getDeclaredField("frameMillis").apply { isAccessible = true }.get(this)
            .let { @Suppress("UNCHECKED_CAST") (it as () -> Long)() }
    }

    @Test
    fun thePatchAnswersOurRateAndSkikosWithoutOne() {
        val limiter = Limiter { 16L }
        LinuxDisplayRate.patch(limiter, null)
        assertEquals(16L, limiter.millis())
        LinuxDisplayRate.patch(limiter, 143.98)
        assertEquals(6L, limiter.millis())
        LinuxDisplayRate.patch(limiter, 59.94)
        assertEquals(16L, limiter.millis())
        LinuxDisplayRate.patch(limiter, 120.0)
        assertEquals(8L, limiter.millis())
        LinuxDisplayRate.patch(limiter, null)
        assertEquals(16L, limiter.millis())
    }

    @Test
    fun drawingAsksForTheRateAgainAtMostEveryFiveSeconds() {
        var time = 100L
        var asked = 0
        val frame = LinuxDisplayRate.FrameMillis({ 16L }, 60.0, { asked++ }) { time }
        frame()
        time += 4_999
        frame()
        assertEquals(0, asked)
        time += 1
        frame()
        frame()
        assertEquals(1, asked)
        time += 60_000
        assertEquals(1, asked)
        frame.hz = null
        assertEquals(16L, frame())
        assertEquals(2, asked)
    }

    /** A Skiko bump that renames one of these leaves the app at Skiko's rate without a word: fail here. */
    @Test
    fun theNamesExistInThisSkiko() {
        assertNotNull(SkiaLayer::class.java.getMethod("getRedrawer\$skiko"))
        val redrawer = Class.forName(LinuxDisplayRate.REDRAWER, false, javaClass.classLoader)
        val limiter = redrawer.getDeclaredField("frameLimiter").type
        assertNotNull(redrawer.getDeclaredField("frameLimit"))
        assertEquals("org.jetbrains.skiko.FrameLimiter", limiter.name)
        assertEquals("kotlin.jvm.functions.Function0", limiter.getDeclaredField("frameMillis").type.name)
    }
}
