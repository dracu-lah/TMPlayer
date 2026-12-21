package com.tmplayer.desktop.os

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapRehookTest {
    @Test
    fun onlyAnUnseenWindowGetsHooked() {
        val t = ChildHookTracker<Long>()
        assertTrue(t.shouldHook(1))
        t.hooked(1)
        assertFalse(t.shouldHook(1))
        assertTrue(t.shouldHook(2))
    }

    @Test
    fun relayoutMessagesAreThrottledExceptDpi() {
        assertTrue(SnapRehook.isRelayout(SnapRehook.WM_SIZE))
        assertTrue(SnapRehook.isRelayout(SnapRehook.WM_DPICHANGED))
        assertFalse(SnapRehook.isRelayout(0x0200))
        assertFalse(SnapRehook.due(SnapRehook.WM_SIZE, 1100, 1000))
        assertTrue(SnapRehook.due(SnapRehook.WM_SIZE, 1300, 1000))
        assertTrue(SnapRehook.due(SnapRehook.WM_DPICHANGED, 1001, 1000))
    }
}
