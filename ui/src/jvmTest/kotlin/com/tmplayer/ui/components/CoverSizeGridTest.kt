package com.tmplayer.ui.components

import androidx.compose.ui.unit.dp
import com.tmplayer.data.CoverSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * How many posters go across a television's grid at each cover size (user, 2026-12-06). A
 * television is laid out 960 by 540 dp at 720p, 1080p and 4K alike (tvdpi, xhdpi and a 640 dpi
 * panel), so the grid inside the safe margins is about 864 dp wide; other widths are checked
 * too, so no size breaks on an odd screen.
 */
class CoverSizeGridTest {

    private val grid = 960.dp - 48.dp * 2

    private fun posters(width: Float, size: CoverSize) = TileGrid.posterColumns(width.dp, touch = false, landscape = true, cover = size)

    private fun wide(width: Float, size: CoverSize) = TileGrid.wideColumns(width.dp, touch = false, landscape = true, cover = size)

    @Test
    fun `Normal is the grid as it was, and the sizes order the columns`() {
        assertEquals(7, TileGrid.posterColumns(grid, touch = false, landscape = true))
        assertEquals(TileGrid.posterColumns(grid, touch = false, landscape = true), posters(grid.value, CoverSize.Normal))
        assertEquals(8, posters(grid.value, CoverSize.Compact))
        assertEquals(5, posters(grid.value, CoverSize.Large))
        assertTrue(posters(grid.value, CoverSize.Compact) > posters(grid.value, CoverSize.Normal))
        assertTrue(posters(grid.value, CoverSize.Normal) > posters(grid.value, CoverSize.Large))
    }

    @Test
    fun `Large keeps at least four posters and four wide cards across on a 1080p grid`() {
        assertTrue(posters(grid.value, CoverSize.Large) >= 4)
        assertTrue(wide(grid.value, CoverSize.Large) >= 4)
        // With the Home rail beside the grid too.
        assertTrue(posters(grid.value - 100f, CoverSize.Large) >= 4)
    }

    @Test
    fun `a phone's grid does not change with the cover size`() {
        for (size in CoverSize.entries) {
            assertEquals(TileGrid.posterColumns(360.dp, touch = true, landscape = false), TileGrid.posterColumns(360.dp, touch = true, landscape = false, cover = size))
            assertEquals(TileGrid.wideColumns(360.dp, touch = true, landscape = false), TileGrid.wideColumns(360.dp, touch = true, landscape = false, cover = size))
        }
    }

    @Test
    fun `every size fits every width without a poster under its least width, and never fewer than three across`() {
        for (size in CoverSize.entries) {
            for (width in listOf(300f, 480f, 640f, 720f, 864f, 960f, 1280f, 1600f, 2400f, 4000f)) {
                val columns = posters(width, size)
                assertTrue("$size at $width dp: $columns across", columns >= 3)
                // The tile each column gets is at least what the size asks for, wherever the floor of three did not bite.
                if (columns > 3) {
                    val tile = (width - 12f * (columns - 1)) / columns
                    assertTrue("$size at $width dp: tile $tile", tile >= 108f * size.factor - 0.01f)
                }
                assertTrue("wide $size at $width dp", wide(width, size) >= 1)
            }
        }
    }

    @Test
    fun `a wider grid shows more of the same size`() {
        for (size in CoverSize.entries) {
            var before = 0
            for (width in 300..4000 step 50) {
                val now = posters(width.toFloat(), size)
                assertTrue("$size: $now across at $width dp after $before", now >= before)
                before = now
            }
        }
    }
}
