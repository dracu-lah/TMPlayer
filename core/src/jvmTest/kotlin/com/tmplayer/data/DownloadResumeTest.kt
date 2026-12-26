package com.tmplayer.data

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** BG-1e: what a kill or the service's time limit stopped is resumed once; a paused row never is. */
class DownloadResumeTest {

    private val dir: File = Files.createTempDirectory("resume").toFile()
    private val settings = SettingsStore(SettingsStore.openDataStore(File(dir, SettingsStore.FILE_NAME)))

    private fun request(id: Int) = DownloadRequest(
        fileId = id, title = "v$id", sizeBytes = 1_000, chatId = -100L, messageId = id.toLong(),
        chatTitle = "c", durationSec = 60, mimeType = "video/mp4", fileName = "v$id.mp4",
    )

    @After
    fun tearDown() = OfflineDownloads.resetForTest()

    private suspend fun write() = OfflineDownloads.persistQueue(settings, database = "samedatabase")

    private fun note(id: Int, stage: OfflineDownloads.Stage) =
        OfflineDownloads.note(OfflineDownloads.Progress(request(id), 0, 1_000, stage, order = id.toLong()))

    /** The process ends and the app is opened again. */
    private suspend fun kill() {
        OfflineDownloads.resetForTest()
        OfflineDownloads.restore(settings, database = "samedatabase", resumes = true)
    }

    @Test fun `what was on its way is resumed, what the viewer paused is not`() = runBlocking {
        kill()
        note(1, OfflineDownloads.Stage.Running)
        note(2, OfflineDownloads.Stage.Paused)
        note(3, OfflineDownloads.Stage.Offline)
        note(4, OfflineDownloads.Stage.Failed)
        write()
        kill()
        assertEquals(listOf(1, 3), OfflineDownloads.takeInterrupted())
        assertTrue(OfflineDownloads.active.value.values.all { it.stage == OfflineDownloads.Stage.Paused })
    }

    /** A run that asks for bytes and writes the queue, as the runner does. */
    private suspend fun ask() {
        OfflineDownloads.noteAsked()
        note(1, OfflineDownloads.Stage.Running)
        write()
    }

    @Test fun `noteAsked counts a run once`() = runBlocking {
        kill()
        assertTrue(OfflineDownloads.noteAsked())
        assertFalse(OfflineDownloads.noteAsked())
        kill()
        assertTrue(OfflineDownloads.noteAsked())
    }

    @Test fun `two runs that asked and got nothing stop it, and a byte starts the count over`() = runBlocking {
        kill()
        ask()
        kill()
        assertEquals(listOf(1), OfflineDownloads.takeInterrupted())
        ask()
        assertTrue(OfflineDownloads.noteBytes())
        note(1, OfflineDownloads.Stage.Running)
        write()
        kill()
        assertEquals(listOf(1), OfflineDownloads.takeInterrupted())
        ask()
        kill()
        assertEquals(listOf(1), OfflineDownloads.takeInterrupted())
        ask()
        kill()
        assertEquals(emptyList<Int>(), OfflineDownloads.takeInterrupted())
        kill()
        assertEquals(emptyList<Int>(), OfflineDownloads.takeInterrupted())
    }

    @Test fun `rows waiting for Wi-Fi survive endings that never asked for bytes`() = runBlocking {
        kill()
        (1..5).forEach { note(it, OfflineDownloads.Stage.NoWifi) }
        write()
        repeat(3) {
            kill()
            assertEquals((1..5).toList(), OfflineDownloads.takeInterrupted())
            write()
        }
    }

    @Test fun `a row the viewer paused stays paused through every ending`() = runBlocking {
        kill()
        note(1, OfflineDownloads.Stage.Paused)
        note(2, OfflineDownloads.Stage.NoWifi)
        write()
        repeat(3) {
            kill()
            assertEquals(listOf(2), OfflineDownloads.takeInterrupted())
            write()
        }
    }

    @Test fun `once per process and profile, so a switch back resumes nothing`() = runBlocking {
        kill()
        note(1, OfflineDownloads.Stage.Running)
        write()
        kill()
        assertEquals(listOf(1), OfflineDownloads.takeInterrupted())
        OfflineDownloads.newDatabase()
        OfflineDownloads.restore(settings, database = "samedatabase", resumes = true)
        assertEquals(emptyList<Int>(), OfflineDownloads.takeInterrupted())
    }

    @Test fun `a queue of another database keeps nothing`() = runBlocking {
        kill()
        note(1, OfflineDownloads.Stage.Running)
        write()
        OfflineDownloads.resetForTest()
        OfflineDownloads.restore(settings, database = "newdatabase2", resumes = true)
        assertEquals(emptyList<Int>(), OfflineDownloads.takeInterrupted())
        assertEquals(DownloadBusy.NONE, settings.downloadBusyNow())
    }

    @Test fun `an old queue with no mark resumes nothing`() = runBlocking {
        settings.saveDownloadQueue(listOf(request(1)), database = "samedatabase")
        kill()
        assertEquals(setOf(1), OfflineDownloads.active.value.keys)
        assertEquals(emptyList<Int>(), OfflineDownloads.takeInterrupted())
    }

    @Test fun `a platform that resumes nothing marks nothing`() = runBlocking {
        kill()
        note(1, OfflineDownloads.Stage.Running)
        write()
        OfflineDownloads.resetForTest()
        OfflineDownloads.restore(settings, database = "samedatabase")
        assertEquals(setOf(1), OfflineDownloads.active.value.keys)
        assertTrue(OfflineDownloads.active.value.values.none { it.interrupted })
    }

    @Test fun `garbage in the key reads as nothing`() {
        listOf(null, "", "|", "x|1", "1", "-", "1".repeat(100_000)).forEach {
            assertTrue(DownloadBusy.decode(it).ids.isEmpty())
        }
        assertEquals(DownloadBusy(setOf(3, 4), 2), DownloadBusy.decode("99|a,-1,0,3,,4,99999999999999"))
    }
}
