package com.tmplayer.desktop

import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.FakeTelegram
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.SettingsStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** A queue row whose stored file id names a whole small file in this run is not that video. */
class DesktopVanishedPartFileTest {
    private val dir = Files.createTempDirectory("tm-vanish-desktop").toFile()
    private val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
    private val telegram = FakeTelegram()
    private val downloads = dir.resolve("Downloads")

    @After
    fun tearDown() {
        telegram.uninstall()
        OfflineDownloads.active.value.keys.toList().forEach(OfflineDownloads::forget)
    }

    @Test
    fun `the row is not moved at launch and Resume fetches the video's own file`() = runBlocking {
        val thumb = dir.resolve("thumb.jpg").apply { writeBytes(ByteArray(12_000)) }
        telegram.whole(12, thumb)
        telegram.files[88] = FakeTelegram.Held(2_000_000, null)
        telegram.messages[2L] = 88 to 2_000_000L
        telegram.install()
        val request = DownloadRequest(
            fileId = 12, title = "Harbour", sizeBytes = 2_000_000, chatId = 7, messageId = 2, chatTitle = "c",
            durationSec = 60, mimeType = "video/x-matroska", fileName = "v.mkv",
        )
        settings.saveDownloadQueue(listOf(request), database = "db")
        // Read here, naming the database (a test has none on disk); the runner's own restore then only moves.
        OfflineDownloads.restore(settings, database = "db")
        val runner = DesktopDownloadRunner(settings, downloadsDir = { downloads }, isOpen = { false })
        runner.restore()
        Thread.sleep(500)
        assertEquals(OfflineDownloads.Stage.Paused, OfflineDownloads.active.value[12]?.stage)
        assertTrue("the small file stays where it is", thumb.isFile)
        assertNull(settings.downloadRecord(7, 2)?.localPath)

        OfflineDownloads.resume(runner, 12)
        val end = System.currentTimeMillis() + 10_000
        while (OfflineDownloads.active.value[88]?.stage != OfflineDownloads.Stage.Failed && System.currentTimeMillis() < end) {
            Thread.sleep(20)
        }
        // The fake refuses the fetch: what matters is which file was asked for.
        assertEquals(setOf(88), OfflineDownloads.active.value.keys)
        assertTrue(thumb.isFile)
    }
}
