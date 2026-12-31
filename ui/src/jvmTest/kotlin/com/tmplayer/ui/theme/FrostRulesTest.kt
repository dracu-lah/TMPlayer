package com.tmplayer.ui.theme

import com.tmplayer.data.BlurChoice
import com.tmplayer.data.DeviceForm
import com.tmplayer.data.Effects
import com.tmplayer.i18n.Translator
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * When the floating chrome is glass ([Frost.allowed]), and where a floating surface keeps its
 * hairline ([floatingBorderDrawn]): flat in a phone's daylight only.
 */
class FrostRulesTest {

    @Before
    fun setUp() = reset()

    @After
    fun tearDown() = reset()

    private fun reset() {
        Motion.level = Effects.Full
        Frost.highContrast = false
        Motion.lowEnd = false
        Motion.television = false
        Frost.choice = BlurChoice.Automatic
        Frost.deviceOff = false
    }

    @Test
    fun `Reduce blur by hand beats the device and reduced animations, never Fast mode`() {
        Frost.deviceOff = true
        assertFalse("device", Frost.allowed)
        assertFalse(Frost.softPictures)
        Frost.choice = BlurChoice.Off
        assertTrue("hand beats the device", Frost.allowed)
        assertTrue(Frost.softPictures)
        Motion.level = Effects.Subtle
        assertTrue("hand beats reduced animations", Frost.allowed)
        Motion.lowEnd = true
        assertFalse("Fast mode", Frost.allowed)
        reset()
        Frost.choice = BlurChoice.On
        assertFalse(Frost.allowed)
        assertFalse(Frost.softPictures)
    }

    @Test
    fun `the line under Reduce blur says why`() {
        val s = Translator.english()
        fun say(choice: BlurChoice, fast: Boolean = false, off: Boolean = false, full: Boolean = true, glass: Boolean = true) =
            s.blurDetail(choice, fast, off, full, glass)
        assertEquals(s.settingsReduceBlurOnFast, say(BlurChoice.Off, fast = true))
        assertEquals(s.settingsReduceBlurDetail, say(BlurChoice.On))
        assertEquals(s.settingsReduceBlurOnDevice, say(BlurChoice.Automatic, off = true))
        assertEquals(s.settingsReduceBlurOnEffects, say(BlurChoice.Automatic, full = false))
        assertEquals(s.settingsReduceBlurOffNow, say(BlurChoice.Automatic, full = false, glass = false))
        assertEquals(s.settingsReduceBlurOffNow, say(BlurChoice.Automatic))
    }

    @Test
    fun `glass at Full where the platform can draw it, never on a weak device`() {
        assertTrue("the desktop draws a blur", Frost.supported)
        assertTrue(Frost.allowed)
        Motion.lowEnd = true
        assertFalse("weak", Frost.allowed)
    }

    @Test
    fun `no glass at Subtle or Off, under high contrast or on a television`() {
        for (level in listOf(Effects.Subtle, Effects.Off)) {
            Motion.level = level
            assertFalse("$level", Frost.allowed)
        }
        reset()
        Frost.highContrast = true
        assertFalse("high contrast", Frost.allowed)
        reset()
        Motion.television = true
        assertFalse("television", Frost.allowed)
    }

    @Test
    fun `a phone drops the hairline in daylight and keeps it in the dark`() {
        assertFalse(floatingBorderDrawn(tv = false, form = DeviceForm.Phone, dark = false))
        assertTrue(floatingBorderDrawn(tv = false, form = DeviceForm.Phone, dark = true))
    }

    @Test
    fun `the desktop keeps the hairline in both themes`() {
        assertTrue(floatingBorderDrawn(tv = false, form = DeviceForm.Desktop, dark = false))
        assertTrue(floatingBorderDrawn(tv = false, form = DeviceForm.Desktop, dark = true))
    }

    @Test
    fun `a television keeps its own rule, faint outline in daylight and none in the dark`() {
        assertTrue(floatingBorderDrawn(tv = true, form = DeviceForm.Tv, dark = false))
        assertFalse(floatingBorderDrawn(tv = true, form = DeviceForm.Tv, dark = true))
    }
}
