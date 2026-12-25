package com.tmplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.StorageChart
import com.tmplayer.data.StorageChart.Part
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/** The parts bar under [StorageLine]: the ring's parts, order and minimum slice, laid flat. */
class StorageLineBarTest {

    @get:Rule
    val compose = createComposeRule()

    private val out = File("build/storage-usage-shots").apply { mkdirs() }

    private val mb = 1_000_000L
    private val gb = 1_000_000_000L

    private val figures = StorageChart.Figures(
        downloads = 300 * mb, unfinished = 820 * mb, recent = 1900 * mb, unmatched = 1 * mb, pictures = 310 * mb,
        deviceTotal = 128 * gb, deviceFree = 80 * gb,
    )
    private val none = figures.copy(downloads = 0, unfinished = 0, recent = 0, unmatched = 0, pictures = 0)

    private var shown by mutableStateOf(figures)
    private var measured by mutableStateOf(true)
    private var rtl by mutableStateOf(false)
    private var font by mutableStateOf(1f)
    private var width by mutableStateOf(393.dp)
    private var colours = emptyMap<Part, Color>()
    private var track = Color.Unspecified

    private fun show(dark: Boolean = false) {
        compose.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, font)) {
                TmMaterialTheme(dark = dark) {
                    CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                        colours = Part.entries.associateWith { storagePartColor(it) }
                        track = Tone.surfaceHigh
                        Box(Modifier.width(width).background(Tone.surface).testTag("card")) {
                            StorageLine(figures = shown, measured = measured, onFreeUp = {})
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun height(tag: String): Dp = compose.onNodeWithTag(tag, useUnmergedTree = true).getBoundsInRoot().let { it.bottom - it.top }

    /** The parts as drawn, left to right, by the colour along the bar's middle. */
    private fun drawn(): List<Part> {
        val pixels = compose.onNodeWithTag("storage-bar", useUnmergedTree = true).captureToImage().toPixelMap()
        return (0 until pixels.width)
            .mapNotNull { x -> colours.entries.firstOrNull { it.value == pixels[x, pixels.height / 2] }?.key }
            .fold(emptyList()) { seen, part -> if (seen.lastOrNull() == part) seen else seen + part }
    }

    private fun shot(name: String) {
        ImageIO.write(compose.onNodeWithTag("card").captureToImage().toAwtImage(), "png", File(out, "$name.png"))
    }

    @Test
    fun `spans follow the ring's order and shares and fill the width`() {
        val slices = StorageChart.appSlices(figures)
        val spans = storageBarSpans(slices, width = 361f, gap = 2f, least = 2f)
        assertEquals(listOf(Part.Downloads, Part.Unfinished, Part.Recent, Part.Unmatched, Part.Pictures), slices.map { it.part })
        assertEquals(361f, spans.sumOf { it.width.toDouble() }.toFloat() + 2f * 4, 0.01f)
        assertEquals(361f, spans.last().start + spans.last().width, 0.01f)
        assertEquals(353f * StorageChart.MIN_SWEEP_DEG / 360f, spans[3].width, 0.01f)
        spans.zipWithNext { a, b -> assertEquals(a.start + a.width + 2f, b.start, 0.01f) }
    }

    @Test
    fun `a bar too narrow for its gaps gives them up and does not overflow`() {
        val slices = StorageChart.appSlices(figures)
        for (w in listOf(0f, 1f, 9f, 17f)) {
            val spans = storageBarSpans(slices, width = w, gap = 2f, least = 2f)
            assertEquals(w, spans.last().start + spans.last().width, 0.01f)
            assertTrue(spans.all { it.width >= 0f && it.start >= 0f })
        }
        assertTrue(storageBarSpans(emptyList(), 100f, 2f, 2f).isEmpty())
    }

    @Test
    fun `the bar is drawn in order, mirrored right to left`() {
        show()
        val order = listOf(Part.Downloads, Part.Unfinished, Part.Recent, Part.Unmatched, Part.Pictures)
        assertEquals(order, drawn())
        shot("line-bar-light")
        rtl = true
        compose.waitForIdle()
        assertEquals(order.reversed(), drawn())
        shot("line-bar-rtl")
    }

    @Test
    fun `nothing stored and not measured are the same bare track at the same height`() {
        show(dark = true)
        val full = height("card")
        shot("line-bar-dark")
        for ((figure, done) in listOf(none to true, figures to false)) {
            shown = figure
            measured = done
            compose.waitForIdle()
            assertTrue(drawn().isEmpty())
            val pixels = compose.onNodeWithTag("storage-bar", useUnmergedTree = true).captureToImage().toPixelMap()
            assertEquals(track, pixels[pixels.width / 2, pixels.height / 2])
            assertEquals(full.value, height("card").value, 0.5f)
        }
    }

    @Test
    fun `at twice the text size and on a narrow window the bar stays 8 dp inside the card`() {
        font = 2f
        width = 280.dp
        show()
        val card = compose.onNodeWithTag("card").getBoundsInRoot()
        val bar = compose.onNodeWithTag("storage-bar", useUnmergedTree = true).getBoundsInRoot()
        assertEquals(8f, height("storage-bar").value, 0.5f)
        assertEquals(16f, (bar.left - card.left).value, 0.5f)
        assertEquals(16f, (card.right - bar.right).value, 0.5f)
        assertEquals(12f, (card.bottom - bar.bottom).value, 0.5f)
        shot("line-bar-fs20")
    }
}
