package com.tmplayer

import com.tmplayer.data.FrameVerdict.Phase
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which frames the watch lets the verdict count. */
class FrameWatchPhaseTest {

    private fun phase(
        sinceStartMs: Long = 60_000,
        sinceUpdateMs: Long = 2 * 24 * 60 * 60 * 1_000L,
        firstVisit: Boolean = false,
        saving: Boolean = false,
        hot: Boolean = false,
        playing: Boolean = false,
        catchingUp: Boolean = false,
    ) = FrameWatch.phase(sinceStartMs, sinceUpdateMs, firstVisit, saving, hot, playing, catchingUp)

    @Test
    fun `an ordinary moment counts, even with the clock set back`() {
        assertEquals(Phase.Counting, phase())
        assertEquals(Phase.Counting, phase(sinceUpdateMs = -1_000))
    }

    @Test
    fun `video, a launch, a new install, a first visit, chats coming in and a saving or hot phone do not`() {
        assertEquals(Phase.Video, phase(playing = true, sinceStartMs = 0))
        assertEquals(Phase.Start, phase(sinceStartMs = 9_999))
        assertEquals(Phase.Start, phase(catchingUp = true))
        assertEquals(Phase.FreshInstall, phase(sinceUpdateMs = 60_000))
        assertEquals(Phase.FirstVisit, phase(firstVisit = true))
        assertEquals(Phase.PowerSaver, phase(saving = true))
        assertEquals(Phase.Hot, phase(hot = true))
    }
}
