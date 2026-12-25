package com.tmplayer.desktop.player

import com.tmplayer.player.EnginePick
import org.junit.Assert.assertEquals
import org.junit.Test

/** The desktop's decoder rules (T9): a stored per video pick over the computer's default. */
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
}
