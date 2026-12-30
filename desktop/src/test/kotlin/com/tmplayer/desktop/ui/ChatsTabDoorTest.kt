package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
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
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.ChatsTab
import com.tmplayer.data.ChatsUnlock
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.SettingsUnlock
import com.tmplayer.data.UpdateScheduler
import com.tmplayer.data.WatchedStore
import com.tmplayer.desktop.DesktopPrefs
import com.tmplayer.desktop.DesktopWatchCache
import com.tmplayer.i18n.L
import com.tmplayer.ui.browse.AddChatsRequest
import com.tmplayer.ui.components.LocalRemoteArrows
import com.tmplayer.ui.lock.ChatsTabWords
import com.tmplayer.ui.nav.LocalBackStack
import com.tmplayer.ui.theme.FocusVisibility
import com.tmplayer.ui.theme.TmMaterialTheme
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Every way to the Chats page on the desktop, with the Chats tab shown, behind the PIN and hidden. */
@OptIn(ExperimentalTestApi::class, androidx.compose.ui.InternalComposeUiApi::class)
class ChatsTabDoorTest {

    private val settings = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-chats-door").resolve(SettingsStore.FILE_NAME).toFile()),
    )
    private val dir = Files.createTempDirectory("tm-chats-door-extras").toFile()
    private val shell = ShellState(
        settings,
        object : DownloadRunner {
            override fun download(request: DownloadRequest) = Unit
            override fun cancel(fileId: Int) = Unit
            override fun pause(fileId: Int) = Unit
        },
        WatchedStore(WatchedStore.openDataStore(Files.createTempDirectory("tm-chats-door-w").resolve(WatchedStore.FILE_NAME).toFile())),
        services = {
            DesktopExtras(
                prefs = DesktopPrefs(dir.resolve("desktop.properties")),
                updates = UpdateScheduler(settings.updatePrefs, check = { _, _ -> false }, onSkip = {}),
                watchCache = DesktopWatchCache(settings, { dir.resolve("cache") }),
            )
        },
    )

    private val chat = ChatSummary(7L, "Sample kitchen", null, 0, ChatKind.Group)

    @Before
    fun clean() {
        ChatsUnlock.lock()
        FocusVisibility.visible = true
        BigScreen.override = null
        BigScreen.layout = com.tmplayer.desktop.DesktopLayout.Desktop
    }

    @After
    fun restore() {
        ChatsUnlock.lock()
        BigScreen.override = null
        val _ = AddChatsRequest.take()
    }

    private fun mode(tab: ChatsTab) {
        shell.chatsTabRead = tab
    }

    private fun ctrlTwo() =
        shell.onPreviewKey(KeyEvent(key = Key.Two, type = KeyEventType.KeyDown, isCtrlPressed = true, isMetaPressed = com.tmplayer.desktop.os.OsInfo.isMac))

    private val doors: List<Pair<String, () -> Unit>> = listOf(
        "go" to { shell.go(Destination.Chats) },
        "showChats" to { shell.showChats(com.tmplayer.ui.browse.BrowseSection.of(com.tmplayer.ui.browse.BrowseTab.Chats)) },
        "folder chats" to { shell.showFolderChats(5) },
        "key 2" to { val _ = ctrlTwo() },
        "go to chats" to { shell.goToChats() },
    )

    @Test
    fun `shown, every door opens the page`() {
        mode(ChatsTab.Shown)
        for ((name, door) in doors) {
            shell.go(Destination.Home)
            door()
            assertEquals(name, Destination.Chats, shell.destination)
            assertFalse(name, shell.chatsAsking)
        }
    }

    @Test
    fun `behind the PIN, every door asks over the page that is up and opens after it`() {
        mode(ChatsTab.Pin)
        for ((name, door) in doors) {
            shell.go(Destination.Favourites)
            door()
            assertTrue(name, shell.chatsAsking)
            assertEquals(name, Destination.Favourites, shell.destination)
            assertEquals(name, null, shell.chatFolder)
            shell.dropChatsAsk()
            assertEquals(name, Destination.Favourites, shell.destination)
            door()
            shell.passChatsAsk()
            assertEquals(name, Destination.Chats, shell.destination)
            assertTrue(name, ChatsUnlock.unlocked.value)
            shell.chatFolder = null
            shell.go(Destination.Home)
            assertFalse("$name: leaving ends the visit", ChatsUnlock.unlocked.value)
        }
    }

    @Test
    fun `hidden, no door opens the page and Go to Chats chooses chats`() {
        mode(ChatsTab.Hidden)
        shell.chooseChatsAllowed = true
        for ((name, door) in doors) {
            shell.go(Destination.Favourites)
            door()
            assertFalse(name, shell.chatsAsking)
            assertTrue(name, shell.destination != Destination.Chats)
        }
        assertEquals(L.pickerChooseChats, shell.goToChatsLabel)
        assertTrue(AddChatsRequest.pending.value)
        shell.go(Destination.Favourites)
        assertTrue(ctrlTwo())
        assertEquals("key 2 does nothing", Destination.Favourites, shell.destination)
    }

    @Test
    fun `a chat from a notice never asks and lies over Home unless the page may be open`() {
        for (tab in listOf(ChatsTab.Pin, ChatsTab.Hidden)) {
            mode(tab)
            shell.go(Destination.Favourites)
            shell.openChatFromAway(chat)
            assertFalse(shell.chatsAsking)
            assertEquals(Destination.Home, shell.destination)
            assertEquals(chat.id, shell.openChat?.id)
            shell.closeChat()
            assertEquals(Destination.Home, shell.destination)
            shell.showChatsUnasked()
            assertEquals(Destination.Home, shell.destination)
        }
        mode(ChatsTab.Shown)
        shell.openChatFromAway(chat)
        assertEquals(Destination.Chats, shell.destination)
    }

    @Test
    fun `the visit keeps a panel over Chats, and once ended closing it goes Home without asking`() {
        mode(ChatsTab.Pin)
        shell.go(Destination.Chats)
        shell.passChatsAsk()
        shell.go(Destination.Downloads)
        assertTrue(ChatsUnlock.unlocked.value)
        shell.closeModal()
        assertEquals(Destination.Chats, shell.destination)
        shell.go(Destination.Downloads)
        SettingsUnlock.appLeft()
        shell.closeModal()
        assertEquals(Destination.Home, shell.destination)
        assertFalse(shell.chatsAsking)
    }

    @Test
    fun `put away, the page gives way to Home and the open chat stays`() {
        mode(ChatsTab.Pin)
        shell.go(Destination.Chats)
        shell.passChatsAsk()
        shell.openChat(chat)
        SettingsUnlock.appLeft()
        shell.leaveClosedChats()
        assertEquals(Destination.Home, shell.destination)
        assertEquals(chat.id, shell.openChat?.id)
        shell.closeChat()
        assertFalse(shell.chatsAsking)
        assertEquals(Destination.Home, shell.destination)
    }

    @Test
    fun `going to the mini player ends the visit`() {
        org.junit.Assume.assumeFalse(java.awt.GraphicsEnvironment.isHeadless())
        val frame = java.awt.Frame()
        try {
            ChatsUnlock.unlock()
            val mini = com.tmplayer.desktop.os.MiniPlayerWindow(frame)
            mini.enter()
            assertFalse(ChatsUnlock.unlocked.value)
            mini.leave()
        } finally {
            frame.dispose()
        }
    }

    @Test
    fun `after a crash loop a hidden tab is shown for that run, and a PIN is still asked`() {
        shell.openAfterCrashLoop()
        mode(ChatsTab.Hidden)
        shell.leaveClosedChats()
        assertEquals(Destination.Chats, shell.destination)
        assertTrue(shell.chatsInBar)
        mode(ChatsTab.Pin)
        shell.leaveClosedChats()
        assertEquals("the page asks, Home would crash again", Destination.Chats, shell.destination)
    }

    @Test
    fun `the shortcuts sheet drops the Chats key with the tab`() {
        val keys = { chats: Boolean -> ShellKeys.groups(mac = false, chats = chats).flatMap { it.second }.map { it.second } }
        assertTrue(keys(true).any { "+2" in it })
        assertFalse(keys(false).any { "+2" in it })
    }

    private fun ComposeUiTest.window() {
        setContent {
            TmMaterialTheme(dark = true) {
                val focus = LocalFocusManager.current
                SideEffect { shell.focusManager = focus }
                CompositionLocalProvider(LocalBackStack provides shell.backStack, LocalRemoteArrows provides BigScreen.on) {
                    Box(Modifier.size(1280.dp, 800.dp).onPreviewKeyEvent(shell::onPreviewKey).onKeyEvent(shell::onKey)) {
                        ChatsTabWatch(shell)
                        NavFrame(shell, null, null) {
                            if (shell.destination == Destination.Chats) ChatsTabPage(shell) { Text("the chats") }
                        }
                    }
                }
            }
        }
        waitUntil(timeoutMillis = 10_000) { shell.chatsTabRead != null }
        waitForIdle()
    }

    private fun ComposeUiTest.chatsPlace() = onNode((hasText(L.navChats) or hasContentDescription(L.navChats)) and hasClickAction())

    private fun ComposeUiTest.shows(text: String) = onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun asked(tab: ChatsTab) = runBlocking {
        settings.setPin("1234")
        settings.setChatsTab(tab)
    }

    private fun ComposeUiTest.cancelKeepsTheFocus() {
        chatsPlace().requestFocus()
        onNode(isFocused()).performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 10_000) { shows(ChatsTabWords.padTitle) }
        onNodeWithText(L.commonCancel).performClick()
        waitForIdle()
        assertFalse(shows(ChatsTabWords.padTitle))
        assertEquals(Destination.Home, shell.destination)
        chatsPlace().assertIsFocused()
    }

    @Test
    fun `Cancel on the pad leaves the page and the focus on the bar`() = runComposeUiTest {
        asked(ChatsTab.Pin)
        window()
        cancelKeepsTheFocus()
        chatsPlace().performClick()
        waitUntil(timeoutMillis = 10_000) { shows(ChatsTabWords.padTitle) }
        for (digit in "1234") onNodeWithText(digit.toString()).performClick()
        waitUntil(timeoutMillis = 10_000) { shows("the chats") }
        // Search is a page of its own: the visit ends.
        shell.paletteOpen = true
        waitUntil(timeoutMillis = 10_000) { shell.destination == Destination.Home }
        assertFalse(ChatsUnlock.unlocked.value)
    }

    /** The Chats page on screen with its PIN given, in a window that runs the watch. */
    private fun ComposeUiTest.onChatsUnlocked() {
        asked(ChatsTab.Pin)
        window()
        shell.go(Destination.Chats)
        shell.passChatsAsk()
        waitUntil(timeoutMillis = 10_000) { shows("the chats") }
    }

    private fun ComposeUiTest.assertHomeAndNoList() {
        waitUntil(timeoutMillis = 10_000) { shell.destination == Destination.Home }
        waitForIdle()
        assertFalse(ChatsUnlock.unlocked.value)
        assertFalse(shell.chatsAsking)
        assertFalse(shows("the chats"))
    }

    @Test
    fun `a pasted Telegram link opens over Home once the Chats visit ends with it`() = runComposeUiTest {
        onChatsUnlocked()
        shell.clipboardText = { "https://t.me/sample_kitchen/5" }
        val command = com.tmplayer.desktop.os.OsInfo.isMac
        assertTrue(
            shell.onKey(KeyEvent(key = Key.V, type = KeyEventType.KeyDown, isCtrlPressed = !command, isMetaPressed = command)),
        )
        assertTrue(shell.paletteOpen)
        assertHomeAndNoList()
        shell.paletteOpen = false
        assertHomeAndNoList()
    }

    @Test
    fun `Back from a video after the computer slept shows Home, not the list`() = runComposeUiTest {
        onChatsUnlocked()
        shell.openChat(chat)
        shell.nowPlaying = PlayRequest(
            MediaItem(chat.id, 1L, 1, "Sample clip", 1000L, 60, "video/mp4", 0, null, 0),
            false,
            chat.title,
        )
        waitForIdle()
        com.tmplayer.desktop.os.lockWhenAway(com.tmplayer.desktop.os.PowerEvent.Sleep)
        waitForIdle()
        shell.closePlayer()
        shell.closeChat()
        assertHomeAndNoList()
    }

    @Test
    fun `a sleeping or locked computer locks Settings again`() = runComposeUiTest {
        window()
        for (event in listOf(com.tmplayer.desktop.os.PowerEvent.Sleep, com.tmplayer.desktop.os.PowerEvent.Lock)) {
            shell.settingsUnlocked = true
            com.tmplayer.desktop.os.lockWhenAway(event)
            assertFalse("$event", shell.settingsUnlocked)
        }
    }

    @Test
    fun `on a television Cancel leaves the remote on Chats`() = runComposeUiTest {
        BigScreen.override = com.tmplayer.desktop.DesktopLayout.Tv
        asked(ChatsTab.Pin)
        window()
        cancelKeepsTheFocus()
    }

    @Test
    fun `a hidden tab is on neither bar`() = runComposeUiTest {
        asked(ChatsTab.Hidden)
        window()
        chatsPlace().assertDoesNotExist()
        onNode(hasContentDescription(L.navDownloads) and hasClickAction()).assertExists()
        BigScreen.override = com.tmplayer.desktop.DesktopLayout.Tv
        waitForIdle()
        chatsPlace().assertDoesNotExist()
    }
}
