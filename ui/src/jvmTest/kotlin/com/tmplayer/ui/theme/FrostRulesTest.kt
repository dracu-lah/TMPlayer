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
        Frost.wanted = null
        Frost.highContrast = false
        Motion.lowEnd = false
        Motion.television = false
        Frost.deviceCapable = true
        Frost.startsOn = true
    }

    @Test
    fun `untouched follows the device, a choice wins over it`() {
        Frost.deviceCapable = false
        assertFalse("automatic on a slow phone", Frost.allowed)
        Frost.wanted = true
        assertTrue("turned on by hand", Frost.allowed)
        Frost.highContrast = true
        assertFalse("high contrast still wins", Frost.allowed)
        reset()
        Motion.lowEnd = true
        assertFalse("automatic on a low-end device", Frost.allowed)
        Frost.wanted = true
        assertTrue(Frost.allowed)
        Frost.wanted = null
        Motion.lowEnd = false
        assertTrue("back to automatic", Frost.allowed)
    }

    @Test
    fun `where it starts off, a capable phone draws none until pressed, and nothing calls it slow`() {
        Frost.startsOn = false
        assertFalse(Frost.allowed)
        assertTrue("turning it on needs no warning", Frost.canCope)
        Frost.wanted = true
        assertTrue(Frost.allowed)
        Frost.deviceCapable = false
        assertFalse(Frost.canCope)
        assertTrue("the choice wins", Frost.allowed)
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
    fun `no glass on a phone the tier rule turns away`() {
        Frost.deviceCapable = false
        assertFalse(Frost.allowed)
    }

    @Test
    fun `the tier rule lets a fast display with performance class 12 blur and no other`() {
        assertTrue(Frost.capableOfBlur(120f, 12, false))
        assertFalse("60 Hz", Frost.capableOfBlur(60f, 12, false))
        assertFalse("class 11", Frost.capableOfBlur(120f, 11, false))
        assertFalse("no class", Frost.capableOfBlur(120f, 0, false))
        assertFalse("low RAM", Frost.capableOfBlur(120f, 33, true))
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
