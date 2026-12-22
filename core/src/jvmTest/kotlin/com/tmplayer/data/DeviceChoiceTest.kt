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
    fun `untouched, a low-end device moves less and keeps its picture size`() = runBlocking {
        val settings = store()
        assertFalse(settings.lighterPictures.first())
        assertFalse(settings.reduceMotion.first())
        SettingsStore.slowDevice = true
        val slow = store()
        assertFalse(slow.lighterPictures.first())
        assertTrue(slow.reduceMotion.first())
        assertNull(slow.reduceMotionChoice.first())
        slow.setLighterPictures(true)
        assertTrue("Lighter can be turned on by hand", slow.lighterPictures.first())
    }

    @Test
    fun `a choice is kept even where it matches the device, and automatic removes it`() = runBlocking {
        SettingsStore.slowDevice = true
        val settings = store()
        settings.setReduceMotion(false)
        assertFalse(settings.reduceMotion.first())
        assertFalse(settings.lightSettings.first().reduceMotion)
        settings.setReduceMotion(true)
        assertEquals(true, settings.reduceMotionChoice.first())
        SettingsStore.slowDevice = false
        assertTrue("carried to another device", settings.reduceMotion.first())
        settings.setReduceMotion(null)
        assertNull(settings.reduceMotionChoice.first())
        assertFalse(settings.reduceMotion.first())
    }

    @Test
    fun `the frosted bar stores only what the viewer pressed`() = runBlocking {
        val settings = store()
        assertNull(settings.blur.first())
        settings.setBlur(false)
        assertEquals("off is a choice too, carried to a device that starts on", false, settings.blur.first())
        settings.setBlur(null)
        assertNull(settings.blur.first())
    }

    @Test
    fun `what the setup applies is the device's answer, what the card applies is the viewer's`() = runBlocking {
        val light = listOf(Recommendation.LighterPictures, Recommendation.ReduceMotion)
        val setup = store()
        setup.applyRecommendations(light, byDevice = true)
        assertTrue(setup.lighterPictures.first())
        assertTrue(setup.deviceLighter.first())
        assertNull(setup.lighterPicturesChoice.first())
        setup.setLighterPictures(false)
        assertEquals(false, setup.lighterPicturesChoice.first())
        setup.clearEverything()
        assertTrue("the device's answer survives a sign out", setup.deviceLighter.first())

        val card = store()
        card.applyRecommendations(light)
        assertEquals(true, card.reduceMotionChoice.first())
        assertFalse(card.deviceLighter.first())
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
