package com.tmplayer.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChatsTabTest {

    @Test
    fun `each choice reads back as itself`() {
        assertEquals(listOf(null, "pin", "hidden"), ChatsTab.entries.map { it.stored })
        for (tab in ChatsTab.entries) assertEquals(tab, ChatsTab.of(tab.stored))
    }

    @Test
    fun `a damaged or later value is shown`() {
        for (junk in listOf("", " ", "shown", "Pin", "PIN", "Hidden", "hidden ", "pin\u0000", "locked", "true", "1", "h".repeat(100_000))) {
            assertEquals(ChatsTab.Shown, ChatsTab.of(junk), junk.take(20))
        }
    }

    @Test
    fun `every mode, PIN and visit`() {
        data class Case(val chosen: ChatsTab, val pinSet: Boolean, val unlocked: Boolean, val works: ChatsTab, val way: ChatsWay)
        val cases = listOf(
            Case(ChatsTab.Shown, false, false, ChatsTab.Shown, ChatsWay.Open),
            Case(ChatsTab.Shown, true, false, ChatsTab.Shown, ChatsWay.Open),
            Case(ChatsTab.Shown, true, true, ChatsTab.Shown, ChatsWay.Open),
            Case(ChatsTab.Pin, false, false, ChatsTab.Shown, ChatsWay.Open),
            Case(ChatsTab.Pin, true, false, ChatsTab.Pin, ChatsWay.Ask),
            Case(ChatsTab.Pin, true, true, ChatsTab.Pin, ChatsWay.Open),
            Case(ChatsTab.Hidden, false, false, ChatsTab.Hidden, ChatsWay.Away),
            Case(ChatsTab.Hidden, true, false, ChatsTab.Hidden, ChatsWay.Away),
            Case(ChatsTab.Hidden, true, true, ChatsTab.Hidden, ChatsWay.Away),
        )
        for (case in cases) {
            val works = ChatsTab.effective(case.chosen, case.pinSet)
            assertEquals(case.works, works, case.toString())
            assertEquals(case.way, ChatsTab.way(works, case.unlocked), case.toString())
        }
    }

    @Test
    fun `leaving the app ends the visit`() {
        ChatsUnlock.unlock()
        assertTrue(ChatsUnlock.unlocked.value)
        SettingsUnlock.appLeft()
        assertFalse(ChatsUnlock.unlocked.value)
    }
}
