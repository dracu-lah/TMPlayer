package com.tmplayer.desktop.os

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MiniGeometryTest {

    @Test
    fun `a quarter of a 1080p screen, bottom right, 16 to 9`() {
        val spot = MiniGeometry.place(Bounds(0, 0, 1920, 1040))
        assertEquals(480, spot.width)
        assertEquals(270, spot.height)
        assertEquals(1920 - 480 - MiniGeometry.MARGIN, spot.x)
        assertEquals(1040 - 270 - MiniGeometry.MARGIN, spot.y)
    }

    @Test
    fun `clamped on small and very large screens, and on a second monitor`() {
        assertEquals(MiniGeometry.MIN_WIDTH, MiniGeometry.place(Bounds(0, 0, 1280, 720)).width)
        assertEquals(MiniGeometry.MAX_WIDTH, MiniGeometry.place(Bounds(0, 0, 5120, 2880)).width)
        val right = MiniGeometry.place(Bounds(1920, 0, 2560, 1440))
        assertTrue(right.x > 1920 && right.x + right.width <= 1920 + 2560)
    }

    @Test
    fun `never wider than the screen`() {
        val tiny = MiniGeometry.place(Bounds(0, 0, 300, 200))
        assertTrue(tiny.width <= 300 - 2 * MiniGeometry.MARGIN)
    }

    private val screen = Bounds(0, 0, 1920, 1040)

    @Test
    fun `the window takes the video's shape, never too small for the controls`() {
        assertEquals(270 to 480, MiniGeometry.place(screen, 9f / 16f).let { it.width to it.height })
        assertEquals(480 to 360, MiniGeometry.place(screen, 4f / 3f).let { it.width to it.height })
        val wide = MiniGeometry.place(Bounds(0, 0, 1280, 720), 2.4f)
        assertEquals(MiniGeometry.MIN_SHORT, wide.height)
        assertEquals(2.4f, wide.width.toFloat() / wide.height, 0.01f)
        assertEquals(MiniGeometry.WIDE, MiniGeometry.shape(0, 1080))
        assertEquals(0.5f, MiniGeometry.shape(100, 4000))
    }

    @Test
    fun `it comes back where it was left, and to the corner when that screen is gone`() {
        val left = Bounds(40, 30, 500, 281)
        assertEquals(left, MiniGeometry.restore(left, listOf(screen), screen, MiniGeometry.WIDE))
        val second = Bounds(1920, 0, 1280, 720)
        val there = Bounds(2000, 40, 400, 225)
        assertEquals(there, MiniGeometry.restore(there, listOf(screen, second), screen, MiniGeometry.WIDE))
        assertEquals(MiniGeometry.place(screen), MiniGeometry.restore(there, listOf(screen), screen, MiniGeometry.WIDE))
        assertEquals(MiniGeometry.place(screen), MiniGeometry.restore(null, listOf(screen), screen, MiniGeometry.WIDE))
        assertEquals(MiniGeometry.place(screen), MiniGeometry.restore(left, emptyList(), screen, MiniGeometry.WIDE))
    }

    @Test
    fun `a new shape keeps the corner it sits in, and all of it on the screen`() {
        val corner = MiniGeometry.place(screen)
        val tall = MiniGeometry.restore(corner, listOf(screen), screen, 9f / 16f)
        assertEquals(corner.x + corner.width, tall.x + tall.width)
        assertEquals(corner.y + corner.height, tall.y + tall.height)
        val hanging = MiniGeometry.restore(Bounds(1600, 900, 480, 270), listOf(screen), screen, MiniGeometry.WIDE)
        assertEquals(1920 to 1040, hanging.x + hanging.width to hanging.y + hanging.height)
        val huge = MiniGeometry.restore(Bounds(0, 0, 90_000, 50_000), listOf(screen), screen, MiniGeometry.WIDE)
        assertTrue(huge.width <= screen.width && huge.height <= screen.height)
    }

    @Test
    fun `a resize keeps the shape, following the side that was pulled`() {
        val wide = MiniGeometry.WIDE
        assertEquals(640 to 360, MiniGeometry.reshaped(480 to 270, 640 to 270, wide))
        assertEquals(640 to 360, MiniGeometry.reshaped(480 to 270, 480 to 360, wide))
        assertEquals(320 to 180, MiniGeometry.reshaped(480 to 270, 100 to 270, wide))
    }
}
