package com.tmplayer.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontWeight

/**
 * Manrope (SIL OFL 1.1), the face of headings and text titles. One family per platform, from
 * `displayFamily()` in each platform's own source set: the Android assets, the desktop classpath,
 * the iOS bundle; the web twin is `--font-display` in webapp/src/styles.css. The files are cut to
 * Latin, Latin Extended, Cyrillic, Greek and Vietnamese, so any other script falls back to the
 * system face per glyph.
 */
internal object DisplayFonts {
    /** The weights that ship: file `Manrope-<weight>.ttf` each. */
    val WEIGHTS = listOf(FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold, FontWeight.ExtraBold)

    fun file(weight: FontWeight) = "Manrope-${weight.weight}.ttf"
}

/**
 * [this] with Manrope on the display, headline and titleLarge styles; body, label and the smaller
 * titles stay on the system face. Apply [withFamily] after it, so the viewer's Serif or Typewriter
 * choice still wins everywhere.
 */
fun Typography.withDisplayFamily(display: androidx.compose.ui.text.font.FontFamily): Typography {
    fun androidx.compose.ui.text.TextStyle.d() = copy(fontFamily = display)
    return copy(
        displayLarge = displayLarge.d(), displayMedium = displayMedium.d(), displaySmall = displaySmall.d(),
        headlineLarge = headlineLarge.d(), headlineMedium = headlineMedium.d(), headlineSmall = headlineSmall.d(),
        titleLarge = titleLarge.d(),
    )
}
