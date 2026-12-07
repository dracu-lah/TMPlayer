package com.tmplayer.player

import android.graphics.Bitmap
import android.os.Looper
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.text.TextRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The subtitle look reaching the players (T15): ExoPlayer's caption style, libVLC's arguments and the menu's zoom lines. */
@UnstableApi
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

    // Merged in from SubtitleCueFitTest (tests moved unchanged).
    // Issue 32: Size and Position in Settings did nothing to an SSA or ASS track, whose cues carry the
    // style's own size and SsaParser's bottom line, which SubtitleView draws as given.

    /** A cue as SsaParser builds a bottom line: the style's size, line 0.95 anchored at its end. */
    private fun ssaBottom(size: Float = 0.07f) = Cue.Builder()
        .setText("I like this one.")
        .setTextSize(size, Cue.TEXT_SIZE_TYPE_FRACTIONAL_IGNORE_PADDING)
        .setLine(SubtitleCueFit.SSA_BOTTOM_LINE, Cue.LINE_TYPE_FRACTION)
        .setLineAnchor(Cue.ANCHOR_TYPE_END)
        .setPosition(0.5f)
        .setPositionAnchor(Cue.ANCHOR_TYPE_MIDDLE)
        .build()

    @Test
    fun `an ssa line follows the size setting`() {
        val small = SubtitleCueFit.fit(listOf(ssaBottom()), SubtitleStyle(SubtitleSize.Small), 1f).single()
        assertEquals(0.07f * SubtitleSize.Small.cueScale, small.textSize, 0.0001f)
        assertEquals(Cue.TEXT_SIZE_TYPE_FRACTIONAL_IGNORE_PADDING, small.textSizeType)
        val large = SubtitleCueFit.fit(listOf(ssaBottom()), SubtitleStyle(SubtitleSize.ExtraLarge), 1f).single()
        assertEquals(0.07f * SubtitleSize.ExtraLarge.cueScale, large.textSize, 0.0001f)
        // The small picture floor still multiplies in.
        val upright = SubtitleCueFit.fit(listOf(ssaBottom()), SubtitleStyle(SubtitleSize.Large), 2f).single()
        assertEquals(0.07f * 2f * SubtitleSize.Large.cueScale, upright.textSize, 0.0001f)
    }

    @Test
    fun `an ssa bottom line is handed to the view's bottom padding, where the position setting sits`() {
        val cue = SubtitleCueFit.fit(listOf(ssaBottom()), SubtitleStyle(position = SubtitlePosition.High), 1f).single()
        assertEquals(Cue.DIMEN_UNSET, cue.line, 0f)
        assertEquals(Cue.TYPE_UNSET, cue.lineType)
        // Its horizontal place is the file's.
        assertEquals(0.5f, cue.position, 0f)
    }

    @Test
    fun `a line placed elsewhere keeps its place`() {
        val top = Cue.Builder().setText("Sign").setTextSize(0.05f, Cue.TEXT_SIZE_TYPE_FRACTIONAL_IGNORE_PADDING)
            .setLine(0.05f, Cue.LINE_TYPE_FRACTION).setLineAnchor(Cue.ANCHOR_TYPE_START).build()
        val placed = Cue.Builder().setText("Pos").setLine(0.6f, Cue.LINE_TYPE_FRACTION).setLineAnchor(Cue.ANCHOR_TYPE_END).build()
        val out = SubtitleCueFit.fit(listOf(top, placed), SubtitleStyle(SubtitleSize.Large), 1f)
        assertEquals(0.05f, out[0].line, 0f)
        assertEquals(0.05f * SubtitleSize.Large.cueScale, out[0].textSize, 0.0001f)
        assertSame(placed, out[1])
    }

    @Test
    fun `plain lines and pictures are left alone, and the default look changes nothing it need not`() {
        val plain = Cue.Builder().setText("Plain").build()
        val picture = Cue.Builder().setBitmap(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888))
            .setLine(SubtitleCueFit.SSA_BOTTOM_LINE, Cue.LINE_TYPE_FRACTION).setLineAnchor(Cue.ANCHOR_TYPE_END).build()
        val cues = listOf(plain, picture)
        assertSame(cues, SubtitleCueFit.fit(cues, SubtitleStyle(SubtitleSize.ExtraLarge), 1.5f))
        val sized = listOf(ssaBottom().buildUpon().setLine(0.9f, Cue.LINE_TYPE_FRACTION).build())
        assertSame(sized, SubtitleCueFit.fit(sized, SubtitleStyle(), 1f))
    }

    // Merged in from DelayedTextRendererTest (tests moved unchanged).
    // PB2-11: a subtitle track running behind the picture still holds its last lines when the picture
    // and the sound end. Media3 waits for every renderer, so the video ended up to the delay later over
    // a black picture. With the picture and the sound ended, the delayed text counts as ended too.

    private fun text() = TextRenderer({ }, Looper.getMainLooper())

    /** A renderer in a given state: enabled or not, ended or not. */
    private fun other(enabled: Boolean, ended: Boolean): Renderer = object : ForwardingRenderer(text()) {
        override fun getState(): Int = if (enabled) Renderer.STATE_STARTED else Renderer.STATE_DISABLED
        override fun isEnded(): Boolean = ended
    }

    @Test
    fun `a delayed text track with a line still pending ends with the picture and the sound`() {
        val inner = text()
        assertFalse("a cue still to come: Media3's own renderer is not ended", inner.isEnded)
        val delayed = DelayedTextRenderer(inner, { 30_000_000L }) { true }
        assertTrue(delayed.isEnded)
        // Not before the picture and sound have ended.
        assertFalse(DelayedTextRenderer(text(), { 30_000_000L }) { false }.isEnded)
        // No delay, or an early one: Media3's own answer, as before.
        assertFalse(DelayedTextRenderer(text(), { 0L }) { true }.isEnded)
        assertFalse(DelayedTextRenderer(text(), { -5_000_000L }) { true }.isEnded)
    }

    @Test
    fun `the picture and the sound have ended when every enabled one has, and at least one is enabled`() {
        assertTrue(DelayedTextRenderer.ended(listOf(other(enabled = true, ended = true), other(enabled = false, ended = false))))
        assertFalse(DelayedTextRenderer.ended(listOf(other(enabled = true, ended = true), other(enabled = true, ended = false))))
        assertFalse("subtitles alone are never ended for it", DelayedTextRenderer.ended(listOf(other(enabled = false, ended = true))))
        assertFalse(DelayedTextRenderer.ended(emptyList()))
    }
}
