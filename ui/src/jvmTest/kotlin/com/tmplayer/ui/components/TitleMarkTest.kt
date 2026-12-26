package com.tmplayer.ui.components

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.TmType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleMarkTest {

    @Test
    fun `the step follows the length, in four steps that only get smaller`() {
        val names = listOf("Up", "A Quiet Place Part Two", "The Lord of the Rings: The Fellowship", "x".repeat(80))
        assertEquals(listOf(0, 1, 2, 3), names.map { TitleMarkRules.step(it) })
        for (box in MarkBox.entries) {
            val sizes = names.map { TitleMarkRules.size(it, box).value }
            assertEquals(sizes.sortedDescending(), sizes)
            // A card has three: its longest names stop at the television's floor.
            assertEquals(if (box == MarkBox.Card) 3 else 4, sizes.toSet().size)
        }
    }

    @Test
    fun `no name on a card is set under the television's smallest size`() {
        for (length in listOf(4, 20, 40, 120)) {
            assertTrue(TitleMarkRules.size("x".repeat(length), MarkBox.Card).value >= 14f)
        }
    }

    @Test
    fun `a wide script counts twice, so a short Japanese title is not set as big as a short Latin one`() {
        assertTrue(TitleMarkRules.step("千と千尋の神隠しと") > TitleMarkRules.step("Spirited"))
    }

    @Test
    fun `the name is set as written, with a bracketed year left off`() {
        assertEquals("Spirited Away", TitleMarkRules.cleaned("  Spirited   Away (2001) "))
        assertEquals("Blade Runner 2049", TitleMarkRules.cleaned("Blade Runner 2049"))
        assertEquals("the quiet one", TitleMarkRules.cleaned("the quiet one [1999]"))
    }

    @Test
    fun `a name with nothing to set is left to the designed cover`() {
        assertFalse(TitleMarkRules.markable("🎬🎬"))
        assertFalse(TitleMarkRules.markable("  (2019) "))
        assertTrue(TitleMarkRules.markable("300"))
    }

    @Test
    fun `tracking is one percent tight, and none for joined or marked scripts and right to left`() {
        assertEquals((-0.01).em, TitleMarkRules.tracking("Loki", rtl = false))
        assertEquals(0.em, TitleMarkRules.tracking("Loki", rtl = true))
        assertEquals(0.em, TitleMarkRules.tracking("لوكي", rtl = false))
        assertEquals(0.em, TitleMarkRules.tracking("ロキ", rtl = false))
        assertEquals(0.em, TitleMarkRules.tracking("लोकी", rtl = false))
    }

    /** [name] laid out the way [TitleMark] sets it, in a box [width] px wide. */
    private fun lay(name: String, box: MarkBox, width: Int, rtl: Boolean = false): TextLayoutResult {
        var out: TextLayoutResult? = null
        val scene = ImageComposeScene(width, 600, Density(1f)) {
            CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                TmMaterialTheme(dark = true) {
                    val text = TitleMarkRules.cleaned(name)
                    val style: TextStyle = TmType.mark.copy(
                        fontSize = TitleMarkRules.size(text, box),
                        letterSpacing = TitleMarkRules.tracking(text, rtl),
                        lineBreak = androidx.compose.ui.text.style.LineBreak.Heading,
                    )
                    val measurer = rememberTextMeasurer()
                    out = measurer.measure(
                        text, style, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        maxLines = TitleMarkRules.MAX_LINES, constraints = Constraints(maxWidth = width),
                    )
                    TitleMark(name, box)
                }
            }
        }
        try {
            scene.render(0)
        } finally {
            scene.close()
        }
        return checkNotNull(out)
    }

    @Test
    fun `a 300 character title is cut at two lines with an ellipsis`() {
        val layout = lay("Lorem ipsum dolor sit amet ".repeat(12).take(300), MarkBox.Card, width = 360)
        assertEquals(TitleMarkRules.MAX_LINES, layout.lineCount)
        assertTrue(layout.didOverflowHeight)
    }

    @Test
    fun `a short title stays on one line, and an Arabic one on a right to left page too, untracked`() {
        assertEquals(1, lay("Loki", MarkBox.Hero, width = 600).lineCount)
        val arabic = lay("لوكي", MarkBox.Hero, width = 600, rtl = true)
        assertEquals(1, arabic.lineCount)
        // A right to left page takes no negative tracking, which would narrow the box below the word and wrap it.
        assertEquals(0.em, arabic.layoutInput.style.letterSpacing)
    }
}
