package com.tmplayer.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** BG-1e: the resume waits for the profile to be open, and uses the runner like a press does. */
class ResumeInterruptedTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val asked = ArrayList<Int>()
    private val runner = object : DownloadRunner {
        override fun download(request: DownloadRequest) { asked += request.fileId }
        override fun cancel(fileId: Int) = Unit
        override fun pause(fileId: Int) = Unit
    }

    @After
    fun clear() {
        OfflineDownloads.active.value.keys.forEach(OfflineDownloads::forget)
    }

    @Test fun `nothing is asked for while the profile is hidden`() = runBlocking {
        val settings = SettingsStore(SettingsStore.openDataStore(File(folder.root, "prefs/${SettingsStore.FILE_NAME}")))
        OfflineDownloads.restore(settings, database = "samedatabase")
        val request = DownloadRequest(
            fileId = 5, title = "v", sizeBytes = 1, chatId = -1, messageId = 1, chatTitle = "c",
            durationSec = 1, mimeType = "video/mp4", fileName = "v.mp4",
        )
        OfflineDownloads.note(OfflineDownloads.Progress(request, 0, 1, OfflineDownloads.Stage.Running))
        OfflineDownloads.stage(5, OfflineDownloads.Stage.Paused, interrupted = true)
        val hidden = MutableStateFlow(true)
        val waiting = launch { OfflineDownloads.resumeInterrupted(runner, hidden) }
        yield()
        assertEquals(emptyList<Int>(), asked)
        hidden.value = false
        waiting.join()
        assertEquals(listOf(5), asked)
        OfflineDownloads.stage(5, OfflineDownloads.Stage.Paused)
        OfflineDownloads.resumeInterrupted(runner, flowOf(false))
        assertEquals("a paused row is the viewer's", listOf(5), asked)
    }
}
