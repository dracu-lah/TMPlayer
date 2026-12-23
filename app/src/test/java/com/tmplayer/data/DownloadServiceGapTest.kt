package com.tmplayer.data

import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** BG-1c: no line to Telegram leaves the row waiting for one, never Failed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class DownloadServiceGapTest {

    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()

    @Before
    fun online() = usableWifi(context)

    @After
    fun clear() {
        DownloadService.connectWaitMs = 120_000L
        OfflineDownloads.active.value.keys.forEach(OfflineDownloads::forget)
    }

    @Test fun `a row with no connection in time waits for one`() {
        DownloadService.connectWaitMs = 50L
        val request = DownloadRequest(
            fileId = 9, title = "v", sizeBytes = 0, chatId = 0, messageId = 0, chatTitle = "c",
            durationSec = 60, mimeType = "video/mp4", fileName = "v.mp4",
        )
        val service = Robolectric.buildService(DownloadService::class.java).create().get()
        service.onStartCommand(request.intent(context, DownloadService.ACTION_DOWNLOAD), 0, 1)
        val end = System.currentTimeMillis() + 10_000
        while (OfflineDownloads.active.value[9]?.stage == OfflineDownloads.Stage.Running && System.currentTimeMillis() < end) {
            Thread.sleep(20)
        }
        assertEquals(OfflineDownloads.Stage.Offline, OfflineDownloads.active.value[9]?.stage)
    }
}
