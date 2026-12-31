package com.tmplayer.ui.components

import com.tmplayer.ui.icons.TmIcons
import org.junit.Assert.assertEquals
import org.junit.Test

/** The cards of a held menu: by group, and Remove never shares one. */
class MenuGroupsTest {
    private fun line(group: Int = 0, destructive: Boolean = false) =
        MenuAction("line", TmIcons.Play, destructive = destructive, group = group) {}

    /** How many lines each card holds, top to bottom. */
    private fun cards(vararg lines: MenuAction): List<Int> {
        val places = menuPlaces(lines.toList())
        val sizes = mutableListOf<Int>()
        var size = 0
        places.forEach { place ->
            size++
            if (place.last) {
                sizes += size
                size = 0
            }
        }
        return sizes
    }

    @Test
    fun `one group is one card`() {
        assertEquals(listOf(3), cards(line(), line(), line()))
        assertEquals(listOf(1), cards(line()))
    }

    @Test
    fun `a new card starts where the group changes`() {
        assertEquals(listOf(2, 2, 1), cards(line(0), line(0), line(1), line(1), line(2)))
    }

    @Test
    fun `Remove never shares a card with another action`() {
        assertEquals(listOf(2, 1), cards(line(), line(), line(destructive = true)))
        assertEquals(listOf(1, 1, 1), cards(line(2), line(2, destructive = true), line(2)))
        assertEquals(listOf(1, 1), cards(line(destructive = true), line(destructive = true)))
    }
}
