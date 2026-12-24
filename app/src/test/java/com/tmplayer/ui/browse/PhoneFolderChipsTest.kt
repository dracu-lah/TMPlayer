package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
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
 * The phone's Chats page with Telegram folders (FD-F): the five filters fold into one round chip,
 * which works inside a folder, and from nine folders a button lists them all with search.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-night-420dpi")
class PhoneFolderChipsTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val chats = listOf(
        ChatSummary(id = -1, title = "Sample kitchen", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel, folderIds = listOf(1)),
        ChatSummary(id = -2, title = "Sample garden", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Group),
    )

    private fun settings() = SettingsStore(rule.activity)

    @After
    fun tearDown() {
        runBlocking { settings().setChatFilter(ChatFilter.All.name) }
        Motion.reduced = false
    }

    private fun open(count: Int, stored: String = ChatFilter.All.name) {
        runBlocking { settings().setChatFilter(stored) }
        FormFactor.override(false)
        Motion.reduced = true
        rule.setContent {
            TMPlayerTheme {
                BrowseScreen(
                    state = UiState.Content(BrowseData(chats)),
                    favorites = emptySet(),
                    continueWatching = emptyList(),
                    onRetry = {},
                    folders = (1..count).map { ChatFolderSummary(it, "Shelf $it", "Custom") },
                    onOpenChat = {},
                    onResumeMedia = {},
                    onOpenSettings = {},
                    picked = BrowseSection.of(BrowseTab.Chats),
                )
            }
        }
        settle()
    }

    private fun settle() {
        repeat(4) { Thread.sleep(30); rule.waitForIdle() }
    }

    private fun stored(): String = runBlocking { settings().chatFilter.first() }.orEmpty()

    @Test
    fun `the filters are one chip that narrows the chosen folder`() {
        open(2, stored = "folder:1")
        rule.onNodeWithText(L.browseFilterUnread).assertDoesNotExist()
        rule.onNodeWithText(L.foldersVideosIn("Shelf 1")).assertExists()
        rule.onNodeWithContentDescription(L.searchFilters).performClick()
        settle()
        rule.onNodeWithText(L.browseFilterUnread).performClick()
        settle()
        assertEquals("folder:1+Unread", stored())
    }

    @Test
    fun `eight folders have no list button`() {
        open(8)
        rule.onNodeWithContentDescription(L.homeRowFolders).assertDoesNotExist()
    }

    @Test
    fun `from nine folders a button lists them with search, and a pick chooses it`() {
        open(9)
        rule.onNodeWithContentDescription(L.homeRowFolders).performClick()
        settle()
        rule.onNode(hasSetTextAction() and hasText(L.commonSearch)).performTextInput("Shelf 9")
        settle()
        rule.onAllNodes(hasText("Shelf 9"))[rule.onAllNodes(hasText("Shelf 9")).fetchSemanticsNodes().lastIndex].performClick()
        settle()
        assertEquals("folder:9", stored())
    }
}
