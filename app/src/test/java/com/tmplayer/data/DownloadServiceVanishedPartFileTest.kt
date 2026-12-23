package com.tmplayer.data

import androidx.test.core.app.ApplicationProvider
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
import java.nio.file.Files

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
}
