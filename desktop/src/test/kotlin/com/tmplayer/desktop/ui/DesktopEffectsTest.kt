package com.tmplayer.desktop.ui

import androidx.compose.material3.Surface
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.UpdateScheduler
import com.tmplayer.data.WatchedStore
import com.tmplayer.desktop.DesktopPrefs
import com.tmplayer.desktop.DesktopWatchCache
import com.tmplayer.i18n.L
import com.tmplayer.ui.theme.Frost
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/**
 * Desktop Settings, Appearance: a computer drawing without a graphics card starts with Frosted
 * glass and Heavy effects off, turning one on asks, and the answer is applied at once.
 */
@OptIn(ExperimentalTestApi::class)
class DesktopEffectsTest {

    private val settings = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-effects").resolve(SettingsStore.FILE_NAME).toFile()),
    )
    private val dir = Files.createTempDirectory("tm-effects-extras").toFile()
    private val scope = CoroutineScope(Job() + Dispatchers.Default)
    private val lowEnd = Motion.lowEnd
    private val shell = ShellState(
        settings,
        object : DownloadRunner {
            override fun download(request: DownloadRequest) = Unit
            override fun cancel(fileId: Int) = Unit
            override fun pause(fileId: Int) = Unit
        },
        WatchedStore(WatchedStore.openDataStore(Files.createTempDirectory("tm-effects-watched").resolve(WatchedStore.FILE_NAME).toFile())),
        services = {
            DesktopExtras(
                prefs = DesktopPrefs(dir.resolve("desktop.properties")),
                updates = UpdateScheduler(settings.updatePrefs, check = { _, _ -> false }, onSkip = {}),
                watchCache = DesktopWatchCache(settings, { dir.resolve("cache") }),
            )
        },
    )

    @After
    fun tearDown() {
        scope.cancel()
        Motion.lowEnd = lowEnd
        Motion.heavyChoice = null
        Frost.wanted = null
    }

    @Test
    fun `on a slow renderer both start off, turning one on asks, and it is applied`() = runComposeUiTest {
        Motion.lowEnd = true
        SystemDefaults.followEffects(scope, settings)
        setContent { TmMaterialTheme(dark = true) { Surface { SettingsPage(shell, "2.0.0", initialCategory = SettingsCategory.Appearance) } } }
        waitForIdle()
        assertFalse(Frost.on)
        assertFalse(Motion.heavy)

        onNode(hasText(L.messages.text("settings.heavy_effects")) and isToggleable()).performScrollTo().performClick()
        onNode(hasText(L.settingsSpeedAskKeep)).performClick()
        waitForIdle()
        assertNull(runBlocking { settings.heavyEffectsChoice.first() })

        onNode(hasText(L.messages.text("settings.heavy_effects")) and isToggleable()).performScrollTo().performClick()
        onNode(hasText(L.settingsSpeedAskConfirm)).performClick()
        waitUntil(timeoutMillis = 5_000) { Motion.heavy }

        onNode(hasText(L.messages.text("settings.frosted_glass")) and isToggleable()).performScrollTo().performClick()
        onNode(hasText(L.settingsSpeedAskConfirm)).performClick()
        waitUntil(timeoutMillis = 5_000) { Frost.wanted == true }
        assertTrue(Frost.on)
    }

    @Test
    fun `on a normal renderer both start on and flip without asking`() = runComposeUiTest {
        Motion.lowEnd = false
        SystemDefaults.followEffects(scope, settings)
        setContent { TmMaterialTheme(dark = true) { Surface { SettingsPage(shell, "2.0.0", initialCategory = SettingsCategory.Appearance) } } }
        waitForIdle()
        assertTrue(Frost.on)
        assertTrue(Motion.heavy)

        onNode(hasText(L.messages.text("settings.frosted_glass")) and isToggleable()).performScrollTo().performClick()
        waitUntil(timeoutMillis = 5_000) { Frost.wanted == false }
        assertEquals(0, onAllNodes(hasText(L.settingsSpeedAskKeep)).fetchSemanticsNodes().size)
        assertFalse(Frost.on)
    }
}
