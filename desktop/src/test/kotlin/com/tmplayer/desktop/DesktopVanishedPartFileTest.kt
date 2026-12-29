package com.tmplayer.desktop

import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.FakeTelegram
import com.tmplayer.data.MediaItem
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.SettingsStore
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

    private val runners = mutableListOf<DesktopDownloadRunner>()

    private fun runner() = DesktopDownloadRunner(settings, downloadsDir = { downloads }, isOpen = { false }).also { runners += it }

    @After
    fun tearDown() {
        // A runner left alive holds and fetches the next test's rows.
        runners.forEach { runner ->
            val scope = runner.javaClass.getDeclaredField("scope").apply { isAccessible = true }.get(runner)
            (scope as kotlinx.coroutines.CoroutineScope).cancel()
        }
        telegram.uninstall()
        // The rows of a process that just started, or the next test's restore reads nothing
        // (core's own reset is internal).
        OfflineDownloads::class.java.declaredMethods.first { it.name.startsWith("dropRowsQuietly") }
            .apply { isAccessible = true }.invoke(OfflineDownloads)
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
        val runner = runner()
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

    @Test
    fun `a whole piece of the same size is not moved in as the other piece`() = runBlocking {
        val second = dir.resolve("piece2").apply { writeBytes(ByteArray(2_000_000)) }
        telegram.files[12] = FakeTelegram.Held(2_000_000, second)
        telegram.files[88] = FakeTelegram.Held(2_000_000, null)
        telegram.messages[2L] = 88 to 2_000_000L
        telegram.install()
        val request = DownloadRequest(
            fileId = 12, title = "Harbour", sizeBytes = 2_000_000, chatId = 7, messageId = 2, chatTitle = "c",
            durationSec = 60, mimeType = "video/x-matroska", fileName = "v.mkv",
        )
        settings.saveDownloadQueue(listOf(request), database = "db")
        OfflineDownloads.restore(settings, database = "db")
        runner().restore()
        Thread.sleep(500)
        assertEquals(OfflineDownloads.Stage.Paused, OfflineDownloads.active.value[12]?.stage)
        assertTrue("the other piece stays where it is", second.isFile)
        assertNull(settings.downloadRecord(7, 2)?.localPath)
    }

    @Test
    fun `an old download whose message does not answer is neither measured nor shown complete`() = runBlocking {
        val others = dir.resolve("another").apply { writeBytes(ByteArray(2_000_000)) }
        telegram.whole(12, others)
        telegram.install()
        val record = com.tmplayer.data.ResumeRecord(7, 2, 12, "Harbour", "c", 2_000_000, 60, positionMs = 0, durationMs = 0, updatedAt = 1)
        assertEquals(0L, DownloadIndex.bytesHeld(record))
        assertEquals(com.tmplayer.data.LocalFileAvailability.Missing, DownloadIndex.legacyAvailability(record))
    }

    /** A download from before the folder: stored as file 12, which is another video's in this run. */
    private suspend fun oldDownload(): Pair<File, File> {
        val others = dir.resolve("others").apply { writeBytes(ByteArray(2_000_000)) }
        val own = dir.resolve("own").apply { writeBytes(ByteArray(2_000_000)) }
        telegram.files[12] = FakeTelegram.Held(2_000_000, others)
        telegram.files[88] = FakeTelegram.Held(2_000_000, own)
        telegram.messages[2L] = 88 to 2_000_000L
        telegram.install()
        settings.noteDownload(
            MediaItem(7, 2, 12, "Harbour", 2_000_000, 60, "video/x-matroska", 0, null, 0), "c",
        )
        return others to own
    }

    @Test
    fun `removing an old download deletes the file its message names now`() = runBlocking {
        val (others, own) = oldDownload()
        assertTrue(DownloadIndex.delete(settings, settings.downloadRecord(7, 2)!!))
        assertTrue(others.isFile)
        assertEquals(false, own.isFile)
    }

    @Test
    fun `removing an old download with no answer deletes nothing, keeps the row and says so`() = runBlocking {
        val (others, own) = oldDownload()
        telegram.messages.clear()
        assertFalse(DownloadIndex.delete(settings, settings.downloadRecord(7, 2)!!, byUser = true))
        assertTrue(others.isFile && own.isFile)
        assertNotNull(settings.downloadRecord(7, 2))
    }

    @Test
    fun `the user can remove an old download whose message is deleted, and no file goes`() = runBlocking {
        val (others, own) = oldDownload()
        telegram.gone += 2L
        val record = settings.downloadRecord(7, 2)!!
        assertFalse("not by itself", DownloadIndex.delete(settings, record))
        assertNotNull(settings.downloadRecord(7, 2))
        assertTrue(DownloadIndex.delete(settings, record, byUser = true))
        assertNull(settings.downloadRecord(7, 2))
        assertTrue(others.isFile && own.isFile && telegram.deleted.isEmpty())
    }

    @Test
    fun `the user can remove an old download whose message lists a copy of unknown size`() = runBlocking {
        val (others, own) = oldDownload()
        telegram.copies[2L] = listOf(90 to 0L)
        // The stored id is another video's and the message no longer lists it.
        assertTrue(DownloadIndex.delete(settings, settings.downloadRecord(7, 2)!!, byUser = true))
        assertNull(settings.downloadRecord(7, 2))
        assertTrue(others.isFile && own.isFile && telegram.deleted.isEmpty())
    }

    @Test
    fun `a paused copy of unknown size with nothing left does not fetch the upload`() = runBlocking {
        telegram.files[88] = FakeTelegram.Held(2_000_000, null)
        telegram.messages[2L] = 88 to 2_000_000L
        telegram.copies[2L] = listOf(90 to 0L)
        telegram.install()
        val request = DownloadRequest(
            fileId = 12, title = "Harbour", sizeBytes = 2_000_000, chatId = 7, messageId = 2, chatTitle = "c",
            durationSec = 60, mimeType = "video/x-matroska", fileName = "v.mkv",
        )
        settings.saveDownloadQueue(listOf(request), database = "db")
        OfflineDownloads.restore(settings, database = "db")
        val runner = runner()
        runner.restore()
        OfflineDownloads.resume(runner, 12)
        val end = System.currentTimeMillis() + 10_000
        while (OfflineDownloads.active.value[12]?.stage != OfflineDownloads.Stage.Failed && System.currentTimeMillis() < end) {
            Thread.sleep(20)
        }
        assertEquals(setOf(12), OfflineDownloads.active.value.keys)
        assertEquals(OfflineDownloads.Stage.Failed, OfflineDownloads.active.value[12]?.stage)
    }

    @Test
    fun `the old downloads move never takes the file a stale id names`() = runBlocking {
        val (others, own) = oldDownload()
        telegram.messages.clear()
        val migration = DownloadMigration(settings, downloadsDir = { downloads }, isOpen = { false }, mayAct = { true })
        val _ = migration.run()
        assertTrue(others.isFile && own.isFile)
        assertEquals("tried again next launch", false, settings.downloadsMigratedNow())
    }

    private fun playhead(name: String, vararg args: Any): Any? {
        val companion = com.tmplayer.player.TdByteWindow.Companion
        return companion.javaClass.declaredMethods.single { it.name.substringBefore('$') == name }
            .apply { isAccessible = true }.invoke(companion, *args)
    }

    private fun until(what: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!what() && System.currentTimeMillis() < end) Thread.sleep(20)
    }

    private fun asked() = telegram.calls.toList().filter { it == "cancelDownloadFile" || it == "downloadFile" }

    @Test
    fun `Download waits while the player streams the video, cancels once, then fetches`() = runBlocking {
        telegram.files[12] = FakeTelegram.Held(2_000_000, dir.resolve("part").apply { writeBytes(ByteArray(900_000)) })
        telegram.messages[2L] = 12 to 2_000_000L
        telegram.install()
        val request = DownloadRequest(
            fileId = 12, title = "Harbour", sizeBytes = 2_000_000, chatId = 7, messageId = 2, chatTitle = "c",
            durationSec = 60, mimeType = "video/x-matroska", fileName = "v.mkv",
        )
        val open = playhead("takePlayhead", com.tmplayer.data.Accounts.stamp, 12)!!
        try {
            runner().download(request)
            until { OfflineDownloads.active.value[12]?.stage == OfflineDownloads.Stage.Yielding }
            Thread.sleep(500)
            assertEquals(OfflineDownloads.Stage.Yielding, OfflineDownloads.active.value[12]?.stage)
            assertEquals(emptyList<String>(), asked())
        } finally {
            playhead("letGo", open)
        }
        until { OfflineDownloads.active.value[12]?.stage == OfflineDownloads.Stage.Failed }
        // The fake refuses the fetch: what matters is that it was asked, after one cancel.
        assertEquals(listOf("cancelDownloadFile", "downloadFile"), asked())
    }

    private fun harbour() = DownloadRequest(
        fileId = 12, title = "Harbour", sizeBytes = 2_000_000, chatId = 7, messageId = 2, chatTitle = "c",
        durationSec = 60, mimeType = "video/x-matroska", fileName = "v.mkv",
    )

    private fun waitFor(done: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!done() && System.currentTimeMillis() < end) Thread.sleep(20)
    }

    @Test
    fun `a new client under a running download asks for the video's new number`() {
        val asks = java.util.Collections.synchronizedList(mutableListOf<Int>())
        telegram.files[12] = FakeTelegram.Held(2_000_000, null)
        telegram.messages[2L] = 12 to 2_000_000L
        telegram.refusing = { method, args ->
            if (method != "downloadFile") null else {
                asks += args[0] as Int
                if (asks.size > 1) {
                    400 to "enough"
                } else {
                    telegram.files[88] = FakeTelegram.Held(2_000_000, null)
                    telegram.messages[2L] = 88 to 2_000_000L
                    telegram.renew()
                    500 to "Request aborted"
                }
            }
        }
        telegram.install()
        runner().download(harbour())
        waitFor { OfflineDownloads.active.value.values.any { it.stage == OfflineDownloads.Stage.Failed } }
        assertEquals(listOf(12, 88), asks.toList())
        assertEquals(setOf(88), OfflineDownloads.active.value.keys)
    }

    @Test
    fun `cancelling another video under the moving one's number leaves the move alone`() = runBlocking {
        val whole = dir.resolve("cache").apply { writeBytes(ByteArray(2_000_000)) }
        telegram.whole(12, whole)
        telegram.messages[2L] = 12 to 2_000_000L
        telegram.install()
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val recording = kotlinx.coroutines.CompletableDeferred<Unit>()
        val runner = runner()
        runner.beforeRecord = {
            recording.complete(Unit)
            gate.await()
        }
        runner.download(harbour())
        kotlinx.coroutines.withTimeout(10_000) { recording.await() }
        val other = harbour().copy(title = "Orchard", messageId = 3)
        OfflineDownloads.forget(12)
        OfflineDownloads.note(
            OfflineDownloads.Progress(
                request = other, downloadedBytes = 0, totalBytes = other.sizeBytes,
                stage = OfflineDownloads.Stage.Queued, order = OfflineDownloads.nextOrder(),
            ),
        )
        runner.cancel(12)
        gate.complete(Unit)
        runner.settleMoves()
        Thread.sleep(300)
        assertEquals(1, downloads.listFiles().orEmpty().size)
        assertNotNull(settings.downloadRecord(7, 2)?.localPath)
    }

    @Test
    fun `deleting downloads takes the file a killed move left unrecorded, and only that`() = runBlocking {
        telegram.install()
        val request = harbour()
        settings.saveDownloadQueue(listOf(request), database = "db")
        downloads.mkdirs()
        val name = com.tmplayer.data.DownloadFiles.safeName(request.title, request.fileName)
        val left = downloads.resolve(name).apply { writeBytes(ByteArray(2_000_000)) }
        val stranger = downloads.resolve("Orchard.mkv").apply { writeBytes(ByteArray(2_000_000)) }
        val runner = runner()
        runner.signOutMoves(null)(false)
        assertTrue("keeping downloads keeps it", left.isFile)
        runner.signOutMoves(null)(true)
        assertFalse(left.exists())
        assertTrue(stranger.isFile)
    }

    private fun noted(message: Long, id: Int, stage: OfflineDownloads.Stage) = OfflineDownloads.note(
        OfflineDownloads.Progress(
            request = harbour().copy(fileId = id, messageId = message), downloadedBytes = 500_000, totalBytes = 2_000_000,
            stage = stage, order = OfflineDownloads.nextOrder(),
        ),
    )

    @Test
    fun `a press that cannot make way keeps the video's row that was moved aside`() {
        telegram.install()
        noted(2, -12, OfflineDownloads.Stage.Paused)
        noted(3, 88, OfflineDownloads.Stage.Moving)
        runner().download(harbour().copy(fileId = 88))
        assertEquals(setOf(-12, 88), OfflineDownloads.active.value.keys)
    }

    @Test
    fun `marking a row as the upload waits for the queue's lock before the rows'`() {
        telegram.install()
        noted(2, 12, OfflineDownloads.Stage.Paused)
        val runner = runner()
        val lock = runner.javaClass.getDeclaredField("lock").apply { isAccessible = true }.get(runner)
        val mark = runner.javaClass.declaredMethods.single { it.name == "markAsUpload" }.apply { isAccessible = true }
        val marking = Thread {
            runBlocking {
                kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn<Unit> { mark.invoke(runner, harbour(), it) }
            }
        }.apply { isDaemon = true }
        // Holds the queue's lock, as a Cancel does, and looks whether the rows' is still free. Never
        // waits for it under the queue's lock, so a wrong order fails here instead of hanging.
        val rowsFree = synchronized(lock) {
            marking.start()
            waitFor { marking.state == Thread.State.BLOCKED }
            val probe = Thread { OfflineDownloads.ifRows(null) {} }.apply { isDaemon = true }
            probe.start()
            probe.join(5_000)
            !probe.isAlive
        }
        assertTrue("the rows are held while the queue's lock is waited for", rowsFree)
        marking.join(10_000)
        assertTrue(OfflineDownloads.active.value[12]?.request?.ofUpload == true)
    }

    private fun byMessage() = OfflineDownloads.active.value.values.associate { it.request.messageId to (it.fileId to it.stage) }

    private fun failedAll(count: Int) =
        byMessage().size == count && byMessage().values.any { it.second == OfflineDownloads.Stage.Failed }

    /** A paused row of message 3 holds number 88, which message 2 has now. */
    private fun occupied(occupantNow: Int?): Map<Long, Pair<Int, OfflineDownloads.Stage>> {
        telegram.files[12] = FakeTelegram.Held(2_000_000, null)
        telegram.files[88] = FakeTelegram.Held(2_000_000, null)
        telegram.files[99] = FakeTelegram.Held(2_000_000, null)
        telegram.messages[2L] = 88 to 2_000_000L
        if (occupantNow != null) telegram.messages[3L] = occupantNow to 2_000_000L
        telegram.refusing = { method, _ -> if (method == "downloadFile") 400 to "enough" else null }
        telegram.install()
        OfflineDownloads.note(
            OfflineDownloads.Progress(
                request = harbour().copy(fileId = 88, messageId = 3, title = "Orchard"), downloadedBytes = 0,
                totalBytes = 2_000_000, stage = OfflineDownloads.Stage.Paused, order = 0,
            ),
        )
        runner().download(harbour())
        waitFor { failedAll(2) }
        Thread.sleep(300)
        return byMessage()
    }

    @Test
    fun `a row moved onto a number another row holds moves that row to its own new number`() {
        val rows = occupied(occupantNow = 99)
        assertEquals(88 to OfflineDownloads.Stage.Failed, rows[2L])
        assertEquals(99 to OfflineDownloads.Stage.Paused, rows[3L])
    }

    @Test
    fun `two rows that swapped numbers are both kept`() {
        val rows = occupied(occupantNow = 12)
        assertEquals(88 to OfflineDownloads.Stage.Failed, rows[2L])
        assertEquals(12 to OfflineDownloads.Stage.Paused, rows[3L])
    }

    @Test
    fun `with no answer for the row holding the new number it is moved aside`() {
        val rows = occupied(occupantNow = null)
        assertEquals(88 to OfflineDownloads.Stage.Failed, rows[2L])
        assertEquals(-88 to OfflineDownloads.Stage.Paused, rows[3L])
    }

    @Test
    fun `the row of a deleted message moves aside, and the other one gets its number`() {
        telegram.gone += 3L
        val rows = occupied(occupantNow = null)
        assertEquals(88 to OfflineDownloads.Stage.Failed, rows[2L])
        assertEquals(-88 to OfflineDownloads.Stage.Paused, rows[3L])
    }

    /** Download pressed on message 2's video, whose number 88 the paused row of message 3 holds. */
    private fun pressedOnHeldNumber(asks: MutableList<Int>): DesktopDownloadRunner {
        telegram.files[88] = FakeTelegram.Held(2_000_000, null)
        telegram.files[99] = FakeTelegram.Held(2_000_000, null)
        telegram.messages[2L] = 88 to 2_000_000L
        telegram.messages[3L] = 99 to 2_000_000L
        telegram.refusing = { method, args ->
            if (method != "downloadFile") null else {
                asks += args[0] as Int
                400 to "enough"
            }
        }
        telegram.install()
        OfflineDownloads.note(
            OfflineDownloads.Progress(
                request = harbour().copy(fileId = 88, messageId = 3, title = "Orchard"), downloadedBytes = 0,
                totalBytes = 2_000_000, stage = OfflineDownloads.Stage.Paused, order = 0,
            ),
        )
        val runner = runner()
        runner.download(harbour().copy(fileId = 88))
        waitFor { failedAll(2) }
        assertEquals(88 to OfflineDownloads.Stage.Failed, byMessage()[2L])
        assertEquals(-88 to OfflineDownloads.Stage.Paused, byMessage()[3L])
        return runner
    }

    @Test
    fun `Download on a number a stale row holds is added, and Resume of that row asks for its own`() {
        val asks = java.util.Collections.synchronizedList(mutableListOf<Int>())
        OfflineDownloads.resume(pressedOnHeldNumber(asks), -88)
        waitFor { asks.size >= 2 && byMessage().values.all { it.second == OfflineDownloads.Stage.Failed } }
        assertEquals(listOf(88, 99), asks.toList())
        assertEquals(99, byMessage()[3L]?.first)
    }

    @Test
    fun `a row moved aside can be paused and cancelled, and no file goes`() {
        val asks = java.util.Collections.synchronizedList(mutableListOf<Int>())
        val runner = pressedOnHeldNumber(asks)
        telegram.lag = 1_000
        OfflineDownloads.resume(runner, -88)
        runner.pause(-88)
        assertEquals(-88 to OfflineDownloads.Stage.Paused, byMessage()[3L])
        runner.cancel(-88)
        Thread.sleep(1_300)
        assertEquals(setOf(88), OfflineDownloads.active.value.keys)
        assertEquals(listOf(88), asks.toList())
        assertTrue(telegram.deleted.isEmpty())
    }

    @Test
    fun `a row moved aside is kept over a restart, and asks for its number first`() = runBlocking {
        val asks = java.util.Collections.synchronizedList(mutableListOf<Int>())
        // As the app does before any press: the rows have an owner, or nothing writes them down.
        OfflineDownloads.restore(settings, database = "db")
        pressedOnHeldNumber(asks)
        waitFor { runBlocking { settings.downloadQueueNow() }.any { it.fileId == -88 } }
        val stored = settings.downloadQueueNow()
        runners.forEach { it.pause(OfflineDownloads.EVERYTHING) }
        OfflineDownloads::class.java.declaredMethods.first { it.name.startsWith("dropRowsQuietly") }
            .apply { isAccessible = true }.invoke(OfflineDownloads)
        settings.saveDownloadQueue(stored, database = "db")
        OfflineDownloads.restore(settings, database = "db")
        assertEquals(-88 to OfflineDownloads.Stage.Paused, byMessage()[3L])
        asks.clear()
        OfflineDownloads.resume(runner(), -88)
        waitFor { asks.isNotEmpty() && byMessage()[3L]?.second == OfflineDownloads.Stage.Failed }
        assertEquals(listOf(99), asks.toList())
        assertEquals(99, byMessage()[3L]?.first)
    }

    @Test
    fun `a move ending never holds the rows while it waits for the runner`() {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val recording = java.util.concurrent.atomic.AtomicBoolean()
        telegram.whole(12, dir.resolve("cache").apply { writeBytes(ByteArray(2_000_000)) })
        telegram.messages[2L] = 12 to 2_000_000L
        telegram.install()
        val runner = runner()
        runner.beforeRecord = { recording.set(true); gate.await() }
        runner.download(harbour())
        waitFor { recording.get() }
        val lock = runner.javaClass.getDeclaredField("lock").apply { isAccessible = true }.get(runner)!!
        val free = synchronized(lock) {
            gate.complete(Unit)
            Thread.sleep(1_500)
            // What a renumbering does next, on a thread that can be given up on.
            val renumbering = kotlin.concurrent.thread(isDaemon = true) { OfflineDownloads.ifRows(null) {} }
            renumbering.join(3_000)
            !renumbering.isAlive
        }
        assertTrue(free)
        waitFor { OfflineDownloads.active.value.isEmpty() }
    }

    /** A running row whose number is refused, and whose message then takes long to answer. */
    private fun hanging(asks: MutableList<Int>): DesktopDownloadRunner {
        val asked = java.util.concurrent.atomic.AtomicInteger()
        telegram.files[12] = FakeTelegram.Held(2_000_000, null)
        telegram.messages[2L] = 12 to 2_000_000L
        telegram.refusing = { method, args ->
            if (method != "downloadFile") {
                null
            } else {
                asks += args[0] as Int
                if (asks.size > 1) {
                    400 to "enough"
                } else {
                    telegram.files[88] = FakeTelegram.Held(2_000_000, null)
                    telegram.messages[2L] = 88 to 2_000_000L
                    telegram.lag = 1_000
                    telegram.onAsk = { asked.incrementAndGet() }
                    400 to "File not found"
                }
            }
        }
        telegram.install()
        val runner = runner()
        runner.download(harbour())
        waitFor { asked.get() > 0 }
        return runner
    }

    @Test
    fun `Pause while the message is being asked again stays paused, and Resume finds the new number`() {
        val asks = java.util.Collections.synchronizedList(mutableListOf<Int>())
        val runner = hanging(asks)
        runner.pause(12)
        Thread.sleep(1_500)
        assertEquals(mapOf(2L to (12 to OfflineDownloads.Stage.Paused)), byMessage())
        assertEquals(listOf(12), asks.toList())
        telegram.lag = 0
        OfflineDownloads.resume(runner, 12)
        waitFor { byMessage().values.any { it.second == OfflineDownloads.Stage.Failed } }
        assertEquals(setOf(88), OfflineDownloads.active.value.keys)
    }

    @Test
    fun `Cancel while the message is being asked again downloads nothing`() {
        val asks = java.util.Collections.synchronizedList(mutableListOf<Int>())
        hanging(asks).cancel(12)
        Thread.sleep(1_500)
        assertEquals(emptySet<Int>(), OfflineDownloads.active.value.keys)
        assertEquals(listOf(12), asks.toList())
    }

    @Test
    fun `a video under the moving one's number is moved too, and keeps its row and file`() = runBlocking {
        telegram.whole(12, dir.resolve("cache").apply { writeBytes(ByteArray(2_000_000)) })
        telegram.messages[2L] = 12 to 2_000_000L
        telegram.install()
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val records = java.util.concurrent.atomic.AtomicInteger()
        val runner = runner()
        runner.beforeRecord = { if (records.incrementAndGet() == 1) gate.await() }
        runner.download(harbour())
        waitFor { records.get() == 1 }
        // A new client: the first one's number is another video's now.
        telegram.renew()
        telegram.messages[2L] = 31 to 2_000_000L
        val other = dir.resolve("other").apply { writeBytes(ByteArray(2_000_000) { 7 }) }
        telegram.whole(12, other)
        telegram.messages[3L] = 12 to 2_000_000L
        OfflineDownloads.forget(12)
        runner.download(harbour().copy(messageId = 3, title = "Orchard"))
        Thread.sleep(500)
        gate.complete(Unit)
        waitFor { runBlocking { listOf(2L, 3L).all { settings.downloadRecord(7, it)?.localPath != null } } }
        val path = settings.downloadRecord(7, 3)?.localPath
        assertNotNull("rows ${byMessage()}", path)
        assertEquals(7.toByte(), File(path!!).readBytes().first())
        assertNotNull(settings.downloadRecord(7, 2)?.localPath)
    }
}
