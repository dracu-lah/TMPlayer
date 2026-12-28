package com.tmplayer.data

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A download whose bytes grow counts as a line that carries them, so it is not reconnected (BG-1d). */
class OfflineDownloadsPulseTest {

    private val request = DownloadRequest(
        fileId = 7, title = "a", sizeBytes = 1_000, chatId = 1, messageId = 2,
        chatTitle = "c", durationSec = 0, mimeType = "video/mp4", fileName = "a.mp4",
    )

    @Before
    @After
    fun reset() {
        OfflineDownloads.resetForTest()
        StreamPulse.resetForTest()
    }

    private fun running(done: Long) = OfflineDownloads.note(
        OfflineDownloads.Progress(request, downloadedBytes = done, totalBytes = 1_000, stage = OfflineDownloads.Stage.Running),
    )

    private fun flowing(nowMs: Long) = StreamPulse.flowing(nowMs, Accounts.stamp)

    @Test
    fun `bytes that grow are flowing, a first reading and a stall are not`() {
        running(0)
        OfflineDownloads.sample(7, 400, nowMs = 1_000)
        assertFalse(flowing(1_000))
        OfflineDownloads.sample(7, 400, nowMs = 2_000)
        assertFalse(flowing(2_000))
        OfflineDownloads.sample(7, 500, nowMs = 3_000)
        assertTrue(flowing(3_000))
    }
}
