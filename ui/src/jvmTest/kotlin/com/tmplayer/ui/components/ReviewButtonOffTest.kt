package com.tmplayer.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.tmplayer.ui.theme.FocusStyle
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.Motion
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs

/**
 * Free up space's buttons switched off (the review's Free up with nothing ticked) are drawn as a quiet button with muted
 * words, never the accent fill at a lower alpha, which on the Mi TV still read as a button to press (2026-12-07).
 */
class ReviewButtonOffTest {

    @get:Rule
    val compose = createComposeRule()

    @After
    fun reset() {
        Motion.reduced = false
    }

    private fun fill(tag: String): Color {
        val map = compose.onNodeWithTag(tag).captureToImage().toPixelMap()
        // Inside the pill's rounded start, clear of its words (which start 20 dp in) and of its edge.
        return map[map.height / 4, map.height / 2]
    }

    private fun distance(a: Color, b: Color) = abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue)

    @Test
    fun `an off primary button is not the accent fill`() {
        Motion.reduced = true
        var accent = Color.Unspecified
        compose.setContent {
            MaterialTheme {
                accent = MaterialTheme.colorScheme.primary
                Column {
                    ReviewButton("Free up 1 GB", null, {}, ButtonKind.Primary, modifier = Modifier.testTag("on"))
                    ReviewButton("Free up 0 B", null, {}, ButtonKind.Primary, enabled = false, modifier = Modifier.testTag("off"))
                    ReviewButton("Freeing", null, {}, ButtonKind.Primary, enabled = false, busy = true, modifier = Modifier.testTag("busy"))
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("off").assertIsNotEnabled()
        val on = fill("on")
        val off = fill("off")
        assertTrue("the on button wears the accent ($on, accent $accent)", distance(on, accent) < 0.1f)
        assertTrue("the off one is far from it ($off)", distance(off, accent) > 0.4f)
        // A run going keeps the accent: it says Freeing with a spinner, the press was answered.
        assertTrue("busy keeps the accent", distance(fill("busy"), accent) < 0.1f)
    }

    @Test
    fun `on a television a main button at rest wears the quiet grey fill`() {
        Motion.reduced = true
        var accent = Color.Unspecified
        compose.setContent {
            MaterialTheme {
                accent = MaterialTheme.colorScheme.primary
                CompositionLocalProvider(LocalFocusStyle provides FocusStyle.tv(highContrast = false)) {
                    ReviewButton("Clear 1 GB", null, {}, ButtonKind.Primary, modifier = Modifier.testTag("rest"))
                }
            }
        }
        compose.waitForIdle()
        val rest = fill("rest")
        assertTrue("at rest it is not the accent, which reads as focus ($rest, accent $accent)", distance(rest, accent) > 0.4f)
    }
}
