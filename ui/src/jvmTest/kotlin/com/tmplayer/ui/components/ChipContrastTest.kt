package com.tmplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Accent
import com.tmplayer.ui.theme.FocusStyle
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.TmSchemes
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.contrastRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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

    /** The chosen chip against the page, 3 to 1 or better, whatever the accent and the theme. */
    @Test
    fun chosenStandsOffThePage() {
        for (accent in Accent.entries) {
            for ((name, dark, black) in listOf(Triple("light", false, false), Triple("dark", true, false), Triple("black", true, true))) {
                val scheme = TmSchemes.of(dark, black, accent)
                val ratio = contrastRatio(Tone.selectedFillOf(scheme), scheme.background)
                assertTrue("${accent.name} $name: $ratio", ratio >= 3f)
            }
        }
    }

    /** On a television the focused chip is told from a chosen one even where their fills match. */
    @Test
    fun televisionFocusIsNeverTheChosenLook() {
        var accent by mutableStateOf(Accent.Monochrome)
        var dark by mutableStateOf(true)
        var alike = false
        var ringed = false
        compose.setContent {
            TmMaterialTheme(dark = dark, accent = accent) {
                CompositionLocalProvider(LocalFocusStyle provides FocusStyle.tv(false)) {
                    alike = contrastRatio(Tone.focusFill, Tone.selectedFill) < LOOKALIKE
                    ringed = lookalikeRing().isSpecified
                }
            }
        }
        for (each in Accent.entries) {
            for (night in listOf(true, false)) {
                compose.runOnIdle { accent = each; dark = night }
                compose.waitForIdle()
                assertEquals("${each.name} dark=$night", alike, ringed)
                if (each == Accent.Monochrome) assertTrue("dark=$night", ringed)
            }
        }
    }

    /** The drawn proof of the same: under the remote a chip never looks like the chosen one beside it. */
    @Test
    fun televisionFocusedChipIsDrawnApartFromChosen() {
        var accent by mutableStateOf(Accent.Monochrome)
        val focus = FocusRequester()
        compose.setContent {
            TmMaterialTheme(dark = true, accent = accent) {
                CompositionLocalProvider(LocalFocusStyle provides FocusStyle.tv(false)) {
                    Column(Modifier.background(Tone.background).padding(8.dp)) {
                        TmFilterChip(selected = true, onClick = {}, label = { Text("MMMMMMMM") }, modifier = Modifier.testTag("chosen"))
                        TmFilterChip(selected = false, onClick = {}, label = { Text("MMMMMMMM") }, modifier = Modifier.focusRequester(focus).testTag("focused"))
                    }
                }
            }
        }
        compose.runOnIdle { focus.requestFocus() }
        fun drawn(tag: String) = compose.onNodeWithTag(tag).captureToImage().toPixelMap().let { map ->
            (0 until map.height).map { y -> map[map.width / 2, y] }
        }
        for (each in listOf(Accent.Monochrome, Accent.Telegram)) {
            compose.runOnIdle { accent = each }
            compose.waitForIdle()
            assertNotEquals(each.name, drawn("chosen"), drawn("focused"))
        }
    }

    /** A chip given no fill of its own takes the solid one. */
    @Test
    fun chosenByDefaultIsSolid() {
        var page = Color.Unspecified
        var solid = Color.Unspecified
        compose.setContent {
            TmMaterialTheme(dark = true) {
                page = Tone.background
                solid = Tone.selectedFill
                Box(Modifier.background(page).padding(8.dp).testTag("chip")) {
                    TmFilterChip(selected = true, onClick = {}, label = { Text("MMMMMMMM") })
                }
            }
        }
        compose.waitForIdle()
        val pixels = compose.onNodeWithTag("chip").captureToImage().toPixelMap()
        val seen = HashMap<Color, Int>()
        for (x in pixels.width / 4 until pixels.width * 3 / 4) {
            for (y in pixels.height / 3 until pixels.height * 2 / 3) seen.merge(pixels[x, y], 1, Int::plus)
        }
        val fill = seen.maxBy { it.value }.key
        assertEquals(solid, fill)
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
