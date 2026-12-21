package com.tmplayer.data

import kotlin.test.Test
import kotlin.test.assertEquals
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
}
