package com.tmplayer.data

import com.tmplayer.online.MetaSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Files

/** "Animations and effects": old choices carried over, 1.29.11 data, sync of a backup and the picture size. */
class EffectsSettingTest {

    private fun store() = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-effects").toFile().resolve(SettingsStore.FILE_NAME)),
    )

    @After
    fun memory() {
        DeviceMemory.short = false
    }

    /** A 1.29.11 file: only the old keys. */
    private suspend fun SettingsStore.old(vararg entries: Pair<String, Any>) =
        restoreEntries { entries.toMap() }

    private fun backup(settings: Map<String, Any>): Backup {
        val collected = Backups.collect(settings, emptyMap(), MetaSettings(), createdAt = 1L, appVersion = "1.29.11")
        return (Backups.decode(Backups.encode(collected)) as BackupRead.Ok).backup
    }

    @Test
    fun `every old combination carries over, only a pressed Reduce motion is Off`() = runBlocking {
        val tri = listOf(null, false, true)
        for (reduce in tri) for (heavy in tri) for (blur in tri) for (device in tri) {
            val entries = listOfNotNull(
                reduce?.let { "reduce_motion" to it },
                heavy?.let { "heavy_effects" to it },
                blur?.let { "blur" to it },
                device?.let { "device_light" to it },
            )
            val settings = store().apply { old(*entries.toTypedArray()) }
            val expected = if (reduce == true) Effects.Off else Effects.Full
            assertEquals("$entries", expected, settings.effects.first())
            assertNull("$entries: not chosen by hand", settings.effectsChoice.first())
        }
    }

    @Test
    fun `the stored word is read, garbage is Full`() {
        for (level in Effects.entries) assertEquals(level, Effects.of(level.stored))
        for (junk in listOf("", "FULL", "sparkly", "1")) assertEquals(junk, Effects.Full, Effects.resolve(junk, true))
    }

    @Test
    fun `a choice writes the old keys for 1_29_11 and outlives a sign out`() = runBlocking {
        val settings = store()
        settings.setEffects(Effects.Off)
        assertEquals(true, settings.rawEntries()["reduce_motion"])
        settings.setEffects(Effects.Subtle)
        val subtle = settings.rawEntries()
        assertEquals(false, subtle["reduce_motion"])
        assertEquals(false, subtle["heavy_effects"])
        assertEquals(false, subtle["blur"])
        settings.clearEverything()
        assertEquals(Effects.Subtle, settings.effectsChoice.first())
        settings.setEffects(Effects.Full)
        assertNull(settings.rawEntries()["heavy_effects"])
        assertNull(settings.rawEntries()["blur"])
    }

    @Test
    fun `Back to the defaults is Full, and Undo puts the choice back`() = runBlocking {
        val settings = store().apply { setEffects(Effects.Off) }
        val before = settings.resetAppearance()
        assertEquals(Effects.Full, settings.effects.first())
        assertNull(settings.effectsChoice.first())
        settings.restoreAppearance(before)
        assertEquals(Effects.Off, settings.effects.first())
    }

    @Test
    fun `a 1_29_11 backup restores as this version reads it, and a new one round trips`() = runBlocking {
        val off = store()
        val fromOld = backup(mapOf("reduce_motion" to true, "heavy_effects" to false))
        off.restoreEntries { Backups.settingsWrites(it, fromOld) }
        assertEquals(Effects.Off, off.effects.first())

        val source = store().apply { setEffects(Effects.Subtle) }
        val target = store()
        val carried = backup(source.rawEntries())
        target.restoreEntries { Backups.settingsWrites(it, carried) }
        assertEquals(Effects.Subtle, target.effects.first())
    }

    @Test
    fun `pictures are smaller on a device short of memory unless Full was chosen by hand`() = runBlocking {
        val settings = store()
        assertEquals(false, settings.lighterPictures.first())
        DeviceMemory.short = true
        assertEquals(true, store().lighterPictures.first())
        settings.setEffects(Effects.Full)
        assertEquals(false, settings.lighterPictures.first())
        settings.setEffects(Effects.Subtle)
        assertEquals(true, settings.lighterPictures.first())
    }

    @Test
    fun `a picture size picked by hand stays until the setting is changed`() = runBlocking {
        DeviceMemory.short = true
        val settings = store().apply { old("lighter_pictures" to false) }
        assertEquals(false, settings.lighterPictures.first())
        settings.setEffects(Effects.Off)
        assertEquals(true, settings.lighterPictures.first())
    }
}
