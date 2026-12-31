package com.tmplayer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Two rows of a settings group are apart by a gap of the page's colour, from one edge to the other,
 * with no line: read from the drawn pixels, a few in from each side, in both reading directions.
 */
@OptIn(ExperimentalTestApi::class)
class SettingsRowGapTest {

    private fun runGapCheck(direction: LayoutDirection, dark: Boolean) = runComposeUiTest {
        setContent {
            TmMaterialTheme(dark = dark) {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Box(Modifier.testTag("page").background(Tone.background).padding(8.dp)) {
                        SettingsColumn(Modifier.width(420.dp)) {
                            Setting("First", "One", onClick = {}) {}
                            Setting("Second", "Two", onClick = {}) {}
                        }
                    }
                }
            }
        }
        waitForIdle()
        val image = onNodeWithTag("page").captureToImage().toAwtImage()
        val page = image.getRGB(2, 2)
        // Clear of the group's round corners: 8 dp round the column, 16 dp corners.
        val inside = 26 until image.height - 26
        for (x in listOf(26, image.width / 2, image.width - 27)) {
            val gap = inside.filter { image.getRGB(x, it) == page }
            assertEquals("a 2 dp gap at x=$x ($direction, dark=$dark): $gap", 2, gap.size)
            assertEquals("in one piece at x=$x", gap.first() + 1, gap.last())
        }
    }

    @Test
    fun `dark, left to right`() = runGapCheck(LayoutDirection.Ltr, dark = true)

    @Test
    fun `dark, right to left`() = runGapCheck(LayoutDirection.Rtl, dark = true)

    @Test
    fun `light, left to right`() = runGapCheck(LayoutDirection.Ltr, dark = false)

    @Test
    fun `light, right to left`() = runGapCheck(LayoutDirection.Rtl, dark = false)
}
