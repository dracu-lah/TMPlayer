package com.tmplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Accent
import com.tmplayer.ui.theme.FocusStyle
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.contrastRatio
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The chosen answer of a row of choices (the phone's and the desktop's one control), read off the drawn pixels: one solid accent to the cell's own
 * edges (user, 2026-12-31: "the fill after selection is not pure fill"), in every theme, and on a
 * television a fill that stands out from its neighbour under the remote. Pictures in build/choice-fill.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalMaterial3Api::class)
class ChoiceFillTest {

    private class Scheme(val name: String, val theme: @Composable (@Composable () -> Unit) -> Unit)

    private val schemes = listOf(
        Scheme("light") { TmMaterialTheme(dark = false, content = it) },
        Scheme("dark") { TmMaterialTheme(dark = true, content = it) },
        Scheme("black") { TmMaterialTheme(dark = true, black = true, content = it) },
        Scheme("red") { TmMaterialTheme(dark = true, accent = Accent.Red, content = it) },
        Scheme("custom") { TmMaterialTheme(dark = false, accent = Accent.Custom, customAccent = 0xFF00897B.toInt(), content = it) },
        Scheme("wallpaper") {
            TmMaterialTheme(
                dark = false,
                scheme = lightColorScheme(primary = Color(0xFF6B5E10), secondaryContainer = Color(0xFFF4E4A0)),
                content = it,
            )
        },
    )

    // Short words, so no glyph stands on a line that is sampled; the real ones are drawn for the pictures.
    private val three = listOf("A", "B", "C")
    private val two = listOf("A", "B")
    private val theme = listOf("System", "Light", "Dark")
    private val videos = listOf("Download while playing", "Stream")

    @Test fun `phone fill, font 1`() = phone(1f)
    @Test fun `phone fill, font 1_3`() = phone(1.3f)
    @Test fun `phone fill, font 2`() = phone(2f)

    private fun phone(font: Float) {
        val failures = mutableListOf<String>()
        val shots = mutableListOf<BufferedImage>()
        for (scheme in schemes) {
            // The chosen one at an end (round) and in the middle (square sides).
            for (chosen in listOf(0, 1)) measure(scheme, three, chosen, font, failures)
            measure(scheme, two, 0, font, failures)
            shots += measure(scheme, theme, 0, font, null)
            shots += measure(scheme, videos, 0, font, null)
        }
        save("phone-font$font", shots)
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    private fun measure(
        scheme: Scheme,
        labels: List<String>,
        chosen: Int,
        font: Float,
        /** Null draws the row for the pictures and measures nothing. */
        failures: MutableList<String>?,
    ): BufferedImage {
        lateinit var image: BufferedImage
        runComposeUiTest {
            var expected = Color.Unspecified
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(2f, font)) {
                    scheme.theme {
                        expected = Tone.accent
                        Box(Modifier.width(360.dp).background(Tone.surface).padding(8.dp).testTag("card")) {
                            val mark = remember { GlideMark() }
                            SingleChoiceSegmentedButtonRow(
                                Modifier.fillMaxWidth().height(IntrinsicSize.Min).glideSegments(mark),
                            ) {
                                labels.forEachIndexed { index, label ->
                                    SegmentedButton(
                                        selected = index == chosen,
                                        onClick = {},
                                        shape = SegmentedButtonDefaults.itemShape(index, labels.size),
                                        modifier = Modifier.fillMaxHeight().glideSlot(mark, index == chosen).testTag("cell$index"),
                                        colors = glideSegmentColors(),
                                        label = { Text(label) },
                                        icon = { if (font <= 1.3f) SegmentedButtonDefaults.Icon(active = index == chosen) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            waitForIdle()
            image = onNodeWithTag("card").captureToImage().toAwtImage()
            if (failures == null) return@runComposeUiTest
            val card = onNodeWithTag("card").fetchSemanticsNode().boundsInRoot
            val cell = onNodeWithTag("cell$chosen").fetchSemanticsNode().boundsInRoot
            val name = "${scheme.name} ${labels.first()} chosen=$chosen font=$font"
            fun at(x: Int, y: Int) = rgb(image.getRGB(x, y))
            val left = (cell.left - card.left).roundToInt()
            val top = (cell.top - card.top).roundToInt()
            val width = cell.width.roundToInt()
            val height = cell.height.roundToInt()
            val x = left + width / 4
            val filled = (0 until image.height).filter { near(at(x, it), expected) }
            if (filled.isEmpty()) {
                failures += "$name: no accent at all"
                return@runComposeUiTest
            }
            if (abs(filled.first() - top) > 1 || abs(filled.last() - (top + height - 1)) > 1) {
                failures += "$name: fill ${filled.first()}..${filled.last()}, cell $top..${top + height - 1}"
            }
            // 2 dp (4 px) left out at the edges.
            val down = (top + 4 until top + height - 4).count { !near(at(x, it), expected) }
            val across = (left + (if (chosen == 0) 24 else 4) until left + width - 4).count { !near(at(it, top + 12), expected) }
            if (down > 0 || across > 0) failures += "$name: $down samples down and $across across are not the accent"
        }
        return image
    }

    @Test fun `television fill, dark`() = television(schemes[1])
    @Test fun `television fill, light`() = television(schemes[0])
    @Test fun `television fill, black`() = television(schemes[2])
    @Test fun `television fill, red`() = television(schemes[3])
    @Test fun `television fill, custom`() = television(schemes[4])
    @Test fun `television fill, wallpaper`() = television(schemes[5])

    private fun television(scheme: Scheme) = runComposeUiTest {
        val focus = FocusRequester()
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f)) {
                scheme.theme {
                    CompositionLocalProvider(LocalFocusStyle provides FocusStyle.tv(false)) {
                        Column(Modifier.width(360.dp).background(Tone.surface).padding(8.dp).testTag("card")) {
                            TabSwitch(videos, videos[0], { it }, { it }, {}, Modifier.focusRequester(focus))
                        }
                    }
                }
            }
        }
        waitForIdle()
        fun shoot() = onNodeWithTag("card").captureToImage().toAwtImage()
        /** A cell's fill: at 6 dp under its top, a quarter of the way in. */
        fun fill(image: BufferedImage, tag: String): Color {
            val card = onNodeWithTag("card").fetchSemanticsNode().boundsInRoot
            val cell = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            return rgb(image.getRGB((cell.left - card.left + cell.width / 8).toInt(), (cell.top - card.top + 12).toInt()))
        }
        val rest = shoot()
        val restRatio = contrastRatio(fill(rest, videos[0]), fill(rest, videos[1]))
        runOnIdle { focus.requestFocus() }
        waitForIdle()
        val focused = shoot()
        save("tv-${scheme.name}", listOf(rest, focused))
        val ratio = contrastRatio(fill(focused, videos[0]), fill(focused, videos[1]))
        assertTrue("${scheme.name} focused: chosen on neighbour is $ratio", ratio >= 3f)
        assertTrue("${scheme.name} at rest: chosen on neighbour is $restRatio", restRatio >= 3f)
    }

    private fun near(a: Color, b: Color) =
        abs(a.red - b.red) <= 2.5f / 255 && abs(a.green - b.green) <= 2.5f / 255 && abs(a.blue - b.blue) <= 2.5f / 255

    private fun rgb(argb: Int) = androidx.compose.ui.graphics.Color(argb)

    private fun save(name: String, shots: List<BufferedImage>) {
        val sheet = BufferedImage(shots.maxOf { it.width }, shots.sumOf { it.height }, BufferedImage.TYPE_INT_ARGB)
        val graphics = sheet.createGraphics()
        var y = 0
        for (shot in shots) {
            graphics.drawImage(shot, 0, y, null)
            y += shot.height
        }
        graphics.dispose()
        ImageIO.write(sheet, "png", File("build/choice-fill").apply { mkdirs() }.resolve("$name.png"))
    }
}
