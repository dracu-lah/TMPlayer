package com.tmplayer.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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

    private fun store() = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-choice").toFile().resolve(SettingsStore.FILE_NAME)),
    )

    @Test
    fun `untouched, nothing is reduced and nothing is chosen`() = runBlocking {
        val settings = store()
        assertFalse(settings.lighterPictures.first())
        assertFalse(settings.reduceMotion.first())
        assertFalse(settings.lightSettings.first().reduceMotion)
        assertNull(settings.reduceMotionChoice.first())
        assertNull(settings.heavyEffectsChoice.first())
    }

    @Test
    fun `a motion or effects choice is kept, and automatic removes it`() = runBlocking {
        val settings = store()
        settings.setReduceMotion(true)
        assertTrue(settings.reduceMotion.first())
        assertEquals(true, settings.reduceMotionChoice.first())
        settings.setReduceMotion(false)
        assertEquals("off is a choice too", false, settings.reduceMotionChoice.first())
        settings.setReduceMotion(null)
        assertNull(settings.reduceMotionChoice.first())
        settings.setHeavyEffects(true)
        assertEquals(true, settings.heavyEffectsChoice.first())
        settings.setHeavyEffects(false)
        assertEquals(false, settings.heavyEffectsChoice.first())
        settings.setHeavyEffects(null)
        assertNull(settings.heavyEffectsChoice.first())
    }

    @Test
    fun `the effects choice survives a sign out and Back to the defaults can be undone`() = runBlocking {
        val settings = store()
        settings.setHeavyEffects(true)
        settings.clearEverything()
        assertEquals(true, settings.heavyEffectsChoice.first())
        val before = settings.resetAppearance()
        assertNull(settings.heavyEffectsChoice.first())
        settings.restoreAppearance(before)
        assertEquals(true, settings.heavyEffectsChoice.first())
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
