package com.tmplayer.demo

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** The demo's download queue (CP35): one at a time, one job per clip, and nothing left after leaving. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DemoDownloadsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val launches = mutableListOf<Int>()
    private val started = mutableListOf<String>()
    private var active = 0
    private var overlapped = false

    @Before
    fun fakes() {
        DemoDownloads.clear(context)
        DemoDownloads.launcher = { launches += 1 }
        DemoDownloads.freeBytes = { Long.MAX_VALUE }
        DemoDownloads.fetcher = { clip, target, _, _ ->
            started += clip.slug
            if (++active > 1) overlapped = true
            target.parentFile!!.mkdirs()
            target.writeText(clip.slug)
            active--
            DemoFetch.Result.Done(target)
        }
    }

    @After
    fun reset() {
        DemoDownloads.clear(context)
        DemoDownloads.launcher = { app -> androidx.core.content.ContextCompat.startForegroundService(app, android.content.Intent(app, DemoDownloadService::class.java)) }
        DemoDownloads.freeBytes = { dir -> generateSequence(dir) { it.parentFile }.firstOrNull { it.exists() }?.usableSpace ?: 0L }
        DemoDownloads.fetcher = { clip, target, cancelled, onProgress -> DemoFetch.fetch(clip.url, clip.sha256, clip.sizeBytes, target, cancelled, onProgress) }
    }

    @Test
    fun `the same clip twice is one job`() {
        assertTrue(DemoDownloads.start(context, DemoClips.sintel))
        assertFalse(DemoDownloads.start(context, DemoClips.sintel))
        DemoDownloads.drain(context)
        assertEquals(listOf("sintel"), started)
        // Saved already: asking again is still nothing.
        assertFalse(DemoDownloads.start(context, DemoClips.sintel))
        assertTrue(DemoDownloads.state.value["sintel"] is DemoDownload.Done)
        assertEquals(1, launches.size)
    }

    @Test
    fun `clips come one at a time in the order asked`() {
        DemoDownloads.start(context, DemoClips.tearsOfSteel)
        DemoDownloads.start(context, DemoClips.bigBuckBunny)
        assertEquals(DemoDownload.Waiting, DemoDownloads.state.value["big-buck-bunny"])
        DemoDownloads.drain(context)
        assertEquals(listOf("tears-of-steel", "big-buck-bunny"), started)
        assertFalse(overlapped)
        assertNotNull(DemoDownloads.fileFor(context, "tears-of-steel"))
        assertNotNull(DemoDownloads.fileFor(context, "big-buck-bunny"))
    }

    @Test
    fun `leaving clears the state and the files`() {
        DemoDownloads.start(context, DemoClips.sintel)
        DemoDownloads.start(context, DemoClips.bigBuckBunny)
        DemoDownloads.drain(context)
        assertTrue(DemoDownloads.dir(context).listFiles()!!.isNotEmpty())
        DemoDownloads.clear(context)
        assertTrue(DemoDownloads.state.value.isEmpty())
        assertFalse(DemoDownloads.dir(context).exists())
        assertNull(DemoDownloads.fileFor(context, "sintel"))
    }

    @Test
    fun `leaving while a clip runs stops it and nothing is saved`() {
        val inside = CountDownLatch(1)
        val left = CountDownLatch(1)
        var sawCancel = false
        DemoDownloads.fetcher = { clip, target, cancelled, _ ->
            inside.countDown()
            left.await(5, TimeUnit.SECONDS)
            sawCancel = cancelled()
            // A fetch that finished just as the demo was left still saved its file.
            target.parentFile!!.mkdirs()
            target.writeText("late")
            DemoFetch.Result.Done(target)
        }
        DemoDownloads.start(context, DemoClips.sintel)
        DemoDownloads.start(context, DemoClips.bigBuckBunny)
        val worker = thread { DemoDownloads.drain(context) }
        assertTrue(inside.await(5, TimeUnit.SECONDS))
        DemoDownloads.clear(context)
        left.countDown()
        worker.join(5_000)
        assertTrue(sawCancel)
        assertTrue(DemoDownloads.state.value.isEmpty())
        assertNull(DemoDownloads.fileFor(context, "sintel"))
        // The second clip was queued before leaving and is not fetched afterwards.
        assertFalse(File(DemoDownloads.dir(context), "big-buck-bunny.mp4").exists())
    }

    @Test
    fun `cancel stops the running clip and keeps the next`() {
        val inside = CountDownLatch(1)
        val cancelled = CountDownLatch(1)
        DemoDownloads.fetcher = { clip, target, isCancelled, _ ->
            if (clip.slug == "sintel") {
                inside.countDown()
                cancelled.await(5, TimeUnit.SECONDS)
            }
            if (isCancelled()) {
                DemoFetch.Result.Failed(DemoFetch.Reason.Cancelled)
            } else {
                target.parentFile!!.mkdirs()
                target.writeText(clip.slug)
                DemoFetch.Result.Done(target)
            }
        }
        DemoDownloads.start(context, DemoClips.sintel)
        DemoDownloads.start(context, DemoClips.bigBuckBunny)
        val worker = thread { DemoDownloads.drain(context) }
        assertTrue(inside.await(5, TimeUnit.SECONDS))
        DemoDownloads.cancel(context, "sintel")
        cancelled.countDown()
        worker.join(5_000)
        assertNull(DemoDownloads.state.value["sintel"])
        assertTrue(DemoDownloads.state.value["big-buck-bunny"] is DemoDownload.Done)
    }

    @Test
    fun `a failure shows as failed and starts again on a new ask`() {
        DemoDownloads.fetcher = { _, _, _, _ -> DemoFetch.Result.Failed(DemoFetch.Reason.Hash) }
        DemoDownloads.start(context, DemoClips.sintel)
        DemoDownloads.drain(context)
        assertTrue(DemoDownloads.state.value["sintel"] is DemoDownload.Failed)
        assertTrue(DemoDownloads.start(context, DemoClips.sintel))
    }

    @Test
    fun `too little room fails before any fetch`() {
        DemoDownloads.freeBytes = { 1_000L }
        DemoDownloads.start(context, DemoClips.sintel)
        DemoDownloads.drain(context)
        val failed = DemoDownloads.state.value["sintel"] as DemoDownload.Failed
        assertTrue(failed.reason, failed.reason.startsWith("Needs "))
        assertTrue(started.isEmpty())
    }

    @Test
    fun `a fetch that throws is a failure and the queue goes on`() {
        DemoDownloads.fetcher = { clip, target, _, _ ->
            if (clip.slug == "sintel") error("boom")
            target.parentFile!!.mkdirs()
            target.writeText("x")
            DemoFetch.Result.Done(target)
        }
        DemoDownloads.start(context, DemoClips.sintel)
        DemoDownloads.start(context, DemoClips.bigBuckBunny)
        DemoDownloads.drain(context)
        assertTrue(DemoDownloads.state.value["sintel"] is DemoDownload.Failed)
        assertTrue(DemoDownloads.state.value["big-buck-bunny"] is DemoDownload.Done)
    }

    @Test
    fun `a launcher that throws marks the clip failed instead of waiting`() {
        DemoDownloads.launcher = { error("not allowed") }
        assertFalse(DemoDownloads.start(context, DemoClips.sintel))
        assertTrue(DemoDownloads.state.value["sintel"] is DemoDownload.Failed)
        assertFalse(DemoDownloads.hasWork())
    }

    @Test
    fun `a stale finish does not wipe a clip asked for again after a cancel`() {
        val inside = CountDownLatch(1)
        val release = CountDownLatch(1)
        var calls = 0
        DemoDownloads.fetcher = { clip, target, isCancelled, _ ->
            if (++calls == 1) {
                inside.countDown()
                release.await(5, TimeUnit.SECONDS)
            }
            if (isCancelled()) {
                DemoFetch.Result.Failed(DemoFetch.Reason.Cancelled)
            } else {
                target.parentFile!!.mkdirs()
                target.writeText(clip.slug)
                DemoFetch.Result.Done(target)
            }
        }
        DemoDownloads.start(context, DemoClips.sintel)
        var waitingAtSecond: DemoDownload? = null
        var clips = 0
        val worker = thread { DemoDownloads.drain(context, onClip = { if (++clips == 2) waitingAtSecond = DemoDownloads.state.value[it.slug] }) }
        assertTrue(inside.await(5, TimeUnit.SECONDS))
        DemoDownloads.cancel(context, "sintel")
        DemoDownloads.start(context, DemoClips.sintel)
        release.countDown()
        worker.join(5_000)
        assertEquals(DemoDownload.Waiting, waitingAtSecond)
        assertTrue(DemoDownloads.state.value["sintel"] is DemoDownload.Done)
    }

    @Test
    fun `abort marks the running clip and the waiting ones failed`() {
        val inside = CountDownLatch(1)
        val release = CountDownLatch(1)
        DemoDownloads.fetcher = { _, _, isCancelled, _ ->
            inside.countDown()
            release.await(5, TimeUnit.SECONDS)
            assertTrue(isCancelled())
            DemoFetch.Result.Failed(DemoFetch.Reason.Cancelled)
        }
        DemoDownloads.start(context, DemoClips.sintel)
        DemoDownloads.start(context, DemoClips.bigBuckBunny)
        val worker = thread { DemoDownloads.drain(context) }
        assertTrue(inside.await(5, TimeUnit.SECONDS))
        DemoDownloads.abort()
        release.countDown()
        worker.join(5_000)
        assertTrue(DemoDownloads.state.value["sintel"] is DemoDownload.Failed)
        assertTrue(DemoDownloads.state.value["big-buck-bunny"] is DemoDownload.Failed)
    }

    @Test
    fun `the done notice outlives the service that ends right after the last clip`() {
        val manager = context.getSystemService(android.app.NotificationManager::class.java)
        manager.createNotificationChannel(android.app.NotificationChannel("t", "t", android.app.NotificationManager.IMPORTANCE_LOW))
        val done = android.app.Notification.Builder(context, "t").setSmallIcon(android.R.drawable.stat_sys_download_done).setContentTitle("Sintel").build()
        manager.notify(DemoDownloadService.DONE_ID, done)
        manager.notify(DemoDownloadService.NOTIFICATION_ID, done)

        org.robolectric.Robolectric.buildService(DemoDownloadService::class.java).create().destroy()

        assertEquals(1, org.robolectric.Shadows.shadowOf(manager).allNotifications.size)
        assertNotNull(org.robolectric.Shadows.shadowOf(manager).getNotification(null, DemoDownloadService.DONE_ID))
        assertNull(org.robolectric.Shadows.shadowOf(manager).getNotification(null, DemoDownloadService.NOTIFICATION_ID))
    }
}
