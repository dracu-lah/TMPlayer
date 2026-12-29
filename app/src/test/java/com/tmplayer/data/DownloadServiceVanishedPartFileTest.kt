package com.tmplayer.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger

/** A queue row whose stored file id names a whole small file in this run is not that video. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class DownloadServiceVanishedPartFileTest {

    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val telegram = FakeTelegram()
    private val dir: File = Files.createTempDirectory("tm-vanish-app").toFile()

    @Before
    fun online() {
        usableWifi(context)
        // Room for the video: a fetch stops at a full disk before it looks at its file.
        org.robolectric.shadows.ShadowStatFs.registerStats(context.filesDir, 1_000_000, 500_000, 500_000)
    }

    @After
    fun clear() {
        OfflineDownloads.active.value.keys.forEach(OfflineDownloads::forget)
        telegram.uninstall()
        DownloadService.connectWaitMs = 120_000L
    }

    private fun request(chatId: Long, messageId: Long) = DownloadRequest(
        fileId = 12, title = "Harbour", sizeBytes = 2_000_000, chatId = chatId, messageId = messageId, chatTitle = "c",
        durationSec = 60, mimeType = "video/x-matroska", fileName = "v.mkv",
    )

    private fun start(request: DownloadRequest) {
        val service = Robolectric.buildService(DownloadService::class.java).create().get()
        service.onStartCommand(request.intent(context, DownloadService.ACTION_DOWNLOAD), 0, 1)
    }

    private fun await(id: Int) {
        val end = System.currentTimeMillis() + 10_000
        while (OfflineDownloads.active.value[id]?.stage != OfflineDownloads.Stage.Failed && System.currentTimeMillis() < end) {
            Thread.sleep(20)
        }
    }

    private fun thumb() = dir.resolve("thumb.jpg").apply { writeBytes(ByteArray(12_000)) }

    @Test
    fun `the small file is not moved into Downloads and the video's own file is fetched`() {
        val thumb = thumb()
        telegram.whole(12, thumb)
        telegram.files[88] = FakeTelegram.Held(2_000_000, null)
        telegram.messages[2L] = 88 to 2_000_000L
        telegram.install()
        start(request(7, 2))
        await(88)
        // The fake refuses the fetch: what matters is which file was asked for.
        assertEquals(setOf(88), OfflineDownloads.active.value.keys)
        assertTrue(thumb.isFile)
    }

    @Test
    fun `with no answer from the message the stale id is neither moved nor fetched`() {
        val thumb = thumb()
        telegram.whole(12, thumb)
        telegram.install()
        start(request(7, 2))
        await(12)
        assertEquals(OfflineDownloads.Stage.Failed, OfflineDownloads.active.value[12]?.stage)
        assertTrue(thumb.isFile)
    }

    @Test
    fun `a whole piece of the same size is not moved in as the other piece`() {
        val second = dir.resolve("piece2").apply { writeBytes(ByteArray(2_000_000)) }
        telegram.files[12] = FakeTelegram.Held(2_000_000, second)
        telegram.files[88] = FakeTelegram.Held(2_000_000, null)
        telegram.messages[2L] = 88 to 2_000_000L
        telegram.install()
        start(request(7, 2))
        await(88)
        assertEquals(setOf(88), OfflineDownloads.active.value.keys)
        assertTrue(second.isFile)
    }

    /** A download from before the folder: stored as file 12, which is another video's in this run. */
    private suspend fun oldDownload(settings: SettingsStore): Pair<File, File> {
        val others = dir.resolve("others").apply { writeBytes(ByteArray(2_000_000)) }
        val own = dir.resolve("own").apply { writeBytes(ByteArray(2_000_000)) }
        telegram.files[12] = FakeTelegram.Held(2_000_000, others)
        telegram.files[88] = FakeTelegram.Held(2_000_000, own)
        telegram.install()
        settings.noteDownload(MediaItem(7, 2, 12, "Harbour", 2_000_000, 60, "video/x-matroska", 0, null, 0), "c")
        return others to own
    }

    private fun store() = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))

    @Test
    fun `removing an old download never deletes the file its stale id names`() = runBlocking {
        val settings = store()
        val (others, own) = oldDownload(settings)
        telegram.messages[2L] = 88 to 2_000_000L
        assertTrue(LocalDownloads.deleteAnyKind(settings, settings.downloadRecord(7, 2)!!))
        assertTrue(others.isFile)
        assertEquals(false, own.isFile)
    }

    @Test
    fun `removing an old download with no answer deletes nothing and keeps the row`() = runBlocking {
        val settings = store()
        val (others, own) = oldDownload(settings)
        assertFalse(LocalDownloads.deleteAnyKind(settings, settings.downloadRecord(7, 2)!!))
        assertTrue(others.isFile && own.isFile)
        assertNotNull(settings.downloadRecord(7, 2))
    }

    @Test
    fun `the user can remove an old download whose message is deleted, and no file goes`() = runBlocking {
        val settings = store()
        val (others, own) = oldDownload(settings)
        telegram.gone += 2L
        val record = settings.downloadRecord(7, 2)!!
        assertFalse("not by itself", LocalDownloads.deleteAnyKind(settings, record))
        assertNotNull(settings.downloadRecord(7, 2))
        assertTrue(LocalDownloads.removeByUser(settings, record))
        assertNull(settings.downloadRecord(7, 2))
        assertTrue(others.isFile && own.isFile && telegram.deleted.isEmpty())
    }

    @Test
    fun `the user can remove an old download whose message lists a copy of unknown size`() = runBlocking {
        val settings = store()
        val (others, own) = oldDownload(settings)
        telegram.messages[2L] = 88 to 2_000_000L
        telegram.copies[2L] = listOf(90 to 0L)
        val record = settings.downloadRecord(7, 2)!!
        assertTrue(LocalDownloads.removeByUser(settings, record))
        assertNull(settings.downloadRecord(7, 2))
        assertTrue(others.isFile && own.isFile && telegram.deleted.isEmpty())
    }

    @Test
    fun `the user's Remove with no answer keeps the row and says it failed`() = runBlocking {
        val settings = store()
        val (others, own) = oldDownload(settings)
        assertFalse(LocalDownloads.removeByUser(settings, settings.downloadRecord(7, 2)!!))
        assertTrue(others.isFile && own.isFile)
        assertNotNull(settings.downloadRecord(7, 2))
    }

    @Test
    fun `a paused copy of unknown size with nothing left does not fetch the upload`() {
        telegram.files[88] = FakeTelegram.Held(2_000_000, null)
        telegram.messages[2L] = 88 to 2_000_000L
        telegram.copies[2L] = listOf(90 to 0L)
        telegram.install()
        // A copy is saved from the player, which records no type and, with no size of its own, the upload's size.
        start(request(7, 2).copy(mimeType = ""))
        await(12)
        assertEquals(setOf(12), OfflineDownloads.active.value.keys)
        assertEquals(OfflineDownloads.Stage.Failed, OfflineDownloads.active.value[12]?.stage)
    }

    /** The real store, its [failing]th read unreadable. */
    private class FailingRead(private val real: DataStore<Preferences>, private val failing: Int) : DataStore<Preferences> {
        private val reads = AtomicInteger()
        override val data: Flow<Preferences> = flow {
            if (reads.incrementAndGet() == failing) throw IOException("unreadable")
            emitAll(real.data)
        }
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences) = real.updateData(transform)
    }

    @Test
    fun `a history or cached read that fails offers none of their files as unmatched`() = runBlocking {
        val prefs = SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME))
        val writer = SettingsStore(prefs)
        fun part(name: String) = File(AndroidPaths.cacheDir(context), "temp/$name").apply {
            parentFile!!.mkdirs()
            writeBytes(ByteArray(900_000))
            setLastModified(System.currentTimeMillis() - 3_600_000)
        }
        val kept = part("kept88")
        val cached = part("cached89")
        val nobody = part("nobody")
        telegram.files[88] = FakeTelegram.Held(2_000_000, kept)
        telegram.files[89] = FakeTelegram.Held(2_000_000, cached)
        telegram.messages[2L] = 88 to 2_000_000L
        telegram.messages[3L] = 89 to 2_000_000L
        telegram.install()
        writer.noteDownload(MediaItem(7, 2, 88, "Harbour", 2_000_000, 60, "video/x-matroska", 0, null, 0), "c")
        writer.rememberCachedVideo(MediaItem(7, 3, 89, "Quay", 2_000_000, 60, "video/x-matroska", 0, null, 0), "c")
        try {
            val read = StorageSplit.measure(context, writer).strays.map { it.path }
            assertEquals(listOf(nobody.absolutePath), read)
            for (failing in 1..6) {
                val strays = StorageSplit.measure(context, SettingsStore(FailingRead(prefs, failing))).strays.map { it.path }
                assertFalse("read $failing", kept.absolutePath in strays || cached.absolutePath in strays)
            }
        } finally {
            listOf(kept, cached, nobody).forEach { it.delete() }
        }
    }

    @Test
    fun `an old download whose message does not answer is not handed to another app`() = runBlocking {
        val settings = store()
        val (others, _) = oldDownload(settings)
        assertNull(LocalDownloads.shareablePath(settings, 7, 2, 12, 2_000_000))
        assertTrue(others.isFile)
    }

    @Test
    fun `with an old download unproven no file on the disk is offered as unmatched`() = runBlocking {
        val settings = SettingsStore(context)
        val part = File(AndroidPaths.cacheDir(context), "temp/88")
        part.parentFile!!.mkdirs()
        // Part way, so no size tells it is the old download's.
        part.writeBytes(ByteArray(900_000))
        telegram.install()
        settings.noteDownload(MediaItem(7, 2, 12, "Harbour", 2_000_000, 60, "video/x-matroska", 0, null, 0), "c")
        try {
            assertTrue(StorageSplit.measure(context).strays.isEmpty())
        } finally {
            settings.forgetDownload(7, 2)
            part.delete()
        }
    }

    @Test
    fun `the old downloads move never takes the file a stale id names`() = runBlocking {
        val settings = store()
        val (others, own) = oldDownload(settings)
        val _ = LegacyDownloads(settings, { dir.resolve("Downloads") }).migrateOnce()
        assertTrue(others.isFile && own.isFile)
        assertEquals("tried again next launch", false, settings.downloadsMigratedNow())
    }

    @Test
    fun `a download never begins at byte 0, where TDLib forgets on a pause what it had not checked`() {
        telegram.files[12] = FakeTelegram.Held(2_000_000, dir.resolve("part").apply { writeBytes(ByteArray(900_000)) })
        telegram.messages[2L] = 12 to 2_000_000L
        telegram.install()
        start(request(7, 2))
        await(12)
        assertTrue(telegram.fetchedFrom.isNotEmpty())
        assertTrue("began at ${telegram.fetchedFrom}", telegram.fetchedFrom.all { it == DownloadRequest.FETCH_FROM && it > 0 })
    }

    /** Part of the video on disk, and a download TDLib may still be running for it. */
    private fun partWay() {
        telegram.files[12] = FakeTelegram.Held(2_000_000, dir.resolve("part").apply { writeBytes(ByteArray(900_000)) })
        telegram.messages[2L] = 12 to 2_000_000L
        telegram.install()
    }

    private fun asked() = telegram.calls.toList().filter { it == "cancelDownloadFile" || it == "downloadFile" }

    @Test
    fun `a download TDLib already runs is cancelled before the fetch from byte 1`() {
        partWay()
        start(request(7, 2))
        await(12)
        assertEquals(listOf("cancelDownloadFile", "downloadFile"), asked())
        assertTrue(dir.resolve("part").isFile)
    }

    @Test
    fun `nothing is cancelled or asked while a player reads the file`() {
        partWay()
        val companion = com.tmplayer.player.TdByteWindow.Companion
        fun call(name: String, vararg args: Any): Any? = companion.javaClass.declaredMethods.single { it.name == name }
            .apply { isAccessible = true }.invoke(companion, *args)
        val playhead = call("takePlayhead", Accounts.stamp, 12)!!
        try {
            start(request(7, 2))
            Thread.sleep(500)
            assertEquals(emptyList<String>(), asked())
        } finally {
            call("letGo", playhead)
        }
        await(12)
        assertEquals(listOf("cancelDownloadFile", "downloadFile"), asked())
    }

    @Test
    fun `a fetch Telegram answers ends in Downloads, the row gone`() {
        partWay()
        telegram.arrivesIn = dir
        start(request(7, 2))
        val settings = SettingsStore(context)
        val end = System.currentTimeMillis() + 10_000
        while ((12 in OfflineDownloads.active.value || "deleteFile" !in telegram.calls.toList()) && System.currentTimeMillis() < end) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        try {
            assertTrue(OfflineDownloads.active.value.isEmpty())
            val path = runBlocking { settings.downloadRecord(7, 2) }?.localPath
            assertEquals(2_000_000L, File(path!!).length())
        } finally {
            runBlocking { settings.forgetDownload(7, 2) }
        }
    }

    @Test
    fun `a row moved to its new file id keeps the figure of what is on the disk`() {
        telegram.whole(12, thumb())
        telegram.files[88] = FakeTelegram.Held(2_000_000, dir.resolve("part").apply { writeBytes(ByteArray(900_000)) })
        telegram.messages[2L] = 88 to 2_000_000L
        telegram.install()
        val seen = java.util.Collections.synchronizedList(mutableListOf<Long>())
        val watcher = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        val _ = watcher.launch { OfflineDownloads.active.collect { rows -> rows[88]?.let { seen += it.downloadedBytes } } }
        start(request(7, 2))
        await(88)
        watcher.cancel()
        assertEquals(setOf(900_000L), seen.toSet())
    }

    @Test
    fun `the network let through again has TDLib reopen its line at once`() {
        telegram.install()
        Td.onNetworkUnblocked()
        val end = System.currentTimeMillis() + 5_000
        while ("setNetworkType" !in telegram.calls.toList() && System.currentTimeMillis() < end) Thread.sleep(20)
        assertTrue("setNetworkType" in telegram.calls.toList())
    }

    private val asks: MutableList<Int> = java.util.Collections.synchronizedList(mutableListOf<Int>())

    private fun waitFor(done: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!done() && System.currentTimeMillis() < end) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    private fun rows() = OfflineDownloads.active.value.values.map { Triple(it.fileId, it.stage, it.failure) }

    private fun failed() = OfflineDownloads.active.value.values.any { it.stage == OfflineDownloads.Stage.Failed }

    private fun video(id: Int) {
        telegram.files[id] = FakeTelegram.Held(2_000_000, null)
        telegram.messages[2L] = id to 2_000_000L
    }

    /** Every `downloadFile` is noted and refused with what [answer] gives for it. */
    private fun refuse(answer: (id: Int) -> Pair<Int, String>) {
        telegram.refusing = { method, args ->
            if (method != "downloadFile") null else {
                val id = args[0] as Int
                asks += id
                answer(id)
            }
        }
    }

    /** The video is 88 now, and 12 is another video's file. */
    private fun renumber() {
        video(88)
        telegram.files[12] = FakeTelegram.Held(2_000_000, null)
    }

    @Test
    fun `a new client under a running download asks for the video's new number`() {
        video(12)
        refuse { id ->
            when {
                asks.size == 1 -> {
                    telegram.files.remove(12)
                    video(88)
                    500 to "Request aborted"
                }
                id == 12 -> 400 to "File not found"
                else -> 400 to "enough"
            }
        }
        telegram.install()
        start(request(7, 2))
        waitFor(::failed)
        assertEquals("asked $asks, rows ${rows()}", setOf(88), OfflineDownloads.active.value.keys)
    }

    @Test
    fun `after a second client the old number naming another file is never asked for`() {
        video(12)
        refuse { id ->
            if (asks.size > 1) return@refuse 400 to "enough $id"
            renumber()
            telegram.renew()
            500 to "Request aborted"
        }
        telegram.install()
        start(request(7, 2))
        waitFor(::failed)
        assertEquals("rows ${rows()}", listOf(12, 88), asks.toList())
    }

    @Test
    fun `a new client that comes after the wait for a line gives the row its new number`() {
        DownloadService.connectWaitMs = 100L
        video(12)
        refuse {
            if (asks.size > 1) return@refuse 400 to "enough"
            telegram.uninstall()
            500 to "Request aborted"
        }
        telegram.install()
        start(request(7, 2))
        waitFor { OfflineDownloads.active.value[12]?.stage == OfflineDownloads.Stage.Offline }
        renumber()
        telegram.renew()
        waitFor(::failed)
        assertEquals("rows ${rows()}", listOf(12, 88), asks.toList())
    }

    @Test
    fun `the same refused number is asked for twice more, and again after Try again`() {
        video(12)
        refuse { 400 to "File not found" }
        telegram.install()
        val service = Robolectric.buildService(DownloadService::class.java).create().get()
        service.onStartCommand(request(7, 2).intent(context, DownloadService.ACTION_DOWNLOAD), 0, 1)
        waitFor(::failed)
        assertEquals(listOf(12, 12, 12), asks.toList())
        service.onStartCommand(request(7, 2).intent(context, DownloadService.ACTION_DOWNLOAD), 0, 2)
        waitFor { asks.size >= 6 && failed() }
        assertEquals(List(6) { 12 }, asks.toList())
    }

    @Test
    fun `numbers that keep moving cannot loop`() {
        video(12)
        refuse { id ->
            video(id + 1)
            400 to "File not found"
        }
        telegram.install()
        start(request(7, 2))
        waitFor(::failed)
        Thread.sleep(300)
        assertTrue("asked $asks, rows ${rows()}", failed() && asks.size <= 4)
    }

    @Test
    fun `a message deleted under a running download ends in a failed row`() {
        video(12)
        refuse {
            telegram.gone += 2L
            400 to "File not found"
        }
        telegram.install()
        start(request(7, 2))
        waitFor(::failed)
        assertEquals("rows ${rows()}", listOf(12), asks.toList())
        assertEquals(OfflineDownloads.Stage.Failed, OfflineDownloads.active.value[12]?.stage)
    }
}
