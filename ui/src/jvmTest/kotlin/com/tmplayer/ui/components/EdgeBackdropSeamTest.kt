package com.tmplayer.ui.components

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.Density
import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test

/** An even picture in a phone's upright hero has no line across it above its foot fade: a seam seen there is in the picture. */
class EdgeBackdropSeamTest {

    @After
    fun reset() {
        Motion.level = Effects.Full
    }

    private fun even(width: Int, height: Int) = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB).apply {
        createGraphics().run {
            color = java.awt.Color(0x90, 0xA0, 0x70)
            fillRect(0, 0, width, height)
            dispose()
        }
    }.toComposeImageBitmap()

    private fun assertNoLine(name: String, art: BackdropArt) {
        Motion.level = Effects.Off
        val scene = ImageComposeScene(1080, 1436, Density(2.75f)) {
            TmMaterialTheme(dark = true) {
                EdgeBackdropOf(CoverArt.of(1L, "Harbour Notes.mkv"), { art }, Modifier.fillMaxSize(), overhang = EDGE_OVERHANG)
            }
        }
        // A blurred copy is made off the main thread: a few frames for it to arrive.
        val shot = (1..20).map { n -> Thread.sleep(20); scene.render(n * 16_000_000L) }.last()
        val picture = ImageIO.read(ByteArrayInputStream(shot.encodeToData()!!.bytes))
        scene.close()
        fun green(y: Int) = (picture.getRGB(540, y) shr 8) and 0xFF
        assertTrue("$name is drawn", green(200) > 60)
        val steps = (1 until FOOT).filter { y -> abs(green(y) - green(y - 1)) > 3 }
        assertTrue("$name: lines at rows $steps", steps.isEmpty())
    }

    private companion object {
        /** The row the picture's foot fade is steep enough from to step on its own. */
        const val FOOT = 1000
    }

    @Test
    fun `a sharp picture`() = assertNoLine("sharp", BackdropArt(picture = even(1280, 720)))

    @Test
    fun `a small picture, drawn blurred`() = assertNoLine("small", BackdropArt(picture = even(320, 180)))

    @Test
    fun `the inline preview`() = assertNoLine("preview", BackdropArt(field = even(40, 22)))

    @Test
    fun `a picture without its bars`() = assertNoLine("trimmed", BackdropArt(picture = even(1280, 720), cropTop = 40, cropFoot = 40))
}
