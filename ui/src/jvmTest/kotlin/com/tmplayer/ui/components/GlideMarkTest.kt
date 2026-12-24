package com.tmplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.tmplayer.data.SeriesSeason
import com.tmplayer.ui.browse.SeasonTabs
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import org.junit.Assert.assertTrue
import org.junit.Test

/** GL-1: the chosen season's underline travels to the season picked; the choice itself does not wait. */
@OptIn(ExperimentalTestApi::class)
class GlideMarkTest {

    @Test
    fun `the underline glides to the season picked`() = runComposeUiTest {
        var chosen by mutableStateOf(1)
        val seasons = (1..4).map { SeriesSeason(it, emptyList()) }
        mainClock.autoAdvance = false
        setContent {
            TmMaterialTheme(dark = true) {
                Box(Modifier.size(420.dp, 56.dp).background(Tone.background)) {
                    SeasonTabs(remember { seasons }, chosen, { chosen = it }, Modifier.width(420.dp))
                }
            }
        }
        mainClock.advanceTimeBy(600)
        val frames = mutableListOf<BufferedImage>()
        fun shoot() = onAllNodes(isRoot())[0].captureToImage().toAwtImage().also { frames += it }
        val from = underline(shoot())
        chosen = 3
        repeat(5) {
            mainClock.advanceTimeBy(48)
            shoot()
        }
        mainClock.advanceTimeBy(600)
        val to = underline(shoot())
        val between = frames.drop(1).dropLast(1).map { underline(it) }
        val strip = BufferedImage(frames[0].width, frames[0].height * frames.size, BufferedImage.TYPE_INT_ARGB)
        frames.forEachIndexed { at, frame -> strip.createGraphics().drawImage(frame, 0, at * frame.height, null) }
        ImageIO.write(strip, "png", File("build/glide-mark").apply { mkdirs() }.resolve("season-tabs.png"))
        assertTrue("moved on: $from to $to", to > from + 40)
        assertTrue("on the way between them: $from, $between, $to", between.any { it > from + 4 && it < to - 4 })
    }

    /** The left end of the underline: the first bright pixel on the lowest bright line, under the names. */
    private fun underline(image: BufferedImage): Int {
        for (y in image.height - 1 downTo image.height / 2) {
            val x = (0 until image.width).firstOrNull { java.awt.Color(image.getRGB(it, y)).green > 150 }
            if (x != null) return x
        }
        return -1
    }
}
