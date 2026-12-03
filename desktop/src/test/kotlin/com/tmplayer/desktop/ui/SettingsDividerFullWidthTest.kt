package com.tmplayer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The line between two rows of a settings card runs the card's full width, from its left edge to
 * its right, in both reading directions (HX117): it used to start at the words and end at the edge,
 * which read as a broken border. Read from the drawn pixels, a few pixels in from each side.
 */
@OptIn(ExperimentalTestApi::class)
class SettingsDividerFullWidthTest {

    private fun runDividerCheck(direction: LayoutDirection, dark: Boolean) = runComposeUiTest {
        setContent {
            TmMaterialTheme(dark = dark) {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Box(Modifier.background(Color.Magenta).padding(8.dp)) {
                        SettingsColumn(Modifier.width(420.dp).testTag("card")) {
                            Setting("First", "One", onClick = {}) {}
                            Setting("Second", "Two", onClick = {}) {}
                        }
                    }
                }
            }
        }
        val image = onNodeWithTag("card").captureToImage().toAwtImage()
        val w = image.width
        val h = image.height
        val fill = image.getRGB(6, h / 4)
        // A line is a row of pixels, near both edges, that is neither the card's fill nor the ground behind a corner.
        val lines = (h / 4..h * 3 / 4).filter { y ->
            image.getRGB(6, y) != fill && image.getRGB(w - 7, y) != fill &&
                image.getRGB(6, y - 3) == fill && image.getRGB(w - 7, y - 3) == fill
        }
        assertTrue("a divider reaches both edges ($direction, dark=$dark, h=$h)", lines.isNotEmpty())
    }

    @Test
    fun `dark, left to right`() = runDividerCheck(LayoutDirection.Ltr, dark = true)

    @Test
    fun `dark, right to left`() = runDividerCheck(LayoutDirection.Rtl, dark = true)

    @Test
    fun `light, left to right`() = runDividerCheck(LayoutDirection.Ltr, dark = false)
}
