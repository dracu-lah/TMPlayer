package com.tmplayer.data

import com.tmplayer.online.MetadataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/**
 * The Frosted bar switch (Settings, Appearance): on in a fresh install, kept as set, carried by a
 * backup, and put back on by "Back to the defaults", whose Undo restores it.
 */
class BlurSettingTest {

    private class Device(name: String) {
        val dir = Files.createTempDirectory("tm-blur-$name").toFile()
        val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
        val watched = WatchedStore(WatchedStore.openDataStore(dir.resolve(WatchedStore.FILE_NAME)))
        val metadata = MetadataStore(dir.resolve("metadata.properties"))
        fun service() = BackupService(settings, watched, metadata, "1.23.0", now = { 0L })
    }

    @Test
    fun `on in a fresh install`() = runBlocking {
        assertTrue(Device("fresh").settings.blur.first())
    }

    @Test
    fun `switched off it stays off, read back from the file`() = runBlocking {
        val device = Device("kept")
        device.settings.setBlur(false)
        val reopened = SettingsStore(SettingsStore.openDataStore(Files.createTempDirectory("tm-blur-copy").resolve(SettingsStore.FILE_NAME).toFile().also {
            device.dir.resolve(SettingsStore.FILE_NAME).copyTo(it)
        }))
        assertFalse(reopened.blur.first())
    }

    @Test
    fun `an off switch travels in a backup`() = runBlocking {
        val old = Device("backup")
        old.settings.setBlur(false)
        val text = old.service().export()

        val fresh = Device("backup-fresh")
        assertTrue(fresh.settings.blur.first())
        fresh.service().restore((fresh.service().read(text) as BackupRead.Ok).backup)
        assertFalse(fresh.settings.blur.first())
    }

    @Test
    fun `Back to the defaults turns it on again, and Undo puts the off back`() = runBlocking {
        val device = Device("reset")
        device.settings.setBlur(false)
        val before = device.settings.resetAppearance()
        assertTrue(device.settings.blur.first())
        device.settings.restoreAppearance(before)
        assertFalse(device.settings.blur.first())
    }
}
