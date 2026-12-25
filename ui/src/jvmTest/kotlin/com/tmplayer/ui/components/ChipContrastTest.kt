package com.tmplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.contrastRatio
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * A chip's words against its fill, read off the drawn pixels: 4.5 or better when chosen, not chosen
 * and focused, on both fills the app's chips take, light and dark (phone round of build 17: the
 * chosen "Everything" was white on white).
 */
class ChipContrastTest {

    @get:Rule
    val compose = createComposeRule()

    private fun check(dark: Boolean, selected: Boolean, focused: Boolean, neutral: Boolean) {
        val focus = FocusRequester()
        compose.setContent {
            TmMaterialTheme(dark = dark) {
                Box(Modifier.background(Tone.background).padding(8.dp).testTag("chip")) {
                    TmFilterChip(
                        selected = selected,
                        onClick = {},
                        label = { Text("MMMMMMMM") },
                        selectedFill = if (neutral) Tone.selectedFill else MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.focusRequester(focus),
                    )
                }
            }
        }
        if (focused) compose.runOnIdle { focus.requestFocus() }
        compose.waitForIdle()
        val pixels = compose.onNodeWithTag("chip").captureToImage().toPixelMap()
        // The middle of the chip: its fill is the commonest colour there, its ink the one furthest from it.
        val seen = HashMap<Color, Int>()
        for (x in pixels.width / 4 until pixels.width * 3 / 4) {
            for (y in pixels.height / 3 until pixels.height * 2 / 3) {
                seen.merge(pixels[x, y], 1, Int::plus)
            }
        }
        val fill = seen.maxBy { it.value }.key
        val ink = seen.keys.maxBy { contrastRatio(it, fill) }
        val ratio = contrastRatio(ink, fill)
        assertTrue("dark=$dark selected=$selected focused=$focused neutral=$neutral: $ink on $fill is $ratio", ratio >= 4.5f)
    }

    @Test fun chosenDark() = check(dark = true, selected = true, focused = false, neutral = true)
    @Test fun chosenLight() = check(dark = false, selected = true, focused = false, neutral = true)
    @Test fun chosenFocusedDark() = check(dark = true, selected = true, focused = true, neutral = true)
    @Test fun chosenFocusedLight() = check(dark = false, selected = true, focused = true, neutral = true)
    @Test fun restDark() = check(dark = true, selected = false, focused = false, neutral = true)
    @Test fun restLight() = check(dark = false, selected = false, focused = false, neutral = true)
    @Test fun restFocusedDark() = check(dark = true, selected = false, focused = true, neutral = true)
    @Test fun restFocusedLight() = check(dark = false, selected = false, focused = true, neutral = true)
    @Test fun tintedChosenDark() = check(dark = true, selected = true, focused = true, neutral = false)
    @Test fun tintedChosenLight() = check(dark = false, selected = true, focused = true, neutral = false)
}
