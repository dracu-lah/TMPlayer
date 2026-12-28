package com.tmplayer

import com.tmplayer.data.FrameStats
import com.tmplayer.data.FrameVerdict.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
        refreshHz: Float = 60f,
        splitScreen: Boolean = false,
    ) = FrameWatch.phase(sinceStartMs, sinceUpdateMs, firstVisit, saving, hot, playing, catchingUp, refreshHz, splitScreen)

    private fun late(tookMs: Int, deadlineMs: Int = 0, hz: Float = 60f) =
        FrameWatch.late(tookMs * 1_000_000L, deadlineMs * 1_000_000L, FrameStats.budgetMs(hz))

    @Test
    fun `with no deadline named a frame is late only past two vsyncs`() {
        assertFalse(late(17))
        assertFalse(late(33))
        assertTrue(late(34))
    }

    @Test
    fun `a named deadline counts, never under one vsync`() {
        assertFalse(late(16, deadlineMs = 8))
        assertTrue(late(26, deadlineMs = 25))
        assertFalse(late(25, deadlineMs = 25))
    }

    @Test
    fun `a slow screen and a split screen do not count`() {
        for (hz in listOf(24f, 25f, 30f, 48f)) assertEquals("$hz", Phase.PowerSaver, phase(refreshHz = hz))
        assertEquals(Phase.Counting, phase(refreshHz = 50f))
        assertEquals(Phase.SplitScreen, phase(splitScreen = true))
    }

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
