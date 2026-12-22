package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.UpdateScheduler
import com.tmplayer.data.WatchedStore
import com.tmplayer.desktop.DesktopLayout
import com.tmplayer.desktop.DesktopPrefs
import com.tmplayer.desktop.DesktopWatchCache
import com.tmplayer.i18n.L
import com.tmplayer.ui.components.LocalRemoteArrows
import com.tmplayer.ui.components.TmAlertDialog
import com.tmplayer.ui.nav.BackHandler
import com.tmplayer.ui.nav.LocalBackStack
import com.tmplayer.ui.theme.FocusVisibility
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.file.Files

class TmpHm1RenderTest {
    private val settings = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-tv").resolve(SettingsStore.FILE_NAME).toFile()),
    )
    private val dir = Files.createTempDirectory("tm-tv-extras").toFile()
    private val prefsFile = dir.resolve("desktop.properties")
    private val shell = ShellState(
        settings,
        object : DownloadRunner {
            override fun download(request: DownloadRequest) = Unit
            override fun cancel(fileId: Int) = Unit
            override fun pause(fileId: Int) = Unit
        },
        WatchedStore(WatchedStore.openDataStore(Files.createTempDirectory("tm-tv-watched").resolve(WatchedStore.FILE_NAME).toFile())),
        services = {
            DesktopExtras(
                prefs = DesktopPrefs(prefsFile),
                updates = UpdateScheduler(settings.updatePrefs, check = { _, _ -> false }, onSkip = {}),
                watchCache = DesktopWatchCache(settings, { dir.resolve("cache") }),
            )
        },
    )


    private val channels = (1..200).map {
        com.tmplayer.data.ChatSummary(it.toLong(), if (it == 2) "Harbour diaries from the long northern coast of everything" else "Channel $it", null, 0, com.tmplayer.data.ChatKind.Channel)
    }

    private fun shot(name: String, content: @Composable () -> Unit) {
        val scene = androidx.compose.ui.ImageComposeScene(1280, 800) {
            TmMaterialTheme(dark = true) {
                androidx.compose.material3.Surface(Modifier.size(1280.dp, 800.dp), color = com.tmplayer.ui.theme.Tone.background) { content() }
            }
        }
        try {
            scene.render(0)
            Thread.sleep(300)
            val png = scene.render(2_000_000_000).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes
            java.io.File("/tmp/claude-1000/s/113953150625/scratchpad/hm1/$name.png").writeBytes(png)
        } finally {
            scene.close()
        }
    }

    @Test
    fun renders() {
        for ((name, count) in listOf("row" to 6, "one" to 1, "many" to 200)) {
            shot("desktop-$name") {
                HomeRowsView(shell, listOf(com.tmplayer.data.HomeRow.MyChannels(channels.take(count))), channels, emptyMap(), onRowShown = {}, onArtWanted = {}, onRefresh = {})
            }
        }
        shot("desktop-editor") {
            com.tmplayer.ui.settings.HomeOrderSection(
                com.tmplayer.ui.settings.rememberHomeOrderRows(com.tmplayer.data.HomeLayout(), channels.take(2)),
                false, {}, {}, remote = false, onToggle = { _, _ -> },
            )
        }
    }
}
