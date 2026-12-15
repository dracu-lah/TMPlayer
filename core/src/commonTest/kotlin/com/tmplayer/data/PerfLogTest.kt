package com.tmplayer.data

import kotlin.test.Test
import kotlin.test.assertEquals

class PerfLogTest {
    @Test fun originMovesBackByTheTimeSinceProcessStart() {
        assertEquals(10_000_000_000L - 2_500_000_000L, PerfLog.originFor(10_000_000_000L, 5_000L, 2_500L))
    }

    @Test fun missingOrFutureStartKeepsNow() {
        assertEquals(42L, PerfLog.originFor(42L, 5_000L, 0L))
        assertEquals(42L, PerfLog.originFor(42L, 5_000L, -1L))
        assertEquals(42L, PerfLog.originFor(42L, 5_000L, 6_000L))
    }
}
