package com.tmplayer.player

import org.junit.Assert.assertEquals
import org.junit.Test

class SeriesShapeTest {

    @Test
    fun `a fresh memory opens on original`() {
        assertEquals(VideoScale.Fit, SeriesShape().opening("Some Show"))
        assertEquals(VideoScale.Fit, SeriesShape().opening(null))
    }

    @Test
    fun `a picked shape holds for every episode of the same series`() {
        val memory = SeriesShape()
        memory.picked("Some Show", VideoScale.Crop)
        assertEquals(VideoScale.Crop, memory.opening("Some Show"))
        assertEquals(VideoScale.Crop, memory.opening("  some SHOW "))
        memory.picked("Some Show", VideoScale.Ratio4x3)
        assertEquals(VideoScale.Ratio4x3, memory.opening("Some Show"))
    }

    @Test
    fun `opening another series resets to original and does not bring the old shape back`() {
        val memory = SeriesShape()
        memory.picked("Some Show", VideoScale.Stretch)
        assertEquals(VideoScale.Fit, memory.opening("Other Show"))
        assertEquals(VideoScale.Fit, memory.opening("Some Show"))
    }

    @Test
    fun `picking original clears the hold`() {
        val memory = SeriesShape()
        memory.picked("Some Show", VideoScale.Crop)
        memory.picked("Some Show", VideoScale.Fit)
        assertEquals(VideoScale.Fit, memory.opening("Some Show"))
    }

    @Test
    fun `a video without a series name never holds a shape`() {
        val memory = SeriesShape()
        memory.picked(null, VideoScale.Crop)
        memory.picked("   ", VideoScale.Crop)
        assertEquals(VideoScale.Fit, memory.opening(null))
        assertEquals(VideoScale.Fit, memory.opening(""))
    }

    @Test
    fun `leaving drops the hold`() {
        val memory = SeriesShape()
        memory.picked("Some Show", VideoScale.Crop)
        memory.leave()
        assertEquals(VideoScale.Fit, memory.opening("Some Show"))
    }
}
