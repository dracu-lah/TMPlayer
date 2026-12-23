package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadAwakeTest {
    private fun row(running: Boolean = true, copying: Boolean = false, last: Long = 1_000) =
        DownloadAwake.Row(running, copying, last)

    @Test fun `an empty queue holds nothing`() = assertFalse(DownloadAwake.hold(emptyList(), 5_000))

    @Test fun `a running row holds for 89 s without a byte and not for 91 s`() {
        assertTrue(DownloadAwake.hold(listOf(row()), 1_000 + 89_000))
        assertFalse(DownloadAwake.hold(listOf(row()), 1_000 + 91_000))
    }

    @Test fun `only fetching and copying hold`() {
        assertFalse(DownloadAwake.hold(listOf(row(running = false)), 1_000))
        assertTrue(DownloadAwake.hold(listOf(row(running = false, copying = true, last = 0)), 1_000_000))
        assertTrue(DownloadAwake.hold(listOf(row(running = false), row()), 1_000))
    }

    @Test fun `a clock that goes back does not hold`() = assertEquals(false, DownloadAwake.hold(listOf(row(last = 9_000)), 1_000))
}
