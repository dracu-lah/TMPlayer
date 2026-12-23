package com.tmplayer.ui.profiles

import androidx.test.core.app.ApplicationProvider
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.SettingsStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A profile switch leaves the old profile's queue written as paused, so it never resumes by itself. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SwitchWritesQueueTest {

    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()

    @After
    fun clear() = OfflineDownloads.active.value.keys.forEach(OfflineDownloads::forget)

    @Test fun `the pause is stored before the switch goes on`() = runBlocking {
        val settings = SettingsStore(context)
        OfflineDownloads.restore(settings, database = "samedatabase")
        val request = DownloadRequest(
            fileId = 13, title = "v", sizeBytes = 1, chatId = -1, messageId = 1, chatTitle = "c",
            durationSec = 1, mimeType = "video/mp4", fileName = "v.mp4",
        )
        OfflineDownloads.note(OfflineDownloads.Progress(request, 0, 1, OfflineDownloads.Stage.Running))
        OfflineDownloads.persistQueue(settings)
        assertEquals(setOf(13), settings.downloadBusyNow().ids)
        // The service has stopped the row and its own write has not happened.
        OfflineDownloads.stage(13, OfflineDownloads.Stage.Paused)

        AndroidProfilePlatform(context).beforeSwitch {}

        assertEquals(emptySet<Int>(), settings.downloadBusyNow().ids)
    }
}
