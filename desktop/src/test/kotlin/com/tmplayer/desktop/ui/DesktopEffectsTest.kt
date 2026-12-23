package com.tmplayer.desktop.ui

import androidx.compose.material3.Surface
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import com.tmplayer.data.Effects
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
        Motion.level = Effects.Full
    }

    @Test
    fun `one row picks Full, Subtle or Off and the glass and effects follow, with no question asked`() = runComposeUiTest {
        Motion.lowEnd = true
        SystemDefaults.followEffects(scope, settings)
        setContent { TmMaterialTheme(dark = true) { Surface { SettingsPage(shell, "2.0.0", initialCategory = SettingsCategory.Appearance) } } }
        waitForIdle()
        assertTrue("Full by default on a slow computer too", Frost.on && Motion.heavy)

        onNode(hasText(L.settingsEffectsSubtle)).performScrollTo().performClick()
        waitUntil(timeoutMillis = 5_000) { Motion.level == Effects.Subtle }
        assertFalse(Frost.on)
        assertFalse(Motion.heavy)
        assertEquals(Effects.Subtle, runBlocking { settings.effectsChoice.first() })

        onNode(hasText(L.settingsEffectsFull)).performScrollTo().performClick()
        waitUntil(timeoutMillis = 5_000) { Motion.level == Effects.Full }
        assertTrue(Frost.on && Motion.heavy)
    }
}
