package com.tmplayer.data

import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A cancel is written down even when it ends the service, so the video never comes back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class DownloadServiceWriteTest {

    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()

    @Before
    fun online() = usableWifi(context)

    @After
    fun clear() = OfflineDownloads.active.value.keys.forEach(OfflineDownloads::forget)

    @Test fun `cancelling the last row is written after the service is gone`() = runBlocking {
        val settings = SettingsStore(context)
        OfflineDownloads.restore(settings, database = "samedatabase")
        val request = DownloadRequest(
            fileId = 11, title = "v", sizeBytes = 0, chatId = 0, messageId = 0, chatTitle = "c",
            durationSec = 60, mimeType = "video/mp4", fileName = "v.mp4",
        )
        val controller = Robolectric.buildService(DownloadService::class.java).create()
        controller.get().onStartCommand(request.intent(context, DownloadService.ACTION_DOWNLOAD), 0, 1)
        assertTrue("queued", until { settings.downloadQueueNow().isNotEmpty() })

        // Another write holds the queue's lock while the cancel and the service's end happen.
        val held = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val other = launch(Dispatchers.Default) {
            OfflineDownloads.persistQueue(settings) {
                held.complete(Unit)
                gate.await()
            }
        }
        held.await()
        val cancel = Intent(context, DownloadService::class.java)
            .setAction(DownloadService.ACTION_CANCEL).putExtra(DownloadService.EXTRA_FILE_ID, 11)
        controller.get().onStartCommand(cancel, 0, 2)
        delay(200)
        controller.destroy()
        gate.complete(Unit)
        other.join()

        assertTrue("the cancelled video is still stored", until { settings.downloadQueueNow().isEmpty() })
    }

    private suspend fun until(done: suspend () -> Boolean): Boolean =
        withTimeoutOrNull(5_000) { while (!done()) delay(20) } != null
}
