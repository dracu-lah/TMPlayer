package com.tmplayer.desktop.player

import com.tmplayer.player.EnginePick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The desktop's engine chip (T9): HW and SW per video over the computer's default. */
class DesktopEngineTest {

    @Test
    fun `a video's pick wins over the computer's default, anything else follows it`() {
        assertEquals(true, DesktopEngine.softwareFor(EnginePick.Software, deviceSoftware = false))
        assertEquals(false, DesktopEngine.softwareFor(EnginePick.Hardware, deviceSoftware = true))
        for (other in listOf(null, EnginePick.Vlc, EnginePick.Mpv, EnginePick.System)) {
            assertEquals("$other", true, DesktopEngine.softwareFor(other, deviceSoftware = true))
            assertEquals("$other", false, DesktopEngine.softwareFor(other, deviceSoftware = false))
        }
    }

    @Test
    fun `the chip stores a pick only where it differs from the default`() {
        assertNull(DesktopEngine.pickFor(software = true, deviceSoftware = true))
        assertNull(DesktopEngine.pickFor(software = false, deviceSoftware = false))
        assertEquals(EnginePick.Software, DesktopEngine.pickFor(software = true, deviceSoftware = false))
        assertEquals(EnginePick.Hardware, DesktopEngine.pickFor(software = false, deviceSoftware = true))
        // A round trip through the chip: the stored pick reads back as what was set.
        for (device in listOf(true, false)) for (software in listOf(true, false)) {
            assertEquals(software, DesktopEngine.softwareFor(DesktopEngine.pickFor(software, device), device))
        }
    }
}
