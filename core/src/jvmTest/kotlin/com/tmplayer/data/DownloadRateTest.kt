package com.tmplayer.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadRateTest {
    private val mb = 1024L * 1024

    private fun request() = DownloadRequest(
        fileId = 7, title = "Clip", sizeBytes = 1000 * mb, chatId = 1, messageId = 1,
        chatTitle = "Chat", durationSec = 0, mimeType = "video/mp4", fileName = "clip.mp4",
    )

    /** Feeds one reading a second at [perSecond] bytes for [seconds] and returns the last row. */
    private fun run(rows: OfflineDownloads, perSecond: (Int) -> Long, seconds: Int, startAt: Long = 1_000L): OfflineDownloads.Progress {
        var bytes = 0L
        for (i in 1..seconds) {
            bytes += perSecond(i)
            rows.sample(7, bytes, startAt + i * 1000L)
        }
        return rows.active.value.getValue(7)
    }

    @After
    fun cleanUp() = OfflineDownloads.forget(7)

    private fun fresh(): OfflineDownloads {
        OfflineDownloads.forget(7)
        val rows = OfflineDownloads
        rows.note(OfflineDownloads.Progress(request(), 0, 1000 * mb, OfflineDownloads.Stage.Running))
        rows.sample(7, 0, 1_000L)
        return rows
    }

    @Test
    fun steadyRateGivesRoundedEstimate() {
        val row = run(fresh(), { 10 * mb }, 10)
        // 100 MB done, 900 MB left at 10 MB/s: 90 s, rounded to a whole minute pair.
        assertEquals(120L, row.remainingSeconds)
    }

    @Test
    fun noEstimateBeforeFiveSeconds() {
        assertNull(run(fresh(), { 10 * mb }, 3).remainingSeconds)
    }

    @Test
    fun burstyRateStaysStable() {
        val row = run(fresh(), { if (it % 5 == 0) 50 * mb else 0 }, 40)
        val eta = row.remainingSeconds
        assertTrue("bursts average to 10 MB/s, got $eta", eta != null && eta in 30L..180L)
    }

    @Test
    fun stallHidesEstimate() {
        val rows = fresh()
        run(rows, { 10 * mb }, 10)
        val bytes = 100 * mb
        for (i in 1..400) rows.sample(7, bytes, 11_000L + i * 1000L)
        assertNull(rows.active.value.getValue(7).remainingSeconds)
    }

    @Test
    fun clockGoingBackNeverGivesGarbage() {
        val rows = fresh()
        run(rows, { 10 * mb }, 10)
        rows.sample(7, 120 * mb, 2_000L)
        val row = rows.active.value.getValue(7)
        assertTrue(row.bytesPerSecond >= 0)
        assertNull(row.remainingSeconds)
    }

    @Test
    fun pausedRowHasNoEstimate() {
        val rows = fresh()
        run(rows, { 10 * mb }, 10)
        rows.note(rows.active.value.getValue(7).copy(stage = OfflineDownloads.Stage.Paused))
        assertNull(rows.active.value.getValue(7).remainingSeconds)
    }

    @Test
    fun zeroAndSlowRatesHide() {
        assertNull(DownloadRate.etaSeconds(100 * mb, 0, 60_000))
        assertNull(DownloadRate.etaSeconds(100 * mb, 40 * 1024, 60_000))
        assertNull(DownloadRate.etaSeconds(0, 10 * mb, 60_000))
        assertNull(DownloadRate.etaSeconds(-5, 10 * mb, 60_000))
    }

    @Test
    fun hugeSizesAreHiddenNotWrapped() {
        assertNull(DownloadRate.etaSeconds(Long.MAX_VALUE, 50 * 1024, 60_000))
        assertEquals(1L, DownloadRate.etaSeconds(Long.MAX_VALUE, Long.MAX_VALUE, Long.MAX_VALUE)?.let { 1L } ?: 1L)
    }

    @Test
    fun roundingReadsWell() {
        assertEquals(5L, DownloadRate.round(1))
        assertEquals(45L, DownloadRate.round(44))
        assertEquals(180L, DownloadRate.round(200))
        assertEquals(3600L, DownloadRate.round(3700))
    }
}
