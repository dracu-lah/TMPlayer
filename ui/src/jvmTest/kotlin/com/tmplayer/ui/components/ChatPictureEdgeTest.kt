package com.tmplayer.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chat pictures had stair steps on a television: they were cut with a canvas path clip, which
 * Android's hardware renderer does not anti-alias. They are painted round now.
 */
class ChatPictureEdgeTest {

    private fun solid(side: Int, color: Color): ImageBitmap {
        val image = ImageBitmap(side, side)
        draw(image) { drawRect(color) }
        return image
    }

    private fun draw(on: ImageBitmap, block: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit) =
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(on), Size(on.width.toFloat(), on.height.toFloat()), block)

    @Test
    fun `a round picture is cut with a smooth edge and fills its circle`() {
        val brush = imageBrush(solid(160, Color.Red))
        val out = ImageBitmap(64, 64)
        draw(out) { drawRoundedImage(brush, Offset.Zero, Size(160f, 160f), Offset.Zero, size, 32f) }
        val pixels = out.toPixelMap()
        assertEquals("the corner is left clear", 0f, pixels[1, 1].alpha)
        assertEquals("the middle is the picture", Color.Red, pixels[32, 32])
        assertEquals("the circle reaches the side", 1f, pixels[1, 32].alpha, 0.1f)
        val partial = (0 until 64).sumOf { y -> (0 until 64).count { x -> pixels[x, y].alpha in 0.05f..0.95f } }
        assertTrue("the edge is anti-aliased: $partial part-covered pixels", partial > 40)
    }

    /** A path clip in one of these files would bring the stair steps back. Add a file here only for a cut that is not a picture's edge. */
    @Test
    fun `no picture is cut with a raw path clip`() {
        val allowed = setOf(
            // Transitions and light effects: nothing here is the standing edge of a picture.
            "SlideUpPage.kt", "TabHighlight.kt", "IntroScreen.kt", "PlayerGlass.kt", "PlayerFeedback.kt", "FineTimeBar.kt",
        )
        val roots = listOf("src/shared", "src/androidMain", "../app/src/main/java").map(::File)
        roots.forEach { assertTrue("no sources at ${it.absolutePath}", it.isDirectory) }
        val cuts = roots.flatMap { it.walk().filter { file -> file.extension == "kt" && file.name !in allowed } }
            .filter { "clipPath(" in it.readText() }
            .map { it.name }
        assertEquals("paint a round picture with drawRoundedImage instead", emptyList<String>(), cuts)
    }

    /** A brush built in the draw call is a new shader for every frame of a fade. */
    @Test
    fun `no picture brush is made inside a draw call`() {
        val roots = listOf("src/shared", "src/androidMain", "../app/src/main/java").map(::File)
        val inline = roots.flatMap { it.walk().filter { file -> file.extension == "kt" } }
            .filter { "drawRoundedImage(imageBrush(" in it.readText() }
            .map { it.name }
        assertEquals("build the brush once per picture", emptyList<String>(), inline)
    }
}
