package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import com.tmplayer.data.Accent
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.UpdateScheduler
import com.tmplayer.data.WatchedStore
import com.tmplayer.desktop.DesktopPrefs
import com.tmplayer.desktop.DesktopWatchCache
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.nio.file.Files

/**
 * Beside a page, the list of pages marks the open one: its row's fill differs from its neighbour's,
 * at rest, hovered and with the keyboard on it, and the mark has the row's own corners.
 */
@OptIn(ExperimentalTestApi::class)
class SettingsOpenPageMarkTest {

    private val settings = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-settings-mark").resolve(SettingsStore.FILE_NAME).toFile()),
    )
    private val dir = Files.createTempDirectory("tm-settings-mark-extras").toFile()
    private val shell = ShellState(
        settings,
        object : DownloadRunner {
            override fun download(request: DownloadRequest) = Unit
            override fun cancel(fileId: Int) = Unit
            override fun pause(fileId: Int) = Unit
        },
        WatchedStore(WatchedStore.openDataStore(Files.createTempDirectory("tm-settings-mark-watched").resolve(WatchedStore.FILE_NAME).toFile())),
        services = {
            DesktopExtras(
                prefs = DesktopPrefs(dir.resolve("desktop.properties")),
                updates = UpdateScheduler(settings.updatePrefs, check = { _, _ -> false }, onSkip = {}),
                watchCache = DesktopWatchCache(settings, { dir.resolve("cache") }),
            )
        },
    )

    /** The row's fill beside its words, and just inside its top left corner. */
    private fun SemanticsNodeInteraction.pixels(): Pair<Int, Int> {
        val image = captureToImage().toAwtImage()
        return image.getRGB(4, image.height / 2) to image.getRGB(3, 3)
    }

    private fun check(dark: Boolean, black: Boolean = false, accent: Accent = Accent.Default, custom: Int? = null) = runComposeUiTest {
        setContent {
            TmMaterialTheme(dark = dark, black = black, accent = accent, customAccent = custom) {
                Surface(Modifier.fillMaxSize(), color = Tone.background) {
                    SettingsPage(shell, "2.0.0", initialCategory = SettingsCategory.Appearance)
                }
            }
        }
        waitForIdle()
        val open = onNode(hasText("Appearance and language") and hasClickAction())
        val neighbour = onNode(hasText("Home and library") and hasClickAction())
        fun marked(state: String) {
            waitForIdle()
            val (fill, corner) = open.pixels()
            assertNotEquals("the open page is marked $state", neighbour.pixels().first, fill)
            assertEquals("the mark has the row's corners $state", fill, corner)
        }
        marked("at rest")
        open.performMouseInput { moveTo(center) }
        waitForIdle()
        assertNotEquals("the open page is marked under the pointer", neighbour.pixels().first, open.pixels().first)
        open.performMouseInput { exit() }
        open.requestFocus()
        marked("with the keyboard on it")
    }

    @Test
    fun light() = check(dark = false)

    @Test
    fun dark() = check(dark = true)

    @Test
    fun `pure black`() = check(dark = true, black = true)

    @Test
    fun `a custom accent`() = check(dark = true, accent = Accent.Custom, custom = 0xFF00A86B.toInt())
}
