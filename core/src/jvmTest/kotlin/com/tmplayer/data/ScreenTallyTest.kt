package com.tmplayer.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScreenTallyTest {
    private val b = 10.0

    @Test fun hitchIsTimeOverBudgetPerSecondOfMotion() {
        val t = ScreenTally()
        t.frame(10.0, 0.0, b)
        t.frame(10.0, 10.0, b)
        t.frame(50.0, 20.0, b)
        // The late frame pushed this one back: still the same motion.
        t.frame(10.0, 70.0, b)
        val e = t.extras()
        assertEquals(80L, e.motionMs)
        assertEquals(500.0, e.hitchMsPerS)
        assertEquals(4L, e.missed)
        assertEquals(50.0, e.longestGapMs)
        assertEquals(0, e.frozen)
    }

    @Test fun aFrameDrawnAheadIsLateOnlyPastItsDeadline() {
        val t = ScreenTally()
        for (i in 0..99) t.frame(28.0, i * 16.7, 16.7, 33.4)
        assertEquals(0.0, t.extras().hitchMsPerS)
        assertEquals(0L, t.extras().missed)
        assertEquals(0.0, t.jankPct)
        t.frame(53.4, 1670.0, 16.7, 33.4)
        assertEquals(1L, t.over)
        assertEquals(2L, t.extras().missed)
        // A deadline that makes no sense falls back to the budget.
        val odd = ScreenTally()
        odd.frame(20.0, 0.0, b, Double.NaN)
        odd.frame(20.0, 10.0, b, -5.0)
        assertEquals(2L, odd.over)
    }

    @Test fun anIdleGapOrALeftScreenIsNotMotion() {
        val t = ScreenTally()
        t.frame(10.0, 0.0, b)
        t.frame(10.0, 5000.0, b)
        t.left()
        t.frame(800.0, 5010.0, b)
        val e = t.extras()
        assertEquals(820L, e.motionMs)
        assertEquals(0.0, e.longestGapMs)
        assertEquals(1, e.frozen)
    }

    @Test fun eachFrameIsJudgedByItsOwnBudget() {
        val t = ScreenTally()
        t.frame(14.0, 0.0, 16.0)
        t.frame(14.0, 16.0, 8.0)
        assertEquals(1L, t.over)
        assertEquals(1L, t.slow)
        assertEquals(50.0, t.jankPct)
        assertEquals(6.0 * 1000.0 / t.extras().motionMs, t.extras().hitchMsPerS)
    }

    @Test fun windowsDrawingTogetherShareAVsync() {
        val one = ScreenTally()
        val two = ScreenTally()
        for (i in 0..9) {
            one.frame(30.0, i * 30.0, b)
            two.frame(30.0, i * 30.0, b)
            two.frame(5.0, i * 30.0, b)
        }
        // A callback that arrives late, for a vsync already counted.
        two.frame(30.0, 210.0, b)
        assertEquals(one.extras(), two.extras())
        assertEquals(300L, two.extras().motionMs)
    }

    @Test fun openingAndSeeksAreNotRebuffers() {
        val p = PlayerWaits()
        assertFalse(p.buffering(0))
        p.picture()
        assertTrue(p.buffering(100))
        assertFalse(p.buffering(150))
        assertEquals(300L, p.resumed(400))
        p.seek()
        assertFalse(p.buffering(500))
        assertEquals(0L, p.resumed(600))
        assertTrue(p.buffering(700))
        assertEquals(0L, p.resumed(-5))
        p.newItem()
        assertFalse(p.buffering(800))
    }

    @Test fun slowStagesAverageAndNameTheLargest() {
        val t = ScreenTally()
        assertNull(t.extras().worstStage)
        t.stage(FrameStage.Layout, 20.0)
        t.stage(FrameStage.Layout, 10.0)
        t.stage(FrameStage.Draw, 4.0)
        t.overrun(6.0)
        t.overrun(0.0)
        t.overrun(2.0)
        t.opened(30.0)
        t.opened(10.0)
        t.opened(20.0)
        val e = t.extras()
        assertEquals(FrameStage.Layout, e.worstStage)
        assertEquals(15.0, e.slowStagesMs[FrameStage.Layout])
        assertEquals(4.0, e.overrunMs)
        assertEquals(20.0, e.openMs)
        assertEquals(0.0, e.readyMs)
    }

    @Test fun garbageIsLeftOut() {
        val t = ScreenTally()
        for (x in listOf(Double.NaN, -1.0, Double.POSITIVE_INFINITY)) {
            t.frame(x, 0.0, b)
            t.frame(10.0, 0.0, x)
            t.stage(FrameStage.Gpu, x)
            t.overrun(x)
            t.opened(x)
            t.ready(x)
        }
        t.frame(10.0, 0.0, 0.0)
        assertEquals(ScreenExtras(), t.extras())
        t.frame(10.0, Double.NaN, b)
        t.frame(10.0, -50.0, b)
        t.frame(10.0, -90.0, b)
        assertTrue(t.extras().motionMs == 30L)
    }

    @Test fun jsonCarriesTheExtrasAndTheHeader() {
        val extras = ScreenExtras(hitchMsPerS = 12.5, slowStagesMs = mapOf(FrameStage.Layout to 9.0), openMs = 40.0)
        val s = FrameStats.summarize(listOf(10.0), 16.0, 1000).copy(extras = extras)
        val j = FrameStats.toJson("d", 60f, mapOf("home" to s), mapOf("build" to "pre\"view"))
        assertTrue(j.startsWith("{\"device\":\"d\""))
        assertTrue(j.contains("\"about\":{\"build\":\"pre\\\"view\"}"))
        assertTrue(j.contains("\"hitchMsPerS\":12.5"))
        assertTrue(j.contains("\"layoutMs\":9.0"))
        assertTrue(j.contains("\"gpuMs\":0.0"))
        assertTrue(j.contains("\"worstStage\":\"layout\""))
        assertTrue(j.contains("\"openMs\":40.0"))
    }
}
