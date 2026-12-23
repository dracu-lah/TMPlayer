package com.tmplayer.desktop.ui

import com.tmplayer.data.AccountStamp
import com.tmplayer.data.Accounts
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.FakeTelegram
import com.tmplayer.data.MediaItem
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.SettingsStore
import com.tmplayer.desktop.DesktopPaths
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files

/** Download selected gives up the watch cache only by proof, after one wait, for the profile that asked. */
class SelectedDownloadProofTest {
    private val dir = Files.createTempDirectory("tm-selected-proof").toFile()
    private val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
    private val telegram = FakeTelegram()
    private val before = Accounts.stamp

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

    private val runner = object : DownloadRunner {
        override fun download(request: DownloadRequest) = Unit
        override fun cancel(fileId: Int) = Unit
        override fun pause(fileId: Int) = Unit
    }

    private fun item(id: Int, message: Long, size: Long) =
        MediaItem(7, message, id, "Harbour", size, 60, "video/x-matroska", 0, null, 0)

    /** [count] cached videos, each a sparse file of [bytes] that takes no room on the disk. */
    private suspend fun cached(count: Int, bytes: Long) {
        for (n in 1..count) {
            val file: File = dir.resolve("cached$n")
            RandomAccessFile(file, "rw").use { it.setLength(bytes) }
            telegram.files[n] = FakeTelegram.Held(bytes, file)
            telegram.messages[n.toLong()] = n to bytes
            settings.rememberCachedVideo(item(n, n.toLong(), bytes), "c")
        }
        telegram.install()
    }

    /** Too big for the disk unless the cache is given up. */
    private fun big() = item(90, 90L, DesktopPaths.disk().freeBytes + 5_000_000_000L)

    private suspend fun download() = downloadSelected(runner, settings, listOf(big()), "c", emptyMap())

    @Test
    fun `the cached videos are asked about together`() = runBlocking {
        cached(4, 1_000)
        telegram.lag = 100
        val _ = download()
        assertEquals(4, telegram.mostAsked)
    }

    @Test
    fun `the cache is given up for the profile that asked`() = runBlocking {
        cached(1, 20_000_000_000L)
        val _ = download()
        assertEquals(listOf(1), telegram.deleted)
    }

    @Test
    fun `a profile switched during the wait deletes and queues nothing`() = runBlocking {
        cached(1, 20_000_000_000L)
        telegram.onAsk = { turn(AccountStamp(before.generation + 1, "other")) }
        val _ = download()
        assertTrue(telegram.deleted.isEmpty())
        assertTrue(OfflineDownloads.active.value.isEmpty())
        assertEquals(1, settings.cachedVideosNow().size)
    }
}
