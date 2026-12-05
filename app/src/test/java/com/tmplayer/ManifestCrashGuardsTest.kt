package com.tmplayer

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.data.DownloadRelocationService
import com.tmplayer.data.FolderExportService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Crashes Sentry saw that the merged manifest and the foreground services must keep ending.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ManifestCrashGuardsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    /** TMPLAYER-ANDROID-9: no MediaButtonReceiver, so a media button never starts a missing service. */
    @Test
    fun `no media button receiver is declared`() {
        val pm = context.packageManager
        val receivers = pm.queryBroadcastReceivers(Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(context.packageName), 0)
        assertTrue(receivers.map { it.activityInfo.name }.toString(), receivers.isEmpty())
        val info = pm.getPackageInfo(context.packageName, PackageManager.GET_RECEIVERS)
        assertTrue(info.receivers.orEmpty().none { it.name == "androidx.media3.session.MediaButtonReceiver" })
    }

    /** TMPLAYER-ANDROID-22: a data sync service stops itself when Android 15 says its time is up. */
    @Test
    fun `a folder export stops at once when its data sync time is up`() {
        val service = Robolectric.buildService(FolderExportService::class.java).create().startCommand(0, 1).get()
        service.onTimeout(1, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertTrue(shadowOf(service).isForegroundStopped)
    }

    @Test
    fun `a downloads move stops at once when its data sync time is up`() {
        val service = Robolectric.buildService(DownloadRelocationService::class.java).create().startCommand(0, 1).get()
        service.onTimeout(1, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertTrue(shadowOf(service).isForegroundStopped)
    }

    @Test
    fun `the data sync services are declared with their type`() {
        for (type in listOf(FolderExportService::class.java, DownloadRelocationService::class.java)) {
            val info = context.packageManager.getServiceInfo(ComponentName(context, type), 0)
            assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, info.foregroundServiceType)
        }
        assertNotNull(context.packageManager.getServiceInfo(ComponentName(context.packageName, "com.tmplayer.data.DownloadService"), 0))
    }
}
