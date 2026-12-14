package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.LayoutDirection
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.UpdateScheduler
import com.tmplayer.data.WatchedStore
import com.tmplayer.desktop.player.DesktopEngineChoice
import com.tmplayer.desktop.DesktopPrefs
import com.tmplayer.desktop.DesktopWatchCache
import com.tmplayer.desktop.player.DesktopEngine
import com.tmplayer.i18n.L
import com.tmplayer.player.EngineAdvisor
import com.tmplayer.ui.settings.adviceLine
import com.tmplayer.ui.settings.SettingsSeek
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/**
 * The desktop's default engine row (Settings, Playback, Advanced): Automatic and the engines a
 * computer has (libmpv; libVLC is not shipped), the recommended line under the title, a choice
 * written to `desktop.properties` and read back, a garbage stored value read as Automatic, and the
 * row drawn left to right and right to left.
 */
@OptIn(ExperimentalTestApi::class)
class DesktopEngineRowTest {

    private val settings = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-engine-row").resolve(SettingsStore.FILE_NAME).toFile()),
    )
    private val dir = Files.createTempDirectory("tm-engine-row-extras").toFile()
    private val file = dir.resolve("desktop.properties")
    private val prefs = DesktopPrefs(file)
    private val shell = ShellState(
        settings,
        object : DownloadRunner {
            override fun download(request: DownloadRequest) = Unit
            override fun cancel(fileId: Int) = Unit
            override fun pause(fileId: Int) = Unit
        },
        WatchedStore(WatchedStore.openDataStore(Files.createTempDirectory("tm-engine-row-watched").resolve(WatchedStore.FILE_NAME).toFile())),
        services = {
            DesktopExtras(
                prefs = prefs,
                updates = UpdateScheduler(settings.updatePrefs, check = { _, _ -> false }, onSkip = {}),
                watchCache = DesktopWatchCache(settings, { dir.resolve("cache") }),
            )
        },
    )

    @After
    fun tearDown() {
        SettingsSeek.drawn = null
    }

    @Test
    fun `a computer offers Automatic and mpv only, since libVLC is not shipped`() {
        assertEquals(listOf(DesktopEngineChoice.Automatic, DesktopEngineChoice.Mpv), DesktopEngine.offered())
    }

    @Test
    fun `the stored choice round trips and anything else reads as Automatic`() {
        assertEquals(DesktopEngineChoice.Automatic, prefs.now.engine)
        prefs.update { it.copy(engine = DesktopEngineChoice.Mpv) }
        assertEquals(DesktopEngineChoice.Mpv, DesktopPrefs(file).now.engine)
        for (junk in listOf("", " ", "vlc", "MPV2", "\u0000", "a".repeat(10_000))) {
            file.writeText("engine=${junk.replace("\u0000", "")}\n")
            assertEquals("stored \"${junk.take(10)}\"", DesktopEngineChoice.Automatic, DesktopPrefs(file).now.engine)
        }
        file.writeText("engine=MPV\n")
        assertEquals("any case", DesktopEngineChoice.Mpv, DesktopPrefs(file).now.engine)
    }

    private fun drawRow(rtl: Boolean) = runComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                TmMaterialTheme(dark = true) {
                    Surface(Modifier.fillMaxSize(), color = Tone.background) {
                        SettingsPage(shell, "2.0.0", initialCategory = SettingsCategory.Playback, initialAdvancedOpen = true)
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithText(L.settingsEngine).assertExists()
        // The same line the phone's row says: what is recommended here, and why.
        onNodeWithText(L.adviceLine(EngineAdvisor.forDesktop())).assertExists()
        assertTrue(onAllNodesWithTextCount("mpv") == 1)
        onNodeWithText("mpv").performScrollTo().performClick()
        waitForIdle()
        assertEquals(DesktopEngineChoice.Mpv, prefs.now.engine)
        // The picture rows (tone mapping, range) have an Automatic of their own above; the engine row is the last on the page.
        onAllNodesWithText(L.settingsEngineAutomatic).onLast().performScrollTo().performClick()
        waitForIdle()
        assertEquals(DesktopEngineChoice.Automatic, prefs.now.engine)
    }

    private fun androidx.compose.ui.test.ComposeUiTest.onAllNodesWithTextCount(text: String) =
        onAllNodes(hasText(text)).fetchSemanticsNodes().size

    @Test
    fun `the row shows the recommended line and a press writes the choice`() = drawRow(rtl = false)

    @Test
    fun `the row draws and works right to left too`() = drawRow(rtl = true)
}
