package com.tmplayer.data

import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

/** A move into Downloads is off the queue's slot: the next video goes on while it runs. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class DownloadServiceMoveTest {

    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val telegram = FakeTelegram()
    private val dir: File = Files.createTempDirectory("tm-move-app").toFile()
    private val gate = CompletableDeferred<Unit>()

    @Before
    fun online() {
        usableWifi(context)
        org.robolectric.shadows.ShadowStatFs.registerStats(context.filesDir, 1_000_000, 500_000, 500_000)
        DownloadService.beforeMove = { if (it == FIRST) gate.await() }
        telegram.install()
    }

    @After
    fun clear() {
        val _ = gate.complete(Unit)
        DownloadService.beforeMove = {}
        OfflineDownloads.active.value.keys.forEach(OfflineDownloads::forget)
        runBlocking {
            SettingsStore(context).forgetDownload(CHAT, FIRST.toLong())
            SettingsStore(context).forgetDownload(CHAT, SECOND.toLong())
        }
        telegram.uninstall()
        dir.deleteRecursively()
    }

    private fun request(id: Int) = DownloadRequest(
        fileId = id, title = "Harbour $id", sizeBytes = 2_000, chatId = CHAT, messageId = id.toLong(), chatTitle = "c",
        durationSec = 60, mimeType = "video/x-matroska", fileName = "v.mkv",
    )

    /** A video already whole in the cache, as TDLib leaves it. */
    private fun cached(id: Int) = dir.resolve("cached$id").apply { writeBytes(ByteArray(2_000)) }.also {
        telegram.whole(id, it)
        telegram.messages[id.toLong()] = id to 2_000L
    }

    private fun DownloadService.ask(id: Int) =
        onStartCommand(request(id).intent(context, DownloadService.ACTION_DOWNLOAD), 0, id)

    private fun DownloadService.send(action: String, id: Int) =
        onStartCommand(Intent(context, DownloadService::class.java).setAction(action).putExtra(DownloadService.EXTRA_FILE_ID, id), 0, id)

    private fun stage(id: Int) = OfflineDownloads.active.value[id]?.stage

    private fun await(what: String, done: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!done() && System.currentTimeMillis() < end) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        assertTrue("$what, rows ${OfflineDownloads.ordered.map { it.fileId to it.stage }}", done())
    }

    private fun recorded(id: Int) = runBlocking { SettingsStore(context).downloadRecord(CHAT, id.toLong()) }

    /** Both asked for, the first one's move held, the second waiting its turn to move. */
    private fun twoFinished(): Pair<DownloadService, Pair<File, File>> {
        val files = cached(FIRST) to cached(SECOND)
        val service = Robolectric.buildService(DownloadService::class.java).create().get()
        service.ask(FIRST)
        service.ask(SECOND)
        await("the second one is reached while the first moves") {
            stage(FIRST) == OfflineDownloads.Stage.Moving && stage(SECOND) == OfflineDownloads.Stage.Moving
        }
        return service to files
    }

    @Test fun `the next video is taken while one moves, and they move one at a time`() {
        val (service, files) = twoFinished()
        Thread.sleep(200)
        assertTrue("the second waits its turn", files.second.isFile)
        assertFalse(shadowOf(service).isStoppedBySelf)
        val _ = gate.complete(Unit)
        await("both moved") { OfflineDownloads.active.value.isEmpty() }
        assertEquals(2_000L, File(recorded(FIRST)!!.localPath).length())
        assertEquals(2_000L, File(recorded(SECOND)!!.localPath).length())
        await("the service ends after the last move") { shadowOf(service).isStoppedBySelf }
    }

    @Test fun `a move waiting its turn can be cancelled, its file left in the cache`() {
        val (service, files) = twoFinished()
        service.send(DownloadService.ACTION_CANCEL, SECOND)
        val _ = gate.complete(Unit)
        await("the first moved") { OfflineDownloads.active.value.isEmpty() && recorded(FIRST) != null }
        Thread.sleep(200)
        assertTrue(files.second.isFile)
        assertEquals(null, recorded(SECOND))
    }

    @Test fun `pausing the one being moved keeps the service until it has moved`() {
        val (service, _) = twoFinished()
        service.send(DownloadService.ACTION_PAUSE, OfflineDownloads.EVERYTHING)
        Thread.sleep(200)
        assertFalse(shadowOf(service).isStoppedBySelf)
        val _ = gate.complete(Unit)
        await("the first moved") { recorded(FIRST) != null }
        await("then the service ends") { shadowOf(service).isStoppedBySelf }
        assertEquals(OfflineDownloads.Stage.Paused, stage(SECOND))
    }

    @Test fun `with no room for the next one it waits for the move before saying so`() {
        org.robolectric.shadows.ShadowStatFs.registerStats(context.filesDir, 1_000_000, 0, 0)
        val _ = cached(FIRST)
        telegram.files[SECOND] = FakeTelegram.Held(2_000, null)
        telegram.messages[SECOND.toLong()] = SECOND to 2_000L
        val service = Robolectric.buildService(DownloadService::class.java).create().get()
        service.ask(FIRST)
        service.ask(SECOND)
        await("the second one takes the slot") { stage(SECOND) == OfflineDownloads.Stage.Running }
        Thread.sleep(1_000)
        assertEquals(OfflineDownloads.Stage.Running, stage(SECOND))
        val _ = gate.complete(Unit)
        await("then it says there is no room") { stage(SECOND) == OfflineDownloads.Stage.Failed }
    }

    private companion object {
        const val CHAT = 7L
        const val FIRST = 21
        const val SECOND = 22
    }
}
