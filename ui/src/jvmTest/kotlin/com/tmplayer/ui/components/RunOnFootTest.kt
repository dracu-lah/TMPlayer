package com.tmplayer.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RunOnFootTest {

    @Test
    fun `the picture thins steadily to nothing at its own end`() {
        val stops = runOnFoot(1200f, 200f, 400f)
        assertEquals(0f, stops.first().first, 0f)
        assertEquals(1f, stops.last().first, 0f)
        assertEquals(1f, stops.first().second, 0.001f)
        assertEquals(0f, stops.last().second, 0.001f)
        stops.zipWithNext { a, b -> assertTrue("$a $b", b.second <= a.second + 0.001f) }
    }

    @Test
    fun `no run-on longer than the picture breaks it`() {
        for ((height, runOn) in listOf(0f to 0f, 100f to 100f, 50f to 200f, 1200f to 0f)) {
            runOnFoot(height, runOn, 5000f).forEach { (at, kept) -> assertTrue("$height $runOn $at $kept", kept in 0f..1f && at in 0f..1f) }
        }
    }
}
