package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.tmplayer.data.AppLockSession
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.WatchedStore
import com.tmplayer.ui.theme.TmMaterialTheme
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Test

/** The PIN asked when the app opens does not count for Settings or Add chats. */
@OptIn(ExperimentalTestApi::class)
class AppOpenPinTest {

    private val dir = Files.createTempDirectory("tm-open-pin")
    private val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME).toFile()))
    private val state = ShellState(
        settings,
        object : DownloadRunner {
            override fun download(request: DownloadRequest) = Unit
            override fun cancel(fileId: Int) = Unit
            override fun pause(fileId: Int) = Unit
        },
        WatchedStore(WatchedStore.openDataStore(dir.resolve(WatchedStore.FILE_NAME).toFile())),
    )

    @Test
    fun `opening the app leaves Settings locked`() = runComposeUiTest {
        runBlocking { settings.setPin("1234") }
        AppLockSession.lock()
        try {
            setContent { TmMaterialTheme(dark = true) { Box(Modifier.size(900.dp, 700.dp)) { AppOpenPad(state) } } }
            waitForIdle()
            for (digit in "1234") onNodeWithText(digit.toString()).performClick()
            waitUntil(timeoutMillis = 10_000) { AppLockSession.unlocked.value }
            assertFalse(state.settingsUnlocked)
        } finally {
            AppLockSession.lock()
        }
    }
}
