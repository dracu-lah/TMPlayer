package com.tmplayer.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Accent
import com.tmplayer.ui.components.SETTING_TILE_DISABLED_ALPHA
import com.tmplayer.ui.components.SettingTileGlyph
import com.tmplayer.ui.components.SettingTileGlyphTv
import com.tmplayer.ui.components.SettingTileSize
import com.tmplayer.ui.components.SettingTileSizeTv
import com.tmplayer.ui.components.folderRestColors
import com.tmplayer.ui.components.tile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tile palette (UI refresh, UR-D0): white on every fill passes AA, every fill holds 3:1 on the
 * card in light, dark and pure black (the tick ring, the donut slice), and the measured ratios of
 * the plan's table are what the code computes.
 */
class TileHuesContrastTest {

    private val dark = TmSchemes.of(dark = true, black = false, accent = Accent.Telegram)
    private val light = TmSchemes.of(dark = false, black = false, accent = Accent.Telegram)
    private val black = TmSchemes.of(dark = true, black = true, accent = Accent.Telegram)

    @Test
    fun `there are twelve hues with the plan's fills`() {
        assertEquals(12, TileHue.entries.size)
        assertEquals(Color(0xFF1A72E8), TileHue.Blue.fill)
        assertEquals(Color(0xFFE42628), TileHue.Red.fill)
        assertEquals(Color(0xFF6A7888), TileHue.Slate.fill)
        assertEquals(TileHue.entries.size, TileHue.entries.map { it.fill }.toSet().size)
    }

    @Test
    fun `white on every fill passes AA`() {
        for (hue in TileHue.entries) {
            val got = contrastRatio(hue.glyph, hue.fill)
            assertTrue("${hue.name} white: $got", got >= 4.5f)
        }
    }

    @Test
    fun `every fill holds 3 to 1 on the card in light, dark and pure black`() {
        for (hue in TileHue.entries) {
            for ((mode, scheme) in listOf("light" to light, "dark" to dark, "black" to black)) {
                for (card in listOf(scheme.surfaceContainerLow, Tone.groupCardOf(scheme, mode != "light"))) {
                    val got = contrastRatio(hue.fill, card)
                    assertTrue("${hue.name} on $mode card: $got", got >= 3f)
                }
            }
        }
    }

    @Test
    fun `the measured table holds within 0,02`() {
        // hue to (white on fill, fill on dark surface, fill on light surface), from the plan.
        val table = mapOf(
            TileHue.Blue to Triple(4.55f, 3.92f, 4.12f),
            TileHue.Sky to Triple(4.53f, 3.94f, 4.09f),
            TileHue.Cyan to Triple(4.55f, 3.91f, 4.12f),
            TileHue.Teal to Triple(4.53f, 3.93f, 4.10f),
            TileHue.Green to Triple(4.50f, 3.96f, 4.07f),
            TileHue.Amber to Triple(4.55f, 3.92f, 4.12f),
            TileHue.Orange to Triple(4.52f, 3.94f, 4.09f),
            TileHue.Red to Triple(4.56f, 3.91f, 4.12f),
            TileHue.Pink to Triple(4.50f, 3.96f, 4.07f),
            TileHue.Violet to Triple(4.53f, 3.93f, 4.10f),
            TileHue.Indigo to Triple(4.50f, 3.96f, 4.07f),
            TileHue.Slate to Triple(4.51f, 3.95f, 4.08f),
        )
        assertEquals(TileHue.entries.toSet(), table.keys)
        for ((hue, want) in table) {
            assertEquals("${hue.name} white", want.first, contrastRatio(hue.glyph, hue.fill), 0.02f)
            assertEquals("${hue.name} dark", want.second, contrastRatio(hue.fill, dark.surfaceContainerLow), 0.02f)
            assertEquals("${hue.name} light", want.third, contrastRatio(hue.fill, light.surfaceContainerLow), 0.02f)
        }
    }

    @Test
    fun `the section header's words read on the page in every accent and theme, falling back to the text colour`() {
        var fellBack = 0
        for (accent in Accent.entries) {
            for ((mode, isDark, isBlack) in listOf(Triple("light", false, false), Triple("dark", true, false), Triple("black", true, true))) {
                val s = TmSchemes.of(isDark, isBlack, accent)
                val colour = headerTextColor(s.primary, s.background, s.onBackground)
                val got = contrastRatio(colour, s.background)
                assertTrue("$accent $mode: $got", got >= 4.5f)
                if (colour == s.onBackground && colour != s.primary) fellBack++
            }
        }
        assertTrue("some accent should need the fallback", fellBack > 0)
        assertEquals(Color.Black, headerTextColor(Color.Yellow, Color.White, Color.Black))
        assertEquals(Color.Blue, headerTextColor(Color.Blue, Color.White, Color.Black))
    }

    @Test
    fun `the tile's sizes and alpha are the plan's`() {
        assertEquals(36.dp, SettingTileSize)
        assertEquals(40.dp, SettingTileSizeTv)
        assertEquals(20.dp, SettingTileGlyph)
        assertEquals(24.dp, SettingTileGlyphTv)
        assertEquals(0.38f, SETTING_TILE_DISABLED_ALPHA, 0f)
    }

    @Test
    fun `a folder tile's white glyph reads at rest and lit`() {
        for (hue in com.tmplayer.data.FolderHue.entries) {
            val fill = hue.tile.fill
            for (rest in folderRestColors(fill)) {
                val got = contrastRatio(Color.White, rest)
                assertTrue("${hue.name} at rest: $got", got >= 7.4f)
            }
            assertTrue("${hue.name} lit", contrastRatio(Color.White, fill) >= 4.5f)
        }
    }
}
