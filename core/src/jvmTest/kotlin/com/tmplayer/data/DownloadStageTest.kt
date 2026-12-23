package com.tmplayer.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadStageTest {
    private val request = DownloadRequest(
        fileId = 3, title = "v", sizeBytes = 1, chatId = -1, messageId = 1, chatTitle = "c",
        durationSec = 1, mimeType = "video/mp4", fileName = "v.mp4",
    )

    @After
    fun tearDown() = OfflineDownloads.resetForTest()

    private fun note(stage: OfflineDownloads.Stage) = OfflineDownloads.note(OfflineDownloads.Progress(request, 0, 1, stage))

    @Test fun `a pause that got there first is not turned into a wait`() {
        note(OfflineDownloads.Stage.Paused)
        assertFalse(OfflineDownloads.stage(3, OfflineDownloads.Stage.Offline, onlyFrom = OfflineDownloads.Stage.Running))
        assertEquals(OfflineDownloads.Stage.Paused, OfflineDownloads.active.value[3]?.stage)
        note(OfflineDownloads.Stage.Running)
        assertTrue(OfflineDownloads.stage(3, OfflineDownloads.Stage.Offline, onlyFrom = OfflineDownloads.Stage.Running))
    }

    @Test fun `a cancel or pause the runner could not take is still written`() {
        var written = 0
        val refusing = object : DownloadRunner {
            override fun download(request: DownloadRequest) = Unit
            override fun cancel(fileId: Int) = error("not allowed")
            override fun pause(fileId: Int) = error("not allowed")
            override fun saveQueue() { written++ }
        }
        note(OfflineDownloads.Stage.Running)
        OfflineDownloads.pause(refusing, 3)
        OfflineDownloads.cancel(refusing, 3)
        assertEquals(2, written)
    }
}
