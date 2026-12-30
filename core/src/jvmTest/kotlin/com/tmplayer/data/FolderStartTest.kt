package com.tmplayer.data

import kotlin.test.Test
import kotlin.test.assertEquals

class FolderStartTest {

    private fun target(openOn: Int, hidden: Set<Int> = emptySet(), locked: Boolean = false) =
        HomeLayout.startTarget(openOn, present = setOf(5), hidden = hidden, locked = locked)

    @Test
    fun `a folder that is there opens`() {
        assertEquals(5, target(5))
        assertEquals(HomeLayout.OPEN_CHATS, target(HomeLayout.OPEN_CHATS))
    }

    @Test
    fun `Chats is Home while the tab asks or is hidden`() {
        assertEquals(HomeLayout.OPEN_HOME, HomeLayout.startTarget(HomeLayout.OPEN_CHATS, emptySet(), emptySet(), false, chatsShown = false))
        assertEquals(5, HomeLayout.startTarget(5, setOf(5), emptySet(), false, chatsShown = false))
    }

    @Test
    fun `gone, hidden or locked is Home`() {
        assertEquals(HomeLayout.OPEN_HOME, target(9))
        assertEquals(HomeLayout.OPEN_HOME, target(5, hidden = setOf(5)))
        assertEquals(HomeLayout.OPEN_HOME, target(5, locked = true))
    }

    @Test
    fun `a damaged stored value is Home`() {
        assertEquals(HomeLayout.OPEN_HOME, HomeLayout.of(null, null, null, null, openOn = -7).openOn)
        assertEquals(emptySet(), HomeLayout.of(null, null, null, null, hidden = "x,,-2, ").hidden)
    }
}
