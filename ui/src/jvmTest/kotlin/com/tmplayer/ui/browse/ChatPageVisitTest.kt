package com.tmplayer.ui.browse

import org.junit.Assert.assertEquals
import org.junit.Test

/** The Chats page's chip and folder last one visit: defaults on a fresh start and after two minutes away. */
class ChatPageVisitTest {
    private val chosen = ChatPageChoice(ChatFilter.Unread, folder = 7)
    private val start = 1_000_000L

    private fun visit() = ChatPageVisit().also { it.choice = chosen }

    @Test
    fun `a fresh start is on All chats and All`() {
        assertEquals(ChatPageChoice(ChatFilter.All, folder = null), ChatPageVisit().choice)
    }

    @Test
    fun `up to two minutes away keeps the choice, longer drops it`() {
        for ((away, kept) in listOf(0L to true, 119_000L to true, SearchLifetime.AWAY_LIMIT_MS to true, SearchLifetime.AWAY_LIMIT_MS + 1 to false, -5L to false)) {
            val visit = visit()
            visit.appLeft(start)
            visit.appBack(start + away)
            assertEquals("away $away", if (kept) chosen else ChatPageChoice(), visit.choice)
            assertEquals("away $away", if (kept) 0 else 1, visit.expiries)
        }
    }

    @Test
    fun `back without having left changes nothing, and the first leave is the one counted`() {
        val visit = visit()
        visit.appBack(start)
        assertEquals(chosen, visit.choice)
        visit.appLeft(start)
        visit.appLeft(start + 100_000)
        visit.appBack(start + 150_000)
        assertEquals(ChatPageChoice(), visit.choice)
    }

    @Test
    fun `leaving for an outside player TMPlayer opened is not away, until the app is in use again`() {
        val visit = visit()
        visit.handedOver()
        visit.appLeft(start)
        visit.appBack(start + 3_600_000)
        assertEquals(chosen, visit.choice)
        visit.resumed()
        visit.appLeft(start)
        visit.appBack(start + 3_600_000)
        assertEquals(ChatPageChoice(), visit.choice)
    }
}
