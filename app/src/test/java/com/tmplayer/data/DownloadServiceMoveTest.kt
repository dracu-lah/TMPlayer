package com.tmplayer.data

import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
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
        DownloadService.beforeRecord = {}
        DownloadService.afterFailed = {}
        DownloadService.eraseWaitMs = 5_000L
        services.forEach { it.destroy() }
        AndroidStorage.profileDownloadsDir(context, null).listFiles()?.forEach { it.delete() }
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

    private val services = mutableListOf<org.robolectric.android.controller.ServiceController<DownloadService>>()

    private fun controller() = Robolectric.buildService(DownloadService::class.java).create().also { services += it }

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
        val service = controller().get()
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
        val service = controller().get()
        service.ask(FIRST)
        service.ask(SECOND)
        await("the second one takes the slot") { stage(SECOND) == OfflineDownloads.Stage.Running }
        Thread.sleep(1_000)
        assertEquals(OfflineDownloads.Stage.Running, stage(SECOND))
        val _ = gate.complete(Unit)
        await("then it says there is no room") { stage(SECOND) == OfflineDownloads.Stage.Failed }
    }

    /** One video asked for and held in its move: [atRecord] true once it is in Downloads, else before. */
    private fun held(atRecord: Boolean): Triple<org.robolectric.android.controller.ServiceController<DownloadService>, File, () -> Int> {
        val source = cached(FIRST)
        var turns = 0
        DownloadService.beforeMove = {
            turns++
            if (!atRecord) gate.await()
        }
        var recording = false
        if (atRecord) {
            DownloadService.beforeRecord = {
                recording = true
                gate.await()
            }
        }
        val controller = controller()
        controller.get().ask(FIRST)
        await("the move is held") { if (atRecord) recording else turns == 1 }
        return Triple(controller, source, { turns })
    }

    private fun moved() = AndroidStorage.profileDownloadsDir(context, null).listFiles().orEmpty().toList()

    /** Long enough for a move that was let go to have done all it was going to. */
    private fun settle() = repeat(25) {
        shadowOf(android.os.Looper.getMainLooper()).idle()
        Thread.sleep(20)
    }

    @Test fun `cancelling the video being copied stops the copy and records nothing`() {
        val (controller, source, _) = held(atRecord = false)
        controller.get().send(DownloadService.ACTION_CANCEL, FIRST)
        settle()
        val _ = gate.complete(Unit)
        await("the service ends") { shadowOf(controller.get()).isStoppedBySelf }
        settle()
        assertEquals(null, recorded(FIRST))
        assertTrue(source.isFile)
        assertEquals(emptyList<File>(), moved())
    }

    @Test fun `cancelling as the file lands removes it like a finished download`() {
        val (controller, _, _) = held(atRecord = true)
        controller.get().send(DownloadService.ACTION_CANCEL, FIRST)
        val _ = gate.complete(Unit)
        await("removed") { moved().isEmpty() && recorded(FIRST) == null }
        settle()
        assertEquals(null, recorded(FIRST))
        assertEquals(null, stage(FIRST))
    }

    @Test fun `a service made anew during a copy does not move the video again`() {
        val (old, _, turns) = held(atRecord = false)
        old.destroy()
        services.remove(old)
        val next = controller().get()
        next.send(DownloadService.ACTION_RESUME, FIRST)
        settle()
        assertEquals(1, turns())
        val _ = gate.complete(Unit)
        await("moved and off the list") { stage(FIRST) == null && recorded(FIRST) != null }
        settle()
        assertEquals(1, turns())
        assertEquals(1, moved().size)
    }

    @Test fun `a service made anew during a copy can cancel it`() {
        val (old, source, _) = held(atRecord = false)
        old.destroy()
        services.remove(old)
        controller().get().send(DownloadService.ACTION_CANCEL, FIRST)
        settle()
        val _ = gate.complete(Unit)
        settle()
        assertEquals(null, recorded(FIRST))
        assertTrue(source.isFile)
        assertEquals(emptyList<File>(), moved())
    }

    @Test fun `a move ending after the rows were replaced leaves the new one's request`() {
        val (controller, _, _) = held(atRecord = true)
        val requests = org.robolectric.util.ReflectionHelpers
            .getField<LinkedHashMap<Int, DownloadRequest>>(controller.get(), "requests")
        // As a switch or a sign out does: the rows go, and the same file id is asked for afresh.
        OfflineDownloads.newDatabase()
        await("the old requests are let go") { requests.isEmpty() }
        requests[FIRST] = request(FIRST)
        val _ = gate.complete(Unit)
        await("the old move ends") { recorded(FIRST) != null }
        settle()
        assertEquals(setOf(FIRST), requests.keys)
    }

    @Test fun `a record that cannot be written leaves a failed row, and Try again records it`() {
        DownloadService.beforeMove = {}
        val source = cached(FIRST)
        var full = true
        DownloadService.beforeRecord = { if (full) throw java.io.IOException("write failed") }
        val service = controller().get()
        service.ask(FIRST)
        await("failed") { stage(FIRST) == OfflineDownloads.Stage.Failed }
        assertTrue(source.isFile)
        assertEquals(emptyList<File>(), moved())
        assertEquals(null, recorded(FIRST))
        full = false
        service.ask(FIRST)
        await("recorded") { stage(FIRST) == null && recorded(FIRST) != null }
        assertEquals(1, moved().size)
    }

    @Test fun `Try again pressed while the failed move winds up still moves the video`() {
        DownloadService.beforeMove = {}
        val _ = cached(FIRST)
        var full = true
        DownloadService.beforeRecord = { if (full) throw java.io.IOException("write failed") }
        DownloadService.afterFailed = { gate.await() }
        val service = controller().get()
        service.ask(FIRST)
        await("failed") { stage(FIRST) == OfflineDownloads.Stage.Failed }
        full = false
        service.ask(FIRST)
        await("the second try reaches its move") { stage(FIRST) == OfflineDownloads.Stage.Moving }
        settle()
        val _ = gate.complete(Unit)
        await("recorded") { stage(FIRST) == null && recorded(FIRST) != null }
        assertEquals(1, moved().size)
    }

    private fun orphan(bytes: Int): File {
        DownloadService.beforeMove = {}
        telegram.files[FIRST] = FakeTelegram.Held(2_000, null)
        telegram.messages[FIRST.toLong()] = FIRST to 2_000L
        val into = AndroidStorage.profileDownloadsDir(context, null).apply { mkdirs() }
        return File(into, "Harbour $FIRST.mkv").apply { writeBytes(ByteArray(bytes)) }
    }

    @Test fun `a video a killed move left in Downloads is recorded, not fetched again`() {
        val left = orphan(2_000)
        controller().get().ask(FIRST)
        await("recorded") { stage(FIRST) == null && recorded(FIRST) != null }
        assertEquals(left.absolutePath, recorded(FIRST)!!.localPath)
        assertEquals(listOf(left), moved())
    }

    @Test fun `a file of another size in Downloads is left alone and the video is fetched`() {
        val other = orphan(1_999)
        controller().get().ask(FIRST)
        await("fetching") { stage(FIRST) == OfflineDownloads.Stage.Running }
        settle()
        assertEquals(null, recorded(FIRST))
        assertEquals(1_999L, other.length())
    }

    @Test fun `cancel after a sign out and in does not act on the old database's move`() {
        val (controller, _, _) = held(atRecord = true)
        // The same file id, on the new database.
        OfflineDownloads.newDatabase()
        controller.get().send(DownloadService.ACTION_CANCEL, FIRST)
        val _ = gate.complete(Unit)
        await("the old move records") { recorded(FIRST) != null }
        settle()
        assertEquals(1, moved().size)
        assertTrue(recorded(FIRST) != null)
    }

    /** Sign out of the open profile, off the main thread's way, which the move may need. */
    private fun signOut(deleteDownloads: Boolean, last: Boolean = false): kotlinx.coroutines.Job =
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
            com.tmplayer.ui.settings.forgetProfile(
                context, SettingsStore(context), WatchedStore(context), deleteDownloads, last,
            )
        }

    @Test fun `signing out with deletion during a copy stops it and records nothing`() {
        val (_, _, _) = held(atRecord = false)
        val out = signOut(deleteDownloads = true)
        await("signed out without waiting for the copy to be let go") { out.isCompleted }
        settle()
        assertEquals(null, recorded(FIRST))
        assertEquals(emptyList<File>(), moved())
    }

    @Test fun `signing out with deletion between the rename and the record leaves neither`() {
        val (_, _, _) = held(atRecord = true)
        val out = signOut(deleteDownloads = true)
        settle()
        assertFalse("waits for the move", out.isCompleted)
        val _ = gate.complete(Unit)
        await("signed out") { out.isCompleted }
        settle()
        assertEquals(null, recorded(FIRST))
        assertEquals(emptyList<File>(), moved())
    }

    @Test fun `signing out that keeps downloads lets the move finish and keeps its record`() {
        val (_, _, _) = held(atRecord = true)
        val out = signOut(deleteDownloads = false)
        await("signed out") { out.isCompleted }
        val _ = gate.complete(Unit)
        await("moved and recorded") { recorded(FIRST) != null && moved().size == 1 }
    }

    private fun eraseAtRecord(last: Boolean) {
        val (_, source, _) = held(atRecord = true)
        val out = signOut(deleteDownloads = true, last = last)
        settle()
        val _ = gate.complete(Unit)
        await("signed out") { out.isCompleted }
        settle()
        assertFalse("the video in the cache is gone", source.exists())
        assertEquals(emptyList<File>(), moved())
        assertEquals(null, recorded(FIRST))
    }

    @Test fun `deleting downloads during a renamed move leaves no video in the cache either`() =
        eraseAtRecord(last = false)

    @Test fun `the last profile's sign out with deletion leaves no video either`() = eraseAtRecord(last = true)

    @Test fun `a move that outlasts the wait still leaves no file and no record`() {
        DownloadService.eraseWaitMs = 100
        val (_, source, _) = held(atRecord = true)
        val out = signOut(deleteDownloads = true)
        await("signed out without the move") { out.isCompleted }
        val _ = gate.complete(Unit)
        await("cleared") { !source.exists() && moved().isEmpty() }
        settle()
        assertEquals(null, recorded(FIRST))
    }

    @Test fun `a move waiting its turn never runs once its downloads are deleted`() {
        val (_, files) = twoFinished()
        val out = signOut(deleteDownloads = true)
        await("signed out") { out.isCompleted }
        val _ = gate.complete(Unit)
        settle()
        assertFalse(files.first.exists())
        assertEquals(null, recorded(FIRST))
        assertEquals(null, recorded(SECOND))
        assertEquals(emptyList<File>(), moved())
    }

    /** A file a killed move left, its row still in the stored queue, then a sign out. */
    private fun signOutOverOrphan(bytes: Int, deleteDownloads: Boolean): File {
        val left = orphan(bytes)
        runBlocking { SettingsStore(context).saveDownloadQueue(listOf(request(FIRST))) }
        val out = signOut(deleteDownloads)
        await("signed out") { out.isCompleted }
        return left
    }

    @Test fun `deleting downloads takes the file a killed move left unrecorded`() =
        assertFalse(signOutOverOrphan(2_000, deleteDownloads = true).exists())

    @Test fun `two queued videos of one name and size lose both unrecorded files, no third`() {
        val first = orphan(2_000)
        val (second, third) = listOf(2, 3).map { first.resolveSibling("Harbour $FIRST ($it).mkv").apply { writeBytes(ByteArray(2_000)) } }
        val twin = request(FIRST).copy(fileId = SECOND, messageId = SECOND.toLong())
        runBlocking { SettingsStore(context).saveDownloadQueue(listOf(request(FIRST), twin)) }
        val out = signOut(deleteDownloads = true)
        await("signed out") { out.isCompleted }
        assertFalse(first.exists())
        assertFalse(second.exists())
        assertTrue(third.isFile)
    }

    @Test fun `deleting downloads leaves a file of another size alone`() =
        assertTrue(signOutOverOrphan(1_999, deleteDownloads = true).exists())

    @Test fun `signing out that keeps downloads keeps an unrecorded file`() =
        assertTrue(signOutOverOrphan(2_000, deleteDownloads = false).exists())

    @Test fun `cancel after switching away and back still stops the running move`() {
        val (controller, _, _) = held(atRecord = true)
        val turn = Class.forName("com.tmplayer.data.ProfileTurn")
        val was = com.tmplayer.data.Accounts.stamp
        // As A, then B, then A again: the same profile and database, two switches later.
        org.robolectric.util.ReflectionHelpers.setStaticField(turn, "now", AccountStamp(was.generation + 2, was.folder))
        try {
            controller.get().send(DownloadService.ACTION_CANCEL, FIRST)
            val _ = gate.complete(Unit)
            await("removed") { moved().isEmpty() && recorded(FIRST) == null }
            settle()
            assertEquals(null, recorded(FIRST))
        } finally {
            org.robolectric.util.ReflectionHelpers.setStaticField(turn, "now", was)
        }
    }

    /** A new client numbers its files afresh: another queued video can get the moving one's number. */
    @Test fun `cancelling another video under the moving one's number leaves the move alone`() {
        val (controller, _, _) = held(atRecord = true)
        val other = request(FIRST).copy(title = "Orchard", messageId = 99)
        OfflineDownloads.forget(FIRST)
        OfflineDownloads.note(
            OfflineDownloads.Progress(
                request = other, downloadedBytes = 0, totalBytes = other.sizeBytes,
                stage = OfflineDownloads.Stage.Queued, order = OfflineDownloads.nextOrder(),
            ),
        )
        controller.get().send(DownloadService.ACTION_CANCEL, FIRST)
        val _ = gate.complete(Unit)
        await("the move records") { recorded(FIRST) != null }
        settle()
        assertEquals(1, moved().size)
        assertTrue(recorded(FIRST) != null)
    }

    private companion object {
        const val CHAT = 7L
        const val FIRST = 21
        const val SECOND = 22
    }

    @Test fun `a video under the moving one's number is moved too, and keeps its row and file`() {
        val turns = java.util.concurrent.atomic.AtomicInteger()
        DownloadService.beforeMove = {}
        DownloadService.beforeRecord = { if (turns.incrementAndGet() == 1) gate.await() }
        cached(FIRST)
        val service = controller().get()
        service.ask(FIRST)
        await("the first at its record") { turns.get() == 1 }
        // A new client: the first one's number is another video's now.
        telegram.renew()
        telegram.messages[FIRST.toLong()] = 31 to 2_000L
        val other = dir.resolve("other").apply { writeBytes(ByteArray(2_000) { 7 }) }
        telegram.whole(FIRST, other)
        telegram.messages[9L] = FIRST to 2_000L
        OfflineDownloads.forget(FIRST)
        service.onStartCommand(
            request(FIRST).copy(messageId = 9, title = "Orchard").intent(context, DownloadService.ACTION_DOWNLOAD), 0, 9,
        )
        settle()
        val _ = gate.complete(Unit)
        try {
            await("the other one recorded") { recorded(9)?.localPath != null }
            assertEquals(2_000L, File(recorded(9)!!.localPath!!).length())
            assertEquals(7.toByte(), File(recorded(9)!!.localPath!!).readBytes().first())
            assertTrue(recorded(FIRST)?.localPath != null)
        } finally {
            runBlocking { SettingsStore(context).forgetDownload(CHAT, 9) }
        }
    }
}
