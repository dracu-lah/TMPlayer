package com.tmplayer.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.background
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FreeUpReview
import com.tmplayer.data.FreeUpReview.Group
import com.tmplayer.data.StorageChart
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/**
 * Storage use drawn as it stands on a phone, in landscape, on a tablet, on a television and on the
 * desktop, at fonts 1, 1.3 and 2, light and dark and right to left, and in its states: measuring,
 * stalled, empty, one part, everything in use, a terabyte. Pictures go to `build/storage-usage-shots/`.
 */
class StorageUsageRenderTest {

    @get:Rule
    val compose = createComposeRule()

    private val out = File("build/storage-usage-shots").apply { mkdirs() }

    @After
    fun reset() {
        Motion.reduced = false
        Motion.television = false
    }

    private class Size(val name: String, val width: Dp, val height: Dp, val form: StorageForm, val landscape: Boolean = false)

    private val sizes = listOf(
        Size("phone", 393.dp, 1100.dp, StorageForm.Touch),
        Size("landscape", 800.dp, 360.dp, StorageForm.Touch, landscape = true),
        Size("tablet", 840.dp, 1100.dp, StorageForm.Touch),
        Size("tv", 960.dp, 1100.dp, StorageForm.Tv),
        Size("desktop", 1280.dp, 1100.dp, StorageForm.Desktop),
    )

    private val mb = 1_000_000L
    private val gb = 1_000_000_000L

    private val figures = StorageChart.Figures(
        downloads = 300 * mb, unfinished = 820 * mb, recent = 1900 * mb, unmatched = 70 * mb, pictures = 310 * mb,
        deviceTotal = 128 * gb, deviceFree = 80 * gb,
    )

    private fun whole(group: Group, bytes: Long) = FreeUpReview.Section(group, bytes, count = 1)

    private val sections = listOf(
        whole(Group.Recent, 1900 * mb),
        whole(Group.Unfinished, 820 * mb),
        whole(Group.Pictures, 310 * mb),
        whole(Group.Unmatched, 70 * mb),
        FreeUpReview.Section(Group.Downloads, 300 * mb, items = listOf(FreeUpReview.Item("a", "A", 300 * mb))),
    )

    private fun show(
        size: Size,
        font: Float = 1f,
        dark: Boolean = false,
        rtl: Boolean = false,
        figures: StorageChart.Figures = this.figures,
        sections: List<FreeUpReview.Section> = this.sections,
        measured: Boolean = true,
        busy: Boolean = false,
        picks: FreeUpReview.Picks? = null,
    ) {
        Motion.television = size.form == StorageForm.Tv
        compose.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, font)) {
                TmMaterialTheme(dark = dark) {
                  // Inside the theme, which sets the direction from the app's language.
                  CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    var picked by remember { mutableStateOf(picks ?: FreeUpReview.initial(sections)) }
                    Box(Modifier.size(size.width, size.height).background(Tone.background).testTag("stage")) {
                        Column(Modifier.wrapContentHeight(androidx.compose.ui.Alignment.Top, unbounded = true)) {
                            StorageUsage(
                                figures = figures,
                                measured = measured,
                                sections = sections,
                                picks = picked,
                                onPicks = { picked = it },
                                onClear = {},
                                onChoose = {},
                                form = size.form,
                                busy = busy,
                                landscape = size.landscape,
                            )
                        }
                    }
                  }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun layout(node: SemanticsNode): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        return results.first()
    }

    /** Cut off, ellipsized or wrapped: the line is wider than the room it was given. */
    private fun clipped(l: TextLayoutResult): Boolean =
        l.lineCount > 1 || l.isLineEllipsized(0) || l.getLineRight(0) > l.size.width + 1f

    private fun shot(name: String) {
        ImageIO.write(compose.onNodeWithTag("stage").captureToImage().toAwtImage(), "png", File(out, "$name.png"))
    }

    private fun checks(size: Size, font: Float) {
        // No size text is cut off, and the percent under it neither.
        for (tag in listOf("usage-size", "usage-percent")) {
            val nodes = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()
            assertTrue("$tag shown", nodes.isNotEmpty())
            nodes.forEach { assertFalse("$tag clipped at ${size.name} x$font", clipped(layout(it))) }
        }
        // The total fits the donut's hole.
        val hole = compose.onNodeWithTag("usage-hole").getBoundsInRoot()
        val centre = compose.onNodeWithTag("usage-centre", useUnmergedTree = true).getBoundsInRoot()
        val donut = compose.onNodeWithTag("usage-donut").getBoundsInRoot()
        layout(compose.onNodeWithTag("usage-centre", useUnmergedTree = true).fetchSemanticsNode()).let { assertFalse("centre figure overflows at ${size.name} x$font: ${it.layoutInput.text.text} ${it.layoutInput.style.fontSize} ${it.size} ${it.getLineRight(0)}", clipped(it)) }
        val holeSize = (donut.right - donut.left) - (28f * (donut.right - donut.left).value / 176f).dp * 2
        assertTrue("centre wider than the hole", centre.right - centre.left <= holeSize + 0.5.dp)
        assertTrue("hole wider than the donut", hole.right - hole.left <= donut.right - donut.left)
        // The Clear pill is 52 dp at the normal font, and never less.
        val clear = compose.onNodeWithTag("usage-clear").getBoundsInRoot()
        val height = clear.bottom - clear.top
        assertTrue("clear is $height", height >= 52.dp - 0.5.dp)
        if (font == 1f) assertEquals(52f, height.value, 0.6f)
        // Every row holds a thumb.
        compose.onAllNodesWithTag("usage-row").fetchSemanticsNodes().indices.forEach {
            val b = compose.onAllNodesWithTag("usage-row")[it].getBoundsInRoot()
            assertTrue("row ${b.bottom - b.top}", b.bottom - b.top >= 56.dp - 0.5.dp)
        }
    }

    @Test
    fun `every size at every font, light and dark`() {
        for (size in sizes) for (font in listOf(1f, 1.3f, 2f)) for (dark in listOf(false, true)) {
            show(size, font, dark)
            checks(size, font)
            if (font != 1.3f) shot("${size.name}-${if (dark) "dark" else "light"}-fs${(font * 10).toInt()}")
        }
    }

    @Test
    fun `rows run largest first`() {
        assertEquals(
            listOf(Group.Recent, Group.Unfinished, Group.Pictures, Group.Unmatched, Group.Downloads),
            ordered(sections).map { it.group },
        )
    }

    @Test
    fun `right to left keeps the donut centred and the rows whole`() {
        for (size in sizes.filter { !it.landscape }) {
            show(size, rtl = true)
            checks(size, 1f)
            val stage = compose.onNodeWithTag("stage").getBoundsInRoot()
            val donut = compose.onNodeWithTag("usage-donut").getBoundsInRoot()
            assertEquals((stage.left + stage.right).value, (donut.left + donut.right).value, 1f)
            // The tick circle (first thing in a row) now sits at the right edge, the sizes at the left.
            val row = compose.onAllNodesWithTag("usage-row")[0].getBoundsInRoot()
            val sizeText = compose.onAllNodesWithTag("usage-size", useUnmergedTree = true)[0].getBoundsInRoot()
            assertTrue("sizes at the start edge in RTL", sizeText.left - row.left < row.right - sizeText.right)
            shot("${size.name}-rtl")
        }
    }

    @Test
    fun `a terabyte total still fits its hole`() {
        val huge = StorageChart.Figures(
            downloads = 1_234L * gb, unfinished = 0, recent = 20L * gb, unmatched = 0, pictures = 3L * gb,
            deviceTotal = 8_000L * gb, deviceFree = 5_000L * gb,
        )
        val secs = listOf(whole(Group.Recent, 20L * gb), whole(Group.Pictures, 3L * gb), whole(Group.Downloads, 1_234L * gb))
        for (font in listOf(1f, 2f)) {
            show(sizes[0], font, figures = huge, sections = secs)
            checks(sizes[0], font)
        }
        shot("huge")
    }

    @Test
    fun `one part alone draws one row and a full ring`() {
        val one = figures.copy(downloads = 0, unfinished = 0, unmatched = 0, pictures = 0)
        show(sizes[0], figures = one, sections = listOf(whole(Group.Recent, 1900 * mb)))
        checks(sizes[0], 1f)
        assertEquals(1, compose.onAllNodesWithTag("usage-row").fetchSemanticsNodes().size)
        shot("one-part")
    }

    @Test
    fun `nothing stored says so and offers nothing`() {
        val none = figures.copy(downloads = 0, unfinished = 0, recent = 0, unmatched = 0, pictures = 0)
        show(sizes[0], dark = true, figures = none, sections = emptyList())
        compose.onNodeWithText("Nothing stored yet. Videos you play or download show up here.").assertExists()
        assertTrue(compose.onAllNodesWithTag("usage-clear").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithTag("usage-row").fetchSemanticsNodes().isEmpty())
        shot("empty-dark")
    }

    @Test
    fun `measuring shows skeleton rows, then the still loading line after three seconds`() {
        compose.mainClock.autoAdvance = false
        show(sizes[0], measured = false)
        compose.onNodeWithTag("usage-skeleton").assertExists()
        assertTrue(compose.onAllNodesWithTag("usage-clear").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText("Still loading").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(4_000)
        compose.onNodeWithText("Still loading").assertExists()
        shot("measuring-stalled")
    }

    @Test
    fun `ticking a part changes what Clear frees and nothing ticked turns it off`() {
        show(sizes[0])
        compose.onNodeWithTag("usage-clear").assertIsEnabled()
        // Untick the four parts that start ticked; the downloads start unticked.
        val rows = compose.onAllNodesWithTag("usage-row")
        for (i in 0..3) {
            rows[i].assertIsOn()
            rows[i].performClick()
            compose.waitForIdle()
            rows[i].assertIsOff()
        }
        compose.onNodeWithText("Nothing ticked").assertExists()
        compose.onNodeWithTag("usage-clear").assertIsNotEnabled()
        // Tick the downloads: it can be cleared again.
        rows[4].performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("usage-clear").assertIsEnabled()
    }

    @Test
    fun `a part whose items are all in use is muted and cannot be ticked`() {
        val locked = listOf(
            whole(Group.Recent, 1900 * mb),
            FreeUpReview.Section(
                Group.Unfinished, 820 * mb,
                items = listOf(FreeUpReview.Item("p", "P", 820 * mb, FreeUpReview.Lock.Downloading)),
            ),
        )
        show(sizes[0], sections = locked)
        compose.onAllNodesWithTag("usage-row")[1].assertIsNotEnabled()
        compose.onAllNodesWithTag("usage-row")[0].assertIsEnabled()
        shot("locked")
    }

    @Test
    fun `everything in use leaves Clear off`() {
        val locked = listOf(
            FreeUpReview.Section(
                Group.Unfinished, 820 * mb,
                items = listOf(FreeUpReview.Item("p", "P", 820 * mb, FreeUpReview.Lock.Playing)),
            ),
        )
        show(sizes[0], sections = locked)
        compose.onNodeWithTag("usage-clear").assertIsNotEnabled()
        compose.onNodeWithText("Nothing ticked").assertExists()
    }
}
