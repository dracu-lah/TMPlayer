package com.tmplayer.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FrameStatsTest {
    private val b = 1000.0 / 60.0

    @Test fun percentilesAreNearestRank() {
        val s = (1..100).map { it.toDouble() }
        assertEquals(50.0, FrameStats.percentile(s, 50.0))
        assertEquals(90.0, FrameStats.percentile(s, 90.0))
        assertEquals(99.0, FrameStats.percentile(s, 99.0))
        assertEquals(1.0, FrameStats.percentile(s, 0.0))
        assertEquals(100.0, FrameStats.percentile(s, 250.0))
        assertEquals(0.0, FrameStats.percentile(emptyList(), 50.0))
    }

    @Test fun countsOverAndSlowFrames() {
        val r = FrameStats.summarize(listOf(8.0, 16.0, 20.0, 30.0, 100.0), b, 5000)
        assertEquals(5, r.frames)
        assertEquals(3, r.over)
        assertEquals(2, r.slow)
        assertEquals(40.0, r.jankPct)
        assertEquals(100.0, r.worst)
        assertEquals(5.0, r.framesPer5s)
    }

    @Test fun garbageInputIsDroppedNotThrown() {
        val r = FrameStats.summarize(listOf(Double.NaN, -3.0, Double.POSITIVE_INFINITY, 10.0), Double.NaN, -5)
        assertEquals(1, r.frames)
        assertEquals(0L, r.activeMs)
        assertEquals(0.0, r.framesPer5s)
        assertEquals(0, FrameStats.summarize(emptyList(), 0.0, 0).frames)
        assertEquals(0.0, FrameStats.summarize(emptyList(), -1.0, 10).jankPct)
    }

    @Test fun sillyRefreshRateCountsAs60() {
        assertEquals(b, FrameStats.budgetMs(Float.NaN))
        assertEquals(b, FrameStats.budgetMs(0f))
        assertEquals(b, FrameStats.budgetMs(-60f))
        assertEquals(1000.0 / 120.0, FrameStats.budgetMs(120f))
    }

    @Test fun jsonEscapesNamesAndKeepsNumbers() {
        val s = FrameStats.summarize(listOf(10.0), b, 1000)
        val j = FrameStats.toJson("po\"co\n", 60f, mapOf("a\\b" to s))
        assertTrue(j.startsWith("{\"device\":\"po\\\"co \""))
        assertTrue(j.contains("\"a\\\\b\":{\"frames\":1"))
        assertTrue(j.contains("\"framesPer5s\":5.0"))
    }

    @Test fun capKeepsTheLatestAndStillCountsEveryFrame() {
        val kept = ArrayDeque<Double>()
        for (i in 1..10) FrameStats.keep(kept, i.toDouble(), cap = 3)
        assertEquals(listOf(8.0, 9.0, 10.0), kept.toList())
        val r = FrameStats.summarize(kept, b, 5000, drawn = 10)
        assertTrue(r.capped)
        assertEquals(3, r.frames)
        assertEquals(10.0, r.framesPer5s)
        assertFalse(FrameStats.summarize(kept, b, 5000, drawn = 3).capped)
        assertFalse(FrameStats.summarize(kept, b, 5000, drawn = -7).capped)
        FrameStats.keep(kept, 1.0, cap = -1)
        assertTrue(kept.isEmpty())
    }

    @Test fun aSillyDeadlineDoesNotMakeEveryFrameLate() {
        assertEquals(30.0, FrameStats.allowedMs(30.0, 16.0))
        assertEquals(16.0, FrameStats.allowedMs(2.0, 16.0))
        assertEquals(32.0, FrameStats.allowedMs(0.0, 16.0))
        assertEquals(32.0, FrameStats.allowedMs(-5.0, 16.0))
        assertEquals(32.0, FrameStats.allowedMs(Double.NaN, 16.0))
    }

    @Test fun cpuIgnoresSillyClocks() {
        assertEquals(50.0, FrameStats.cpuPct(500, 1000))
        assertEquals(0.0, FrameStats.cpuPct(500, 0))
        assertEquals(0.0, FrameStats.cpuPct(-5, 1000))
        assertEquals(0.0, FrameStats.cpuPct(5, -1000))
    }

    @Test fun aPageOverAScreenGivesItsNameBack() {
        val seen = ArrayList<String>()
        assertEquals(0, PerfTag.push("off"))
        PerfTag.sink = { seen.add(it) }
        try {
            PerfTag.screen("browse.Home")
            val detail = PerfTag.push("detail")
            val series = PerfTag.push("series")
            PerfTag.screen("media")
            PerfTag.pop(detail)
            PerfTag.pop(series)
            PerfTag.pop(99)
            assertEquals(listOf("browse.Home", "detail", "series", "series", "series", "media", "media"), seen)
        } finally {
            PerfTag.sink = null
        }
    }
}
