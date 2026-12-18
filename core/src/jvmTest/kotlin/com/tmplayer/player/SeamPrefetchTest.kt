package com.tmplayer.player

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SeamPrefetchTest {
    @Test
    fun asksOnlyWhileBoundAndUnbounded() {
        assertTrue(SeamPrefetch.allowed(true, true, false, false))
        assertFalse(SeamPrefetch.allowed(false, true, false, false))
        assertFalse(SeamPrefetch.allowed(true, false, false, false))
        assertFalse(SeamPrefetch.allowed(true, true, true, false))
        assertFalse(SeamPrefetch.allowed(true, true, false, true))
    }
}
