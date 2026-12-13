package com.tmplayer.ui.browse

import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import com.tmplayer.data.ChatFolderSummary
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Guard tests for Telegram folder chips on the Chats page ([chatPageChips], T2.6 / I2): folders
 * arriving before or after the first frame, 50 folders, names matching built-in filters, and a
 * folder removed while selected.
 */
class FolderChipsTest {

    @get:Rule
    val compose = createComposeRule()

    private val sampleFolders = listOf(
        ChatFolderSummary(2, "Job hunt", "Work"),
        ChatFolderSummary(3, "KTC", "Custom"),
        ChatFolderSummary(4, "Study", "Book"),
        ChatFolderSummary(5, "Mobile", "Bots"),
        ChatFolderSummary(6, "Movies", "Favorite"),
    )

    @Composable
    private fun ChipStrip(
        foldersFlow: MutableStateFlow<List<ChatFolderSummary>>,
        choiceFlow: MutableStateFlow<ChatPageChoice>,
    ) {
        val folders by foldersFlow.collectAsState()
        val choice by choiceFlow.collectAsState()
        val activeFolder = choice.folderIn(folders)
        val chips = chatPageChips(folders)
        val listState = rememberLazyListState()
        MaterialTheme {
            LazyRow(state = listState, modifier = Modifier.testTag("folder-chips-row")) {
                items(chips, key = { it.key }) { chip ->
                    FilterChip(
                        selected = chip.isSelected(onChats = true, filter = choice.filter, folder = activeFolder),
                        onClick = { choiceFlow.value = chip.choice },
                        label = { Text(chip.label) },
                        modifier = Modifier.testTag("chip-${chip.key}"),
                    )
                }
            }
        }
    }

    private fun isChipSelected(key: String): Boolean =
        compose.onNodeWithTag("chip-$key").fetchSemanticsNode().config[SemanticsProperties.Selected]

    @Test
    fun `folders arriving before the first frame appear in Telegram order after All chats`() {
        val folders = MutableStateFlow(sampleFolders)
        val choice = MutableStateFlow(ChatPageChoice())
        compose.setContent { ChipStrip(folders, choice) }
        compose.waitForIdle()

        assertEquals(
            listOf(
                "All",
                "folder:2",
                "folder:3",
                "folder:4",
                "folder:5",
                "folder:6",
                "Unread",
                "Channels",
                "Groups",
                "People",
                "Archived",
            ),
            chatPageChips(folders.value).map { it.key },
        )
        compose.onNodeWithText("All chats").assertIsDisplayed()
        compose.onNodeWithText("Job hunt").assertIsDisplayed()
        compose.onNodeWithText("KTC").assertIsDisplayed()
        assertTrue(isChipSelected("All"))
        assertFalse(isChipSelected("folder:2"))
    }

    @Test
    fun `folders arriving after the first frame insert between All chats and Unread without losing selection`() {
        val folders = MutableStateFlow<List<ChatFolderSummary>>(emptyList())
        val choice = MutableStateFlow(ChatPageChoice(ChatFilter.Unread))
        compose.setContent { ChipStrip(folders, choice) }
        compose.waitForIdle()

        // Frame 1 before TDLib emits folders: built-in filters only, Unread selected.
        assertEquals(0, compose.onAllNodes(hasTestTag("chip-folder:2")).fetchSemanticsNodes().size)
        assertTrue(isChipSelected("Unread"))

        // Folders arrive after the first frame.
        folders.value = sampleFolders
        compose.waitForIdle()

        compose.onNodeWithTag("chip-folder:2").assertIsDisplayed()
        compose.onNodeWithText("Job hunt").assertIsDisplayed()
        assertTrue("Unread stays selected after folders arrive", isChipSelected("Unread"))
        assertFalse(isChipSelected("All"))
    }

    @Test
    fun `50 folders keep distinct keys, scroll to the end, and select cleanly`() {
        val fifty = (1..50).map { id -> ChatFolderSummary(id, "Folder $id", "Custom") }
        val chips = chatPageChips(fifty)
        assertEquals(1 + 50 + (ChatFilter.entries.size - 1), chips.size)
        assertEquals(chips.size, chips.map { it.key }.distinct().size)

        val folders = MutableStateFlow(fifty)
        val choice = MutableStateFlow(ChatPageChoice())
        compose.setContent { ChipStrip(folders, choice) }
        compose.waitForIdle()

        compose.onNodeWithTag("folder-chips-row").performScrollToKey("folder:50")
        compose.waitForIdle()
        compose.onNodeWithTag("chip-folder:50").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertEquals(ChatPageChoice(folder = 50), choice.value)
        assertTrue(isChipSelected("folder:50"))

        compose.onNodeWithTag("folder-chips-row").performScrollToKey("Archived")
        compose.waitForIdle()
        compose.onNodeWithTag("chip-Archived").assertIsDisplayed()
        assertFalse(isChipSelected("Archived"))
    }

    @Test
    fun `folders named or iconed like built-in filters do not duplicate them, and All keeps a distinct key`() {
        val mixed = listOf(
            ChatFolderSummary(10, "  channels ", "Custom"),
            ChatFolderSummary(11, "Groups", "Custom"),
            ChatFolderSummary(12, "PEOPLE", "Custom"),
            ChatFolderSummary(13, "Unread", "Custom"),
            ChatFolderSummary(14, "Archived", "Custom"),
            ChatFolderSummary(15, "My Picks", "Private"),
            ChatFolderSummary(16, "News", "Channels"),
            ChatFolderSummary(17, "Cinema", "Custom"),
            ChatFolderSummary(18, "All", "Custom"),
        )
        val chips = chatPageChips(mixed)
        assertEquals(
            listOf("All", "folder:17", "folder:18", "Unread", "Channels", "Groups", "People", "Archived"),
            chips.map { it.key },
        )
        assertEquals(chips.size, chips.map { it.key }.distinct().size)
    }

    @Test
    fun `removing the active folder while shown drops its chip and falls back to All chats`() {
        val folders = MutableStateFlow(sampleFolders)
        val choice = MutableStateFlow(ChatPageChoice(folder = 3))
        compose.setContent { ChipStrip(folders, choice) }
        compose.waitForIdle()

        compose.onNodeWithTag("chip-folder:3").assertIsDisplayed()
        assertTrue(isChipSelected("folder:3"))
        assertFalse(isChipSelected("All"))

        // Telegram deletes folder 3 while it is shown.
        folders.value = sampleFolders.filterNot { it.id == 3 }
        compose.waitForIdle()

        assertEquals(0, compose.onAllNodes(hasTestTag("chip-folder:3")).fetchSemanticsNodes().size)
        assertEquals(null, choice.value.folderIn(folders.value))
        assertTrue("All chats takes selection when the chosen folder is removed", isChipSelected("All"))
    }
}
