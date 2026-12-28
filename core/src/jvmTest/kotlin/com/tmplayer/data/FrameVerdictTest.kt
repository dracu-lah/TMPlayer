package com.tmplayer.data

import com.tmplayer.data.FrameVerdict.Figures
import com.tmplayer.data.FrameVerdict.Meter
import com.tmplayer.data.FrameVerdict.Phase
import com.tmplayer.data.FrameVerdict.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameVerdictTest {

    /** One window of a phone: [latePercent] of its frames late. Returns how often a store was asked for. */
    private fun Meter.window(latePercent: Double, screen: String = "home", ms: Double = 16.0, frames: Int = FrameVerdict.PHONE_WINDOW): Int {
        val late = Math.round(frames * latePercent / 100).toInt()
        var stores = 0
        repeat(frames) { if (frame(screen, ms, it < late, 100, Phase.Counting)) stores++ }
        return stores
    }

    /** [percents] as windows, two to a start, each start reading what the last one stored. */
    private fun phone(vararg percents: Double): Figures {
        var stored = FrameVerdict.encode(Figures().measuring("1.30.0", fast = false))
        percents.toList().chunked(2).forEachIndexed { start, windows ->
            val meter = Meter(television = false, start = start + 1L, figures = FrameVerdict.decode(stored))
            windows.forEach { meter.window(it) }
            stored = FrameVerdict.encode(meter.figures)
        }
        return FrameVerdict.decode(stored)
    }

    @Test
    fun `the POCO that was smooth is never slow`() {
        assertEquals(Verdict.Fine, phone(2.0, 6.5, 11.4, 4.0).verdict)
    }

    @Test
    fun `the POCO people complained about is slow`() {
        assertEquals(Verdict.Slow, phone(19.0, 14.0, 10.0, 16.0).verdict)
    }

    @Test
    fun `one bad window is not slow`() {
        assertEquals(Verdict.Fine, phone(40.0, 3.0, 3.0, 3.0).verdict)
    }

    @Test
    fun `three slow windows of one start wait for a second start`() {
        val first = Meter(false, 1L, Figures())
        repeat(4) { first.window(30.0) }
        assertEquals(Verdict.Measuring, first.figures.verdict)
        val second = Meter(false, 2L, first.figures)
        second.window(30.0)
        assertEquals(Verdict.Slow, second.figures.verdict)
    }

    @Test
    fun `slow, then fast, then slow is one change`() {
        val verdicts = mutableListOf<Verdict>()
        var figures = Figures()
        listOf(20.0, 20.0, 20.0, 1.0, 1.0, 1.0, 1.0, 20.0, 20.0, 20.0).forEachIndexed { at, percent ->
            val meter = Meter(false, at.toLong(), figures)
            meter.window(percent)
            figures = meter.figures
            verdicts += figures.verdict
        }
        assertEquals(listOf(Verdict.Measuring, Verdict.Slow), verdicts.distinct())
        assertEquals(1, verdicts.zipWithNext().count { (a, b) -> a != b })
    }

    @Test
    fun `slow is kept across a new version and Fast mode, fine is measured again`() {
        val slow = phone(19.0, 19.0, 19.0, 19.0)
        assertEquals(Verdict.Slow, slow.measuring("1.31.0", fast = true).verdict)
        assertTrue(slow.measuring("1.31.0", fast = true).screens.isEmpty())
        val fine = phone(1.0, 1.0, 1.0, 1.0)
        assertEquals(Verdict.Fine, fine.measuring("1.30.0", fast = false).verdict)
        assertEquals(Verdict.Measuring, fine.measuring("1.31.0", fast = false).verdict)
    }

    @Test
    fun `figures measured with Fast mode on give no verdict`() {
        var figures = Figures().measuring("1.30.0", fast = true)
        for (start in 1L..4L) figures = Meter(false, start, figures).also { it.window(50.0) }.figures
        assertEquals(Verdict.Measuring, figures.verdict)
        assertEquals("home", figures.screens.single().name)
    }

    @Test
    fun `with Fast mode on the watch has had enough after four windows`() {
        val meter = Meter(false, 1L, Figures().measuring("1.30.0", fast = true))
        repeat(FrameVerdict.LAST_WINDOWS - 1) { meter.window(50.0) }
        assertFalse(meter.figures.done)
        meter.window(50.0)
        assertTrue(meter.figures.done)
        assertEquals(Verdict.Measuring, meter.figures.verdict)
    }

    @Test
    fun `a television is judged by its 90th percentile, not by late frames`() {
        fun tv(ms: Double): Verdict {
            var figures = Figures()
            for (start in 1L..4L) {
                figures = Meter(true, start, figures).also { it.window(95.0, ms = ms, frames = FrameVerdict.TV_WINDOW) }.figures
            }
            return figures.verdict
        }
        assertEquals(Verdict.Fine, tv(48.0))
        assertEquals(Verdict.Slow, tv(73.0))
    }

    @Test
    fun `frames at rest, out of turn or nonsense do not count`() {
        val meter = Meter(false, 1L, Figures())
        repeat(1_000) {
            assertFalse(meter.frame("home", 40.0, true, FrameVerdict.INPUT_MS + 1, Phase.Counting))
            assertFalse(meter.frame("home", 40.0, true, -5, Phase.Counting))
            assertFalse(meter.frame("home", Double.NaN, true, 0, Phase.Counting))
            assertFalse(meter.frame("home", -1.0, true, 0, Phase.Counting))
            Phase.entries.filter { it != Phase.Counting }.forEach { phase ->
                assertFalse(meter.frame("home", 40.0, true, 0, phase))
            }
        }
        assertTrue(meter.figures.screens.isEmpty())
    }

    @Test
    fun `a window asks to be stored once, and screens stay at eight`() {
        val meter = Meter(false, 1L, Figures())
        assertEquals(2, meter.window(5.0, frames = FrameVerdict.PHONE_WINDOW * 2))
        repeat(20) { meter.window(5.0, screen = "s$it") }
        assertEquals(FrameVerdict.SCREENS, meter.figures.screens.size)
    }

    @Test
    fun `what is stored reads back, and a damaged line reads as nothing`() {
        val figures = phone(19.0, 3.0)
        assertEquals(figures, FrameVerdict.decode(FrameVerdict.encode(figures)))
        listOf(null, "", "2;1.30.0;0;Slow;;", "1;v;0;Slow", "x".repeat(10_000)).forEach {
            assertEquals(Figures(), FrameVerdict.decode(it))
        }
        val bad = FrameVerdict.decode("1;v;0;Nope;9@1,1@x,1@7;a:0:0:1:1,b:5:9:1:1,c:5:1:-2:1,d:5:1:2:3,d:5:1:2:3")
        assertEquals(Verdict.Measuring, bad.verdict)
        assertEquals(listOf(FrameVerdict.Window(true, 7)), bad.windows)
        assertEquals(listOf("d"), bad.screens.map { it.name })
    }
}
