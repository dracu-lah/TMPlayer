package com.tmplayer.desktop.os

import com.tmplayer.desktop.ui.QuitGuard
import com.tmplayer.desktop.ui.ShellKeys
import com.tmplayer.i18n.L
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MacMenuTest {

    private val lines = MacMenu.menus().flatMap { it.second }

    @Test
    fun `every line is there once`() {
        assertEquals(MacMenu.Item.entries, lines.map { it.first })
    }

    @Test
    fun `the lines with a key read as the shortcut table has them`() {
        val table = ShellKeys.groups(mac = true).flatMap { it.second }.toMap()
        for (item in listOf(MacMenu.Item.Settings, MacMenu.Item.Search, MacMenu.Item.Refresh, MacMenu.Item.FullScreen)) {
            val label = lines.single { it.first == item }.second
            assertTrue("$item: $label", label in table)
        }
        assertEquals("${L.keysCmd}+,", table[lines.single { it.first == MacMenu.Item.Settings }.second])
    }

    @Test
    fun `quit asks only while a download runs and was not waved off`() {
        var running = 0
        var skip = false
        val guard = QuitGuard({ running }, { skip }, {}, {})
        assertFalse(guard.wouldAsk())
        running = 2
        assertTrue(guard.wouldAsk())
        skip = true
        assertFalse(guard.wouldAsk())
    }
}
