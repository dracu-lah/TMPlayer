package com.tmplayer

import androidx.activity.ComponentActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.ChatsTab
import com.tmplayer.data.ChatsUnlock
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.SettingsUnlock
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.browse.BrowseSection
import com.tmplayer.ui.browse.BrowseTab
import com.tmplayer.ui.browse.TouchChrome
import com.tmplayer.ui.browse.chatsAccess
import com.tmplayer.ui.browse.netted
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The shell's own movers, with the Chats tab asking for the PIN: what each draws, and whether it unlocks. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-port-xhdpi")
class ChatsTabShellTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val home = BrowseSection.of(BrowseTab.Home)
    private val chats = BrowseSection.of(BrowseTab.Chats)
    private val chat = ChatSummary(7L, "Clips", null, 0, ChatKind.entries.first())

    private val settings by lazy { SettingsStore(rule.activity.applicationContext) }
    private val screen = mutableStateOf<Screen>(Screen.Chats)
    private var key by mutableStateOf("")
    private var drawn: BrowseSection? = null
    private var asked by mutableStateOf<String?>(null)
    private val restoration = StateRestorationTester(rule)

    @After
    fun tearDown() {
        ChatsUnlock.lock()
        MainActivity.requestedChat.value = null
        MainActivity.requestedScreen.value = null
    }

    private fun show() {
        restoration.setContent {
            val saved = rememberSaveable { mutableStateOf("") }
            LaunchedEffect(key) { if (key.isNotEmpty()) saved.value = key }
            val unlocked by ChatsUnlock.unlocked.collectAsState()
            drawn = netted(BrowseSection.decode(saved.value), chatsAccess(ChatsTab.Pin, unlocked, safeMode = false))
            ShellJumps(
                settings, rememberList, false, screen, saved,
                rememberSaveable { mutableStateOf(true) }, rememberSaveable { mutableStateOf(true) },
                false, false, ChatsTab.Pin,
            )
            ShellShortcuts(settings, asked, screen, TouchChrome(), rememberList, null)
        }
        rule.waitForIdle()
    }

    private val rememberList = mutableStateOf(listOf(chat))

    private fun openChats() {
        ChatsUnlock.unlock()
        key = BrowseSection.encode(chats)
        rule.waitForIdle()
        assertEquals(chats, drawn)
    }

    private fun assertLockedAndNoList() {
        rule.waitForIdle()
        assertFalse(ChatsUnlock.unlocked.value)
        assertEquals(home, drawn)
    }

    @Test
    fun `a shortcut onto a left open Chats page draws Home`() {
        show()
        openChats()
        screen.value = Screen.Downloads
        rule.waitForIdle()
        asked = com.tmplayer.data.LauncherShortcuts.OPEN_SEARCH
        assertLockedAndNoList()
        assertEquals(Screen.Chats, screen.value)
    }

    @Test
    fun `a notification that names no chat goes Home`() {
        show()
        openChats()
        MainActivity.requestedChat.value = 0L
        rule.waitForIdle()
        assertEquals(home, drawn)
        assertFalse(ChatsUnlock.unlocked.value)
    }

    @Test
    fun `a notification or link opens its chat with no PIN, and Back never shows the list`() {
        show()
        MainActivity.requestedChat.value = chat.id
        rule.waitForIdle()
        assertEquals(Screen.Media(chat), screen.value)
        assertFalse(ChatsUnlock.unlocked.value)
        screen.value = Screen.Chats
        key = BrowseSection.encode(chats)
        assertLockedAndNoList()
    }

    @Test
    fun `a restored Chats page is drawn as Home after the process died`() {
        show()
        openChats()
        key = ""
        ChatsUnlock.lock()
        restoration.emulateSavedInstanceStateRestore()
        assertLockedAndNoList()
    }

    @Test
    fun `leaving the app ends the visit`() {
        show()
        openChats()
        SettingsUnlock.appLeft()
        assertLockedAndNoList()
    }
}
