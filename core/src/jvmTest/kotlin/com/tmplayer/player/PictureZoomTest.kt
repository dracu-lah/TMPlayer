package com.tmplayer.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureZoomTest {

    /** A 16:9 picture filling a 1920 by 1080 screen. */
    private val wide = PictureZoom.Frame(1920f, 1080f, 1920f, 1080f)

    /** The same picture on a phone held upright: a band across the middle of a tall screen. */
    private val upright = PictureZoom.Frame(1080f, 2340f, 1080f, 607.5f)

    @Test
    fun `a pinch around the centre grows the picture in place`() {
        val zoom = PictureZoom.NONE.pinch(1.5f, 960f, 540f, wide)
        assertEquals(1.5f, zoom.scale, 0.0001f)
        assertEquals(0f, zoom.panX, 0.0001f)
        assertEquals(0f, zoom.panY, 0.0001f)
        assertEquals(150, zoom.percent)
        assertTrue(zoom.zoomed)
    }

    @Test
    fun `the point under the fingers stays under them`() {
        // Pinched out around the top left quarter's centre.
        val zoom = PictureZoom.NONE.pinch(2f, 480f, 270f, wide)
        // The picture point at (480, 270) is (-480, -270) from the centre; at 2x it is drawn at
        // pan + 2 * (-480, -270), which has to be the focus again, (-480, -270) from the centre.
        assertEquals(480f, zoom.panX, 0.001f)
        assertEquals(270f, zoom.panY, 0.001f)
        val drawnX = zoom.panX + zoom.scale * -480f
        assertEquals(-480f, drawnX, 0.001f)
    }

    @Test
    fun `scale is held between 50 and 400 per cent`() {
        assertEquals(4f, PictureZoom.NONE.pinch(10f, 960f, 540f, wide).scale, 0.0001f)
        assertEquals(0.5f, PictureZoom.NONE.pinch(0.2f, 960f, 540f, wide).scale, 0.0001f)
        // Smaller than the fit is off the fit, but there is nothing to move or to keep volume strips for.
        assertFalse(PictureZoom.NONE.pinch(0.2f, 960f, 540f, wide).zoomed)
        assertTrue(PictureZoom.NONE.pinch(0.2f, 960f, 540f, wide).changed)
        assertEquals(50, PictureZoom.NONE.pinch(0.2f, 960f, 540f, wide).percent)
    }

    @Test
    fun `a pinch in goes below the fit step by step down to the floor, a pinch out comes back and goes on to the cap`() {
        var zoom = PictureZoom.NONE
        // The fake tracker: the fingers close by a tenth of the span per event, 40 events.
        repeat(40) { zoom = zoom.pinch(0.9f, 960f, 540f, wide) }
        assertEquals(PictureZoom.FLOOR, zoom.scale, 0.0001f)
        assertEquals(0f, zoom.panX, 0.0001f)
        repeat(40) { zoom = zoom.pinch(1.1f, 960f, 540f, wide) }
        assertEquals(PictureZoom.MAX, zoom.scale, 0.0001f)
        // One long pinch out from the floor to the cap and one back, single events.
        assertEquals(PictureZoom.MAX, PictureZoom(PictureZoom.FLOOR).pinch(100f, 0f, 0f, wide).scale, 0.0001f)
        assertEquals(PictureZoom.FLOOR, PictureZoom(PictureZoom.MAX).pinch(0.001f, 0f, 0f, wide).scale, 0.0001f)
    }

    @Test
    fun `lifting near the fit settles on it from either side and the floor stays`() {
        assertEquals(PictureZoom.NONE, PictureZoom(0.97f).settled(wide))
        assertEquals(PictureZoom.NONE, PictureZoom(1.03f).settled(wide))
        assertEquals(0.9f, PictureZoom(0.9f).settled(wide).scale, 0.0001f)
        assertEquals(0.5f, PictureZoom(0.2f).settled(wide).scale, 0.0001f)
    }

    @Test
    fun `smaller than the screen the picture stays centred, a pan has nowhere to go`() {
        val small = PictureZoom.NONE.pinch(0.6f, 100f, 100f, wide)
        assertEquals(0f, small.panX, 0.0001f)
        assertEquals(0f, small.panY, 0.0001f)
        assertEquals(small, small.panBy(300f, 300f, wide))
        // From enlarged and moved, pinching in past the fit pulls the move back to the centre.
        val moved = PictureZoom(2f).panBy(500f, 200f, wide).pinch(0.2f, 100f, 100f, wide)
        assertEquals(0.5f, moved.scale, 0.0001f)
        assertEquals(0f, moved.panX, 0.0001f)
        assertEquals(0f, moved.panY, 0.0001f)
    }

    @Test
    fun `keys and the wheel step in and out over the same range`() {
        var zoom = PictureZoom.NONE
        repeat(20) { zoom = zoom.stepped(-1f, 960f, 540f, wide) }
        assertEquals(PictureZoom.FLOOR, zoom.scale, 0.0001f)
        // Four steps double the picture: two steps in from the fit is half of it.
        assertEquals(0.5f, PictureZoom.NONE.stepped(-4f, 0f, 0f, wide).scale, 0.001f)
        assertEquals(PictureZoom.FLOOR, PictureZoom.NONE.stepped(-1000f, 0f, 0f, wide).scale, 0.001f)
        repeat(20) { zoom = zoom.stepped(1f, 960f, 540f, wide) }
        assertEquals(PictureZoom.MAX, zoom.scale, 0.0001f)
    }

    @Test
    fun `mpv zooms out with a negative power of two`() {
        assertEquals(-1.0, PictureZoom(0.5f).mpvZoom, 1e-6)
        assertEquals(-1.0, PictureZoom(0.1f).mpvZoom, 1e-6)
        assertEquals(0.0 to 0.0, PictureZoom(0.5f).mpvPan(wide))
    }

    @Test
    fun `the picture's edge never comes inside the screen's edge`() {
        val zoom = PictureZoom(2f).panBy(5000f, -5000f, wide)
        // At 2x the picture is 3840 by 2160: half the overflow is the reach.
        assertEquals(960f, zoom.panX, 0.001f)
        assertEquals(-540f, zoom.panY, 0.001f)
    }

    @Test
    fun `a side narrower than the screen stays centred`() {
        // Upright, 1.5x makes the band 1620 wide (overflowing) but only 911 tall (still inside).
        val zoom = PictureZoom.NONE.pinch(1.5f, 100f, 300f, upright).panBy(0f, 400f, upright)
        assertEquals(0f, zoom.panY, 0.0001f)
        assertTrue(zoom.panX > 0f)
        assertTrue(zoom.panX <= (1.5f * 1080f - 1080f) / 2f + 0.001f)
    }

    @Test
    fun `a drag at 100 per cent moves nothing`() {
        assertEquals(PictureZoom.NONE, PictureZoom.NONE.panBy(300f, 300f, wide))
    }

    @Test
    fun `just over 100 per cent settles on 100`() {
        assertEquals(PictureZoom.NONE, PictureZoom(1.04f, 10f, 5f).settled(wide))
        assertEquals(1.06f, PictureZoom(1.06f).settled(wide).scale, 0.0001f)
    }

    @Test
    fun `turning the phone keeps the scale and pulls the pan back inside`() {
        val zoom = PictureZoom(2f, 900f, 500f).clampedTo(wide)
        val turned = zoom.clampedTo(upright)
        assertEquals(2f, turned.scale, 0.0001f)
        // Upright the 2x picture is 2160 wide (reach 540) and 1215 tall (inside 2340: centred).
        assertEquals(540f, turned.panX, 0.001f)
        assertEquals(0f, turned.panY, 0.0001f)
    }

    @Test
    fun `nothing to measure is nothing to zoom`() {
        val empty = PictureZoom.Frame(0f, 1080f, 1920f, 1080f)
        assertEquals(PictureZoom.NONE, PictureZoom(2f, 100f, 100f).clampedTo(empty))
        assertEquals(PictureZoom.NONE, PictureZoom.NONE.pinch(2f, 0f, 0f, empty))
        val nan = PictureZoom.Frame(Float.NaN, 1080f, 1920f, 1080f)
        assertEquals(PictureZoom.NONE, PictureZoom(2f).clampedTo(nan))
        assertEquals(PictureZoom.NONE, PictureZoom.NONE.pinch(Float.NaN, 960f, 540f, wide))
        assertEquals(PictureZoom.NONE, PictureZoom.NONE.pinch(-1f, 960f, 540f, wide))
        assertEquals(PictureZoom.NONE, PictureZoom(Float.NaN, Float.NaN, Float.POSITIVE_INFINITY).clampedTo(wide))
    }

    @Test
    fun `steps double the picture in four and settle on the way back`() {
        var zoom = PictureZoom.NONE
        repeat(4) { zoom = zoom.stepped(1f, 960f, 540f, wide) }
        assertEquals(2f, zoom.scale, 0.001f)
        repeat(4) { zoom = zoom.stepped(-1f, 960f, 540f, wide) }
        assertEquals(PictureZoom.NONE, zoom)
        // A wheel that reports a wild turn moves eight steps at most.
        assertEquals(4f, PictureZoom.NONE.stepped(1000f, 960f, 540f, wide).scale, 0.001f)
    }

    @Test
    fun `mpv gets a power of two and pans in the enlarged picture's size`() {
        assertEquals(0.0, PictureZoom.NONE.mpvZoom, 1e-9)
        assertEquals(1.0, PictureZoom(2f).mpvZoom, 1e-6)
        assertEquals(2.0, PictureZoom(4f).mpvZoom, 1e-6)
        val (x, y) = PictureZoom(2f, 960f, -540f).mpvPan(wide)
        // 960 px of a 3840 px wide picture is a quarter.
        assertEquals(0.25, x, 1e-6)
        assertEquals(-0.25, y, 1e-6)
        assertEquals(0.0 to 0.0, PictureZoom.NONE.mpvPan(wide))
    }

    // The reverse zoom (2026-12-06): on 1.29.x the floor was 100 per cent, so a pinch in on a picture
    // at its fit changed nothing and said nothing. Every shape the picture can be drawn in has to
    // go below the fit and come back.
    @Test
    fun `a pinch in from the fit shrinks the picture in every shape and a pinch out brings it back`() {
        val shapes = mapOf(
            "16:9 in a portrait phone" to upright,
            "16:9 filling a landscape screen" to wide,
            "21:9 in a landscape 16:9 screen" to PictureZoom.Frame(1920f, 1080f, 1920f, 822.9f),
            "4:3 pillarboxed" to PictureZoom.Frame(1920f, 1080f, 1440f, 1080f),
            "filled and cropped, larger than the view" to PictureZoom.Frame(1080f, 2340f, 4160f, 2340f),
        )
        for ((name, frame) in shapes) {
            val down = PictureZoom.NONE.pinch(0.8f, 540f, 1170f, frame)
            assertEquals("$name: 80 per cent", 0.8f, down.scale, 0.0001f)
            assertTrue("$name: off the fit, so the chip shows and Reset zoom has work", down.changed && !down.zoomed)
            assertEquals("$name: the floor", PictureZoom.FLOOR, PictureZoom.NONE.pinch(0.01f, 540f, 1170f, frame).scale, 0.0001f)
            // A pinch at the cap and back to the floor in two events, and out again.
            val cap = PictureZoom.NONE.pinch(20f, 540f, 1170f, frame)
            assertEquals("$name: the cap", PictureZoom.MAX, cap.scale, 0.0001f)
            assertEquals("$name: back to the floor", PictureZoom.FLOOR, cap.pinch(0.01f, 540f, 1170f, frame).scale, 0.0001f)
            assertEquals("$name: and the lift keeps it", PictureZoom.FLOOR, down.pinch(0.01f, 540f, 1170f, frame).settled(frame).scale, 0.0001f)
            // A pinch in that ends near the fit settles on it, from the under side too.
            assertEquals("$name: 97 per cent settles", PictureZoom.NONE, PictureZoom.NONE.pinch(0.97f, 540f, 1170f, frame).settled(frame))
            // One out and one in bring the same picture back.
            assertEquals(1f, down.pinch(1.25f, 540f, 1170f, frame).scale, 0.0001f)
        }
    }

    @Test
    fun `a pinch in from 400 per cent comes back through the fit with the picture centred below it`() {
        val shrunk = PictureZoom(4f, 900f, 300f).clampedTo(upright).pinch(0.1f, 100f, 100f, upright).settled(upright)
        assertEquals(0.5f, shrunk.scale, 0.0001f)
        assertEquals(0f, shrunk.panX, 0.0001f)
        assertEquals(0f, shrunk.panY, 0.0001f)
    }
}
