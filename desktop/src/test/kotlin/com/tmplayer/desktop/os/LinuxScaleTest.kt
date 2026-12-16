package com.tmplayer.desktop.os

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.After
import org.junit.Test

class LinuxScaleTest {
    @After fun clear() { System.clearProperty("sun.java2d.uiScale") }

    @Test fun overrideSetsProperty() {
        System.clearProperty("sun.java2d.uiScale")
        LinuxScale.applyIfNeeded(mapOf("TMPLAYER_UI_SCALE" to "1.5"), linux = true) { null }
        assertEquals("1.5", System.getProperty("sun.java2d.uiScale"))
    }

    @Test fun xrdbPathSetsPropertyOnX11() {
        System.clearProperty("sun.java2d.uiScale")
        LinuxScale.applyIfNeeded(mapOf("XDG_SESSION_TYPE" to "x11"), linux = true) { "Xft.dpi: 144" }
        assertEquals("1.5", System.getProperty("sun.java2d.uiScale"))
    }

    @Test fun xrdbPathSkippedOnWayland() {
        listOf(mapOf("XDG_SESSION_TYPE" to "wayland"), mapOf("WAYLAND_DISPLAY" to "wayland-0")).forEach {
            System.clearProperty("sun.java2d.uiScale")
            LinuxScale.applyIfNeeded(it, linux = true) { "Xft.dpi: 144" }
            assertNull(System.getProperty("sun.java2d.uiScale"))
        }
    }

    @Test fun overrideStillAppliesOnWayland() {
        System.clearProperty("sun.java2d.uiScale")
        LinuxScale.applyIfNeeded(mapOf("XDG_SESSION_TYPE" to "wayland", "TMPLAYER_UI_SCALE" to "2"), linux = true) { null }
        assertEquals("2.0", System.getProperty("sun.java2d.uiScale"))
    }

    @Test fun parsesFractionalScale() {
        assertEquals(1.5, LinuxScale.parseXftDpi("Xft.antialias:\t1\nXft.dpi:\t144\n")!!, 0.0)
        assertEquals(2.0, LinuxScale.parseXftDpi("Xft.dpi: 192")!!, 0.0)
        assertEquals(1.25, LinuxScale.parseXftDpi("Xft.dpi:\t120.0")!!, 0.0)
    }

    @Test fun plainDpiMeansNoChange() = assertNull(LinuxScale.parseXftDpi("Xft.dpi:\t96"))

    @Test fun garbageIsIgnored() {
        listOf(null, "", "Xft.dpi:", "Xft.dpi: abc", "Xft.dpi: -144", "Xft.dpi: 1e3", "Xft.dpi: NaN",
            "Xft.dpi: 99999", "Xft.dpi: 48", "Xft.dpi: 1000", "xft.dpi: 144", "  Xft.dpi: 144x",
            "\u0000￿", "Xft.dpi: 144\u0000".replace("144", "ab")).forEach {
            assertNull(it, LinuxScale.parseXftDpi(it))
        }
        assertNull(LinuxScale.parseXftDpi("x".repeat(300_000)))
    }

    @Test fun overrideAndRange() {
        assertEquals(1.5, LinuxScale.parseOverride(" 1.5 ")!!, 0.0)
        assertNull(LinuxScale.parseOverride("1"))
        assertNull(LinuxScale.parseOverride("5"))
        assertNull(LinuxScale.parseOverride("0.5"))
        assertNull(LinuxScale.parseOverride("1,5"))
        assertNull(LinuxScale.parseOverride("Infinity"))
        assertNull(LinuxScale.parseOverride(null))
    }

    @Test fun userSettingWins() {
        System.clearProperty("sun.java2d.uiScale")
        LinuxScale.applyIfNeeded(mapOf("GDK_SCALE" to "2")) { "Xft.dpi: 144" }
        if (OsInfo.isLinux) assertNull(System.getProperty("sun.java2d.uiScale"))
    }
}
