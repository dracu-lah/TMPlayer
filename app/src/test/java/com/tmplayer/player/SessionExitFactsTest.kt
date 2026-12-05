package com.tmplayer.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TMP-8H4B and TMP-2SJQ: the earlier run's exit says whether the app was in front when the system
 * killed it, so a kill while a video played is told from an app ended in the background.
 */
class SessionExitFactsTest {

    private val now = 1_764_800_000_000L

    @Test
    fun `a kill for memory says how important the process was, its memory and how long ago`() {
        val facts = SessionFacts.exitFacts(reason = 3, importance = 100, pssKb = 300 * 1024, rssKb = 420 * 1024, atMs = now - 5 * 60_000, nowMs = now)
        assertEquals("3", facts["crash.reason"])
        assertEquals("100", facts["crash.importance"])
        assertEquals("300", facts["crash.pssMb"])
        assertEquals("420", facts["crash.rssMb"])
        assertEquals("5", facts["crash.ageMin"])
    }

    @Test
    fun `numbers the system left out are left out, never written as zero or negative`() {
        val facts = SessionFacts.exitFacts(reason = 10, importance = 0, pssKb = 0, rssKb = -1, atMs = now + 60_000, nowMs = now)
        assertEquals(mapOf("crash.reason" to "10"), facts)
        assertFalse(SessionFacts.exitFacts(reason = 3, importance = 400, pssKb = 1, rssKb = 1, atMs = 0, nowMs = now).containsKey("crash.ageMin"))
    }

    @Test
    fun `every key is one the trace accepts`() {
        val facts = SessionFacts.exitFacts(reason = 3, importance = 400, pssKb = 2048, rssKb = 4096, atMs = now - 1, nowMs = now)
        for (key in facts.keys) assertTrue(key, key in TraceFacts.KEYS)
    }
}
