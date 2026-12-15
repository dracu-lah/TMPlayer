package com.tmplayer.ui.theme

import com.tmplayer.data.SettingsGroup
import com.tmplayer.data.SettingsMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsHuesTest {

    @Test
    fun `every group has a hue and none is red`() {
        for (group in SettingsGroup.entries) assertNotEquals("${group.name} is red", TileHue.Red, SettingsHues.of(group))
    }

    @Test
    fun `the plan's mapping`() {
        assertEquals(TileHue.Blue, SettingsHues.of(SettingsGroup.Accounts))
        assertEquals(TileHue.Pink, SettingsHues.of(SettingsGroup.Playback))
        assertEquals(TileHue.Green, SettingsHues.of(SettingsGroup.Storage))
        assertEquals(TileHue.Cyan, SettingsHues.of(SettingsGroup.Help))
        assertEquals(TileHue.Sky, SettingsHues.of(SettingsGroup.SetupChoices))
        assertEquals(TileHue.Slate, SettingsHues.of(SettingsGroup.Troubleshooting))
    }

    @Test
    fun `adjacent listed groups differ`() {
        val listed = SettingsGroup.entries.filter { it.listed }
        for ((a, b) in listed.zipWithNext()) {
            assertNotEquals("${a.name} and ${b.name} share a hue", SettingsHues.of(a), SettingsHues.of(b))
        }
    }

    @Test
    fun `every row id in the tables is a row of the map`() {
        val ids = SettingsMap.rows.map { it.id }.toSet()
        for (id in SettingsHues.pageRows.keys + SettingsHues.destructiveRows) assertTrue("$id is not in SettingsMap", id in ids)
    }

    @Test
    fun `a page row takes its page's hue, a destructive row red, any other its group's`() {
        assertEquals(TileHue.Sky, SettingsHues.ofRow("setup_choices", SettingsGroup.Help))
        assertEquals(TileHue.Red, SettingsHues.ofRow("sign_out", SettingsGroup.Accounts))
        assertEquals(TileHue.Pink, SettingsHues.ofRow("autoplay", SettingsGroup.Playback))
        assertFalse(SettingsHues.intro.isEmpty())
        assertEquals(4, SettingsHues.intro.size)
    }
}
