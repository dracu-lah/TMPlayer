package com.tmplayer.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** The Fast mode setting: the device's own, over old profiles, and what it asks of the pictures. */
class FastModeSettingTest {

    private val strong = FastFacts(totalMemoryBytes = 6L * 1024 * 1024 * 1024)
    private val weak = FastFacts(totalMemoryBytes = 1_000_000_000L)

    private fun store() = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-fast").toFile().resolve(SettingsStore.FILE_NAME)),
    )

    @After
    fun memory() {
        DeviceMemory.short = false
    }

    private suspend fun SettingsStore.old(vararg entries: Pair<String, Any>) = restoreEntries { entries.toMap() }

    @Test
    fun `Automatic by default and for garbage`() = runBlocking {
        for (junk in listOf(null, "", "ON", "sparkly")) {
            val settings = store().apply { if (junk != null) old("fast_mode" to junk) }
            assertEquals("$junk", FastChoice.Automatic, settings.fastChoice.first())
            assertEquals("$junk", FastVerdict(false, FastReason.None), settings.fastMode(strong).first())
            assertEquals("$junk", FastVerdict(true, FastReason.Memory), settings.fastMode(weak).first())
        }
    }

    @Test
    fun `old profiles - Subtle stays on by the facts, Full by hand leaves it off`() = runBlocking {
        val subtle = store().apply { setEffects(Effects.Subtle) }
        assertEquals(FastVerdict(true, FastReason.Memory), subtle.fastMode(weak).first())
        val full = store().apply { setEffects(Effects.Full) }
        assertEquals(FastVerdict(false, FastReason.FullByHand), full.fastMode(weak).first())
        // The older picture choices and the answered card decide nothing about Fast mode.
        val old = store().apply {
            old("lighter_pictures" to true, "device_light" to true)
            dismissCard(CardIds.EFFECTS_WEAK)
        }
        assertEquals(FastVerdict(false, FastReason.None), old.fastMode(strong).first())
        assertEquals(true, old.lighterPictures.first())
        assertFalse(old.cardDismissed(CardIds.FAST_MODE).first())
    }

    private suspend fun SettingsStore.restore(effects: Effects) = restoreEntries { device ->
        Backups.settingsWrites(device, Backup(1, "", mapOf("effects" to effects.stored), emptyMap(), emptySet(), emptyList(), emptyMap(), emptyList(), emptyList()))
    }

    @Test
    fun `a restored Full is not a press on this device`() = runBlocking {
        for (mine in listOf(null, Effects.Subtle, Effects.Off)) {
            val settings = store().apply { if (mine != null) setEffects(mine) }
            settings.restore(Effects.Full)
            assertEquals("$mine", Effects.Full, settings.effects.first())
            assertEquals("$mine", FastVerdict(true, FastReason.Memory), settings.fastMode(weak).first())
            // Pressed here afterwards, it is by hand again.
            settings.setEffects(Effects.Full)
            assertEquals("$mine", FastVerdict(false, FastReason.FullByHand), settings.fastMode(weak).first())
        }
    }

    @Test
    fun `a restore keeps a Full this device pressed itself`() = runBlocking {
        val settings = store().apply { setEffects(Effects.Full) }
        settings.restore(Effects.Full)
        assertEquals(FastVerdict(false, FastReason.FullByHand), settings.fastMode(weak).first())
    }

    @Test
    fun `the stored picture verdict does not follow what it sets`() = runBlocking {
        DeviceMemory.short = true
        assertEquals(false, store().storedShortOfMemory.first())
        val settings = store().apply { old("device_light" to true) }
        assertEquals(true, settings.storedShortOfMemory.first())
    }

    @Test
    fun `Off takes back the automatic small pictures, not a choice made by hand`() = runBlocking {
        DeviceMemory.short = true
        val settings = store()
        assertEquals(true, settings.lighterPictures.first())
        settings.setFastChoice(FastChoice.Off)
        assertEquals(false, settings.lighterPictures.first())
        settings.old("lighter_pictures" to true)
        assertEquals(true, settings.lighterPictures.first())
    }

    @Test
    fun `1_29_11's weak pair keeps a short television still`() = runBlocking {
        val box = FastFacts(totalMemoryBytes = 2L * 1024 * 1024 * 1024, tv = true, process64Bit = false)
        val pair = arrayOf("reduce_motion" to true, "lighter_pictures" to true)
        DeviceMemory.short = true
        assertEquals(true, store().apply { old(*pair) }.still(box).first())
        for (one in pair) assertEquals(one.first, false, store().apply { old(one) }.still(box).first())
        assertEquals(false, store().apply { old(*pair, "effects" to Effects.Subtle.stored) }.still(box).first())
        DeviceMemory.short = false
        assertEquals(false, store().apply { old(*pair) }.still(box).first())
    }

    @Test
    fun `measured slow is kept until Automatic is picked again`() = runBlocking {
        val settings = store().apply { setFastSlow() }
        assertEquals(FastVerdict(true, FastReason.SlowFrames), settings.fastMode(strong).first())
        settings.setFastChoice(FastChoice.Off)
        assertEquals(FastVerdict(false, FastReason.Hand), settings.fastMode(strong).first())
        settings.setFastChoice(FastChoice.Automatic)
        assertEquals(FastVerdict(false, FastReason.None), settings.fastMode(strong).first())
    }

    @Test
    fun `a slow verdict counts from the next start, and Automatic again forgets the figures`() = runBlocking {
        val slow = FrameVerdict.encode(FrameVerdict.Figures(version = "1", verdict = FrameVerdict.Verdict.Slow))
        val settings = store().apply { setFrameFigures(slow) }
        assertEquals(FastVerdict(false, FastReason.None), settings.fastMode(strong).first())
        settings.applyFrameVerdict()
        assertEquals(FastVerdict(true, FastReason.SlowFrames), settings.fastMode(strong).first())
        settings.setFastChoice(FastChoice.Automatic)
        settings.applyFrameVerdict()
        assertEquals(null, settings.frameFigures.first())
        assertEquals(FastVerdict(false, FastReason.None), settings.fastMode(strong).first())
    }

    @Test
    fun `it is the device's - kept on sign out, account switch and an Appearance reset`() = runBlocking {
        val settings = store().apply {
            setFastChoice(FastChoice.Off)
            setFastSlow()
        }
        settings.resetAppearance()
        settings.clearEverything()
        assertEquals(FastChoice.Off, settings.fastChoice.first())
        assertEquals(true, settings.rawEntries()["fast_mode_slow"])
        assertTrue(AccountKeys.DEVICE.containsAll(listOf("fast_mode", "fast_mode_slow")))
    }
}
