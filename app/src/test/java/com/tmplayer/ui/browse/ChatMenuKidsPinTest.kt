package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.tmplayer.data.AddedChats
import com.tmplayer.data.AddedChoice
import com.tmplayer.data.AddedMode
import com.tmplayer.data.ChatGate
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.SettingsUnlock
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.i18n.L
import com.tmplayer.ui.theme.TMPlayerTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Under the PIN or the kids lock the chat hold menu changes nothing before the PIN. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-port-xhdpi")
class ChatMenuKidsPinTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        ChatGate.set(null)
        SettingsUnlock.lock()
        runBlocking { SettingsStore(rule.activity.applicationContext).removePin() }
        AddedChats.set(AddedChoice())
    }

    private var done = 0

    private fun withPin() = runBlocking { SettingsStore(rule.activity.applicationContext).setPin("1234") }

    private fun press(mode: AddedMode, entry: () -> String) {
        AddedChats.set(AddedChoice(mode))
        val menus = BrowseMenus()
        menus.chatMenu = ChatSummary(id = 1, title = "Quiet", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel)
        rule.setContent {
            TMPlayerTheme { BrowseChatMenus(menus, emptySet(), {}, {}, { done++ }, { done++ }, {}) }
        }
        rule.waitForIdle()
        rule.onNodeWithText(entry()).performClick()
        rule.waitForIdle()
    }

    private fun awaitPad() = rule.waitUntil(10_000) { rule.onAllNodesWithText(L.lockEnterPin).fetchSemanticsNodes().isNotEmpty() }

    private fun typePin() {
        for (digit in "1234") rule.onNodeWithText(digit.toString()).performClick()
        rule.waitUntil(10_000) { done > 0 }
        rule.waitForIdle()
        assertEquals(1, done)
    }

    private fun pinThenOnce(mode: AddedMode, entry: () -> String) {
        press(mode, entry)
        awaitPad()
        assertEquals(0, done)
        typePin()
    }

    @Test
    fun `turning off All chats asks for the PIN first under the kids lock`() {
        withPin()
        ChatGate.set(setOf(1L))
        pinThenOnce(AddedMode.All) { L.browseTurnOffAllChats }
    }

    @Test
    fun `removing a picked chat asks for the PIN first under the kids lock`() {
        withPin()
        ChatGate.set(setOf(1L))
        pinThenOnce(AddedMode.Picked) { L.browseRemoveChat }
    }

    @Test
    fun `turning off All chats asks for a set PIN`() {
        withPin()
        pinThenOnce(AddedMode.All) { L.browseTurnOffAllChats }
    }

    @Test
    fun `removing a picked chat asks for a set PIN`() {
        withPin()
        pinThenOnce(AddedMode.Picked) { L.browseRemoveChat }
    }

    @Test
    fun `with no PIN nothing is asked`() {
        press(AddedMode.Picked) { L.browseRemoveChat }
        rule.waitUntil(10_000) { done == 1 }
        rule.onNodeWithText(L.lockEnterPin).assertDoesNotExist()
    }

    @Test
    fun `with Settings unlocked the PIN is not asked again`() {
        withPin()
        SettingsUnlock.unlock()
        press(AddedMode.Picked) { L.browseRemoveChat }
        rule.waitUntil(10_000) { done == 1 }
        rule.onNodeWithText(L.lockEnterPin).assertDoesNotExist()
    }

    @Test
    fun `with the PIN given for the Chats visit it is not asked again`() {
        withPin()
        com.tmplayer.data.ChatsUnlock.unlock()
        try {
            press(AddedMode.Picked) { L.browseRemoveChat }
            rule.waitUntil(10_000) { done == 1 }
            rule.onNodeWithText(L.lockEnterPin).assertDoesNotExist()
        } finally {
            com.tmplayer.data.ChatsUnlock.lock()
        }
    }
}
