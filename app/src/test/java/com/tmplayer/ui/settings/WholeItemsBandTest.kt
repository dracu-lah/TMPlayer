package com.tmplayer.ui.settings

import androidx.compose.foundation.lazy.LazyListItemInfo
import org.junit.Assert.assertEquals
import org.junit.Test

/** The band of the television's pane that [wholeItemsOnly] draws, asked directly. */
class WholeItemsBandTest {
    private class Item(
        override val index: Int,
        override val offset: Int,
        override val size: Int,
        override val contentType: Any? = null,
    ) : LazyListItemInfo {
        override val key: Any = index
    }

    private fun band(items: List<LazyListItemInfo>, end: Int = 500): Pair<Int, Int> {
        val packed = wholeItemsBand(items, 0, end)
        return (packed shr 32).toInt() to (packed and 0xFFFFFFFFL).toInt()
    }

    @Test
    fun `whole items only, a row cut by the foot is left out`() {
        val items = listOf(Item(0, 0, 100), Item(1, 100, 100), Item(2, 200, 100), Item(3, 300, 100), Item(4, 400, 150))
        assertEquals(0 to 400, band(items))
    }

    @Test
    fun `a heading whole at the foot with its first row cut is left out with the row`() {
        // TV pass 2 (Mi TV, 2026-12-08): PRIVACY, ORDER OF ROWS stood alone over the strip.
        val items = listOf(Item(0, 0, 100), Item(1, 100, 100), Item(2, 200, 100), Item(3, 300, 40, SectionBreak), Item(4, 340, 200))
        assertEquals(0 to 300, band(items))
    }

    @Test
    fun `a heading whose first row is whole too stays`() {
        val items = listOf(Item(0, 0, 100), Item(1, 100, 100), Item(2, 200, 40, SectionBreak), Item(3, 240, 100), Item(4, 340, 200))
        assertEquals(0 to 340, band(items))
    }

    @Test
    fun `a heading ending exactly at the foot with its row below the list is left out`() {
        val items = listOf(Item(0, 0, 200), Item(1, 200, 260), Item(2, 460, 40, SectionBreak), Item(3, 500, 100))
        assertEquals(0 to 460, band(items))
    }

    @Test
    fun `a heading that is the only whole item is drawn as it is`() {
        val items = listOf(Item(0, -50, 100), Item(1, 50, 40, SectionBreak), Item(2, 90, 600))
        assertEquals(50 to 500, band(items))
    }

    @Test
    fun `a plain note at the foot is not a heading and stays`() {
        val items = listOf(Item(0, 0, 200), Item(1, 200, 200), Item(2, 400, 60, "note"), Item(3, 460, 100))
        assertEquals(0 to 460, band(items))
    }
}
