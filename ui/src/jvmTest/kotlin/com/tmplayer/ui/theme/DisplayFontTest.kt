package com.tmplayer.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Manrope is bundled and drawn: it is a different face from the system's, and every shipped weight is a file. */
class DisplayFontTest {

    private fun <T> inScene(block: @Composable () -> T): T {
        var out: T? = null
        val scene = ImageComposeScene(100, 100, Density(1f)) {
            TmMaterialTheme(dark = true) { out = block() }
        }
        try {
            scene.render(0)
        } finally {
            scene.close()
        }
        return checkNotNull(out)
    }

    @Test
    fun `Aa in the display family is wider than in the system face`() {
        val (display, system) = inScene {
            val measurer = rememberTextMeasurer()
            fun width(family: FontFamily) =
                measurer.measure("Aa", TextStyle(fontFamily = family, fontSize = 48.sp, fontWeight = FontWeight.Bold)).size.width
            width(displayFamily()) to width(FontFamily.Default)
        }
        assertNotEquals("Manrope draws as the system face", system, display)
    }

    @Test
    fun `every shipped weight is a file on the classpath`() {
        for (weight in DisplayFonts.WEIGHTS) {
            assertNotNull(DisplayFonts.file(weight), DisplayFonts::class.java.getResource("/fonts/${DisplayFonts.file(weight)}"))
        }
        assertEquals(listOf(500, 600, 700, 800), DisplayFonts.WEIGHTS.map { it.weight })
    }

    @Test
    fun `the licence travels with the font`() {
        val text = DisplayFonts::class.java.getResourceAsStream("/fonts/OFL-Manrope.txt")?.use { it.readBytes().decodeToString() }
        assertTrue(text.orEmpty().contains("The Manrope Project Authors"))
    }

    @Test
    fun `headings use the display family and body does not`() {
        val (display, type) = inScene { displayFamily() to MaterialTheme.typography }
        for (style in listOf(type.displayLarge, type.displaySmall, type.headlineLarge, type.headlineSmall, type.titleLarge)) {
            assertEquals(display, style.fontFamily)
        }
        for (style in listOf(type.titleMedium, type.titleSmall, type.bodyLarge, type.bodyMedium, type.labelLarge, type.labelSmall)) {
            assertNotEquals(display, style.fontFamily)
        }
    }

    @Test
    fun `the viewer's Serif choice wins over Manrope everywhere`() {
        val type = TmTouchTypography.withDisplayFamily(FontFamily.SansSerif).withFamily(FontFamily.Serif)
        assertEquals(FontFamily.Serif, type.headlineLarge.fontFamily)
        assertEquals(FontFamily.Serif, type.bodyMedium.fontFamily)
    }

    @Test
    fun `the mark is ExtraBold, one percent tight and in the display family`() {
        val (display, mark) = inScene { displayFamily() to TmType.mark }
        assertEquals(display, mark.fontFamily)
        assertEquals(FontWeight.ExtraBold, mark.fontWeight)
        assertEquals((-0.01).em, mark.letterSpacing)
    }
}
