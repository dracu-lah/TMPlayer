package com.tmplayer.data

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Downloads as a user-initiated data transfer job from Android 14; the foreground service below it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class DownloadJobTest {

    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val request = DownloadRequest(
        fileId = 7, title = "v", sizeBytes = 0, chatId = 0, messageId = 0, chatTitle = "c",
        durationSec = 60, mimeType = "video/mp4", fileName = "v.mp4",
    )

    private class Told : DownloadJob.Host {
        var ended = 0
        override fun finished() {
            ended++
        }

        override fun progress(total: Long, done: Long) = Unit
    }

    private val scheduler get() = context.getSystemService(JobScheduler::class.java)
    private fun pending(): JobInfo? = scheduler.getPendingJob(DownloadJob.JOB_ID)

    private fun started(): DownloadService {
        val service = Robolectric.buildService(DownloadService::class.java).create().get()
        service.onStartCommand(request.intent(context, DownloadService.ACTION_DOWNLOAD), 0, 1)
        return service
    }

    private fun DownloadService.send(action: String) =
        onStartCommand(Intent(context, DownloadService::class.java).setAction(action).putExtra(DownloadService.EXTRA_FILE_ID, 7), 0, 2)

    private fun row() = OfflineDownloads.active.value.getValue(7)

    @Before
    fun online() = usableWifi(context)

    @After
    fun clear() {
        OfflineDownloads.active.value.keys.forEach(OfflineDownloads::forget)
        DownloadJob.active = false
        DownloadJob.stopped = null
        scheduler.cancelAll()
    }

    @Test fun `a download the viewer asks for schedules a persisted user-initiated job`() {
        val service = started()
        val job = pending()
        assertNotNull(job)
        assertTrue(job!!.isUserInitiated)
        assertTrue(job.isPersisted)
        assertEquals(JobInfo.NETWORK_TYPE_ANY, job.networkType)
        assertEquals(JobInfo.NETWORK_BYTES_UNKNOWN.toLong(), job.estimatedNetworkDownloadBytes)
        // Still in the foreground until the job has it.
        assertFalse(shadowOf(service).isForegroundStopped)
    }

    @Test @Config(sdk = [33]) fun `below Android 14 there is no job, only the foreground service`() {
        val service = started()
        assertNull(pending())
        assertFalse(shadowOf(service).isForegroundStopped)
    }

    @Test fun `a running job is never scheduled over`() {
        DownloadJob.active = true
        started()
        assertNull(pending())
    }

    @Test fun `pausing the last row cancels a job still waiting`() {
        val service = started()
        service.send(DownloadService.ACTION_PAUSE)
        assertNull(pending())
    }

    @Test fun `the job takes over from the foreground and is told when the queue is empty`() {
        val service = started()
        val told = Told()
        service.attachJob(told)
        assertTrue(shadowOf(service).isForegroundStopped)
        assertFalse(shadowOf(service).notificationShouldRemoved)
        // A press while the job holds it ends with the service out of the foreground again.
        service.onStartCommand(request.intent(context, DownloadService.ACTION_DOWNLOAD), 0, 2)
        assertTrue(shadowOf(service).isForegroundStopped)
        assertEquals(0, told.ended)
        service.send(DownloadService.ACTION_CANCEL)
        assertEquals(1, told.ended)
    }

    @Test fun `stopped by the system the row is marked, and the next run carries it on`() = runBlocking {
        val service = started()
        service.attachJob(Told())
        val moving = service.jobStopped(JobParameters.STOP_REASON_TIMEOUT)
        assertEquals(listOf(7), moving)
        assertEquals(OfflineDownloads.Stage.Paused, row().stage)
        assertTrue(row().interrupted)
        DownloadJob.stopped = Accounts.stamp to moving.toSet()
        // Its own rows carry on behind a PIN too: this process was already fetching them.
        assertEquals(listOf(7), DownloadJob.rowsToResume(flowOf(true)))
    }

    @Test fun `stopped with the line gone the row waits for it`() {
        val service = started()
        service.attachJob(Told())
        assertEquals(listOf(7), service.jobStopped(JobParameters.STOP_REASON_CONSTRAINT_CONNECTIVITY))
        assertEquals(OfflineDownloads.Stage.Offline, row().stage)
    }

    @Test fun `stopped by the viewer it is a pause, and nothing carries on`() = runBlocking {
        val service = started()
        service.attachJob(Told())
        assertEquals(emptyList<Int>(), service.jobStopped(JobParameters.STOP_REASON_USER))
        assertEquals(OfflineDownloads.Stage.Paused, row().stage)
        assertFalse(row().interrupted)
        assertEquals(emptyList<Int>(), DownloadJob.rowsToResume(flowOf(false)))
    }

    @Test fun `what a stop left is not carried into another profile`() = runBlocking {
        val service = started()
        service.attachJob(Told())
        val moving = service.jobStopped(JobParameters.STOP_REASON_QUOTA)
        DownloadJob.stopped = AccountStamp(-1, "other") to moving.toSet()
        assertEquals(emptyList<Int>(), DownloadJob.rowsToResume(flowOf(true)))
    }

    @Test fun `the job is declared for the system alone, with its permission`() {
        val info = context.packageManager.getServiceInfo(ComponentName(context, DownloadJob::class.java), 0)
        assertEquals("android.permission.BIND_JOB_SERVICE", info.permission)
        assertFalse(info.exported)
        val asked = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions
        assertTrue(asked.orEmpty().contains("android.permission.RUN_USER_INITIATED_JOBS"))
    }
}
