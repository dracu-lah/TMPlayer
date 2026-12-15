package com.tmplayer.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Signing out of one profile (UR-15) wipes that profile only: the platform's wipe is asked for it
 * alone, and the other profile's settings, downloads and database stay as they were.
 */
class SignOutLeavesOthersTest {

    private val dir: File = Files.createTempDirectory("signout-others").toFile()
    private val base = TempPaths()
    private val host = FakeHost()
    private val book = testBook(dir)
    private val switcher = AccountSwitcher(book, host, base = { base }, closeTimeoutMs = 200L)

    private fun storeIn(paths: com.tmplayer.platform.Paths) =
        SettingsStore(SettingsStore.openDataStore(File(paths.filesDir, SettingsStore.FILE_NAME)))

    @Test
    fun `signing out of A leaves B's settings and downloads intact`() = runBlocking {
        val a = (switcher.add() as AddResult.Added).profile
        switcher.noteSignedIn(host.me(book, 31L, "A"))
        val b = (switcher.add() as AddResult.Added).profile
        switcher.noteSignedIn(host.me(book, 32L, "B"))
        val bPaths = AccountDirs.pathsFor(base, b)
        // B's own things: a favourite in its settings, a download in its folder, its database.
        bPaths.filesDir.mkdirs()
        bPaths.downloadsDir.mkdirs()
        val bSettings = storeIn(bPaths)
        bSettings.toggleFavorite(77L)
        val bVideo = File(bPaths.downloadsDir, "B video.mp4").apply { writeText("b") }
        val bDatabase = File(bPaths.databaseDir, "db.sqlite").apply { writeText("b") }
        switcher.switchTo(a.id)

        val wiped = mutableListOf<String>()
        val out = switcher.signOutProfile(a.id) { profile, _ -> wiped += profile.id }

        assertEquals("the wipe is asked for A alone", listOf(a.id), wiped)
        assertTrue(out is SignOutResult.SignedOut)
        assertNull(book.list.value.byId(a.id))
        assertEquals("B is still a signed in profile", 32L, book.list.value.byId(b.id)?.telegramId)
        assertTrue("B's download stays", bVideo.isFile)
        assertTrue("B's database stays", bDatabase.isFile)
        assertEquals("B's settings stay", setOf(77L), bSettings.favorites.first())
        assertTrue("B's settings file stays", File(bPaths.filesDir, SettingsStore.FILE_NAME).isFile)
    }
}
