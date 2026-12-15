package com.tmplayer.data

import com.tmplayer.player.TouchPrefs
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

class ChoiceScaleTest {

    @Test
    fun `every stored choice round trips through its slider position`() {
        for (choices in listOf(TouchPrefs.DOUBLE_TAP_CHOICES_MS, TouchPrefs.TIMEOUT_CHOICES_MS, TouchPrefs.HOLD_CHOICES, ResumeRewind.CHOICES_MS)) {
            for (value in choices) {
                val at = ChoiceScale.positionOf(choices, value)
                assertEquals(value, ChoiceScale.valueAt(choices, at.toFloat()))
            }
        }
        UiScale.entries.forEach { assertEquals(it, ChoiceScale.valueAt(UiScale.entries, it.ordinal.toFloat())) }
    }

    @Test
    fun `a drag between two stops snaps to the nearer one and stays inside the list`() {
        val c = TouchPrefs.DOUBLE_TAP_CHOICES_MS
        assertEquals(10_000L, ChoiceScale.valueAt(c, 1.4f))
        assertEquals(15_000L, ChoiceScale.valueAt(c, 1.6f))
        assertEquals(5_000L, ChoiceScale.valueAt(c, -3f))
        assertEquals(30_000L, ChoiceScale.valueAt(c, 99f))
    }

    @Test
    fun `garbage positions and empty lists give a first stop or nothing`() {
        assertEquals(0, ChoiceScale.snap(Float.NaN, 4))
        assertEquals(0, ChoiceScale.snap(1f, 0))
        assertNull(ChoiceScale.valueAt(emptyList<Long>(), 1f))
        assertEquals(0, ChoiceScale.positionOf(TouchPrefs.HOLD_CHOICES, 7f))
    }

    @Test
    fun `a Material slider over n choices has n minus 2 in-between stops`() {
        assertEquals(2, ChoiceScale.stops(4))
        assertEquals(0, ChoiceScale.stops(2))
        assertEquals(0, ChoiceScale.stops(0))
    }

    @Test
    fun `a value outside the list is added where the order puts it`() {
        val c = ChoiceScale.including(TouchPrefs.DOUBLE_TAP_CHOICES_MS, 20_000L, compareBy { it })
        assertEquals(listOf(5_000L, 10_000L, 15_000L, 20_000L, 30_000L), c)
        assertEquals(TouchPrefs.TIMEOUT_CHOICES_MS, ChoiceScale.including(TouchPrefs.TIMEOUT_CHOICES_MS, 0L))
    }

    @Test
    fun `the timeout keeps Never last, as the stepper had it`() {
        val c = TouchPrefs.TIMEOUT_CHOICES_MS
        assertEquals(0L, ChoiceScale.valueAt(c, (c.size - 1).toFloat()))
    }

    @Test
    fun `the size ladder runs Any size to No limit and each thumb keeps its old choices`() {
        val l = SizeLadder.of(SizeFilter.DEFAULT_MIN, SizeFilter.CEILING)
        assertEquals(SizeFilter.FLOOR, l.stops.first())
        assertEquals(SizeFilter.CEILING, l.stops.last())
        assertEquals(l.stops, l.stops.sorted())
        assertEquals(SizeFilter.MIN_CHOICES, l.minStops.map { l.stops[it] })
        assertEquals(SizeFilter.MAX_CHOICES.sorted(), l.maxStops.map { l.stops[it] })
    }

    @Test
    fun `thumbs snap only to their own choices`() {
        val l = SizeLadder.of(SizeFilter.DEFAULT_MIN, SizeFilter.CEILING)
        // Dragging the smallest thumb far right stops at 1 GB, the largest it may take.
        assertEquals(SizeFilter.GB, l.stops[l.snapMin(99f)])
        assertEquals(SizeFilter.FLOOR, l.stops[l.snapMin(-5f)])
        // The largest thumb never goes below 1 GB.
        assertEquals(SizeFilter.GB, l.stops[l.snapMax(0f)])
        assertEquals(SizeFilter.CEILING, l.stops[l.snapMax(99f)])
        assertEquals(l.minStops.first(), l.snapMin(Float.NaN))
    }

    @Test
    fun `stored limits find their positions and the defaults are 50 MB and No limit`() {
        val l = SizeLadder.of(SizeFilter.DEFAULT_MIN, SizeFilter.CEILING)
        assertEquals(SizeFilter.CLIP_MIN, l.stops[l.minPosition(SizeFilter.DEFAULT_MIN)])
        assertEquals(SizeFilter.CEILING, l.stops[l.maxPosition(SizeFilter.CEILING)])
        // The old implicit 400 MB reads as the default, never as a stop of its own.
        assertEquals(SizeFilter.CLIP_MIN, l.stops[l.minPosition(SizeFilter.OLD_DEFAULT_MIN)])
    }

    @Test
    fun `a custom floor set before stays on the ladder as a stop`() {
        val custom = 300 * SizeFilter.MB
        val l = SizeLadder.of(custom, SizeFilter.CEILING)
        assertTrue(custom in l.stops)
        assertEquals(custom, l.stops[l.minPosition(custom)])
        assertTrue(l.minStops.map { l.stops[it] }.contains(custom))
    }

    @Test
    fun `smallest at 1 GB with largest at 1 GB is refused by the existing check`() {
        assertTrue(!SizeFilter.checkMin(SizeFilter.GB, SizeFilter.GB).accepted)
        assertTrue(SizeFilter.checkMin(500 * SizeFilter.MB, SizeFilter.GB).accepted)
    }
}
