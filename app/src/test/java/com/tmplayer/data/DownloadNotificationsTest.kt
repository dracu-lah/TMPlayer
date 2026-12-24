package com.tmplayer.data

import android.app.Notification
import android.app.NotificationManager
import android.app.job.JobParameters
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.i18n.L
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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

/** What the shade shows of the downloads: one notification for one video, and a way on after Pause. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class DownloadNotificationsTest {

    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val manager get() = context.getSystemService(NotificationManager::class.java)

    // No size: the disk of a test has no room for any, and a full disk fails the row.
    private fun request(id: Int) = DownloadRequest(
        fileId = id, title = "Harbour $id", sizeBytes = 0, chatId = 0, messageId = 0, chatTitle = "c",
        durationSec = 60, mimeType = "video/mp4", fileName = "v.mp4",
    )

    private fun service() = Robolectric.buildService(DownloadService::class.java).create().get()
    private fun DownloadService.download(id: Int) = onStartCommand(request(id).intent(context, DownloadService.ACTION_DOWNLOAD), 0, id)

    /** A press on [label] of [notice], carried by the intent the button really has. */
    private fun DownloadService.press(notice: Notification, label: String) =
        onStartCommand(shadowOf(notice.actions.single { it.title == label }.actionIntent).savedIntent, 0, 99)

    private fun shown() = manager.activeNotifications.associate { it.id to it.notification }
    private fun held() = shown()[DownloadService.HELD_ID]

    /** Posted by whichever thread finds the queue idle first, so a press may return before it is up. */
    private fun awaitHeld(): Notification {
        val end = System.currentTimeMillis() + 5_000
        while (held() == null && System.currentTimeMillis() < end) Thread.sleep(20)
        return held()!!
    }

    private fun Notification.labels() = actions.orEmpty().map { it.title.toString() }
    private fun Notification.text() = extras.getCharSequence(Notification.EXTRA_TEXT).toString()

    @Before
    fun online() = usableWifi(context)

    @After
    fun clear() {
        OfflineDownloads.active.value.keys.forEach(OfflineDownloads::forget)
        DownloadJob.active = false
        DownloadJob.stopped = null
        manager.cancelAll()
    }

    @Test fun `one video has one notification, Pause before Cancel`() {
        service().download(7)
        val only = shown().entries.single()
        assertEquals(DownloadService.SUMMARY_ID, only.key)
        assertEquals("Harbour 7", only.value.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(listOf(L.commonPause, L.commonCancel), only.value.labels())
        assertNull(only.value.group)
    }

    @Test fun `two videos have one each under a summary, and back to one leaves one`() {
        val service = service()
        service.download(7)
        service.download(8)
        assertEquals(3, shown().size)
        shown().values.forEach { assertNotNull(it.group) }
        val running = shown().filterKeys { it != DownloadService.SUMMARY_ID }.values.single { it.labels().size == 2 }
        assertEquals(listOf(L.commonPause, L.commonCancel), running.labels())
        service.onStartCommand(Intent(context, DownloadService::class.java).setAction(DownloadService.ACTION_CANCEL).putExtra(DownloadService.EXTRA_FILE_ID, 8), 0, 9)
        assertEquals(setOf(DownloadService.SUMMARY_ID), shown().keys)
    }

    @Test fun `Pause in the shade leaves a quiet one with Resume and Cancel`() {
        val service = service()
        service.download(7)
        service.press(shown().getValue(DownloadService.SUMMARY_ID), L.commonPause)
        assertEquals(OfflineDownloads.Stage.Paused, OfflineDownloads.active.value.getValue(7).stage)
        val quiet = awaitHeld()
        assertEquals(setOf(DownloadService.HELD_ID), shown().keys)
        assertEquals(0, quiet.flags and Notification.FLAG_ONGOING_EVENT)
        assertEquals(listOf(L.commonResume, L.commonCancel), quiet.labels())
        assertTrue(quiet.text().startsWith(L.downloadsPaused))
        service.press(quiet, L.commonResume)
        assertNull(held())
        assertTrue(OfflineDownloads.active.value.getValue(7).busy)
        assertEquals(setOf(DownloadService.SUMMARY_ID), shown().keys)
    }

    @Test fun `Cancel on the quiet one takes the row and the notification`() {
        val service = service()
        service.download(7)
        service.press(shown().getValue(DownloadService.SUMMARY_ID), L.commonPause)
        service.press(awaitHeld(), L.commonCancel)
        assertTrue(OfflineDownloads.active.value.isEmpty())
        assertTrue(shown().isEmpty())
    }

    @Test fun `Pause in the app leaves nothing in the shade`() {
        val service = service()
        service.download(7)
        service.onStartCommand(Intent(context, DownloadService::class.java).setAction(DownloadService.ACTION_PAUSE).putExtra(DownloadService.EXTRA_FILE_ID, 7), 0, 9)
        assertTrue(shown().isEmpty())
    }

    /** Paused from the shade, then the process killed: the notification stays, the rows do not. */
    private fun pausedThenKilled(): Notification = runBlocking {
        val settings = SettingsStore(context)
        val service = service()
        service.download(7)
        service.press(shown().getValue(DownloadService.SUMMARY_ID), L.commonPause)
        val quiet = awaitHeld()
        OfflineDownloads.persistQueue(settings, database = "db")
        OfflineDownloads.newDatabase()
        assertTrue(OfflineDownloads.active.value.isEmpty())
        quiet
    }

    /** A new process's service, reading the stored queue as [DownloadJob.openQueue] does, and pressed. */
    private fun pressAfterKill(notice: Notification, label: String) {
        val service = service()
        var read = false
        service.openQueue = {
            OfflineDownloads.restore(SettingsStore(context), database = "db", beforeMarkers = false)
            read = true
        }
        service.press(notice, label)
        val end = System.currentTimeMillis() + 10_000
        while (!read && System.currentTimeMillis() < end) Thread.sleep(20)
        Thread.sleep(100)
        shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    @Test fun `Resume after the process was killed carries the row on`() {
        pressAfterKill(pausedThenKilled(), L.commonResume)
        assertTrue(OfflineDownloads.active.value.getValue(7).busy)
    }

    @Test fun `Pause after the process was killed holds the row`() {
        val gap = runBlocking {
            val service = service()
            service.download(7)
            service.attachJob(object : DownloadJob.Host {
                override fun finished() = Unit
                override fun progress(total: Long, done: Long) = Unit
            })
            service.jobStopped(JobParameters.STOP_REASON_TIMEOUT)
            val notice = awaitHeld()
            OfflineDownloads.persistQueue(SettingsStore(context), database = "db")
            OfflineDownloads.newDatabase()
            DownloadJob.stopped = null
            notice
        }
        pressAfterKill(gap, L.commonPause)
        val row = OfflineDownloads.active.value.getValue(7)
        assertEquals(OfflineDownloads.Stage.Paused, row.stage)
        assertTrue(!row.interrupted)
    }

    @Test fun `Cancel after the process was killed takes the row from the store too`() = runBlocking {
        pressAfterKill(pausedThenKilled(), L.commonCancel)
        val settings = SettingsStore(context)
        val end = System.currentTimeMillis() + 10_000
        while (settings.downloadQueueNow().isNotEmpty() && System.currentTimeMillis() < end) Thread.sleep(20)
        assertTrue(OfflineDownloads.active.value.isEmpty())
        assertTrue(settings.downloadQueueNow().isEmpty())
    }

    /** Two asked for, the second paused earlier from the app. */
    private fun DownloadService.oneRunningOnePausedEarlier() {
        download(7)
        download(8)
        onStartCommand(Intent(context, DownloadService::class.java).setAction(DownloadService.ACTION_PAUSE).putExtra(DownloadService.EXTRA_FILE_ID, 8), 0, 9)
    }

    private fun stage(id: Int) = OfflineDownloads.active.value[id]?.stage

    @Test fun `a video paused earlier is not in the shade beside a running one`() {
        service().oneRunningOnePausedEarlier()
        assertEquals(setOf(DownloadService.SUMMARY_ID), shown().keys)
        assertEquals(listOf(L.commonPause, L.commonCancel), shown().getValue(DownloadService.SUMMARY_ID).labels())
    }

    @Test fun `Pause in the shade, then Resume, leaves the one paused earlier paused`() {
        val service = service()
        service.oneRunningOnePausedEarlier()
        service.press(shown().getValue(DownloadService.SUMMARY_ID), L.commonPause)
        val quiet = awaitHeld()
        assertEquals(listOf(L.commonResume, L.commonCancel), quiet.labels())
        service.press(quiet, L.commonResume)
        assertEquals(OfflineDownloads.Stage.Paused, stage(8))
        assertTrue(OfflineDownloads.active.value.getValue(7).busy)
    }

    @Test fun `Cancel on the quiet one leaves the one paused earlier on the list`() {
        val service = service()
        service.oneRunningOnePausedEarlier()
        service.press(shown().getValue(DownloadService.SUMMARY_ID), L.commonPause)
        service.press(awaitHeld(), L.commonCancel)
        assertEquals(setOf(8), OfflineDownloads.active.value.keys)
    }

    @Test fun `Cancel all takes the two it names and leaves the one paused earlier`() {
        val service = service()
        service.download(9)
        service.oneRunningOnePausedEarlier()
        service.press(shown().getValue(DownloadService.SUMMARY_ID), L.commonCancelAll)
        assertEquals(setOf(8), OfflineDownloads.active.value.keys)
    }

    @Test fun `a Cancel all that names no video leaves the paused ones`() {
        val service = service()
        service.oneRunningOnePausedEarlier()
        service.onStartCommand(Intent(context, DownloadService::class.java).setAction(DownloadService.ACTION_CANCEL).putExtra(DownloadService.EXTRA_IN_SHADE, true), 0, 9)
        assertEquals(setOf(8), OfflineDownloads.active.value.keys)
    }

    @Test fun `stopped by the system it says that it goes on by itself`() {
        val service = service()
        service.download(7)
        service.attachJob(object : DownloadJob.Host {
            override fun finished() = Unit
            override fun progress(total: Long, done: Long) = Unit
        })
        service.jobStopped(JobParameters.STOP_REASON_TIMEOUT)
        val gap = awaitHeld()
        assertTrue(gap.text(), gap.text().startsWith(L.downloadsContinuesByItself))
        assertEquals(listOf(L.commonPause, L.commonCancel), gap.labels())
        assertEquals(setOf(DownloadService.HELD_ID), shown().keys)
    }
}
