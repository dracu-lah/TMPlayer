package com.tmplayer.ui.browse

import androidx.test.core.app.ApplicationProvider
import com.tmplayer.data.AccountStamp
import com.tmplayer.data.Accounts
import com.tmplayer.data.FakeTelegram
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SettingsStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files

/** A queued batch gives up the watch cache only by proof, after one wait, for the profile that asked. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class QueueDownloadsProofTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val dir: File = Files.createTempDirectory("tm-queue-proof").toFile()
    private val telegram = FakeTelegram()
    private val before = Accounts.stamp

    @Before
    fun disk() {
        org.robolectric.shadows.ShadowStatFs.registerStats(context.filesDir, 10_000_000, 500_000, 500_000)
    }

    @After
    fun tearDown() {
        telegram.uninstall()
        turn(before)
    }

    /** A profile switch, as far as the stamp goes. */
    private fun turn(stamp: AccountStamp) {
        val turn = Class.forName("com.tmplayer.data.ProfileTurn")
        turn.getMethod("setNow", AccountStamp::class.java).invoke(turn.getField("INSTANCE").get(null), stamp)
    }

    private fun item(id: Int, message: Long, size: Long) =
        MediaItem(7, message, id, "Harbour", size, 60, "video/x-matroska", 0, null, 0)

    /** [count] cached videos, each a sparse file of [bytes] that takes no room on the disk. */
    private suspend fun cached(settings: SettingsStore, count: Int, bytes: Long) {
        for (n in 1..count) {
            val file = dir.resolve("cached$n")
            RandomAccessFile(file, "rw").use { it.setLength(bytes) }
            telegram.files[n] = FakeTelegram.Held(bytes, file)
            telegram.messages[n.toLong()] = n to bytes
            settings.rememberCachedVideo(item(n, n.toLong(), bytes), "c")
        }
        telegram.install()
    }

    private fun store() = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))

    /** Far more than the disk holds, so nothing is queued and only the question of room is asked. */
    private suspend fun queue(settings: SettingsStore, size: Long = 1_000_000_000_000L) =
        queueDownloads(context, settings, listOf(item(90, 90L, size))) { "c" }

    @Test
    fun `the cached videos are asked about together`() = runBlocking {
        val settings = store()
        cached(settings, 4, 1_000)
        telegram.lag = 100
        val _ = queue(settings)
        assertEquals(4, telegram.mostAsked)
    }

    @Test
    fun `a queued video's part file is not given up for room`() = runBlocking {
        val settings = store()
        cached(settings, 1, 20_000_000_000L)
        val paused = com.tmplayer.data.DownloadRequest(
            fileId = 1, title = "Harbour", sizeBytes = 20_000_000_000L, chatId = 7, messageId = 1, chatTitle = "c",
            durationSec = 60, mimeType = "video/x-matroska", fileName = "v.mkv",
        )
        settings.saveDownloadQueue(listOf(paused), database = "db")
        val _ = queue(settings, size = 10_000_000_000L)
        assertTrue(telegram.deleted.isEmpty())
        assertEquals(1, settings.cachedVideosNow().size)
    }

    @Test
    fun `a profile switched during the wait deletes nothing and says nothing`() = runBlocking {
        val settings = store()
        cached(settings, 1, 20_000_000_000L)
        telegram.onAsk = { turn(AccountStamp(before.generation + 1, "other")) }
        assertNull(queue(settings, size = 10_000_000_000L))
        assertTrue(telegram.deleted.isEmpty())
        assertEquals(1, settings.cachedVideosNow().size)
    }
}
