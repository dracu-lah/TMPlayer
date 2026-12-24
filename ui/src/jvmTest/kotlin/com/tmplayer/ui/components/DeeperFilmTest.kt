package com.tmplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import java.io.ByteArrayInputStream
import java.io.File
import javax.imageio.ImageIO
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A page growing from its card and going back into it, as drawn: every layer is there at rest, and
 * with `WRITE_SHOTS=1` the filmstrips go into design/deeper-2026-12-24.
 */
@OptIn(InternalComposeUiApi::class)
class DeeperFilmTest {

    private var open by mutableStateOf(false)
    private var state: SlideUpPageState? = null

    @After
    fun reset() {
        Motion.level = Effects.Full
    }

    @Composable
    private fun Screen() {
        TmMaterialTheme(dark = true) {
            Box(Modifier.fillMaxSize().background(Color(0xFF101014))) {
                Box(Modifier.offset(20.dp, 180.dp).size(150.dp, 86.dp).background(Color(0xFF3D6FB4), RoundedCornerShape(12.dp)))
                Box(Modifier.offset(190.dp, 180.dp).size(150.dp, 86.dp).background(Color(0xFF7A5BA8), RoundedCornerShape(12.dp)))
                if (open) {
                    val page = rememberSlideUpPageState(onDismiss = { open = false })
                    state = page
                    SlideUpPage(onDismiss = { open = false }, state = page) {
                        Box(Modifier.fillMaxSize().background(Color(0xFF1C1C22))) {
                            Box(Modifier.fillMaxWidth().height(200.dp).background(Color(0xFF3D6FB4)))
                            Text("Title of the video", Modifier.align(Alignment.Center).slideUpTrailing(), color = Color.White)
                            Box(
                                Modifier.align(Alignment.BottomCenter).padding(24.dp).fillMaxWidth().height(48.dp)
                                    .slideUpTrailing().background(Color(0xFFB0B0BC), RoundedCornerShape(24.dp)),
                            )
                        }
                    }
                }
            }
        }
    }

    /** The words' layer changes after the page is first recorded: at rest it must have been drawn again. */
    @Test
    fun atRestEveryLayerOfThePageIsDrawn() {
        for (level in Effects.entries) {
            film(level) { _, _, rest, _ ->
                val shot = ImageIO.read(ByteArrayInputStream(rest))
                assertEquals("the trailing button at $level", 0xFFB0B0BC.toInt(), shot.getRGB(360, 864))
            }
        }
    }

    /** The first frame after Back is the slow one (the window lets go, Home takes the focus): the close waits for it. */
    @Test
    fun aSlowFrameDoesNotSwallowTheClose() {
        film(Effects.Full, closeFrames = listOf(16, 120)) { _, _, _, _ ->
            assertTrue("${state!!.openProgress} open after the slow frame", state!!.openProgress > 0.6f)
        }
    }

    @Test
    fun filmstrips() {
        if (System.getenv("WRITE_SHOTS") != "1") return
        for (level in Effects.entries) {
            film(level) { before, opening, rest, closing ->
                val name = level.name.lowercase()
                write("open-$name", listOf(before) + opening)
                write("close-$name", listOf(rest) + closing)
                write("rest-$name", listOf(before, rest))
            }
        }
    }

    private val evenly = List(7) { if (it == 0) 16L else 32L }

    private fun film(level: Effects, closeFrames: List<Long> = evenly, use: (ByteArray, List<ByteArray>, ByteArray, List<ByteArray>) -> Unit) {
        val card = Rect(40f, 360f, 340f, 532f)
        Motion.level = level
        open = false
        val scene = ImageComposeScene(720, 960, Density(2f)) { Screen() }
        var now = 0L
        fun frame(after: Long = 16): ByteArray {
            Snapshot.sendApplyNotifications()
            now += after
            return scene.render(now * 1_000_000).encodeToData()!!.bytes
        }
        repeat(3) { frame() }
        val before = frame()
        Origin.leave(Origin(card) { card })
        open = true
        val opening = List(7) { frame(if (it == 0) 16 else 32) }
        repeat(40) { frame() }
        val rest = frame()
        state!!.requestClose()
        val closing = closeFrames.map(::frame)
        use(before, opening, rest, closing)
        scene.close()
    }

    private fun write(name: String, frames: List<ByteArray>) {
        val pictures = frames.map { ImageIO.read(ByteArrayInputStream(it)) }
        val gap = 8
        val strip = java.awt.image.BufferedImage(
            pictures.sumOf { it.width } + gap * (pictures.size - 1),
            pictures.first().height,
            java.awt.image.BufferedImage.TYPE_INT_RGB,
        )
        val graphics = strip.createGraphics()
        pictures.forEachIndexed { i, picture -> graphics.drawImage(picture, i * (picture.width + gap), 0, null) }
        graphics.dispose()
        val file = File("../design/deeper-2026-12-24/$name.png")
        file.parentFile.mkdirs()
        ImageIO.write(strip, "png", file)
    }
}
