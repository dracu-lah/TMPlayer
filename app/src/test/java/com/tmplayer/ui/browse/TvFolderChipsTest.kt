package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FormFactor
import com.tmplayer.data.SettingsStore
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.UiState
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The viewer's Telegram folders as chips on the television's Chats page (user, 2026-12-11): the
 * remote walks All chats, the folders, then TMPlayer's filters, also when the folders arrive after
 * the remote is already on the row, and a folder deleted in Telegram under the remote leaves the
 * page on All chats with the remote still on the row.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-mdpi")
class TvFolderChipsTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    private val movies = ChatFolderSummary(7, "Movies", "Custom")
    private val family = ChatFolderSummary(11, "Family", "Love")
    private var folders by mutableStateOf(emptyList<ChatFolderSummary>())

    private val chats = listOf(
        ChatSummary(id = -1, title = "Film Club", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel, folderIds = listOf(7)),
        ChatSummary(id = -2, title = "Weekend series", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Group),
    )

    private val nav = TouchNav(
        account = null, favoriteCount = 0, downloadCount = 0, updateVersion = null,
        onHome = {}, onChats = {}, onSearch = {}, onSettings = {},
        onFavourites = {}, onDownloads = {}, onHistory = {}, onUpdate = {},
        onSwitchOrAdd = {}, onSignOut = {},
    )

    private fun settings() = SettingsStore(rule.activity)

    @After
    fun tearDown() {
        runBlocking { settings().setChatFilter(ChatFilter.All.name) }
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun open(stored: String = ChatFilter.All.name) {
        runBlocking { settings().setChatFilter(stored) }
        FormFactor.override(true)
        Motion.reduced = true
        rule.setContent {
            TMPlayerTheme {
                BrowseScreen(
                    state = UiState.Content(BrowseData(chats)),
                    favorites = emptySet(),
                    continueWatching = emptyList(),
                    onRetry = {},
                    folders = folders,
                    onOpenChat = {},
                    onResumeMedia = {},
                    onOpenSettings = {},
                    tvNav = nav,
                    picked = BrowseSection.of(BrowseTab.Chats),
                )
            }
        }
        val viewRoot = rule.activity.window.decorView.parent
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "windowFocusChanged",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
        settle()
    }

    private fun settle() {
        repeat(4) { Thread.sleep(30); rule.waitForIdle() }
    }

    private fun press(key: Key) {
        rule.onAllNodes(isRoot())[0].performKeyInput { pressKey(key) }
        settle()
    }

    private fun stored(): String? = runBlocking { settings().chatFilter.first() }

    @Test
    fun `folders that arrive with the remote on All chats come next on the row, then TMPlayer's filters`() {
        open()
        rule.onNodeWithText(L.browseFilterAllChats).requestFocus()
        rule.onNodeWithText(L.browseFilterAllChats).assertIsFocused()
        folders = listOf(movies, family)
        settle()
        rule.onNodeWithText(L.browseFilterAllChats).assertIsFocused()
        press(Key.DirectionRight)
        rule.onNodeWithText("Movies").assertIsFocused()
        press(Key.DirectionRight)
        rule.onNodeWithText("Family").assertIsFocused()
        press(Key.DirectionRight)
        rule.onNodeWithText(L.browseFilterUnread).assertIsFocused()
        // OK on a folder chip chooses it and lists its chats alone.
        press(Key.DirectionLeft)
        press(Key.DirectionLeft)
        press(Key.DirectionCenter)
        assertEquals("folder:7", stored())
        rule.onNodeWithText("Movies").assertIsSelected()
        rule.onNodeWithText("Film Club").assertExists()
        rule.onNodeWithText("Weekend series").assertDoesNotExist()
    }

    @Test
    fun `a folder deleted under the remote leaves All chats chosen and the remote on the row`() {
        folders = listOf(movies, family)
        open(stored = "folder:7")
        rule.onNodeWithText("Movies").assertIsSelected()
        rule.onNodeWithText("Movies").requestFocus()
        rule.onNodeWithText("Movies").assertIsFocused()
        folders = listOf(family)
        settle()
        rule.onNodeWithText("Movies").assertDoesNotExist()
        rule.onNodeWithText(L.browseFilterAllChats).assertIsSelected()
        rule.onNodeWithText(L.browseFilterAllChats).assertIsFocused()
        rule.onNodeWithText("Weekend series").assertExists()
        // The remote carries on along the row from there.
        press(Key.DirectionRight)
        rule.onNodeWithText("Family").assertIsFocused()
        assertEquals(1, rule.onAllNodes(isFocused()).fetchSemanticsNodes().size)
    }
}
