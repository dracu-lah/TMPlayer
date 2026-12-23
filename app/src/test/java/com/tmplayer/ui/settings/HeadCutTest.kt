package com.tmplayer.ui.settings

import androidx.compose.foundation.lazy.LazyListItemInfo
import org.junit.Assert.assertEquals
import org.junit.Test

/** How much of the television's pane [wholeItemsAtHead] leaves out under the header, asked directly. */
class HeadCutTest {
    private class Item(override val index: Int, override val offset: Int, override val size: Int) : LazyListItemInfo {
        override val key: Any = index
    }

    private fun cut(vararg items: LazyListItemInfo) = headCut(items.toList(), 0, 500)

    @Test
    fun `a row cut by the head is left out, one cut by the foot is not`() {
        assertEquals(50, cut(Item(0, -50, 100), Item(1, 60, 100), Item(2, 450, 100)))
    }

    @Test
    fun `rows that start on the head cut nothing`() {
        assertEquals(0, cut(Item(0, 0, 100), Item(1, 100, 100), Item(2, 450, 100)))
    }

    @Test
    fun `an item taller than the list, and a list with no whole item, are drawn as they are`() {
        assertEquals(0, cut(Item(0, -50, 700)))
        assertEquals(0, cut(Item(0, -550, 600), Item(1, 60, 100)))
        assertEquals(0, cut(Item(0, -50, 100), Item(1, 50, 600)))
        assertEquals(0, cut())
    }
}
