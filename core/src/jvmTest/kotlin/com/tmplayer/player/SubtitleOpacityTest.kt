package com.tmplayer.player

import com.tmplayer.data.SettingsStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** T15: the size and height as free figures, the box and edge opacity sliders, and the picture zoom memory. */
class SubtitleOpacityTest {

    private val dir = Files.createTempDirectory("tm-subopacity").toFile()
    private val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))

    @Test
    fun `a look stored before the sliders keeps its box step and a full edge`() {
        val old = SubtitleStyle.from("Medium", null, "Light", "Bottom", "White", "Outline", "Default", false)
        assertEquals(-1, old.boxPercent)
        assertEquals(35, old.boxOpacity)
        assertEquals(100, old.edgeOpacity)
        assertTrue(old.box)
        // The oldest store had only "box on": it read as Dark (80).
        assertEquals(80, SubtitleStyle.from("Medium", true, null, "Bottom", null, null, null, null).boxOpacity)
        assertEquals(0, SubtitleStyle.from("Medium", false, null, "Bottom", null, null, null, null).boxOpacity)
        assertTrue(SubtitleStyle().isDefault)
    }

    @Test
    fun `a figure between two steps is kept and the nearest step is named`() {
        val style = SubtitleStyle().withBoxOpacity(47)
        assertEquals(47, style.boxPercent)
        assertEquals(47, style.boxOpacity)
        assertEquals(SubtitleBox.Light, style.boxLevel)
        assertEquals(SubtitleBox.blackAt(47), style.boxArgb)
        // A figure that is a step is that step, so one look has one form.
        assertEquals(SubtitleStyle(boxLevel = SubtitleBox.Dark), SubtitleStyle().withBoxOpacity(80))
        assertEquals(SubtitleStyle(), SubtitleStyle().withBoxOpacity(0))
        assertEquals(100, SubtitleStyle().withBoxOpacity(999).boxOpacity)
        assertEquals(0, SubtitleStyle().withBoxOpacity(-5).boxOpacity)
        assertFalse(SubtitleStyle().withBoxOpacity(0).box)
        assertTrue(SubtitleStyle().withBoxOpacity(1).box)
    }

    @Test
    fun `the edge opacity reaches the outline and the shadow, and 0 draws none`() {
        val half = SubtitleStyle().withEdgeOpacity(50)
        assertEquals(50, half.edgePercent)
        val outline = half.mpvProperties("Sans").toMap()
        assertEquals(SubtitleStyle.mpvColour(SubtitleBox.blackAt(50)), outline["sub-outline-color"])
        assertEquals(SubtitleStyle.MPV_OUTLINE, outline["sub-border-size"])
        val none = SubtitleStyle().withEdgeOpacity(0).mpvProperties("Sans").toMap()
        assertEquals("0", none["sub-border-size"])
        val shadow = SubtitleStyle(edge = SubtitleEdge.Shadow).withEdgeOpacity(0).mpvProperties("Sans").toMap()
        assertEquals("0", shadow["sub-shadow-offset"])
        val full = SubtitleStyle(edge = SubtitleEdge.Shadow).mpvProperties("Sans").toMap()
        assertEquals("#C0000000", full["sub-shadow-color"])
        assertEquals(SubtitleStyle(), SubtitleStyle().withEdgeOpacity(100))
    }

    @Test
    fun `the box opacity is mpv's back colour and drops the border`() {
        val props = SubtitleStyle().withBoxOpacity(47).mpvProperties("Sans").toMap()
        assertEquals(SubtitleStyle.mpvColour(SubtitleBox.blackAt(47)), props["sub-back-color"])
        assertEquals("0", props["sub-border-size"])
        assertEquals("background-box", props["sub-border-style"])
        val off = SubtitleStyle().mpvProperties("Sans").toMap()
        assertNull(off["sub-back-color"])
    }

    @Test
    fun `the size runs 50 to 300 and the height 0 to 50 as free figures`() {
        assertEquals(55, SubtitleStyle().withSizePercent(55).sizePercent)
        assertEquals(300, SubtitleStyle().withSizePercent(900).sizePercent)
        assertEquals(50, SubtitleStyle().withSizePercent(1).sizePercent)
        assertEquals(SubtitleStyle(), SubtitleStyle().withSizePercent(100))
        assertEquals(3.0f * SubtitleSize.Medium.fraction, SubtitleStyle().withSizePercent(300).fraction, 1e-6f)
        assertEquals("3.000", SubtitleStyle().withSizePercent(300).mpvScale)
        assertEquals(37, SubtitleStyle().withPositionPercent(37).positionPercent)
        assertEquals(50, SubtitleStyle().withPositionPercent(500).positionPercent)
        assertEquals(0, SubtitleStyle().withPositionPercent(-3).positionPercent)
        assertEquals(50, SubtitleStyle().withPositionPercent(50).mpvSubPos)
        // The very bottom is not the Bottom preset (8 per cent), the preset's own figure is.
        assertEquals(0.0f, SubtitleStyle().withPositionPercent(0).bottomFraction, 1e-6f)
        assertEquals(SubtitleStyle(), SubtitleStyle().withPositionPercent(8))
        assertEquals(SubtitlePosition.High, SubtitleStyle().withPositionPercent(26).position)
    }

    @Test
    fun `garbage stored figures are no figures`() {
        assertEquals(-1, SubtitleStyle.sanitiseOpacity(101))
        assertEquals(-1, SubtitleStyle.sanitiseOpacity(-1))
        assertEquals(-1, SubtitleStyle.sanitiseOpacity(Long.MAX_VALUE))
        assertEquals(-1, SubtitleStyle.sanitiseOpacity(null))
        assertEquals(0, SubtitleStyle.sanitiseOpacity(0))
        val bad = SubtitleStyle.decode("bp=abc;ep=9999;sp=77;pp=44")
        assertNotNull(bad)
        assertEquals(-1, bad!!.boxPercent)
        assertEquals(-1, bad.edgePercent)
        assertEquals(77, bad.sizePercent)
        assertEquals(44, bad.positionPercent)
        assertNull(SubtitleStyle.decode("no equals here"))
        assertNull(SubtitleStyle.decode("x".repeat(SubtitleStyle.ENCODED_MAX + 1)))
    }

    @Test
    fun `a look with the new figures round trips through the store and the per video line`() = runBlocking {
        val style = SubtitleStyle(colour = SubtitleColour.Yellow).withSizePercent(285).withPositionPercent(47)
            .withBoxOpacity(23).withEdgeOpacity(61)
        settings.setSubtitleStyle(style)
        assertEquals(style, settings.subtitleStyle.first())
        assertEquals(style, SubtitleStyle.decode(SubtitleStyle.encode(style)))
        // Back to a step and a full edge removes the figures, so an older reader sees the steps.
        val back = style.withBoxOpacity(60).withEdgeOpacity(100)
        settings.setSubtitleStyle(back)
        assertEquals(back, settings.subtitleStyle.first())
        assertEquals(-1, settings.subtitleStyle.first().boxPercent)
        assertEquals(SubtitleBox.Medium, settings.subtitleStyle.first().boxLevel)
        // A line written before the figures existed reads as the steps.
        val old = SubtitleStyle.decode("size=Large;box=Dark;pos=Raised;col=White;edge=Outline;face=Default;bold=0;sp=0;pp=-1;cc=0")!!
        assertEquals(80, old.boxOpacity)
        assertEquals(100, old.edgeOpacity)
    }

    @Test
    fun `the zoom memory keeps a video's zoom, forgets a fit, and stays bounded`() {
        val memory = ZoomMemory(capacity = 3)
        val key = ZoomMemory.keyOf(1L, 2L, 0)
        assertEquals("m1:2", key)
        assertEquals("f9", ZoomMemory.keyOf(0L, 0L, 9))
        assertNull(ZoomMemory.keyOf(0L, 0L, 0))
        memory.remember(key, PictureZoom(0.7f))
        assertEquals(0.7f, memory.recall(key)!!.scale, 0.0001f)
        // A fit is the same as nothing.
        memory.remember(key, PictureZoom.NONE)
        assertNull(memory.recall(key))
        // No key, blank key, a zoom that is not a number: nothing kept.
        memory.remember(null, PictureZoom(2f))
        memory.remember("", PictureZoom(2f))
        memory.remember("nan", PictureZoom(Float.NaN))
        memory.remember("inf", PictureZoom(2f, Float.POSITIVE_INFINITY, 0f))
        assertEquals(0, memory.size)
        // The least recently used one goes first.
        memory.remember("a", PictureZoom(2f))
        memory.remember("b", PictureZoom(2f))
        memory.remember("c", PictureZoom(2f))
        memory.recall("a")
        memory.remember("d", PictureZoom(2f))
        assertEquals(3, memory.size)
        assertNull(memory.recall("b"))
        assertNotNull(memory.recall("a"))
        memory.forget("a")
        assertNull(memory.recall("a"))
    }
}
