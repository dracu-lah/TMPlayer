package com.tmplayer.data

import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Every answered check keeps what it offered, whoever asked, so a later launch can ask again. */
class UpdateFoundTest {

    @get:Rule
    val folder = TemporaryFolder()

    private var found = ""
    private var tests = false

    private fun configure(remember: suspend (String) -> Unit = { found = it }) = Updates.configure(
        installedVersion = "1.0.0",
        testVersions = { tests },
        rememberFound = remember,
    )

    @Before
    fun setUp() {
        configure()
        // The state is the process's: whatever an earlier test left on offer goes.
        Updates.skip()
        Updates.fetch = { wanted -> Release(if (wanted) "1.1.0-beta.1" else "1.0.0", pageUrl = "p") }
    }

    @After
    fun tearDown() {
        Updates.skip()
        Updates.fetch = { UpdateFeed.latest("test") }
        Updates.configure(installedVersion = "0")
    }

    @Test
    fun `switching test versions on keeps the beta it offers`() = runBlocking {
        tests = true
        Updates.testVersionsSwitched(on = true, skipped = "")
        assertEquals("1.1.0-beta.1", found)
    }

    @Test
    fun `switching test versions off forgets the beta`() = runBlocking {
        found = "1.1.0-beta.1"
        Updates.testVersionsSwitched(on = false, skipped = "")
        assertEquals("", found)
    }

    @Test
    fun `a check with no answer leaves what was found`() = runBlocking {
        found = "1.1.0"
        Updates.fetch = { throw IOException("offline") }
        Updates.testVersionsSwitched(on = false, skipped = "")
        assertEquals("1.1.0", found)
    }

    @Test
    fun `the update notification's check keeps what it found`() = runBlocking {
        val settings = SettingsStore(SettingsStore.openDataStore(folder.newFile(SettingsStore.FILE_NAME)))
        configure(settings.updatePrefs::setFoundVersion)
        Updates.fetch = { Release("1.1.0", pageUrl = "p") }
        UpdateAlerts.check(settings, inFront = { false })
        assertEquals("1.1.0", settings.updatePrefs.foundVersion())
    }
}
