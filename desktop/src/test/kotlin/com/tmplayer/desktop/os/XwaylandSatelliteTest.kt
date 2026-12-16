package com.tmplayer.desktop.os

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class XwaylandSatelliteTest {
    @get:Rule val tmp = TemporaryFolder()

    private val sway = mapOf("WAYLAND_DISPLAY" to "wayland-1", "SWAYSOCK" to "/run/x", "XDG_CURRENT_DESKTOP" to "sway")
    private val out125 = OutputScale(1.25, 1920, 1536)

    @Test fun swayAtFractionalScaleWithStretchedXRuns() {
        assertTrue(XwaylandSatellite.shouldRun(sway, out125, null, 1536))
        assertTrue(XwaylandSatellite.shouldRun(sway, out125, null, null))
    }

    @Test fun otherWlrootsDesktopsRun() {
        for (d in listOf("river", "wayfire", "labwc")) {
            assertTrue(d, XwaylandSatellite.shouldRun(mapOf("WAYLAND_DISPLAY" to "w", "XDG_CURRENT_DESKTOP" to d), out125, null, 1536))
        }
    }

    @Test fun optOutNeverSpawns() {
        assertFalse(XwaylandSatellite.shouldRun(sway + ("TMPLAYER_XWAYLAND" to "system"), out125, null, 1536))
        assertFalse(XwaylandSatellite.shouldRun(sway + ("TMPLAYER_XWAYLAND" to "SYSTEM"), out125, null, 1536))
    }

    @Test fun gnomeAndKdeNeverSpawn() {
        for (d in listOf("GNOME", "KDE", "ubuntu:GNOME", "XFCE")) {
            assertFalse(d, XwaylandSatellite.shouldRun(mapOf("WAYLAND_DISPLAY" to "w", "XDG_CURRENT_DESKTOP" to d), out125, null, 1536))
        }
        assertFalse(XwaylandSatellite.shouldRun(mapOf("WAYLAND_DISPLAY" to "w"), out125, null, 1536))
    }

    @Test fun niriHasItsOwnSatellite() {
        assertFalse(XwaylandSatellite.shouldRun(mapOf("WAYLAND_DISPLAY" to "w", "NIRI_SOCKET" to "/x"), out125, null, 1536))
    }

    @Test fun plainX11SessionNeverSpawns() {
        assertFalse(XwaylandSatellite.shouldRun(mapOf("SWAYSOCK" to "/run/x"), out125, null, 1536))
    }

    @Test fun hyprlandOnlyWhenForceZeroScalingIsOff() {
        val h = mapOf("WAYLAND_DISPLAY" to "w", "HYPRLAND_INSTANCE_SIGNATURE" to "abc")
        assertTrue(XwaylandSatellite.shouldRun(h, out125, false, 1536))
        assertFalse(XwaylandSatellite.shouldRun(h, out125, true, 1536))
        assertFalse(XwaylandSatellite.shouldRun(h, out125, null, 1536))
    }

    @Test fun integerOrUnknownScaleNeverSpawns() {
        assertFalse(XwaylandSatellite.shouldRun(sway, OutputScale(1.0, 1920, 1920), null, 1920))
        assertFalse(XwaylandSatellite.shouldRun(sway, OutputScale(2.0, 3840, 1920), null, 1920))
        assertFalse(XwaylandSatellite.shouldRun(sway, null, null, 1536))
    }

    @Test fun xAlreadyNativeNeverSpawns() {
        assertFalse(XwaylandSatellite.shouldRun(sway, out125, null, 1920))
    }

    @Test fun freeDisplayPickerSkipsSocketsAndLocks() {
        val sockets = tmp.newFolder("sockets")
        val locks = tmp.newFolder("locks")
        assertEquals(32, XwaylandSatellite.pickDisplay(sockets, locks))
        File(sockets, "X32").writeText("")
        File(locks, ".X33-lock").writeText("")
        assertEquals(34, XwaylandSatellite.pickDisplay(sockets, locks))
        for (n in 32..99) File(sockets, "X$n").writeText("")
        assertNull(XwaylandSatellite.pickDisplay(sockets, locks))
    }

    @Test fun readyLine() {
        assertTrue(XwaylandSatellite.isReadyLine("[INFO xwayland_satellite] Connected to Xwayland on :32", 32))
        assertFalse(XwaylandSatellite.isReadyLine("Connected to Xwayland on :32", 3))
        assertFalse(XwaylandSatellite.isReadyLine("Connected to Xwayland on :320", 32))
        assertFalse(XwaylandSatellite.isReadyLine("Connected to Xwayland on :32/../x y", 33))
        assertFalse(XwaylandSatellite.isReadyLine("", 32))
        assertFalse(XwaylandSatellite.isReadyLine(null, 32))
        assertFalse(XwaylandSatellite.isReadyLine("x".repeat(1_000_000), 32))
    }

    @Test fun cursorSizeFollowsTheScale() {
        assertEquals(30, XwaylandSatellite.cursorSize(emptyMap(), 1.25))
        assertEquals(40, XwaylandSatellite.cursorSize(mapOf("XCURSOR_SIZE" to "32"), 1.25))
        assertEquals(30, XwaylandSatellite.cursorSize(mapOf("XCURSOR_SIZE" to "garbage"), 1.25))
        assertEquals(30, XwaylandSatellite.cursorSize(mapOf("XCURSOR_SIZE" to "99999"), 1.25))
    }

    @Test fun binaryOverrideThenPackagedThenPath() {
        assumeFalse("PATH uses ':' separators", System.getProperty("os.name").startsWith("Windows"))
        val bin = tmp.newFile("sat").apply { setExecutable(true) }
        assertEquals(bin, XwaylandSatellite.findBinary(mapOf("TMPLAYER_SATELLITE_BIN" to bin.path), null, ""))
        // An override that does not exist means no satellite, not a silent fall back.
        assertNull(XwaylandSatellite.findBinary(mapOf("TMPLAYER_SATELLITE_BIN" to "/nonexistent/x"), null, ""))
        val root = tmp.newFolder("app")
        File(root, "lib/satellite").mkdirs()
        val packaged = File(root, "lib/satellite/xwayland-satellite").apply { writeText("#!/bin/sh\n"); setExecutable(true) }
        assertEquals(packaged, XwaylandSatellite.findBinary(emptyMap(), root, ""))
        val dir = tmp.newFolder("path")
        val onPath = File(dir, "xwayland-satellite").apply { writeText("#!/bin/sh\n"); setExecutable(true) }
        assertEquals(onPath, XwaylandSatellite.findBinary(emptyMap(), null, "/nope:${dir.path}"))
        assertNull(XwaylandSatellite.findBinary(emptyMap(), null, "/nope"))
        assertNotNull(packaged)
    }

    @Test fun gatedSessionsNeverStartAnything() {
        // GNOME, the opt out and a non-Linux call return before any process is started, DISPLAY untouched.
        XwaylandSatellite.applyIfNeeded(mapOf("WAYLAND_DISPLAY" to "w", "XDG_CURRENT_DESKTOP" to "GNOME"), linux = true)
        XwaylandSatellite.applyIfNeeded(sway + ("TMPLAYER_XWAYLAND" to "system"), linux = true)
        XwaylandSatellite.applyIfNeeded(sway, linux = false)
        assertFalse(LinuxScale.nativeX)
    }

    @Test fun aSatelliteThatExitsWithOneIsDropped() {
        val fake = tmp.newFile("fake-sat").apply { writeText("#!/bin/sh\necho boom >&2\nexit 1\n"); setExecutable(true) }
        assertNull(XwaylandSatellite.launch(fake, 98, 30, timeoutMs = 2_000))
        assertFalse(LinuxScale.nativeX)
    }

    @Test fun aSilentSatelliteTimesOut() {
        val fake = tmp.newFile("silent-sat").apply { writeText("#!/bin/sh\nsleep 30\n"); setExecutable(true) }
        assertNull(XwaylandSatellite.launch(fake, 97, 30, timeoutMs = 300))
    }

    @Test fun aSatelliteThatSaysReadyIsKeptAndStops() {
        val fake = tmp.newFile("ready-sat").apply { writeText("#!/bin/sh\necho \"Connected to Xwayland on \$1\"\nsleep 30\n"); setExecutable(true) }
        val child = XwaylandSatellite.launch(fake, 96, 30, timeoutMs = 3_000)
        assertNotNull(child)
        child!!.stop()
        assertFalse(child.process.isAlive)
    }

    @Test fun aTakenDisplayRetriesTheNextFreeNumberOnce() {
        val fake = tmp.newFile("pick-sat").apply {
            writeText("#!/bin/sh\n[ \"\$1\" = :32 ] && { echo \"Connected to Xwayland on :99\"; sleep 30; }\necho \"Connected to Xwayland on \$1\"\nsleep 30\n")
            setExecutable(true)
        }
        val (display, child) = XwaylandSatellite.launchOnFreeDisplay(fake, 30, tmp.newFolder("s"), tmp.newFolder("l"), timeoutMs = 3_000)!!
        assertEquals(33, display)
        child.stop()
    }

    @Test fun anotherProcessSocketDoesNotCountAsReady() {
        val fake = tmp.newFile("mute-sat").apply { writeText("#!/bin/sh\nsleep 30\n"); setExecutable(true) }
        assertNull(XwaylandSatellite.launchOnFreeDisplay(fake, 30, tmp.newFolder("s2"), tmp.newFolder("l2"), timeoutMs = 300))
    }
}
