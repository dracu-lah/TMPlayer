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
}
