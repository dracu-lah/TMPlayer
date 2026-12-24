package com.tmplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.Test
import org.junit.Assert.assertEquals

class WholeWordsTest {

    /** Ten pixels a character. */
    private fun fit(text: String, room: Float) = fitWholeWords(text, room) { it.length * 10f }

    @get:org.junit.Rule
    val compose = androidx.compose.ui.test.junit4.createComposeRule()

    @Test
    fun `a tile's name breaks between words only, drawn`() {
        val name = "MollywoodSearchBot"
        compose.setContent {
            com.tmplayer.ui.theme.TmMaterialTheme(dark = true) {
                androidx.compose.foundation.layout.Row(
                    androidx.compose.ui.Modifier
                        .background(com.tmplayer.ui.theme.Tone.background)
                        .testTag("stage"),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(24.dp),
                ) {
                    val style = androidx.compose.material3.MaterialTheme.typography.labelLarge
                    androidx.compose.material3.Text(name, androidx.compose.ui.Modifier.width(80.dp), style = style, color = com.tmplayer.ui.theme.Tone.text, maxLines = 2)
                    WholeWordsText(name, 80.dp, style, com.tmplayer.ui.theme.Tone.text, androidx.compose.ui.Modifier.width(80.dp))
                    WholeWordsText("Kunchacko Boban", 80.dp, style, com.tmplayer.ui.theme.Tone.text, androidx.compose.ui.Modifier.width(80.dp))
                }
            }
        }
        val bitmap = compose.onNodeWithTag("stage").captureToImage().asSkiaBitmap()
        val data = org.jetbrains.skia.Image.makeFromBitmap(bitmap).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!
        java.io.File("build/review").apply { mkdirs() }.resolve("whole-words.png").writeBytes(data.bytes)
    }

    @Test
    fun `short words are left alone`() {
        assertEquals("one two three" to 1f, fit("one two three", 60f))
    }

    @Test
    fun `a long word makes the name smaller, within reason`() {
        val (shown, scale) = fit("The Mollywood", 80f)
        assertEquals("The Mollywood", shown)
        assertEquals(true, scale < 1f && scale >= WHOLE_WORD_MIN_SCALE && 90f * scale <= 80f)
    }

    @Test
    fun `a word too long even then ends with dots`() {
        val (shown, scale) = fit("MollywoodSearchBot here", 80f)
        assertEquals(WHOLE_WORD_MIN_SCALE, scale)
        assertEquals("Mollywood\u2026 here", shown)
    }

    @Test
    fun `a hyphen is a break, and unspaced scripts are left to the engine`() {
        assertEquals("Anne-Marie" to 1f, fit("Anne-Marie", 60f))
        val cjk = "\u4e00".repeat(30)
        assertEquals(cjk to 1f, fit(cjk, 60f))
    }

    @Test
    fun `garbage does not throw`() {
        for (text in listOf("", " ", "----", "\ud83c\udfac".repeat(20), "\u0000".repeat(50))) {
            fit(text, 0f)
            fit(text, 1f)
        }
    }
}
