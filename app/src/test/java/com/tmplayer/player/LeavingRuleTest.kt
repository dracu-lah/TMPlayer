package com.tmplayer.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LeavingRuleTest {

    @Test
    fun `every television lets the decoder go, a strong phone does not`() {
        assertTrue(LeavingRule.releases(weak = false, tv = true, finishing = false, ended = false))
        assertTrue(LeavingRule.releases(weak = true, tv = true, finishing = false, ended = false))
        assertTrue(LeavingRule.releases(weak = true, tv = false, finishing = false, ended = false))
        assertFalse(LeavingRule.releases(weak = false, tv = false, finishing = false, ended = false))
    }

    @Test
    fun `a strong television keeps its player while closing and on the end screen`() {
        assertFalse(LeavingRule.releases(weak = false, tv = true, finishing = true, ended = false))
        assertFalse(LeavingRule.releases(weak = false, tv = true, finishing = false, ended = true))
        assertTrue(LeavingRule.releases(weak = true, tv = true, finishing = false, ended = true))
    }

    @Test
    fun `a television plays on only when back at once`() {
        assertTrue(LeavingRule.playsOnReturn(tv = true, wasPlaying = true, awayMs = 2_000))
        assertTrue(LeavingRule.playsOnReturn(tv = true, wasPlaying = true, awayMs = 5_000))
        assertFalse(LeavingRule.playsOnReturn(tv = true, wasPlaying = true, awayMs = 5_001))
        assertFalse(LeavingRule.playsOnReturn(tv = true, wasPlaying = true, awayMs = 3_600_000))
        // The clock was set back while away: not "at once".
        assertFalse(LeavingRule.playsOnReturn(tv = true, wasPlaying = true, awayMs = -60_000))
    }

    @Test
    fun `a paused video stays paused and a phone keeps playing`() {
        assertFalse(LeavingRule.playsOnReturn(tv = true, wasPlaying = false, awayMs = 1_000))
        assertFalse(LeavingRule.playsOnReturn(tv = false, wasPlaying = false, awayMs = 1_000))
        assertTrue(LeavingRule.playsOnReturn(tv = false, wasPlaying = true, awayMs = 3_600_000))
    }
}
