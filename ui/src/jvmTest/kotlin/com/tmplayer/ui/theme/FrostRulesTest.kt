package com.tmplayer.ui.theme

import com.tmplayer.data.DeviceForm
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
        Frost.wanted = true
        Frost.highContrast = false
        Motion.lowEnd = false
        Motion.television = false
    }

    @Test
    fun `glass where the viewer wants it and the platform draws it`() {
        assertTrue("the desktop draws a blur", Frost.supported)
        assertTrue(Frost.allowed)
    }

    @Test
    fun `no glass with the switch off, under high contrast, on a low-end device or a television`() {
        Frost.wanted = false
        assertFalse("switched off", Frost.allowed)
        reset()
        Frost.highContrast = true
        assertFalse("high contrast", Frost.allowed)
        reset()
        Motion.lowEnd = true
        assertFalse("low-end", Frost.allowed)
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
