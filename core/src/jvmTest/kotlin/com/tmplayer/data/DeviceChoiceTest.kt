package com.tmplayer.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/**
 * Lighter pictures and Reduce motion follow the device until the viewer decides ([SpeedRules]):
 * automatic, chosen, back to automatic, and what an older version stored.
 */
class DeviceChoiceTest {

    @After
    fun tearDown() {
        SettingsStore.slowDevice = false
    }

    private fun store() = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-choice").toFile().resolve(SettingsStore.FILE_NAME)),
    )

    @Test
    fun `untouched follows the device`() = runBlocking {
        val settings = store()
        assertFalse(settings.lighterPictures.first())
        assertFalse(settings.reduceMotion.first())
        SettingsStore.slowDevice = true
        val slow = store()
        assertTrue(slow.lighterPictures.first())
        assertTrue(slow.reduceMotion.first())
        assertNull(slow.reduceMotionChoice.first())
    }

    @Test
    fun `chosen on a slow device it stays, and the device's answer is automatic again`() = runBlocking {
        SettingsStore.slowDevice = true
        val settings = store()
        settings.setReduceMotion(false)
        assertFalse(settings.reduceMotion.first())
        assertEquals(false, settings.reduceMotionChoice.first())
        assertFalse(settings.lightSettings.first().reduceMotion)
        settings.setReduceMotion(true)
        assertTrue(settings.reduceMotion.first())
        assertNull(settings.reduceMotionChoice.first())
    }

    @Test
    fun `an old stored value still wins`() = runBlocking {
        val settings = store()
        settings.setLighterPictures(true)
        SettingsStore.slowDevice = true
        assertEquals(true, settings.lighterPicturesChoice.first())
    }

    @Test
    fun `what the setup applies is the device's answer, what the card applies is the viewer's`() = runBlocking {
        val light = listOf(Recommendation.LighterPictures, Recommendation.ReduceMotion)
        val setup = store()
        setup.applyRecommendations(light, byDevice = true)
        assertTrue(setup.lighterPictures.first())
        assertTrue(setup.deviceLight.first())
        assertNull(setup.lighterPicturesChoice.first())
        setup.setLighterPictures(false)
        assertEquals(false, setup.lighterPicturesChoice.first())
        setup.clearEverything()
        assertTrue("the device's answer survives a sign out", setup.deviceLight.first())

        val card = store()
        card.applyRecommendations(light)
        assertEquals(true, card.reduceMotionChoice.first())
        assertFalse(card.deviceLight.first())
    }

    @Test
    fun `a row says why, and only turning on a held effect asks`() {
        assertEquals(SpeedNote.DeviceHolds, SpeedRules.note(held = true, choice = null, drawn = false))
        assertEquals(SpeedNote.ChoseAgainst, SpeedRules.note(held = true, choice = true, drawn = true))
        assertEquals(SpeedNote.None, SpeedRules.note(held = true, choice = null, drawn = true))
        assertEquals(SpeedNote.None, SpeedRules.note(held = false, choice = true, drawn = true))
        assertTrue(SpeedRules.asks(held = true, turningOn = true))
        assertFalse(SpeedRules.asks(held = true, turningOn = false))
        assertFalse(SpeedRules.asks(held = false, turningOn = true))
    }
}
