package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.SupportReminder
import com.tmplayer.data.UpdateScheduler
import com.tmplayer.data.WatchedStore
import com.tmplayer.desktop.DesktopPrefs
import com.tmplayer.desktop.DesktopWatchCache
import com.tmplayer.ui.components.StorageNudgeSession
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.file.Files

/**
 * The desktop's Buy Me a Coffee window and the storage popups never share the screen: the window
 * waits for a storage popup that is up, and comes once it is gone.
 */
@OptIn(ExperimentalTestApi::class)
class SupportAskHostStorageTest {

    private val settings = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-support-storage").resolve(SettingsStore.FILE_NAME).toFile()),
    )
    private val dir = Files.createTempDirectory("tm-support-storage-extras").toFile()
    private val shell = ShellState(
        settings,
        object : DownloadRunner {
            override fun download(request: DownloadRequest) = Unit
            override fun cancel(fileId: Int) = Unit
            override fun pause(fileId: Int) = Unit
        },
        WatchedStore(WatchedStore.openDataStore(Files.createTempDirectory("tm-support-storage-watched").resolve(WatchedStore.FILE_NAME).toFile())),
        services = {
            DesktopExtras(
                prefs = DesktopPrefs(dir.resolve("desktop.properties")),
                updates = UpdateScheduler(settings.updatePrefs, check = { _, _ -> false }, onSkip = {}),
                watchCache = DesktopWatchCache(settings, { dir.resolve("cache") }),
            )
        },
    )

    @Before
    fun before() {
        com.tmplayer.data.ChatGate.set(null)
        SupportReminder.resetSession()
        SupportReminder.forcedRung = 1
        StorageNudgeSession.up = false
    }

    @After
    fun after() {
        SupportReminder.resetSession()
        SupportReminder.forcedRung = 0
        StorageNudgeSession.up = false
    }

    @Test
    fun `the window waits for a storage popup and comes when it is gone`() = runComposeUiTest {
        StorageNudgeSession.up = true
        setContent {
            TmMaterialTheme(dark = true) {
                Box(Modifier.size(1280.dp, 800.dp)) { SupportAskHost(shell) }
            }
        }
        mainClock.advanceTimeBy(15_000)
        waitForIdle()
        assertFalse("a storage popup is up: no support window", shell.supportUp)

        StorageNudgeSession.up = false
        mainClock.advanceTimeBy(6_000)
        waitUntil(timeoutMillis = 5_000) { shell.supportUp }
        assertTrue(shell.supportUp)
    }
}
