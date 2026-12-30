package com.tmplayer.desktop.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onAllNodesWithText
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
import com.tmplayer.i18n.L
import com.tmplayer.ui.browse.FolderNoneAdded
import com.tmplayer.ui.theme.TmMaterialTheme
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** Under the PIN or the kids lock a chat row and "Add folder" change nothing before the PIN. */
@OptIn(ExperimentalTestApi::class)
class ChatRowKidsPinTest {

    private val settings = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-row-pin").resolve(SettingsStore.FILE_NAME).toFile()),
    )
    private val chats = listOf(
        ChatSummary(id = 1, title = "Quiet", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel),
    )

    private fun gated(
        kids: Boolean,
        pin: Boolean,
        allChats: Boolean = false,
        key: Key = Key.H,
        check: ComposeUiTest.(done: List<Long>) -> Unit,
    ) = runComposeUiTest {
        if (pin) runBlocking { settings.setPin("1234") }
        if (kids) ChatGate.set(setOf(1L))
        try {
            val done = mutableListOf<Long>()
            val actions = ChatRowActions(
                onHide = { done += it.id },
                onTurnOffAll = { done += 0L },
                allChatsOn = allChats,
                settings = settings,
            )
            setContent {
                TmMaterialTheme(dark = true) {
                    Box(Modifier.size(900.dp, 700.dp)) {
                        val state = remember { LazyListState() }
                        val nav = rememberKeyboardNav(remember(state) { ListSurface(state) })
                        ChatList(chats, emptySet(), state, nav, onOpen = {}, onStar = {}, actions = actions)
                    }
                }
            }
            waitForIdle()
            onNode(row()).requestFocus()
            onNode(isFocused()).performKeyInput { pressKey(key) }
            waitForIdle()
            check(done)
        } finally {
            ChatGate.set(null)
        }
    }

    private fun row() = hasText("Quiet") and hasClickAction() and SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.Focused)

    private fun ComposeUiTest.awaitPad() = waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(L.lockEnterPin).fetchSemanticsNodes().isNotEmpty() }

    private fun ComposeUiTest.pinThen(done: List<Long>, expected: Long) {
        awaitPad()
        assertEquals(emptyList<Long>(), done)
        for (digit in "1234") onNodeWithText(digit.toString()).performClick()
        waitUntil(timeoutMillis = 10_000) { done.isNotEmpty() }
        waitForIdle()
        assertEquals(listOf(expected), done)
    }

    @Test
    fun `h removes a chat only after the PIN under the kids lock`() = gated(kids = true, pin = true) { pinThen(it, 1L) }

    @Test
    fun `h removes a chat only after a set PIN`() = gated(kids = false, pin = true) { pinThen(it, 1L) }

    @Test
    fun `h turns All chats off only after a set PIN`() = gated(kids = false, pin = true, allChats = true) { pinThen(it, 0L) }

    @Test
    fun `the row menu removes only after a set PIN`() = gated(kids = false, pin = true, key = Key.Menu) { done ->
        onNodeWithText(L.browseRemoveChat).performClick()
        pinThen(done, 1L)
    }

    @Test
    fun `Cancel drops the change and the row keeps the focus`() = gated(kids = false, pin = true) { done ->
        awaitPad()
        onNodeWithText(L.commonCancel).performClick()
        waitForIdle()
        onNodeWithText(L.lockEnterPin).assertDoesNotExist()
        onNode(row()).assertIsFocused()
        assertEquals(emptyList<Long>(), done)
    }

    @Test
    fun `with no PIN h removes at once`() = gated(kids = false, pin = false) { done ->
        waitUntil(timeoutMillis = 10_000) { done == listOf(1L) }
        onNodeWithText(L.lockEnterPin).assertDoesNotExist()
    }

    @Test
    fun `Add folder waits for a set PIN`() = runComposeUiTest {
        runBlocking { settings.setPin("1234") }
        val added = mutableListOf<Int>()
        setContent {
            TmMaterialTheme(dark = true) {
                val add = rememberGatedFolderAdd(settings, {}) { added += it.id }
                Text("press", Modifier.clickable { add(FolderNoneAdded(7, "Recipes", listOf(1L))) })
            }
        }
        waitForIdle()
        onNodeWithText("press").performClick()
        awaitPad()
        assertEquals(emptyList<Int>(), added)
        for (digit in "1234") onNodeWithText(digit.toString()).performClick()
        waitUntil(timeoutMillis = 10_000) { added.isNotEmpty() }
        assertEquals(listOf(7), added)
    }
}
