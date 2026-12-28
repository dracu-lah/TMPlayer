package com.tmplayer.desktop.os

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowMeterTest {
    private fun WindowMeter.frames(from: Long, count: Int, gap: Long = 16): Long {
        var at = from
        repeat(count) {
            frame(at)
            at += gap
        }
        return at
    }

    @Test
    fun idleWritesNothing() {
        val meter = WindowMeter()
        meter.page("home", 0)
        meter.answered(3, 100)
        assertNull(meter.line(600_000))
        assertNull(meter.flush())
        // Nor do a few stray frames.
        meter.frames(700_000, 3, gap = 5_000)
        assertNull(meter.line(900_000))
    }

    @Test
    fun aMinuteOfUseGivesOneLineWithNumbers() {
        val meter = WindowMeter()
        meter.rate(60.0)
        meter.page("home", 0)
        var at = meter.frames(0, 90)
        meter.frames(at, 10, gap = 50)
        assertNull(meter.line(59_000))
        meter.page("chats", 30_000)
        meter.frame(30_320)
        at = meter.frames(30_400, 40)
        assertEquals(
            "Screens at 60 Hz: home frames=100 slow=9% stall=0ms over100=0; " +
                "chats frames=41 slow=2% stall=0ms over100=0 open=320ms",
            meter.line(60_000),
        )
        assertNull(meter.line(200_000))
    }

    @Test
    fun theVideosOwnFramesAreNotCalledSlow() {
        val meter = WindowMeter()
        meter.page(WindowMeter.PLAYER, 0)
        meter.frames(0, 48, gap = 42)
        assertTrue(meter.flush()!!.contains("slow=none moving"))
    }

    @Test
    fun oneLongStallIsCountedOnce() {
        val meter = WindowMeter()
        val ping = WindowMeter.Ping()
        meter.page("home", 0)
        meter.frames(0, 40)
        assertTrue(ping.tick(1_000, watch = true))
        // The event thread is busy: further ticks post nothing.
        for (at in 1_200L..1_800L step 200) assertFalse(ping.tick(at, watch = true))
        meter.answered(ping.answered(1_900)!!, 1_900)
        assertTrue(meter.flush()!!.contains("stall=900ms over100=1"))
    }

    @Test
    fun aComputerWakingFromSleepIsNotAStall() {
        val ping = WindowMeter.Ping()
        assertTrue(ping.tick(1_000, watch = true))
        assertNull(ping.answered(3_600_000))
        assertTrue(ping.tick(3_600_200, watch = true))
        assertFalse(ping.tick(7_200_000, watch = true))
        assertNull(ping.answered(7_200_010))
    }

    @Test
    fun aSessionWritesOnlySoMany() {
        val meter = WindowMeter(maxLines = 2)
        var lines = 0
        repeat(5) { minute ->
            meter.frames(minute * 100_000L, 40)
            if (meter.line(minute * 100_000L + 60_000) != null) lines++
        }
        assertEquals(2, lines)
    }

    @Test
    fun garbageTimesAndRatesAreLeftOut() {
        val meter = WindowMeter()
        meter.rate(Double.NaN)
        meter.rate(-4.0)
        meter.frames(0, 40)
        meter.answered(-10, 700)
        meter.answered(Long.MAX_VALUE, 700)
        val line = meter.flush()!!
        assertTrue(line, line.startsWith("Screens at 60 Hz: unknown frames=40"))
        assertTrue(line, line.contains("over100=0"))
    }

    @Test
    fun aPageRepaintingFiveTimesASecondIsNotSlow() {
        val meter = WindowMeter()
        meter.page("downloads", 0)
        meter.frames(0, 40, gap = 200)
        assertTrue(meter.flush()!!.contains("slow=none moving"))
    }

    @Test
    fun anAnimationThatDropsFramesIsSlow() {
        val meter = WindowMeter()
        meter.page("home", 0)
        // 30 gaps of 16 ms, then 10 of 50 ms.
        val at = meter.frames(0, 31)
        meter.frames(at + 34, 10, gap = 50)
        assertTrue(meter.flush()!!.contains("slow=25%"))
    }

    @Test
    fun aStallAfterAQuietSpellCountsOnlyWhenAFrameFollows() {
        val meter = WindowMeter()
        meter.page("home", 0)
        meter.frames(0, 40)
        meter.answered(700, 60_000)
        meter.frame(60_010)
        assertTrue(meter.flush()!!.contains("stall=700ms over100=1"))
        meter.answered(800, 90_000)
        meter.frames(100_000, 40)
        assertTrue(meter.flush()!!.contains("over100=0"))
    }

    @Test
    fun theWrapperAlwaysDrawsWhatItWraps() {
        var inner = 0
        var drawn = 0
        val skiko = object : org.jetbrains.skiko.SkikoRenderDelegate {
            override fun onRender(canvas: org.jetbrains.skia.Canvas, width: Int, height: Int, nanoTime: Long) {
                inner++
            }
        }
        val wrapped = WindowMeter.Metered(skiko) {
            drawn++
            error("meter broke")
        }
        org.jetbrains.skia.Surface.makeRasterN32Premul(1, 1).use { surface ->
            repeat(2) { wrapped.onRender(surface.canvas, 1, 1, 0) }
        }
        assertEquals(2, inner)
        assertEquals(2, drawn)
    }
}
