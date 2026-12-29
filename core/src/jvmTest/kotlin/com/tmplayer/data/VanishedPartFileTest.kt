package com.tmplayer.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.intPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * A stored file id names a file of the run that wrote it. After a restart the same number can name
 * a thumbnail or somebody else's video, and a record read through it left the real part file with
 * no name: the sweep deleted a half watched video. With no proof of which file a record means,
 * nothing is deleted.
 */
class VanishedPartFileTest {
    private val dir = Files.createTempDirectory("tm-vanish").toFile()
    private val store = SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME))
    private val settings = SettingsStore(store)
    private val root = dir.resolve("tdlib").apply { mkdirs() }
    private val telegram = FakeTelegram()

    @After
    fun tearDown() {
        telegram.uninstall()
        OfflineDownloads.resetForTest()
    }

    /**
     * One run of TDLib: what each file id names in this run. [currentFileId] is Td's own rule (any
     * bytes under the stored id make it right); [provenFileId] answers only for a message it has.
     */
    private class Run(val files: Map<Int, File>, val ofMessage: Map<Long, Int>) : TdFiles {
        override suspend fun currentFileId(chatId: Long, messageId: Long, storedFileId: Int): Int {
            if (localDownloadedBytes(storedFileId) > 0) return storedFileId
            return ofMessage[messageId] ?: storedFileId
        }
        override suspend fun provenFileId(chatId: Long, messageId: Long, storedFileId: Int, sizeBytes: Long) = ofMessage[messageId]
        override suspend fun deleteFile(fileId: Int) { val _ = files[fileId]?.delete() }
        override suspend fun localDownloadedBytes(fileId: Int) = files[fileId]?.length() ?: 0L
        override suspend fun localPathAnyway(fileId: Int) = files[fileId]?.takeIf { it.isFile }?.absolutePath
    }

    private fun file(path: String, bytes: Int) = File(root, path).apply {
        parentFile.mkdirs()
        writeBytes(ByteArray(bytes))
        setLastModified(System.currentTimeMillis() - 3_600_000)
    }

    private fun item(id: Int, message: Long, size: Long = 2_000_000) = MediaItem(
        chatId = 7, messageId = message, fileId = id, title = "Harbour", sizeBytes = size,
        durationSec = 60, mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 0,
    )

    private fun rules(
        td: TdFiles,
        settings: SettingsStore = this.settings,
        busy: Set<Int> = emptySet(),
        rule: CacheRule = CacheRule.OneVideo,
    ) = WatchCacheRules(settings, { root }, td, busy = { busy }, sparePlaying = false, rule = { rule })

    private suspend fun remember(id: Int, message: Long) = settings.rememberCachedVideo(item(id, message), "Chat")

    private suspend fun cached() = settings.cachedVideosNow().map { it.messageId }.toSet()

    @Test
    fun `a delete tells TDLib to stop the file's download first`() = runBlocking {
        telegram.install()
        Td.deleteFile(12, why = null)
        assertEquals(listOf("cancelDownloadFile", "deleteFile"), telegram.calls.filter { it.endsWith("File") })
    }

    @Test
    fun `a half watched video survives a restart whose file ids name other files`() = runBlocking {
        val part = file("temp/75", 424_000)
        rules(Run(mapOf(1425 to part), mapOf(1L to 1425))).claim(item(1425, 1L), "Chat")
        // The next run gave 1425 to a thumbnail, and the video is 88 now.
        val thumb = file("thumbnails/75.jpg", 12_000)
        val _ = rules(Run(mapOf(1425 to thumb, 88 to part), mapOf(1L to 88))).sweep()
        assertTrue("the part file is still there", part.exists())
    }

    @Test
    fun `a paused download survives a sweep that runs before the queue was read`() = runBlocking {
        val part = file("temp/76", 900_000)
        settings.saveDownloadQueue(listOf(DownloadRequest.from(item(12, 2L), "Chat")), database = "db")
        val _ = rules(Run(mapOf(12 to part), mapOf(2L to 12))).sweep()
        assertTrue("the part file is still there", part.exists())
    }

    @Test
    fun `playing another video never deletes the file a stale id names now`() = runBlocking {
        val part = file("temp/77", 424_000)
        rules(Run(mapOf(1425 to part), mapOf(1L to 1425))).claim(item(1425, 1L), "Chat")
        val other = file("videos/kept.mkv", 700_000)
        val run = Run(mapOf(1425 to other, 88 to part, 90 to file("temp/78", 10)), mapOf(1L to 88, 3L to 90))
        rules(run).claim(item(90, 3L), "Chat")
        assertTrue("somebody else's file", other.exists())
        assertEquals("the old cached video went", false, part.exists())
    }

    @Test
    fun `a record whose message does not answer stops the sweep and is kept`() = runBlocking {
        remember(5, 1L)
        val part = file("temp/80", 1_000)
        val old = file("videos/old.mkv", 2_000)
        assertEquals(0L, rules(Run(mapOf(5 to file("thumbnails/a.jpg", 10), 9 to part), emptyMap())).sweep())
        assertTrue(part.exists() && old.exists())
        assertEquals(setOf(1L), cached())
    }

    @Test
    fun `a queued video whose message does not answer stops the sweep`() = runBlocking {
        settings.saveDownloadQueue(listOf(DownloadRequest.from(item(12, 2L), "Chat")), database = "db")
        val old = file("videos/old.mkv", 2_000)
        assertEquals(0L, rules(Run(emptyMap(), emptyMap())).sweep())
        assertTrue(old.exists())
    }

    /** The settings store, unreadable. */
    private class Failing(private val real: DataStore<Preferences>) : DataStore<Preferences> {
        override val data: Flow<Preferences> = flow { throw IOException("unreadable") }
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences) = real.updateData(transform)
    }

    @Test
    fun `a store that cannot be read deletes nothing`() = runBlocking {
        val old = file("videos/old.mkv", 2_000)
        assertEquals(0L, rules(Run(emptyMap(), emptyMap()), settings = SettingsStore(Failing(store))).sweep())
        assertTrue(old.exists())
    }

    @Test
    fun `a queue that cannot be read deletes nothing`() = runBlocking {
        val old = file("videos/old.mkv", 2_000)
        val _ = store.updateData { it.toMutablePreferences().apply { set(intPreferencesKey("download_queue"), 1) } }
        assertEquals(0L, rules(Run(emptyMap(), emptyMap())).sweep())
        assertTrue(old.exists())
    }

    @Test
    fun `with everything proven a file nobody names still goes`() = runBlocking {
        val part = file("temp/81", 1_000)
        remember(5, 1L)
        settings.saveDownloadQueue(listOf(DownloadRequest.from(item(12, 2L), "Chat")), database = "db")
        val queued = file("temp/82", 1_000)
        val old = file("videos/old.mkv", 2_000)
        assertTrue(rules(Run(mapOf(9 to part, 13 to queued), mapOf(1L to 9, 2L to 13))).sweep() > 0)
        assertTrue(part.exists() && queued.exists())
        assertEquals(false, old.exists())
    }

    @Test
    fun `an unproven record is forgotten by a claim and a clear without a delete`() = runBlocking {
        for (clear in listOf(false, true)) {
            remember(5, 1L)
            val named = file("videos/named$clear.mkv", 500)
            val run = Run(mapOf(5 to named, 90 to file("temp/90", 10)), mapOf(3L to 90))
            if (clear) {
                val _ = rules(run).evictAllBut(setOf(90))
            } else {
                rules(run).claim(item(90, 3L), "Chat")
            }
            assertTrue(named.exists())
            assertTrue(1L !in cached())
        }
        // Clear runs the sweep after it, which may take the forgotten bytes once they are old; this
        // file was just written, so only a delete on the stale id's word could remove it.
        remember(5, 1L)
        val named = file("videos/cleared.mkv", 500).apply { setLastModified(System.currentTimeMillis()) }
        val _ = rules(Run(mapOf(5 to named), emptyMap())).clearAll()
        assertTrue(named.exists())
        assertTrue(1L !in cached())
    }

    @Test
    fun `an unproven record the queue is fetching is not forgotten`() = runBlocking {
        remember(5, 1L)
        rules(Run(emptyMap(), emptyMap()), busy = setOf(5)).evictAllBut(90)
        val _ = rules(Run(emptyMap(), emptyMap()), busy = setOf(5)).clearAll()
        assertEquals(setOf(1L), cached())
    }

    @Test
    fun `an unproven record is left alone by the cap`() = runBlocking {
        remember(5, 1L)
        val named = file("videos/named.mkv", 500)
        assertEquals(0L, rules(Run(mapOf(5 to named), emptyMap()), rule = CacheRule.UnderCap(1)).evictOverCap(1))
        assertTrue(named.exists())
        assertEquals(setOf(1L), cached())
    }

    private val upload = item(100, 1L, size = 1_000).copy(
        qualities = listOf(TelegramQuality(101, 854, 480, "h264", 300), TelegramQuality(102, 1280, 720, "h264", 600)),
    )

    @Test
    fun `the stored file of a message is the upload or the copy the row was of`() {
        assertEquals("the upload by id", 100, TelegramQualities.storedFileOf(upload, 100, 1_000))
        assertEquals("a copy by id", 101, TelegramQualities.storedFileOf(upload, 101, 300))
        assertEquals("the upload by size", 100, TelegramQualities.storedFileOf(upload, 7, 1_000))
        assertEquals("a copy by size", 102, TelegramQualities.storedFileOf(upload, 7, 600))
        assertEquals("an old id that is another copy's now", 101, TelegramQualities.storedFileOf(upload, 100, 300))
        assertEquals("unknown size", 100, TelegramQualities.storedFileOf(upload, 7, 0))
        assertEquals("the copy is gone", 100, TelegramQualities.storedFileOf(upload, 7, 450))
        val unsized = upload.copy(qualities = listOf(TelegramQuality(101, 854, 480, "h264", 0)))
        assertNull("an id a copy of unknown size has now", TelegramQualities.storedFileOf(unsized, 101, 1_000))
        assertNull("an id the message does not list", TelegramQualities.storedFileOf(unsized, 7, 1_000))
        assertEquals("the upload still", 100, TelegramQualities.storedFileOf(unsized, 100, 1_000))
    }

    @Test
    fun `a stored download of the upload resumes beside a copy of unknown size`() {
        val unsized = upload.copy(qualities = listOf(TelegramQuality(101, 854, 480, "h264", 0)))
        assertEquals("its id changed", 100, TelegramQualities.storedFileOf(unsized, 7, 1_000, ofUpload = true))
        assertEquals("the old id is the copy's now", 100, TelegramQualities.storedFileOf(unsized, 101, 1_000, ofUpload = true))
        assertNull("a size nothing has", TelegramQualities.storedFileOf(unsized, 7, 450, ofUpload = true))
        assertNull("may be the copy, recorded with the upload's size", TelegramQualities.storedFileOf(unsized, 7, 1_000))
        val twins = unsized.copy(qualities = unsized.qualities + TelegramQuality(102, 1280, 720, "h264", 1_000))
        assertNull("two files of that size", TelegramQualities.storedFileOf(twins, 7, 1_000, ofUpload = true))
    }

    /** The launch sweep over [message] as listed now, with a part file under each of [files]. */
    private suspend fun sweptOver(message: MediaItem, files: Map<Int, File>) {
        val run = object : TdFiles by Run(files, emptyMap()) {
            override suspend fun provenFileId(chatId: Long, messageId: Long, storedFileId: Int, sizeBytes: Long) =
                TelegramQualities.storedFileOf(message, storedFileId, sizeBytes)
        }
        val _ = rules(run).sweep()
    }

    @Test
    fun `the sweep keeps a lighter copy of unknown size whose id changed`() = runBlocking {
        // Played as file 101 last run; the copy is 201 now and the message gives no size for it.
        val old = TelegramQuality(101, 854, 480, "h264", 0)
        settings.rememberCachedVideo(TelegramQualities.withQuality(item(100, 1L), old), "Chat")
        val part = file("temp/201", 100_000)
        val now = item(100, 1L).copy(qualities = listOf(old.copy(fileId = 201)))
        sweptOver(now, mapOf(201 to part, 100 to file("temp/100", 1_000)))
        assertTrue(part.exists())
    }

    @Test
    fun `the sweep keeps the upload whose old id names a copy of unknown size now`() = runBlocking {
        remember(100, 1L)
        val part = file("temp/300", 100_000)
        val now = item(300, 1L).copy(qualities = listOf(TelegramQuality(100, 854, 480, "h264", 0)))
        sweptOver(now, mapOf(300 to part, 100 to file("temp/100b", 1_000)))
        assertTrue(part.exists())
    }

    @Test
    fun `a copy of unknown size is recorded with its own size once TDLib knows it`() = runBlocking {
        telegram.files[101] = FakeTelegram.Held(300_000, null)
        telegram.install()
        val copy = TelegramQuality(101, 854, 480, "h264", 0)
        settings.rememberCachedVideo(TelegramQualities.withQuality(item(100, 1L), copy).let {
            it.copy(qualities = listOf(copy))
        }, "Chat")
        assertEquals(300_000L, settings.cachedVideosNow().single().sizeBytes)
    }

    @Test
    fun `a copy the message gives no size for is proven by the size TDLib learned`() = runBlocking {
        telegram.files[101] = FakeTelegram.Held(300_000, null)
        telegram.messages[1L] = 100 to 2_000_000L
        telegram.copies[1L] = listOf(101 to 0L)
        telegram.install()
        // 7 is the copy's id of an earlier run: only its size says which file the row was of.
        assertEquals(101, Td.provenFileId(7, 1, 7, 300_000))
        assertNull("a size nothing has", Td.provenFileId(7, 1, 7, 299_999))
    }

    @Test
    fun `an id is proven by the message and by nothing else`() = runBlocking {
        val thumb = file("thumbnails/b.jpg", 12_000)
        telegram.whole(12, thumb)
        telegram.files[88] = FakeTelegram.Held(2_000_000, file("temp/88", 1_000))
        telegram.messages[2L] = 88 to 2_000_000L
        telegram.install()
        assertEquals(88, Td.provenFileId(7, 2, 88, 2_000_000))
        assertEquals("a stale id naming a small file", 88, Td.provenFileId(7, 2, 12, 2_000_000))
        assertEquals("size unknown: the message is asked", 88, Td.provenFileId(7, 2, 12, 0))
        assertNull("no answer", Td.provenFileId(7, 9, 12, 2_000_000))
        assertNull("no message", Td.provenFileId(0, 0, 12, 0))
    }

    @Test
    fun `a restored row whose id names a whole small file is kept, paused and empty`() = runBlocking {
        for (recorded in listOf(false, true)) {
            OfflineDownloads.resetForTest()
            telegram.whole(12, file("thumbnails/c.jpg", 12_000))
            telegram.install()
            val video = item(12, 2L)
            if (recorded) settings.noteDownload(video, "Chat")
            settings.saveDownloadQueue(listOf(DownloadRequest.from(video, "Chat")), database = "db")
            OfflineDownloads.restore(settings, database = "db")
            val row = OfflineDownloads.active.value[12]
            assertEquals("recorded $recorded", OfflineDownloads.Stage.Paused, row?.stage)
            assertEquals("recorded $recorded", 0L, row?.downloadedBytes)
        }
    }

    @Test
    fun `a row restored under an id TDLib no longer knows shows what is on disk`() = runBlocking {
        telegram.files[88] = FakeTelegram.Held(2_000_000, file("temp/88", 900_000))
        telegram.messages[2L] = 88 to 2_000_000L
        telegram.install()
        settings.saveDownloadQueue(listOf(DownloadRequest.from(item(12, 2L), "Chat")), database = "db")
        OfflineDownloads.restore(settings, database = "db")
        val end = System.currentTimeMillis() + 10_000
        while (OfflineDownloads.active.value[12]?.downloadedBytes == 0L && System.currentTimeMillis() < end) Thread.sleep(20)
        assertEquals(900_000L, OfflineDownloads.active.value[12]?.downloadedBytes)
        assertEquals(OfflineDownloads.Stage.Paused, OfflineDownloads.active.value[12]?.stage)
    }

    @Test
    fun `the launch sweep keeps the part file of a half watched lighter copy`() = runBlocking {
        for (known in listOf(true, false)) {
            val copy = TelegramQuality(101, 854, 480, "h264", if (known) 300_000 else 0)
            val message = item(100, 1L).copy(qualities = listOf(copy))
            settings.rememberCachedVideo(TelegramQualities.withQuality(message, copy), "Chat")
            val part = file("temp/copy$known", 100_000)
            // The upload was started too, so TDLib has a path for it and the sweep runs.
            val files = Run(mapOf(101 to part, 100 to file("temp/upload$known", 1_000)), emptyMap())
            // The proof over what the message lists now: the copy under 101, the upload under 100.
            val run = object : TdFiles by files {
                override suspend fun provenFileId(chatId: Long, messageId: Long, storedFileId: Int, sizeBytes: Long) =
                    TelegramQualities.storedFileOf(message, storedFileId, sizeBytes)
            }
            val _ = rules(run).sweep()
            assertTrue("size known $known", part.exists())
        }
    }

    private val piece = 2_000_000L

    /**
     * A video cut in two equal pieces: piece 1 was file 11 in the run that wrote its row, and in
     * this run 11 is piece 2 and piece 1 is 12.
     */
    private fun swappedPieces(): Pair<File, File> {
        val first = file("temp/101", 1_000)
        val second = file("temp/102", 2_000_000)
        telegram.files[12] = FakeTelegram.Held(piece, first)
        telegram.files[11] = FakeTelegram.Held(piece, second)
        telegram.messages[1L] = 12 to piece
        telegram.messages[2L] = 11 to piece
        telegram.install()
        return first to second
    }

    @Test
    fun `a piece of the same size is not proof of which piece an id names`() = runBlocking {
        val _ = swappedPieces()
        assertEquals(12, Td.provenFileId(7, 1, 11, piece))
        assertEquals(false, Td.mayFetchAs(7, 1, 11, piece))
        assertTrue(Td.mayFetchAs(7, 1, 12, piece))
    }

    @Test
    fun `the sweep keeps a piece's part file when its old id names the other piece`() = runBlocking {
        val (first, _) = swappedPieces()
        settings.rememberCachedVideo(item(11, 1L), "Chat")
        val _ = rules(TdFiles.Live).sweep()
        assertTrue(first.exists())
    }

    @Test
    fun `a restored row is not dropped as complete because the other piece is whole`() = runBlocking {
        val _ = swappedPieces()
        settings.noteDownload(item(11, 1L), "Chat")
        settings.saveDownloadQueue(listOf(DownloadRequest.from(item(11, 1L), "Chat")), database = "db")
        OfflineDownloads.restore(settings, database = "db")
        // The figure comes from the message's answer, off the restore itself: piece 1's own 1000
        // bytes on disk, never the whole piece the stored id names now.
        val end = System.currentTimeMillis() + 10_000
        while (OfflineDownloads.active.value[11]?.downloadedBytes == 0L && System.currentTimeMillis() < end) Thread.sleep(20)
        val row = OfflineDownloads.active.value[11]
        assertEquals(OfflineDownloads.Stage.Paused, row?.stage)
        assertEquals(1_000L, row?.downloadedBytes)
    }

    @Test
    fun `an answer is reused for this client only, and no answer proves nothing`() = runBlocking {
        val _ = swappedPieces()
        assertEquals("right size, unasked", null, Td.provenFileId(7, 9, 11, piece))
        assertEquals(12, Td.provenFileId(7, 1, 11, piece))
        telegram.messages.clear()
        assertEquals("handed out in this run", 12, Td.provenFileId(7, 1, 11, piece))
        telegram.uninstall()
        telegram.install()
        assertNull("another client", Td.provenFileId(7, 1, 11, piece))
    }

    /** A paused download that was also played: queued and cached, under an id that is stale now. */
    private suspend fun pausedAndPlayed(): File {
        remember(12, 2L)
        settings.saveDownloadQueue(listOf(DownloadRequest.from(item(12, 2L), "Chat")), database = "db")
        return file("temp/120", 900_000)
    }

    @Test
    fun `playing another video keeps the part file of a paused download`() = runBlocking {
        val part = pausedAndPlayed()
        val run = Run(mapOf(88 to part, 90 to file("temp/90", 10)), mapOf(2L to 88, 3L to 90))
        for (rule in listOf(CacheRule.OneVideo, CacheRule.UnderCap(1))) {
            rules(run, busy = setOf(12), rule = rule).claim(item(90, 3L), "Chat")
            assertTrue("$rule", part.exists())
            assertTrue("$rule", 2L in cached())
        }
        val _ = rules(run, busy = setOf(12)).clearAll()
        assertTrue("clear", part.exists())
    }

    @Test
    fun `a queue that cannot be read stops a claim and a clear from deleting`() = runBlocking {
        remember(5, 1L)
        val old = file("videos/old.mkv", 2_000).apply { setLastModified(System.currentTimeMillis()) }
        val _ = store.updateData { it.toMutablePreferences().apply { set(intPreferencesKey("download_queue"), 1) } }
        val run = Run(mapOf(5 to old, 90 to file("temp/90", 10)), mapOf(1L to 5, 3L to 90))
        rules(run).claim(item(90, 3L), "Chat")
        assertEquals(0L, rules(run, rule = CacheRule.UnderCap(1)).evictOverCap(1))
        val _ = rules(run).clearAll()
        assertTrue(old.exists())
    }

    @Test
    fun `the file of an old download keeps its bytes when another chat's copy of it was played`() = runBlocking {
        // Downloaded before the Downloads folder from message 1, watched in the chat it was
        // forwarded to as message 3: one file, and the download's row still holds last run's id.
        settings.noteDownload(item(5, 1L), "Chat")
        remember(9, 3L)
        val shared = file("videos/shared.mkv", 2_000)
        val run = Run(mapOf(9 to shared, 90 to file("temp/90", 10)), mapOf(1L to 9, 3L to 9, 4L to 90))
        for (rule in listOf(CacheRule.OneVideo, CacheRule.UnderCap(1))) {
            rules(run, rule = rule).claim(item(90, 4L), "Chat")
            assertTrue("$rule", shared.exists())
        }
        val _ = rules(run).clearAll()
        assertTrue("clear", shared.exists())
    }

    @Test
    fun `removing a paused row never deletes the file its old id names now`() = runBlocking {
        // 12 was this row's in the last run; it is another download's part file in this one.
        val others = file("temp/130", 500)
        val own = file("temp/131", 700)
        telegram.files[12] = FakeTelegram.Held(2_000_000, others)
        telegram.files[88] = FakeTelegram.Held(2_000_000, own)
        telegram.install()
        val request = DownloadRequest.from(item(12, 2L), "Chat")
        assertEquals("no answer", false, OfflineDownloads.deletePart(settings, request))
        assertTrue(others.exists() && own.exists())
        telegram.messages[2L] = 88 to 2_000_000L
        assertTrue(OfflineDownloads.deletePart(settings, request))
        assertTrue(others.exists())
        assertEquals(false, own.exists())
        assertEquals(listOf(88), telegram.deleted)
    }

    @Test
    fun `removing a paused row leaves the part file a player has open`() = runBlocking {
        val own = file("temp/133", 700)
        telegram.files[88] = FakeTelegram.Held(2_000_000, own)
        telegram.messages[2L] = 88 to 2_000_000L
        telegram.install()
        val window = com.tmplayer.player.TdByteWindow(SilentCalls, Any())
        window.watch(88)
        try {
            assertEquals(false, OfflineDownloads.deletePart(settings, DownloadRequest.from(item(12, 2L), "Chat")))
            assertTrue(own.exists())
            assertTrue(telegram.deleted.isEmpty())
        } finally {
            window.close()
        }
    }

    @Test
    fun `removing a row leaves a file that is also the recently played video`() = runBlocking {
        val own = file("temp/132", 700)
        telegram.files[88] = FakeTelegram.Held(2_000_000, own)
        telegram.messages[2L] = 88 to 2_000_000L
        telegram.install()
        remember(12, 2L)
        assertEquals(false, OfflineDownloads.deletePart(settings, DownloadRequest.from(item(12, 2L), "Chat")))
        assertTrue(own.exists())
    }

    @Test
    fun `cancelling a queued row keeps the old download another chat holds in the same file`() = runBlocking {
        // One video in two chats is one file: message 1 is a finished download from before the
        // Downloads folder, message 2 waits in the queue.
        val shared = file("videos/shared.mkv", 700)
        telegram.files[88] = FakeTelegram.Held(2_000_000, shared)
        telegram.messages[2L] = 88 to 2_000_000L
        telegram.install()
        settings.noteDownload(item(5, 1L), "Other chat")
        val request = DownloadRequest.from(item(12, 2L), "Chat")
        settings.saveDownloadQueue(listOf(request), database = "db")
        assertFalse("the other message does not answer", OfflineDownloads.deletePart(settings, request))
        telegram.messages[1L] = 88 to 2_000_000L
        assertFalse("it names the same file", OfflineDownloads.deletePart(settings, request))
        assertTrue(shared.exists())
        assertTrue(telegram.deleted.isEmpty())
    }

    private val gb = 1L shl 30

    @Test
    fun `with room to spare a half watched video is still there after another one is played`() = runBlocking {
        val part = file("temp/75", 424_000)
        val run = Run(mapOf(1425 to part, 90 to file("temp/78", 10)), mapOf(1L to 1425, 3L to 90))
        val rules = rules(run, rule = CacheRule.WhileRoom(freeBytes = 17 * gb / 2, totalBytes = 128 * gb))
        rules.claim(item(1425, 1L), "Chat")
        rules.claim(item(90, 3L), "Chat")
        assertTrue("the part file is still there", part.exists())
        assertEquals(setOf(1L, 3L), settings.cachedVideosNow().map { it.messageId }.toSet())
    }

    @Test
    fun `with no room to spare only the last video played is kept`() = runBlocking {
        val part = file("temp/75", 424_000)
        val run = Run(mapOf(1425 to part, 90 to file("temp/78", 10)), mapOf(1L to 1425, 3L to 90))
        val rules = rules(run, rule = CacheRule.WhileRoom(freeBytes = 3 * gb, totalBytes = 128 * gb))
        rules.claim(item(1425, 1L), "Chat")
        rules.claim(item(90, 3L), "Chat")
        assertFalse(part.exists())
        assertEquals(listOf(3L), settings.cachedVideosNow().map { it.messageId })
    }

    @Test
    fun `a video Telegram no longer shows is let go of after a week, its file untouched`() = runBlocking {
        val part = file("temp/75", 424_000)
        val room = CacheRule.WhileRoom(freeBytes = 100 * gb, totalBytes = 128 * gb)
        rules(Run(mapOf(1425 to part), mapOf(1L to 1425)), rule = room).claim(item(1425, 1L), "Chat")
        val gone = Run(mapOf(1425 to part, 90 to file("temp/78", 10)), mapOf(3L to 90))
        rules(gone, rule = room).claim(item(90, 3L), "Chat")
        assertEquals(setOf(1L, 3L), settings.cachedVideosNow().map { it.messageId }.toSet())
        val later = System.currentTimeMillis() + WatchCacheRules.UNPROVEN_KEPT_MS + 60_000
        WatchCacheRules(settings, { root }, gone, busy = { emptySet() }, sparePlaying = false, rule = { room }, now = { later })
            .claim(item(90, 3L), "Chat")
        assertEquals(listOf(3L), settings.cachedVideosNow().map { it.messageId })
        assertTrue(part.exists())
    }

    @Test
    fun `a row cancelled while its figure is being written stays cancelled`() = runBlocking {
        val telegram = FakeTelegram()
        telegram.files[88] = FakeTelegram.Held(2_000_000, file("part", 900_000))
        telegram.messages[2L] = 88 to 2_000_000L
        telegram.install()
        val reached = java.util.concurrent.CountDownLatch(1)
        OfflineDownloads.beforeMeasuredWrite = {
            OfflineDownloads.forget(12)
            reached.countDown()
        }
        try {
            settings.saveDownloadQueue(
                listOf(
                    DownloadRequest(
                        fileId = 12, title = "Harbour", sizeBytes = 2_000_000, chatId = 7, messageId = 2, chatTitle = "c",
                        durationSec = 60, mimeType = "video/x-matroska", fileName = "v.mkv",
                    ),
                ),
                database = "db",
            )
            OfflineDownloads.restore(settings, database = "db")
            assertTrue(reached.await(10, java.util.concurrent.TimeUnit.SECONDS))
            Thread.sleep(200)
            assertTrue(OfflineDownloads.active.value.isEmpty())
        } finally {
            OfflineDownloads.beforeMeasuredWrite = null
            telegram.uninstall()
        }
    }
}
