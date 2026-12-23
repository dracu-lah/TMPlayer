package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadStallTest {
    private fun fired(stall: DownloadStall, seconds: IntRange, watching: (Int) -> Boolean = { true }): List<Int> =
        seconds.filter { stall.due(it * 1_000L, watching(it)) }

    @Test fun `reopens at 20 s, 60 s later, then every 2 minutes`() {
        assertEquals(listOf(20, 80, 200, 320), fired(DownloadStall(0), 1..330))
    }

    @Test fun `a byte starts it over`() {
        val stall = DownloadStall(0)
        assertEquals(listOf(20), fired(stall, 1..30))
        stall.byte(30_000)
        assertEquals(listOf(50), fired(stall, 31..60))
    }

    @Test fun `never while offline or streaming, and fresh after`() {
        assertEquals(emptyList<Int>(), fired(DownloadStall(0), 1..300) { false })
        assertEquals(listOf(70), fired(DownloadStall(0), 1..80) { it > 50 })
    }

    @Test fun `garbage times fire nothing`() {
        val stall = DownloadStall(50_000)
        assertEquals(false, stall.due(-1, true))
        assertEquals(false, stall.due(Long.MIN_VALUE, true))
        assertEquals(false, stall.due(0, true))
    }
}
