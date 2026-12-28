package com.tmplayer.ui.theme

import com.tmplayer.data.DeviceForm
import com.tmplayer.data.Effects
import org.junit.After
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
