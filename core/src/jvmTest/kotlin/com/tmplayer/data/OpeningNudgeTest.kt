package com.tmplayer.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A stalled video reopens Telegram's connections only on a silent line (N6 finding 3). */
class OpeningNudgeTest {

    private fun nudge(file: Boolean, others: Boolean): List<String> = runBlocking {
        val done = ArrayList<String>()
        OpeningStall.nudge(file, { others }, { done += "reopen" }, { done += "drop" })
        done
    }

    @Test
    fun `bytes arriving for the file keep the connections and the download`() {
        assertEquals(emptyList<String>(), nudge(file = true, others = false))
    }

    @Test
    fun `a header read or another stream moving keeps the connections`() {
        assertEquals(listOf("drop"), nudge(file = false, others = true))
    }

    @Test
    fun `only the video's own bytes keep the connections, never a download's`() {
        StreamPulse.resetForTest()
        val owner = AccountStamp(1, "a")
        var reopened = 0
        StreamPulse.note(100_000, owner)
        assertTrue(OpeningStall.reopenUnlessPlaying(100_100, owner) { reopened++ })
        StreamPulse.notePlayed(100_200, owner)
        assertFalse(OpeningStall.reopenUnlessPlaying(100_300, owner) { reopened++ })
        assertTrue(OpeningStall.reopenUnlessPlaying(100_200 + OpeningStall.ARRIVING_SAMPLE_MS + 1, owner) { reopened++ })
        assertEquals(2, reopened)
        StreamPulse.resetForTest()
    }

    @Test
    fun `a silent line is reopened once`() {
        assertEquals(listOf("reopen", "drop"), nudge(file = false, others = false))
    }
}
