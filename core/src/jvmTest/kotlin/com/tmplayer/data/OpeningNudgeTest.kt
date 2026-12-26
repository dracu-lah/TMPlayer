package com.tmplayer.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
    fun `a silent line is reopened once`() {
        assertEquals(listOf("reopen", "drop"), nudge(file = false, others = false))
    }
}
