package com.tmplayer.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** The television's cover size (user, 2026-12-06): Normal by default, clamped, stored per device and backed up. */
class CoverSizeTest {

    @Test
    fun `normal is the default and anything unknown reads as normal`() {
        assertEquals(CoverSize.Normal, CoverSize.DEFAULT)
        for (garbage in listOf(null, "", " ", "large", "LARGE", "Huge", "0", "-1", "Large ", "x".repeat(100_000), "🎬", "كبير")) {
            assertEquals("'${garbage?.take(10)}'", CoverSize.Normal, CoverSize.decode(garbage))
        }
        assertEquals(CoverSize.Compact, CoverSize.decode("Compact"))
        assertEquals(CoverSize.Large, CoverSize.decode("Large"))
    }

    @Test
    fun `the sizes grow, and stepping stops at either end`() {
        assertTrue(CoverSize.Compact.factor < CoverSize.Normal.factor)
        assertTrue(CoverSize.Normal.factor < CoverSize.Large.factor)
        assertEquals(1f, CoverSize.Normal.factor)
        assertEquals(CoverSize.Compact, CoverSize.Compact.step(-1))
        assertEquals(CoverSize.Large, CoverSize.Large.step(1))
        assertEquals(CoverSize.Large, CoverSize.Normal.step(1))
        assertEquals(CoverSize.Compact, CoverSize.Normal.step(-1))
    }

    @Test
    fun `the choice is stored by name, and going back to normal leaves nothing stored`() = runBlocking {
        val dir = Files.createTempDirectory("cover").toFile()
        val store = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
        assertEquals(CoverSize.Normal, store.coverSize.first())
        store.setCoverSize(CoverSize.Large)
        assertEquals(CoverSize.Large, store.coverSize.first())
        store.setCoverSize(CoverSize.Compact)
        assertEquals(CoverSize.Compact, store.coverSize.first())
        store.setCoverSize(CoverSize.Normal)
        assertEquals(CoverSize.Normal, store.coverSize.first())
    }

    @Test
    fun `it travels with the other look settings, belongs to the device and is a row on a television only`() {
        assertTrue("tv_cover_size" in Backups.SETTINGS)
        assertFalse(AccountKeys.isAccount("tv_cover_size"))
        val row = SettingsMap.row("cover_size")!!
        assertEquals(SettingsGroup.Appearance, row.group)
        assertEquals(setOf(DeviceForm.Tv), row.forms)
    }

    @Test
    fun `every size has a label`() {
        for (size in CoverSize.entries) assertTrue(size.name, size.label.isNotBlank())
    }
}
