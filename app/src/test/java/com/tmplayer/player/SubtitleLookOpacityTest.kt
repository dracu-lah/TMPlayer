package com.tmplayer.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The subtitle look reaching the players (T15): ExoPlayer's caption style, libVLC's arguments and the menu's zoom lines. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SubtitleLookOpacityTest {

    private fun alphaOf(argb: Int) = (argb ushr 24) and 0xFF

    @Test
    fun `the caption style takes the box and the edge at the opacity of their sliders`() {
        val box = SubtitleLook.captionStyle(SubtitleStyle().withBoxOpacity(50))
        assertEquals(128, alphaOf(box.backgroundColor))
        assertEquals("a box has no edge", androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_NONE, box.edgeType)
        val edge = SubtitleLook.captionStyle(SubtitleStyle().withEdgeOpacity(40))
        assertEquals(0, alphaOf(edge.backgroundColor))
        assertEquals(102, alphaOf(edge.edgeColor))
        assertEquals(androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE, edge.edgeType)
        val none = SubtitleLook.captionStyle(SubtitleStyle().withEdgeOpacity(0))
        assertEquals(androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_NONE, none.edgeType)
    }

    @Test
    fun `libVLC gets only options it knows, the boolean ones as bare flags, and the figures of the look`() {
        val args = VlcOptions(subtitleStyle = SubtitleStyle().withSizePercent(200).withBoxOpacity(50)).arguments()
        assertTrue("--no-freetype-bold" in args || "--freetype-bold" in args)
        assertTrue("no boolean takes =1 or =0: $args", args.none { it.endsWith("=1") && it.contains("bold") })
        assertTrue("every argument is a long option: $args", args.all { it.startsWith("--") })
        assertTrue("the size halves the text: $args", "--freetype-rel-fontsize=8" in args)
        assertTrue("the box opacity is 0 to 255: $args", "--freetype-background-opacity=128" in args)
        val edge = VlcOptions(subtitleStyle = SubtitleStyle().withEdgeOpacity(0)).arguments()
        assertTrue("--freetype-outline-opacity=0" in edge)
        assertTrue("--freetype-outline-thickness=0" in edge)
        assertFalse(args.any { it.contains("margin") })
    }

    @Test
    fun `the extremes of the size stay inside what libVLC takes`() {
        for (percent in listOf(SubtitleStyle.SIZE_MIN, SubtitleStyle.SIZE_MAX_PERCENT)) {
            val rel = VlcOptions.styleArguments(SubtitleStyle().withSizePercent(percent)).first { it.startsWith("--freetype-rel-fontsize=") }
            assertTrue(rel, rel.substringAfter("=").toInt() in 4..48)
        }
    }

    @Test
    fun `zoom out and zoom in come in the television's panel with the picture, reset only once off the fit`() {
        val plain = PlayerMenu.tvEntries(pictureInPicture = false, zoomPicture = true)
        assertEquals(plain.indexOf(PlayerMenuEntry.ZoomOut) + 1, plain.indexOf(PlayerMenuEntry.ZoomIn))
        assertFalse(PlayerMenuEntry.ResetZoom in plain)
        assertTrue(PlayerMenuEntry.ResetZoom in PlayerMenu.tvEntries(pictureInPicture = false, zoomPicture = true, zoomed = true))
        assertFalse(PlayerMenuEntry.ZoomOut in PlayerMenu.tvEntries(pictureInPicture = false))
    }
}
