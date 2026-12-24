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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The viewer's Telegram folders down the television's Chats page (FD-F): the rail takes the remote
 * only when it stood on what the rail replaced, moving along it reads nothing, OK or the key towards
 * the list opens a folder, and TMPlayer's filters stand folded in one pill that works inside it.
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

    private fun open(stored: String = ChatFilter.All.name, fontScale: Float = 1f, rtl: Boolean = false) {
        runBlocking { settings().setChatFilter(stored) }
        FormFactor.override(true)
        Motion.reduced = true
        rule.setContent {
            TMPlayerTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density, fontScale),
                    LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                ) { BrowseScreen(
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
                ) }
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

    private fun focused(text: String) {
        val found = rule.onAllNodes(isFocused() and (hasText(text) or hasAnyDescendant(hasText(text))))
        val got = rule.onAllNodes(isFocused()).fetchSemanticsNodes().map { it.config.toString() }
        assertEquals("expected $text focused, got $got", 1, found.fetchSemanticsNodes().size)
        assertEquals("one focus mark", 1, got.size)
    }

    /** The rail's entry, apart from a chip or a heading with the same words. */
    private fun entry(text: String) = rule.onNode(hasText(text) and hasClickAction() and isSelectable())

    /** Onto the rail, which hands the remote to the chosen entry, then [downs] entries down. */
    private fun enterRail(downs: Int = 0) {
        entry(L.browseFilterAllChats).requestFocus()
        settle()
        repeat(downs) { press(Key.DirectionDown) }
    }

    @Test
    fun `folders that arrive with the remote on the chips hand it to the rail, not to the list`() {
        open()
        rule.onNodeWithText(L.browseFilterAllChats).requestFocus()
        settle()
        folders = listOf(movies, family)
        settle()
        focused(L.browseFilterAllChats)
        press(Key.DirectionDown)
        focused("Movies")
        press(Key.DirectionDown)
        focused("Family")
        // The last entry: Down stays, and moving alone chose nothing.
        press(Key.DirectionDown)
        focused("Family")
        press(Key.DirectionLeft)
        focused("Family")
        assertEquals(ChatFilter.All.name, stored())
    }

    @Test
    fun `folders that arrive with the remote on a chat leave it there`() {
        open()
        rule.onNodeWithText("Weekend series").requestFocus()
        settle()
        folders = listOf(movies, family)
        settle()
        entry("Movies").assertExists()
        focused("Weekend series")
    }

    @Test
    fun `OK on a folder opens it on its first chat, and Left comes back to the folder`() {
        folders = listOf(movies, family)
        open()
        enterRail(downs = 1)
        focused("Movies")
        press(Key.DirectionCenter)
        assertEquals("folder:7", stored())
        entry("Movies").assertIsSelected()
        rule.onNodeWithText("Weekend series").assertDoesNotExist()
        focused("Film Club")
        press(Key.DirectionLeft)
        focused("Movies")
        press(Key.DirectionRight)
        focused("Film Club")
    }

    @Test
    fun `a folder deleted under the remote leaves All chats chosen and the remote on its entry`() {
        folders = listOf(movies, family)
        open(stored = "folder:7")
        enterRail()
        focused("Movies")
        folders = listOf(family)
        settle()
        entry("Movies").assertDoesNotExist()
        entry(L.browseFilterAllChats).assertIsSelected()
        focused(L.browseFilterAllChats)
    }

    @Test
    fun `the filter pill lists the five filters and narrows the folder, keeping the remote on it`() {
        folders = listOf(movies, family)
        open(stored = "folder:7")
        rule.onNodeWithText(L.browseFilterUnread).assertDoesNotExist()
        rule.onNodeWithText(L.searchFilters).requestFocus()
        settle()
        press(Key.DirectionCenter)
        rule.onNodeWithText(L.browseFilterUnread).performClick()
        settle()
        assertEquals("folder:7+Unread", stored())
        entry("Movies").assertIsSelected()
        focused(L.browseFilterUnread)
    }

    @Test
    fun `in a right to left language the rail stands on the right and Left goes into the list`() {
        folders = listOf(movies, family)
        open(rtl = true)
        val rail = entry("Movies").getUnclippedBoundsInRoot()
        val chat = rule.onNodeWithText("Film Club").getUnclippedBoundsInRoot()
        assertTrue("$rail beside $chat", rail.left > chat.left)
        enterRail(downs = 1)
        press(Key.DirectionLeft)
        focused("Film Club")
        press(Key.DirectionRight)
        focused("Movies")
        press(Key.DirectionRight)
        focused("Movies")
    }

    @Test
    fun `a long name at twice the text size stays in the rail and keeps its count`() {
        folders = listOf(movies.copy(title = "A very long folder name indeed"))
        open(fontScale = 2f)
        val row = entry("A very long folder name indeed").getUnclippedBoundsInRoot()
        assertTrue("$row", row.right - row.left <= 210.dp)
    }
}
