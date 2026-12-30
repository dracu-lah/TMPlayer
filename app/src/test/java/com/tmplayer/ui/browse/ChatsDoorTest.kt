package com.tmplayer.ui.browse

import com.tmplayer.data.ChatsTab
import com.tmplayer.data.ChatsUnlock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The one way to the Chats page, the net under it, and what each leaves of the bar and the pager. */
class ChatsDoorTest {

    private val home = BrowseSection.of(BrowseTab.Home)
    private val chats = BrowseSection.of(BrowseTab.Chats)

    @Before
    @After
    fun lock() = ChatsUnlock.lock()

    private class Route(val tab: ChatsTab, val unlocked: Boolean, val asks: Boolean, val opens: BrowseTab?)

    private val routes = listOf(
        Route(ChatsTab.Shown, false, asks = false, opens = BrowseTab.Chats),
        Route(ChatsTab.Pin, false, asks = true, opens = null),
        Route(ChatsTab.Pin, true, asks = false, opens = BrowseTab.Chats),
        Route(ChatsTab.Hidden, false, asks = false, opens = BrowseTab.Home),
        Route(ChatsTab.Hidden, true, asks = false, opens = BrowseTab.Home),
    )

    @Test
    fun `a press on Chats does what the setting says`() {
        for (route in routes) {
            ChatsUnlock.lock()
            if (route.unlocked) ChatsUnlock.unlock()
            val door = ChatsDoor().apply { mode = route.tab }
            var shown: BrowseSection? = null
            door.go(chats) { shown = it }
            val case = "${route.tab} unlocked=${route.unlocked}"
            assertEquals(case, route.asks, door.asking)
            assertEquals(case, route.opens?.let { BrowseSection.of(it) }, shown)
        }
    }

    @Test
    fun `every other section goes straight through`() {
        val door = ChatsDoor().apply { mode = ChatsTab.Pin }
        for (tab in BrowseTab.entries.filter { it != BrowseTab.Chats }) {
            var shown: BrowseSection? = null
            door.go(BrowseSection.of(tab)) { shown = it }
            assertEquals(BrowseSection.of(tab), shown)
            assertFalse(door.asking)
        }
    }

    @Test
    fun `the PIN opens the page once and Cancel changes nothing`() {
        val door = ChatsDoor().apply { mode = ChatsTab.Pin }
        var shown = 0
        door.go(chats) { shown++ }
        door.drop()
        door.pass()
        assertEquals(0, shown)
        assertFalse(ChatsUnlock.unlocked.value)
        door.go(chats) { shown++ }
        door.pass()
        door.pass()
        assertEquals(1, shown)
        assertTrue(ChatsUnlock.unlocked.value)
    }

    @Test
    fun `a saved or left open Chats page is drawn as Home while it may not be open`() {
        val locked = chatsAccess(ChatsTab.Pin, unlocked = false, safeMode = false)
        assertEquals(home, netted(chats, locked))
        assertNull(netted(null, locked))
        assertEquals(chats, netted(chats, chatsAccess(ChatsTab.Pin, unlocked = true, safeMode = false)))
        assertEquals(home, netted(chats, chatsAccess(ChatsTab.Hidden, unlocked = true, safeMode = false)))
        assertEquals(chats, netted(chats, chatsAccess(ChatsTab.Shown, unlocked = false, safeMode = false)))
    }

    @Test
    fun `after a crash loop a hidden page opens and a locked one still asks`() {
        val hidden = chatsAccess(ChatsTab.Hidden, unlocked = false, safeMode = true)
        assertEquals(ChatsAccess(inBar = false, open = true), hidden)
        assertFalse(chatsAccess(ChatsTab.Pin, unlocked = false, safeMode = true).open)
    }

    @Test
    fun `the pager has no page beside Home while Chats may not be open`() {
        assertNull(swipePage(chats, chatsOpen = false))
        assertEquals(1, swipePage(chats, chatsOpen = true))
        assertEquals(0, swipePage(home, chatsOpen = false))
    }
}
