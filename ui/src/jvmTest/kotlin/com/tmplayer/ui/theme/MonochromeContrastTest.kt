package com.tmplayer.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.test.junit4.createComposeRule
import com.tmplayer.data.Accent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * T0.2 and T0.3: Monochrome keeps focus rings, progress fills and link text readable across dark,
 * pure black, light and TV (3:1 non-text, 4.5:1 link text) against background, surface,
 * surfaceHigh and hero/card art scrims, and the primaryAction / selectedFill roles stay near-white
 * (#F2F4F5) on dark/black and near-black on light whatever the accent.
 */
class MonochromeContrastTest {

    @get:Rule
    val compose = createComposeRule()

    private data class Mode(val name: String, val dark: Boolean, val black: Boolean, val tv: Boolean)

    private val modes = listOf(
        Mode("dark", dark = true, black = false, tv = false),
        Mode("black", dark = true, black = true, tv = false),
        Mode("light", dark = false, black = false, tv = false),
        Mode("tv-dark", dark = true, black = false, tv = true),
        Mode("tv-black", dark = true, black = true, tv = true),
        Mode("tv-light", dark = false, black = false, tv = true),
    )

    private fun atLeast(what: String, minRatio: Float, a: Color, b: Color) {
        val got = contrastRatio(a, b)
        assertTrue("$what: got $got, wanted >= $minRatio", got >= minRatio)
    }

    /**
     * Grounds a focus ring, progress fill or link text sits on: background, surface
     * (surfaceContainerLow), surfaceHigh (surfaceContainerHigh), and the hero foot scrim at 0.84
     * (Scrims.LongCurve text zone) composited over both pure white and pure black artwork.
     */
    private fun grounds(s: ColorScheme): List<Pair<String, Color>> = listOf(
        "background" to s.background,
        "surface" to s.surfaceContainerLow,
        "surfaceHigh" to s.surfaceContainerHigh,
        "heroScrimOnWhite" to s.background.copy(alpha = 0.84f).compositeOver(Color.White),
        "heroScrimOnBlack" to s.background.copy(alpha = 0.84f).compositeOver(Color.Black),
    )

    @Test
    fun monochromeFocusProgressAndLinksClearTargetsAcrossDarkBlackLightAndTv() {
        for (mode in modes) {
            val s = TmSchemes.of(dark = mode.dark, black = mode.black, accent = Accent.Monochrome)
            for ((groundName, ground) in grounds(s)) {
                // Tile / unfilled focus ring (Tone.accent / FocusRole.Tile) >= 3:1
                val tileRing = FocusPalette.ringFor(FocusRole.Tile, s, mode.dark)
                atLeast("${mode.name} tile focus ring on $groundName", 3f, tileRing, ground)

                // TV focus fill (and dark phone focus fill) >= 3:1; in light touch mode the ring provides the 3:1 edge.
                val focusEdge = if (mode.tv || mode.dark) {
                    FocusPalette.fill(s, mode.dark, mode.tv)
                } else {
                    FocusPalette.ring(s, mode.dark)
                }
                atLeast("${mode.name} focus indicator on $groundName", 3f, focusEdge, ground)

                // Surface / hero progress fill (s.primary) >= 3:1
                atLeast("${mode.name} progress fill on $groundName", 3f, s.primary, ground)

                // Link text (s.primary) >= 4.5:1
                atLeast("${mode.name} link text on $groundName", 4.5f, s.primary, ground)
            }

            // Card art scrim (Scrims.cardFoot is black in both dark and light themes):
            // ProgressLine and PillProgress draw s.primary in dark and s.inversePrimary in light.
            val cardProgressFill = if (mode.dark) s.primary else s.inversePrimary
            for ((artName, art) in listOf("whiteArt" to Color.White, "blackArt" to Color.Black)) {
                val cardScrim = Color.Black.copy(alpha = 0.72f).compositeOver(art)
                atLeast("${mode.name} card progress fill on $artName", 3f, cardProgressFill, cardScrim)
            }
        }
    }

    @Test
    fun primaryActionAndSelectedRolesStayNeutralAndReadableRegardlessOfAccent() {
        for (accent in Accent.entries) {
            for (mode in modes) {
                val s = TmSchemes.of(dark = mode.dark, black = mode.black, accent = accent)
                val primaryFill = Tone.primaryActionOf(s)
                val primaryInk = Tone.onPrimaryActionOf(s, pureBlack = mode.dark && mode.black)
                val selectedFill = Tone.selectedFillOf(s)
                val selectedInk = Tone.onSelectedOf(s, pureBlack = mode.dark && mode.black)

                atLeast("${accent.name} ${mode.name} primaryAction ink on fill", 4.5f, primaryInk, primaryFill)
                atLeast("${accent.name} ${mode.name} selectedFill ink on fill", 4.5f, selectedInk, selectedFill)

                if (mode.dark) {
                    // Must use #F2F4F5, never glaring #FFFFFF, even on pure black.
                    assertEquals(Color(0xFFF2F4F5), primaryFill)
                    assertEquals(Color(0xFFF2F4F5), selectedFill)
                    assertEquals(Color(0xFF0C0E10), primaryInk)
                    assertEquals(Color(0xFF0C0E10), selectedInk)
                } else {
                    assertEquals(Color(0xFF171C1F), primaryFill)
                    assertEquals(Color(0xFF171C1F), selectedFill)
                    assertEquals(Color(0xFFF6FAFD), primaryInk)
                    assertEquals(Color(0xFFF6FAFD), selectedInk)
                }

                for (surface in listOf(s.background, s.surfaceContainerLow, s.surfaceContainerHigh)) {
                    atLeast("${accent.name} ${mode.name} selectedFill on surface", 3f, selectedFill, surface)
                }
            }
        }
    }

    @Test
    fun composedToneRolesMatchPurePaletteAndKeepTvFocusFillSeparate() {
        var darkAction = Color.Unspecified
        var darkOnAction = Color.Unspecified
        var blackAction = Color.Unspecified
        var blackOnAction = Color.Unspecified
        var lightAction = Color.Unspecified
        var lightSelected = Color.Unspecified
        var redDarkFocusFill = Color.Unspecified
        var redDarkPrimaryAction = Color.Unspecified

        compose.setContent {
            TmMaterialTheme(dark = true, black = false, accent = Accent.Monochrome) {
                darkAction = Tone.primaryAction
                darkOnAction = Tone.onPrimaryAction
            }
            TmMaterialTheme(dark = true, black = true, accent = Accent.Red) {
                blackAction = Tone.primaryAction
                blackOnAction = Tone.onPrimaryAction
                redDarkFocusFill = Tone.focusFill
                redDarkPrimaryAction = Tone.primaryAction
            }
            TmMaterialTheme(dark = false, black = false, accent = Accent.Telegram) {
                lightAction = Tone.primaryAction
                lightSelected = Tone.selectedFill
            }
        }
        compose.waitForIdle()

        assertEquals(Color(0xFFF2F4F5), darkAction)
        assertEquals(Color(0xFF0C0E10), darkOnAction)
        assertEquals(Color(0xFFF2F4F5), blackAction)
        assertEquals(Color(0xFF0C0E10), blackOnAction)
        assertEquals(Color(0xFF171C1F), lightAction)
        assertEquals(Color(0xFF171C1F), lightSelected)
        // Accent still drives focusFill while primaryAction stays near-white.
        assertEquals(Color(0xFFE50914), redDarkFocusFill)
        assertEquals(Color(0xFFF2F4F5), redDarkPrimaryAction)
    }
}
