package com.tmplayer.data

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Job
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
import org.robolectric.util.ReflectionHelpers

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

    /** Destroyed after each test: a service left running goes on acting on the next one's row 7. */
    private val services = mutableListOf<org.robolectric.android.controller.ServiceController<DownloadService>>()

    private fun started(): DownloadService {
        val controller = Robolectric.buildService(DownloadService::class.java).create().also { services += it }
        val service = controller.get()
        service.onStartCommand(request.intent(context, DownloadService.ACTION_DOWNLOAD), 0, 1)
        // Nothing starts until the line and the Wi-Fi only setting are read, off this thread.
        val fetches = ReflectionHelpers.getField<Map<Int, Job>>(service, "running")
        var waits = 0
        while (7 !in fetches.keys && waits++ < 250) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        assertTrue("rows ${OfflineDownloads.ordered.map { it.stage }}", 7 in fetches.keys)
        return service
    }

    private fun DownloadService.send(action: String) =
        onStartCommand(Intent(context, DownloadService::class.java).setAction(action).putExtra(DownloadService.EXTRA_FILE_ID, 7), 0, 2)

    private fun row() = OfflineDownloads.active.value.getValue(7)

    @Before
    fun online() = usableWifi(context)

    @After
    fun clear() {
        services.forEach { it.destroy() }
        services.clear()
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
        assertEquals(10_000L, job.initialBackoffMillis)
        assertEquals(JobInfo.BACKOFF_POLICY_LINEAR, job.backoffPolicy)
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

    // ---- the job itself ----

    private val main get() = shadowOf(android.os.Looper.getMainLooper())

    private class Run(val job: DownloadJob, val params: JobParameters) {
        val finished = mutableListOf<Boolean>()

        fun stop(reason: Int): Boolean {
            ReflectionHelpers.setField(params, "mStopReason", reason)
            return job.onStopJob(params)
        }
    }

    /** A run of the job, bound to [service], the queue taken as read unless [notReady] says otherwise. */
    private fun run(service: DownloadService, notReady: Boolean? = null): Run {
        val intent = Intent(context, DownloadService::class.java)
        shadowOf(context).setComponentNameAndServiceForBindServiceForIntent(
            intent,
            ComponentName(context, DownloadService::class.java),
            service.onBind(intent),
        )
        val job = Robolectric.buildService(DownloadJob::class.java).create().get()
        job.onBind(Intent())
        val run = Run(job, ReflectionHelpers.callConstructor(JobParameters::class.java))
        job.prepare = { notReady }
        job.onFinished = { run.finished += it }
        assertTrue(job.onStartJob(run.params))
        main.idle()
        return run
    }

    @Test fun `a queue that cannot be read ends the job with the answer to try again`() {
        val run = run(started(), notReady = true)
        assertEquals(listOf(true), run.finished)
        assertFalse(DownloadJob.active)
    }

    @Test fun `a stop by the system asks to run again, and that run carries the row on`() {
        val service = started()
        val first = run(service)
        assertTrue(shadowOf(service).isForegroundStopped)
        assertTrue(first.stop(JobParameters.STOP_REASON_TIMEOUT))
        assertEquals(OfflineDownloads.Stage.Paused, row().stage)
        run(service)
        assertTrue("stage ${row().stage}", row().busy)
    }

    @Test fun `a stop by the viewer or the app asks for no other run`() {
        for (reason in listOf(JobParameters.STOP_REASON_USER, JobParameters.STOP_REASON_CANCELLED_BY_APP)) {
            val service = started()
            assertFalse(run(service).stop(reason))
            assertNull(DownloadJob.stopped)
            service.send(DownloadService.ACTION_CANCEL)
        }
    }

    @Test fun `a press before the job has ended keeps the job`() {
        val service = started()
        val run = run(service)
        // The queue found empty on another thread: the job's end waits its turn on the main one.
        Thread { service.send(DownloadService.ACTION_CANCEL) }.apply { start() }.join()
        service.onStartCommand(request.intent(context, DownloadService.ACTION_DOWNLOAD), 0, 3)
        main.idle()
        assertEquals(emptyList<Boolean>(), run.finished)
        service.send(DownloadService.ACTION_CANCEL)
        main.idle()
        assertEquals(listOf(false), run.finished)
    }

    @OptIn(InternalCoroutinesApi::class)
    private fun DownloadService.stagesAtCancel(): MutableList<OfflineDownloads.Stage> {
        val seen = mutableListOf<OfflineDownloads.Stage>()
        val fetches = ReflectionHelpers.getField<Map<Int, Job>>(this, "running")
        assertEquals(setOf(7), fetches.keys)
        fetches.getValue(7).invokeOnCompletion(onCancelling = true) { seen += row().stage }
        return seen
    }

    @Test fun `a stop restages the row before its fetch is cancelled`() {
        for ((reason, stage) in listOf(
            JobParameters.STOP_REASON_TIMEOUT to OfflineDownloads.Stage.Paused,
            JobParameters.STOP_REASON_CONSTRAINT_CONNECTIVITY to OfflineDownloads.Stage.Offline,
        )) {
            val service = started()
            service.attachJob(Told())
            val seen = service.stagesAtCancel()
            service.jobStopped(reason)
            assertEquals(listOf(stage), seen)
            service.send(DownloadService.ACTION_CANCEL)
        }
    }

    @Test fun `nothing late after a stop cancels the job the system will run again`() {
        val service = started()
        service.attachJob(Told())
        service.jobStopped(JobParameters.STOP_REASON_QUOTA)
        // A fetch ending late, finding the queue empty and nothing marked.
        OfflineDownloads.stage(7, OfflineDownloads.Stage.Paused)
        service.resumeFromJob(emptyList())
        assertNotNull(pending())
    }

    @Test fun `a refused foreground on Pause or Cancel fails no row`() {
        val service = started()
        service.onStartCommand(request.copy(fileId = 8).intent(context, DownloadService.ACTION_DOWNLOAD), 0, 2)
        service.attachJob(Told())
        service.jobStopped(JobParameters.STOP_REASON_CONSTRAINT_CONNECTIVITY)
        shadowOf(service).setThrowInStartForeground(IllegalStateException("not from the background"))
        service.send(DownloadService.ACTION_PAUSE)
        assertEquals(OfflineDownloads.Stage.Paused, row().stage)
        assertEquals(OfflineDownloads.Stage.Offline, OfflineDownloads.active.value.getValue(8).stage)
        service.send(DownloadService.ACTION_CANCEL)
        assertNull(OfflineDownloads.active.value[7])
        assertEquals(OfflineDownloads.Stage.Offline, OfflineDownloads.active.value.getValue(8).stage)
    }

    @Test fun `after a restart a profile behind its PIN resumes nothing`() = runBlocking {
        val settings = SettingsStore(context)
        OfflineDownloads.newDatabase()
        settings.saveDownloadQueue(listOf(request), database = "db", busy = DownloadBusy(setOf(7), 0))
        OfflineDownloads.restore(settings, database = "db", beforeMarkers = false, resumes = true)
        assertTrue(row().interrupted)
        assertEquals(emptyList<Int>(), DownloadJob.rowsToResume(flowOf(true)))
        // The same rows with the profile open: it was the PIN that held them.
        assertEquals(listOf(7), DownloadJob.rowsToResume(flowOf(false)))
    }

    @Test fun `the job is declared for the system alone, with its permission`() {
        val info = context.packageManager.getServiceInfo(ComponentName(context, DownloadJob::class.java), 0)
        assertEquals("android.permission.BIND_JOB_SERVICE", info.permission)
        assertFalse(info.exported)
        val asked = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions
        assertTrue(asked.orEmpty().contains("android.permission.RUN_USER_INITIATED_JOBS"))
    }
}
