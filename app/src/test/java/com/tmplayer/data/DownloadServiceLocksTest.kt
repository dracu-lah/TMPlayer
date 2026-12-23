package com.tmplayer.data

import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.shadows.ShadowPowerManager
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/** The locks of BG-1a: held while a download is being fetched, given back on every path out. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class DownloadServiceLocksTest {

    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val request = DownloadRequest(
        fileId = 7, title = "v", sizeBytes = 0, chatId = 0, messageId = 0, chatTitle = "c",
        durationSec = 60, mimeType = "video/mp4", fileName = "v.mp4",
    )

    private fun started(): org.robolectric.android.controller.ServiceController<DownloadService> {
        val controller = Robolectric.buildService(DownloadService::class.java).create()
        controller.get().onStartCommand(request.intent(context, DownloadService.ACTION_DOWNLOAD), 0, 1)
        assertTrue("rows ${OfflineDownloads.ordered.map { it.stage }}", lock().isHeld)
        return controller
    }

    private fun DownloadService.send(action: String) =
        onStartCommand(Intent(context, DownloadService::class.java).setAction(action).putExtra(DownloadService.EXTRA_FILE_ID, 7), 0, 2)

    private fun lock(): PowerManager.WakeLock = ShadowPowerManager.getLatestWakeLock()

    private fun wifiHeld() =
        org.robolectric.Shadows.shadowOf(context.getSystemService(WifiManager::class.java)).activeLockCount > 0

    /** A working Wi-Fi: without it the network watcher holds the row as offline. */
    @Before
    fun online() {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val capabilities = ShadowNetworkCapabilities.newInstance()
        org.robolectric.Shadows.shadowOf(capabilities).apply {
            addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        }
        org.robolectric.Shadows.shadowOf(manager).setNetworkCapabilities(manager.activeNetwork, capabilities)
    }

    @After
    fun clear() {
        OfflineDownloads.active.value.keys.forEach(OfflineDownloads::forget)
        ShadowPowerManager.clearWakeLocks()
    }

    @Test fun `taken once a row is running, with the Wi-Fi lock up to Android 13`() {
        started()
        assertTrue(wifiHeld())
    }

    @Test @Config(sdk = [34]) fun `no Wi-Fi lock from Android 14`() {
        started()
        assertFalse(wifiHeld())
    }

    @Test fun `given back on pause`() {
        val service = started().get()
        service.send(DownloadService.ACTION_PAUSE)
        assertFalse(lock().isHeld)
    }

    @Test fun `given back on cancel`() {
        val service = started().get()
        service.send(DownloadService.ACTION_CANCEL)
        assertFalse(lock().isHeld)
    }

    @Test fun `given back with no signal`() {
        val service = started().get()
        service.hold(OfflineDownloads.Stage.Offline)
        assertFalse(lock().isHeld)
    }

    @Test fun `given back while a video plays`() {
        val service = started().get()
        service.holdForPlayback(listOf(7))
        assertFalse(lock().isHeld)
    }

    @Test fun `given back when the system's time is up`() {
        val service = started().get()
        service.onTimeout(1, 1)
        assertFalse(lock().isHeld)
    }

    @Test fun `given back when the service is destroyed`() {
        val controller = started()
        controller.destroy()
        assertFalse(lock().isHeld)
    }

    @Test fun `given back on a profile switch`() {
        val service = started().get()
        service.stopForSwitch()
        assertFalse(lock().isHeld)
    }

    @Test fun `given back after 90 s without a byte`() {
        val service = started().get()
        ShadowSystemClock.advanceBy(Duration.ofSeconds(91))
        // Any path ends in refresh; a cancel of nothing is the smallest.
        service.onStartCommand(Intent(context, DownloadService::class.java), 0, 3)
        assertFalse(lock().isHeld)
    }
}
