package com.tmplayer.desktop.os

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.After
import org.junit.Test

class LinuxScaleTest {
    @After fun clear() { System.clearProperty("sun.java2d.uiScale"); LinuxScale.resetForTest() }

    @Test fun overrideSetsProperty() {
        System.clearProperty("sun.java2d.uiScale")
        LinuxScale.applyIfNeeded(mapOf("TMPLAYER_UI_SCALE" to "1.5"), linux = true) { null }
        // JDK 21 on X11 truncates the property to an int, so 1.5 goes to the UI's own density.
        assertNull(System.getProperty("sun.java2d.uiScale"))
        assertEquals(1.5f, LinuxScale.extraDensity, 0f)
        assertEquals(1.5, LinuxScale.appliedScale!!, 0.0)
    }

    @Test fun xrdbPathSetsPropertyOnX11() {
        System.clearProperty("sun.java2d.uiScale")
        LinuxScale.applyIfNeeded(mapOf("XDG_SESSION_TYPE" to "x11"), linux = true) { "Xft.dpi: 144" }
        assertNull(System.getProperty("sun.java2d.uiScale"))
        assertEquals(1.5f, LinuxScale.extraDensity, 0f)
        assertEquals(1.5, LinuxScale.appliedScale!!, 0.0)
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
        assertEquals("2", System.getProperty("sun.java2d.uiScale"))
        assertEquals(1f, LinuxScale.extraDensity, 0f)
    }

    @Test fun splitKeepsTheIntegerPartForAwt() {
        assertEquals(LinuxScale.Split(1, 1.25), LinuxScale.split(1.25))
        assertEquals(LinuxScale.Split(2, 1.25), LinuxScale.split(2.5))
        assertEquals(LinuxScale.Split(2, 1.0), LinuxScale.split(2.0))
        assertEquals(LinuxScale.Split(1, 1.5), LinuxScale.split(1.5))
    }

    private val sway = mapOf("WAYLAND_DISPLAY" to "wayland-1", "SWAYSOCK" to "/run/x")
    private val out125 = OutputScale(1.25, 1920, 1536)

    @Test fun waylandUsesTheCompositorScaleWhenXIsNative() {
        LinuxScale.applyIfNeeded(sway, linux = true, output = { out125 }, xWidth = { 1920 }, forceZero = { null }) { null }
        assertEquals(1.25f, LinuxScale.extraDensity, 0f)
        assertNull(System.getProperty("sun.java2d.uiScale"))
    }

    @Test fun waylandDoesNothingWhenTheCompositorStretchesX() {
        LinuxScale.applyIfNeeded(sway, linux = true, output = { out125 }, xWidth = { 1536 }, forceZero = { null }) { null }
        assertEquals(1f, LinuxScale.extraDensity, 0f)
        LinuxScale.applyIfNeeded(sway, linux = true, output = { out125 }, xWidth = { null }, forceZero = { null }) { null }
        assertEquals(1f, LinuxScale.extraDensity, 0f)
    }

    @Test fun waylandAppliesWhenHyprlandForcesZeroScalingOrSatelliteIsUp() {
        LinuxScale.applyIfNeeded(sway, linux = true, output = { out125 }, xWidth = { null }, forceZero = { true }) { null }
        assertEquals(1.25f, LinuxScale.extraDensity, 0f)
        LinuxScale.resetForTest()
        LinuxScale.nativeX = true
        LinuxScale.applyIfNeeded(sway, linux = true, output = { out125 }, xWidth = { null }, forceZero = { null }) { null }
        assertEquals(1.25f, LinuxScale.extraDensity, 0f)
    }

    @Test fun waylandQueryThatThrowsIsIgnored() {
        LinuxScale.applyIfNeeded(sway, linux = true, output = { error("boom") }, xWidth = { 1920 }, forceZero = { null }) { null }
        assertEquals(1f, LinuxScale.extraDensity, 0f)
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
