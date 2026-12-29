package com.tmplayer.data

import android.content.Intent
import android.net.wifi.WifiManager
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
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

    /** Destroyed after each test: a service left running goes on acting on the next one's row 7. */
    private val services = mutableListOf<org.robolectric.android.controller.ServiceController<DownloadService>>()

    private fun started(): org.robolectric.android.controller.ServiceController<DownloadService> {
        val controller = Robolectric.buildService(DownloadService::class.java).create().also { services += it }
        controller.get().onStartCommand(request.intent(context, DownloadService.ACTION_DOWNLOAD), 0, 1)
        // Nothing starts until the line and the Wi-Fi only setting are read, off this thread.
        var waits = 0
        while (!lock().isHeld && waits++ < 250) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
        assertTrue("rows ${OfflineDownloads.ordered.map { it.stage }}", lock().isHeld)
        return controller
    }

    private fun DownloadService.send(action: String) =
        onStartCommand(Intent(context, DownloadService::class.java).setAction(action).putExtra(DownloadService.EXTRA_FILE_ID, 7), 0, 2)

    private fun lock(): PowerManager.WakeLock = ShadowPowerManager.getLatestWakeLock()

    private fun wifiHeld() =
        org.robolectric.Shadows.shadowOf(context.getSystemService(WifiManager::class.java)).activeLockCount > 0

    @Before
    fun online() = usableWifi(context)

    @After
    fun clear() {
        services.forEach { it.destroy() }
        StreamingPlays.clear()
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

    /** A pause or a mobile data hold writes the row first: the queue reaching it must not undo that. */
    @Test fun `a row no longer busy when its turn comes is not started`() {
        val controller = started()
        val service = controller.get()
        service.onStartCommand(request.copy(fileId = 8).intent(context, DownloadService.ACTION_DOWNLOAD), 0, 2)
        OfflineDownloads.stage(8, OfflineDownloads.Stage.Paused)
        service.send(DownloadService.ACTION_CANCEL)
        repeat(50) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
        assertEquals(OfflineDownloads.Stage.Paused, OfflineDownloads.active.value.getValue(8).stage)
        controller.destroy()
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
        // A video really playing: with none, the service's own rule puts the held row straight back.
        StreamingPlays.begin(9001)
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

    @Test fun `the system stopping it marks the row, a pause by the viewer does not (BG-1e)`() {
        val stopped = started()
        stopped.destroy()
        assertTrue(OfflineDownloads.active.value.getValue(7).interrupted)
        OfflineDownloads.forget(7)
        started().get().send(DownloadService.ACTION_PAUSE)
        assertFalse(OfflineDownloads.active.value.getValue(7).interrupted)
    }
}
