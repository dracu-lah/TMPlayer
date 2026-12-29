package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.tmplayer.data.ChatGate
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.SettingsStore
import com.tmplayer.ui.theme.TmMaterialTheme
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** Under the kids lock a chat row removes nothing before the PIN. */
@OptIn(ExperimentalTestApi::class)
class ChatRowKidsPinTest {

    private val settings = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-row-pin").resolve(SettingsStore.FILE_NAME).toFile()),
    )
    private val chats = listOf(
        ChatSummary(id = 1, title = "Quiet", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel),
    )

    @Test
    fun `h removes a chat only after the PIN`() = runComposeUiTest {
        runBlocking { settings.setPin("1234") }
        ChatGate.set(setOf(1L))
        try {
            val done = mutableListOf<Long>()
            val actions = ChatRowActions(onHide = { done += it.id }, settings = settings)
            setContent {
                TmMaterialTheme(dark = true) {
                    Box(Modifier.size(900.dp, 700.dp)) {
                        val state = remember { LazyListState() }
                        val nav = rememberKeyboardNav(remember(state) { ListSurface(state) })
                        ChatList(chats, emptySet(), state, nav, onOpen = {}, onStar = {}, actions = actions)
                    }
                }
            }
            onNode(hasText("Quiet") and hasClickAction() and SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.Focused)).requestFocus()
            onNode(isFocused()).performKeyInput { pressKey(Key.H) }
            waitForIdle()
            assertEquals(emptyList<Long>(), done)
            for (digit in "1234") onNodeWithText(digit.toString()).performClick()
            waitUntil(timeoutMillis = 10_000) { done.isNotEmpty() }
            assertEquals(listOf(1L), done)
        } finally {
            ChatGate.set(null)
        }
    }
}
