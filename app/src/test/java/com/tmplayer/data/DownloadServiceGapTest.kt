package com.tmplayer.data

import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities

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
        DownloadService.beforeLineRead = {}
        OfflineDownloads.active.value.keys.forEach(OfflineDownloads::forget)
    }

    @Test fun `a row with no connection in time waits for one`() {
        DownloadService.connectWaitMs = 50L
        // The line is read late on a busy machine, and until then the row is queued, not running.
        DownloadService.beforeLineRead = { delay(200) }
        val request = DownloadRequest(
            fileId = 9, title = "v", sizeBytes = 0, chatId = 0, messageId = 0, chatTitle = "c",
            durationSec = 60, mimeType = "video/mp4", fileName = "v.mp4",
        )
        val service = Robolectric.buildService(DownloadService::class.java).create().get()
        service.onStartCommand(request.intent(context, DownloadService.ACTION_DOWNLOAD), 0, 1)
        val end = System.currentTimeMillis() + 10_000
        while (OfflineDownloads.active.value[9]?.stage != OfflineDownloads.Stage.Offline && System.currentTimeMillis() < end) {
            Thread.sleep(20)
        }
        assertEquals(OfflineDownloads.Stage.Offline, OfflineDownloads.active.value[9]?.stage)
    }

    @Test fun `a download asked for while the service stops keeps it`() {
        val request = DownloadRequest(
            fileId = 12, title = "v", sizeBytes = 0, chatId = 0, messageId = 0, chatTitle = "c",
            durationSec = 60, mimeType = "video/mp4", fileName = "v.mp4",
        )
        DownloadService.connectWaitMs = 10_000L
        val service = Robolectric.buildService(DownloadService::class.java).create().get()
        service.beforeStopSelf = {
            service.beforeStopSelf = null
            service.onStartCommand(request.intent(context, DownloadService.ACTION_DOWNLOAD), 0, 2)
        }
        service.onStartCommand(Intent(context, DownloadService::class.java), 0, 1)
        assertEquals(false, shadowOf(service).isForegroundStopped)
        assertEquals(true, OfflineDownloads.active.value[12]?.busy)
    }

    /** Wi-Fi only, on mobile data: the row waits from the first moment and is never started. */
    @Test fun `a start on mobile data never runs before the setting is read`() = runBlocking {
        SettingsStore(context).setWifiOnlyDownloads(true)
        usableMobile()
        DownloadService.connectWaitMs = 10_000L
        val read = CompletableDeferred<Unit>()
        DownloadService.beforeLineRead = { read.await() }
        val request = DownloadRequest(
            fileId = 11, title = "v", sizeBytes = 0, chatId = 0, messageId = 0, chatTitle = "c",
            durationSec = 60, mimeType = "video/mp4", fileName = "v.mp4",
        )
        val service = Robolectric.buildService(DownloadService::class.java).create().get()
        service.onStartCommand(request.intent(context, DownloadService.ACTION_DOWNLOAD), 0, 1)
        // Read the moment the start returns: the setting is not in yet, and nothing may run before it.
        assertNotEquals(OfflineDownloads.Stage.Running, OfflineDownloads.active.value[11]?.stage)
        read.complete(Unit)
        val end = System.currentTimeMillis() + 10_000
        while (OfflineDownloads.active.value[11]?.stage != OfflineDownloads.Stage.NoWifi && System.currentTimeMillis() < end) {
            Thread.sleep(10)
        }
        assertEquals(OfflineDownloads.Stage.NoWifi, OfflineDownloads.active.value[11]?.stage)
    }

    private fun usableMobile() {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val capabilities = ShadowNetworkCapabilities.newInstance()
        shadowOf(capabilities).apply {
            addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
        shadowOf(manager).setNetworkCapabilities(manager.activeNetwork, capabilities)
    }
}
