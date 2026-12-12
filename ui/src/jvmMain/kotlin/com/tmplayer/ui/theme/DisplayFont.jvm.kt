package com.tmplayer.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.Font

private object Display {
    /** Read once off the classpath; a missing file leaves the system face rather than failing. */
    val family: FontFamily by lazy {
        val fonts = DisplayFonts.WEIGHTS.mapNotNull { weight ->
            Display::class.java.getResourceAsStream("/fonts/${DisplayFonts.file(weight)}")?.use { it.readBytes() }
                ?.let { Font("Manrope-${weight.weight}", it, weight) }
        }
        if (fonts.isEmpty()) FontFamily.Default else FontFamily(fonts)
    }
}

/** Manrope from the classpath (`fonts/Manrope-<weight>.ttf` in :ui's resources). */
@Composable
fun displayFamily(): FontFamily = Display.family
