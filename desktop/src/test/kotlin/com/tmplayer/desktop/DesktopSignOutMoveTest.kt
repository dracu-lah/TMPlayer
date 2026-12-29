package com.tmplayer.desktop

import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.FakeTelegram
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.SettingsStore
import com.tmplayer.desktop.profiles.desktopForgetProfile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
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

/** Signing out with "delete downloads" while a finished video is on its way into Downloads. */
class DesktopSignOutMoveTest {
    private val dir = Files.createTempDirectory("tm-signout-move").toFile()
    private val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
    private val telegram = FakeTelegram()
    private val downloads = dir.resolve("Downloads")
    private val source = dir.resolve("cached").apply { writeBytes(ByteArray(2_000)) }
    private val gate = CompletableDeferred<Unit>()

    @Volatile private var recording = false

    @Volatile private var playing = false

    private val runner by lazy {
        DesktopDownloadRunner(settings, downloadsDir = { downloads }, isOpen = { playing }).also {
            it.beforeRecord = {
                recording = true
                gate.await()
            }
        }
    }

    @After
    fun tearDown() {
        val _ = gate.complete(Unit)
        // A runner left alive keeps acting on the shared rows of the next test.
        val scope = DesktopDownloadRunner::class.java.getDeclaredField("scope").apply { isAccessible = true }
        (scope.get(runner) as CoroutineScope).cancel()
        telegram.uninstall()
        OfflineDownloads::class.java.declaredMethods.first { it.name.startsWith("dropRowsQuietly") }
            .apply { isAccessible = true }.invoke(OfflineDownloads)
    }

    private fun until(what: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!what() && System.currentTimeMillis() < end) Thread.sleep(20)
        assertTrue(what())
    }

    private fun start() {
        telegram.whole(12, source)
        telegram.messages[2L] = 12 to 2_000L
        telegram.install()
        runner.download(
            DownloadRequest(
                fileId = 12, title = "Harbour", sizeBytes = 2_000, chatId = 7, messageId = 2, chatTitle = "c",
                durationSec = 60, mimeType = "video/x-matroska", fileName = "v.mkv",
            ),
        )
    }

    private fun signOut(deleteDownloads: Boolean, last: Boolean = false): Job = CoroutineScope(Dispatchers.Default).launch {
        desktopForgetProfile(
            settings, watched = null, bookmarks = null, deleteDownloads = deleteDownloads, last = last,
            moves = runner.signOutMoves(null), subtitlePicks = { dir.resolve("picks.json") },
        )
    }

    private fun landed() = downloads.listFiles().orEmpty().toList()

    private fun record() = runBlocking { settings.downloadRecord(7, 2) }

    private fun nothingLeft() {
        assertFalse(source.exists())
        assertEquals(emptyList<File>(), landed())
        assertNull(record())
    }

    @Test
    fun `it waits for the move, which records nothing and leaves no file`() {
        start()
        until { recording }
        val out = signOut(deleteDownloads = true)
        Thread.sleep(500)
        assertFalse("waits for the move", out.isCompleted)
        val _ = gate.complete(Unit)
        until { out.isCompleted }
        Thread.sleep(300)
        nothingLeft()
    }

    @Test
    fun `a move that outlasts the wait still records nothing and leaves no file`() {
        runner.eraseWaitMs = 100
        start()
        until { recording }
        val out = signOut(deleteDownloads = true)
        until { out.isCompleted }
        val _ = gate.complete(Unit)
        Thread.sleep(500)
        nothingLeft()
    }

    @Test
    fun `a move waiting for the player is stopped and its file goes`() {
        playing = true
        start()
        until { OfflineDownloads.active.value[12]?.heldByPlayer == true }
        val out = signOut(deleteDownloads = true)
        until { out.isCompleted }
        playing = false
        Thread.sleep(1_500)
        nothingLeft()
    }

    @Test
    fun `after the last profile's sign out with deletion, the next sign in's downloads land`() {
        val _ = gate.complete(Unit)
        val out = signOut(deleteDownloads = true, last = true)
        until { out.isCompleted }
        start()
        until { record() != null }
        assertEquals(1, landed().size)
    }

    @Test
    fun `cancelling as the file lands removes it and its record`() {
        start()
        until { recording }
        runner.cancel(12)
        val _ = gate.complete(Unit)
        until { landed().isEmpty() && record() == null }
        Thread.sleep(300)
        assertNull(record())
    }

    @Test
    fun `cancelling a move the player holds leaves the cache copy`() {
        playing = true
        start()
        until { OfflineDownloads.active.value[12]?.heldByPlayer == true }
        runner.cancel(12)
        Thread.sleep(300)
        assertTrue(source.isFile)
        assertEquals(emptyList<File>(), landed())
    }

    private fun kept() {
        assertNotNull(record())
        assertEquals(listOf(record()!!.localPath), landed().map { it.absolutePath })
    }

    @Test
    fun `a sign out that keeps downloads waits for the move`() {
        start()
        until { recording }
        val out = signOut(deleteDownloads = false)
        Thread.sleep(500)
        assertFalse("waits for the move", out.isCompleted)
        val _ = gate.complete(Unit)
        until { out.isCompleted }
        kept()
    }

    @Test
    fun `a move outlasting the keeping sign out's wait still lists its file`() {
        runner.keepWaitMs = 100
        start()
        until { recording }
        val out = signOut(deleteDownloads = false)
        until { out.isCompleted }
        val _ = gate.complete(Unit)
        until { record() != null }
        kept()
    }

    @Test
    fun `a move the player holds is finished by a sign out that keeps downloads`() {
        val _ = gate.complete(Unit)
        playing = true
        start()
        until { OfflineDownloads.active.value[12]?.heldByPlayer == true }
        val out = signOut(deleteDownloads = false)
        Thread.sleep(300)
        playing = false
        until { out.isCompleted }
        kept()
    }

    @Test
    fun `a sign out that keeps downloads keeps them`() {
        val _ = gate.complete(Unit)
        start()
        until { record() != null && OfflineDownloads.active.value.isEmpty() }
        val out = signOut(deleteDownloads = false)
        until { out.isCompleted }
        assertNotNull(record())
        assertEquals(1, landed().size)
    }
}
