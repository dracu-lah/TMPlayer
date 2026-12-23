package com.tmplayer.data

import android.app.Notification
import android.app.NotificationManager
import android.app.job.JobParameters
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.i18n.L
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
        val quiet = held()!!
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
        service.press(held()!!, L.commonCancel)
        assertTrue(OfflineDownloads.active.value.isEmpty())
        assertTrue(shown().isEmpty())
    }

    @Test fun `Pause in the app leaves nothing in the shade`() {
        val service = service()
        service.download(7)
        service.onStartCommand(Intent(context, DownloadService::class.java).setAction(DownloadService.ACTION_PAUSE).putExtra(DownloadService.EXTRA_FILE_ID, 7), 0, 9)
        assertTrue(shown().isEmpty())
    }

    @Test fun `stopped by the system it says that it goes on by itself`() {
        val service = service()
        service.download(7)
        service.attachJob(object : DownloadJob.Host {
            override fun finished() = Unit
            override fun progress(total: Long, done: Long) = Unit
        })
        service.jobStopped(JobParameters.STOP_REASON_TIMEOUT)
        val gap = held()!!
        assertTrue(gap.text(), gap.text().startsWith(L.downloadsContinuesByItself))
        assertEquals(listOf(L.commonPause, L.commonCancel), gap.labels())
        assertEquals(setOf(DownloadService.HELD_ID), shown().keys)
    }
}
