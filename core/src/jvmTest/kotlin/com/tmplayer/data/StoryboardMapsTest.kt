package com.tmplayer.data

import com.tmplayer.player.LineSpeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoryboardMapsTest {

    @Test
    fun `a webvtt map gives each cue its box`() {
        val text = """
            WEBVTT

            00:00:00.000 --> 00:00:05.000
            sprite.jpg#xywh=0,0,160,90

            00:00:05.000 --> 00:00:10.000
            sprite.jpg#xywh=160,0,160,90
        """.trimIndent()
        val map = StoryboardMaps.parse(text, 160, 90, 1600, 900, 10_000)
        assertEquals(2, map.tiles.size)
        assertEquals(StoryboardTile(5_000, 160, 0, 160, 90), map.tileAt(7_000))
        assertEquals(0, map.tileAt(0)?.x)
    }

    @Test
    fun `lines of numbers are a moment in seconds and a corner`() {
        val text = "0 0 0\n2.5 160 0\n5 320 0\n"
        val map = StoryboardMaps.parse(text, 160, 90, 480, 90, 7_500)
        assertEquals(listOf(0L, 2_500L, 5_000L), map.tiles.map { it.atMs })
        assertEquals(320, map.tileAt(6_000)?.x)
        assertEquals(90, map.tileAt(6_000)?.height)
    }

    @Test
    fun `a line of numbers with a word on it or too few numbers is skipped`() {
        val text = "0 0 0\n2.5 160 nope\n2.5 160\n2.5 160 0\n5 320 0\n"
        val map = StoryboardMaps.parse(text, 160, 90, 480, 90, 7_500)
        assertEquals(listOf(0L, 2_500L, 5_000L), map.tiles.map { it.atMs })
    }

    @Test
    fun `moments far past the length are read as milliseconds`() {
        val text = "0,0,0\n10000,160,0\n20000,320,0"
        val map = StoryboardMaps.parse(text, 160, 90, 480, 90, 30_000)
        assertEquals(10_000L, map.tiles[1].atMs)
    }

    @Test
    fun `with nothing readable the picture is a grid over the length`() {
        val map = StoryboardMaps.parse("", 100, 50, 300, 100, 60_000)
        // Three across, two down, ten seconds each.
        assertEquals(6, map.tiles.size)
        assertEquals(StoryboardTile(30_000, 0, 50, 100, 50), map.tiles[3])
        assertEquals(StoryboardTile(50_000, 200, 50, 100, 50), map.tileAt(59_000))
    }

    @Test
    fun `a header with a count and a step shapes the grid`() {
        val map = StoryboardMaps.parse("frame_count=4\nframe_duration=2.5", 100, 50, 300, 100, 60_000)
        assertEquals(4, map.tiles.size)
        assertEquals(7_500L, map.tiles[3].atMs)
        assertEquals(0, map.tiles[3].x)
        assertEquals(50, map.tiles[3].y)
    }

    @Test
    fun `tiles that do not fit give no map`() {
        assertTrue(StoryboardMaps.parse("", 100, 50, 50, 50, 60_000).isEmpty)
        assertNull(StoryboardMap(emptyList()).tileAt(5))
    }

    @Test
    fun `a jpeg's size is read from its frame header`() {
        val image = java.awt.image.BufferedImage(321, 123, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val out = java.io.ByteArrayOutputStream()
        javax.imageio.ImageIO.write(image, "jpg", out)
        assertEquals(321 to 123, JpegSize.read(out.toByteArray()))
        assertNull(JpegSize.read(byteArrayOf(1, 2, 3, 4)))
    }

    @Test
    fun `the line speed is remembered for ten minutes`() {
        LineSpeed.forget()
        LineSpeed.note(200_000, nowMs = 1_000)
        assertEquals(200_000L, LineSpeed.recent(nowMs = 2_000))
        assertNull(LineSpeed.recent(nowMs = 1_000 + LineSpeed.FRESH_MS + 1))
        // Noise is not a speed.
        LineSpeed.note(10, nowMs = 3_000)
        assertEquals(200_000L, LineSpeed.recent(nowMs = 3_000))
        LineSpeed.forget()
    }

    // ---- garbage sprites (TP1) ---------------------------------------------------------------

    private val vtt = (0 until 4).joinToString("\n\n", prefix = "WEBVTT\n\n") { i ->
        "00:00:%02d.000 --> 00:00:%02d.000\nsprite.jpg#xywh=%d,%d,160,90".format(i * 10, i * 10 + 10, (i % 2) * 160, (i / 2) * 90)
    }

    @Test
    fun `a sprite of no size keeps no tile`() {
        val map = StoryboardMaps.parse(vtt, 160, 90, 320, 180, 40_000)
        assertEquals(4, map.tiles.size)
        assertTrue(map.fit(0, 0).isEmpty)
        assertTrue(map.fit(0, 180).isEmpty)
        assertTrue(map.fit(-1, -1).isEmpty)
        // The grid fallback over a sprite of no size has nothing to cut either.
        assertTrue(StoryboardMaps.parse("", 160, 90, 0, 0, 40_000).isEmpty)
        assertTrue(StoryboardMaps.parse("", 0, 0, 320, 180, 40_000).fit(320, 180).isEmpty)
    }

    @Test
    fun `a map from the wrong grid keeps only the tiles inside the sprite`() {
        val map = StoryboardMaps.parse(vtt, 160, 90, 320, 180, 40_000)
        // A sprite half as tall as the map says: the second row is outside it.
        val fitted = map.fit(320, 90)
        assertEquals(listOf(0L, 10_000L), fitted.tiles.map { it.atMs })
        assertTrue(map.fit(320, 180) === map)
        // Tiles of no size, below zero, or overflowing an Int past the edge are dropped.
        val odd = StoryboardMap(
            listOf(
                StoryboardTile(0, 0, 0, 0, 90), StoryboardTile(1, -10, 0, 160, 90),
                StoryboardTile(2, Int.MAX_VALUE, 0, 160, 90), StoryboardTile(-5, 0, 0, 160, 90), StoryboardTile(3, 0, 0, 160, 90),
            ),
        ).fit(320, 180)
        assertEquals(listOf(3L), odd.tiles.map { it.atMs })
    }

    @Test
    fun `a sprite file cut short gives no size, so no tile`() {
        val head = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 16)
        assertNull(JpegSize.read(head))
        assertNull(JpegSize.read(ByteArray(0)))
        assertNull(JpegSize.read(byteArrayOf(0xFF.toByte(), 0xD8.toByte())))
        val map = StoryboardMaps.parse(vtt, 160, 90, 320, 180, 40_000)
        val size = JpegSize.read(head) ?: (0 to 0)
        assertTrue(map.fit(size.first, size.second).isEmpty)
    }

    @Test
    fun `a tile covers up to the next one, the last for one step, and before the first is only the nearest`() {
        val map = StoryboardMaps.parse(vtt, 160, 90, 320, 180, 40_000)
        assertTrue(map.covers(0))
        assertTrue(map.covers(9_999))
        assertTrue(map.covers(39_999))
        assertTrue(!map.covers(40_000))
        assertTrue(!map.covers(3_600_000))
        assertEquals(30_000L, map.tileAt(3_600_000)?.atMs)
        val late = StoryboardMap(listOf(StoryboardTile(5_000, 0, 0, 160, 90), StoryboardTile(10_000, 160, 0, 160, 90)))
        assertTrue(!late.covers(0))
        assertEquals(5_000L, late.tileAt(0)?.atMs)
        assertTrue(!StoryboardMap(emptyList()).covers(0))
        assertTrue(StoryboardMap(listOf(StoryboardTile(0, 0, 0, 1, 1))).covers(9_999))
    }
}
