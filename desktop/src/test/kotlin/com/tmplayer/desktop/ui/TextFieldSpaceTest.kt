package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import com.tmplayer.ui.components.scrimDismiss
import com.tmplayer.ui.components.swallowClicks
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.tmplayer.data.AllChatsCursor
import com.tmplayer.data.AllChatsPage
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.WatchedStore
import com.tmplayer.ui.browse.GlobalSearchViewModel
import com.tmplayer.ui.browse.VideoSearchSource
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/**
 * A space typed into a field used to close the window it was in: the dim behind the search was a
 * `clickable`, and Compose hands a clickable the Space and Enter a focused child did not spend.
 */
@OptIn(ExperimentalTestApi::class)
class TextFieldSpaceTest {

    @Test
    fun `a space typed into the search leaves it open`() = runComposeUiTest {
        val settings = SettingsStore(
            SettingsStore.openDataStore(Files.createTempDirectory("tm-space").resolve(SettingsStore.FILE_NAME).toFile()),
        )
        val shell = ShellState(
            settings,
            object : DownloadRunner {
                override fun download(request: DownloadRequest) = Unit
                override fun cancel(fileId: Int) = Unit
                override fun pause(fileId: Int) = Unit
            },
            WatchedStore(WatchedStore.openDataStore(Files.createTempDirectory("tm-space-watched").resolve(WatchedStore.FILE_NAME).toFile())),
            services = { error("not used by these pages") },
        )
        val model = GlobalSearchViewModel(
            VideoSearchSource { _, _, _ -> AllChatsPage(emptyList(), AllChatsCursor(videoDone = true, documentDone = true)) },
            known = { emptyList() },
            settleMs = 0,
        )
        shell.paletteOpen = true
        shell.paletteQuery = TextFieldValue("night", TextRange(5))
        setContent { TmMaterialTheme(dark = true) { Box(Modifier.size(1000.dp, 700.dp)) { if (shell.paletteOpen) SearchPalette(shell, model, emptyList(), onOpenSeries = {}) } } }
        waitForIdle()
        onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Spacebar) }
        waitForIdle()
        assertTrue("the space closed the search", shell.paletteOpen)
    }

    @Test
    fun `no key from a field reaches the dim behind it, and a click still closes it`() = runComposeUiTest {
        var closed = 0
        val focus = FocusRequester()
        var text by mutableStateOf("night")
        setContent {
            TmMaterialTheme(dark = true) {
                Box(Modifier.size(300.dp).testTag("dim").scrimDismiss { closed++ }) {
                    BasicTextField(text, { text = it }, Modifier.size(100.dp).swallowClicks().focusRequester(focus))
                }
            }
        }
        runOnIdle { focus.requestFocus() }
        for (key in listOf(Key.Spacebar, Key.Enter, Key.NumPadEnter, Key.DirectionCenter)) {
            onNode(hasSetTextAction()).performKeyInput { pressKey(key) }
        }
        waitForIdle()
        assertEquals("a key typed into the field closed the dim", 0, closed)
        onNodeWithTag("dim").performTouchInput { click(bottomRight) }
        assertEquals(1, closed)
    }
}
