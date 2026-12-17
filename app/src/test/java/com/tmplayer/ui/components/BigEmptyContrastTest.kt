package com.tmplayer.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.tmplayer.data.Accent
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.TmSchemes
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The primary pill on an empty page ("Go to Chats") writes [Tone.onPrimaryAction] on
 * [Tone.primaryAction]. A parent text style colour once beat the button's content colour and drew a
 * white label on the white pill (Downloads, 2026-12-17); BigEmpty now passes the ink explicitly,
 * so this pins that the pair itself reads at 4.5:1 in every theme.
 */
class BigEmptyContrastTest {

    private fun ratio(a: Color, b: Color): Double {
        val hi = maxOf(a.luminance(), b.luminance()).toDouble()
        val lo = minOf(a.luminance(), b.luminance()).toDouble()
        return (hi + 0.05) / (lo + 0.05)
    }

    private fun check(name: String, dark: Boolean, black: Boolean, accent: Accent) {
        val scheme = TmSchemes.of(dark, black, accent)
        val fill = Tone.primaryActionOf(scheme)
        val ink = Tone.onPrimaryActionOf(scheme, black)
        val r = ratio(fill, ink)
        assertTrue("$name: label on pill is $r:1", r >= 4.5)
    }

    @Test fun dark() = check("dark", dark = true, black = false, accent = Accent.Default)
    @Test fun light() = check("light", dark = false, black = false, accent = Accent.Default)
    @Test fun pureBlack() = check("pure black", dark = true, black = true, accent = Accent.Default)
    @Test fun accentDark() = check("accent dark", dark = true, black = false, accent = Accent.entries.last())
    @Test fun accentLight() = check("accent light", dark = false, black = false, accent = Accent.entries.last())
}
