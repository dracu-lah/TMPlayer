package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The "Jump back in" strip on Chats (T2.11): hidden when its chats equal the first rows of the
 * list below (recency sort on phone and TV), shown when recent chats differ from the list order
 * (sort by name over a list longer than 8 chats), and free of archived chats.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xxhdpi")
class JumpBackInTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        Motion.reduced = false
        FormFactor.override(false)
    }

    private fun sampleChats(): List<ChatSummary> = listOf(
        ChatSummary(1, "Saved Messages", null, 0, ChatKind.Saved),
        ChatSummary(2, "TMPlayer Chat", null, 0, ChatKind.Group),
        ChatSummary(3, "Zebra Vault", null, 0, ChatKind.Channel),
        ChatSummary(4, "Weekend Club", null, 0, ChatKind.Group),
        ChatSummary(5, "Studio Nine", null, 0, ChatKind.Channel),
        ChatSummary(6, "River Notes", null, 0, ChatKind.Direct),
        ChatSummary(7, "Old Vault", null, 0, ChatKind.Channel, isArchived = true),
        ChatSummary(8, "Morning Post", null, 0, ChatKind.Channel),
        ChatSummary(9, "Harbour Fans", null, 0, ChatKind.Group),
        ChatSummary(10, "Delta Archive", null, 0, ChatKind.Channel),
        ChatSummary(11, "Cinema Hall", null, 0, ChatKind.Channel),
        ChatSummary(12, "Bravo Room", null, 0, ChatKind.Group),
        ChatSummary(13, "Alpha Desk", null, 0, ChatKind.Direct),
    )

    private val chatsTab = BrowseSection.of(BrowseTab.Chats)

    private fun recentOf(all: List<ChatSummary>, filter: ChatFilter = ChatFilter.All): List<ChatSummary> =
        if (filter == ChatFilter.All) all.filterNot { it.isArchived }.take(8) else emptyList()

    private fun countWithText(text: String): Int =
        rule.onAllNodes(hasText(text)).fetchSemanticsNodes().size

    @Test
    fun `jumpBackInShown hides the strip when its chats match the list prefix or the list is short`() {
        val all = sampleChats()
        val byRecent = filterChats(all, chatsTab, emptySet(), "", ChatFilter.All, ChatSort.Recent)
        val byName = filterChats(all, chatsTab, emptySet(), "", ChatFilter.All, ChatSort.Name)
        val recent = recentOf(all)

        assertFalse("recency order already starts with the recent chats", jumpBackInShown(byRecent, recent))
        assertTrue("name order differs from recency order", jumpBackInShown(byName, recent))
        assertFalse("archived chats excluded from recentChats", recent.any { it.isArchived })

        // Even sorted by name, 8 or fewer chats need no strip above them.
        val shortAll = all.filterNot { it.isArchived }.take(8)
        val shortByName = filterChats(shortAll, chatsTab, emptySet(), "", ChatFilter.All, ChatSort.Name)
        assertFalse(jumpBackInShown(shortByName, shortAll))

        // On the Archived filter, recentChats is empty so the strip is hidden.
        val archived = (1L..12L).map { id -> ChatSummary(id, "Archived $id", null, 0, ChatKind.Channel, isArchived = true) }
        assertFalse(jumpBackInShown(archived, recentOf(archived, ChatFilter.Archived)))
    }

    @Test
    fun `phone Chats in recency order hides Jump back in and lists Saved Messages and TMPlayer Chat once`() {
        Motion.reduced = true
        FormFactor.override(false)
        val all = sampleChats()
        val visible = filterChats(all, chatsTab, emptySet(), "", ChatFilter.All, ChatSort.Recent)
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize()) {
                    ChatSection(
                        chats = visible,
                        favorites = emptySet(),
                        recentChats = recentOf(all),
                        insets = TouchInsets,
                        autoFocus = false,
                        onOpenChat = {},
                        onHold = {},
                        launchChatId = 0,
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(L.browseJumpBackIn).assertDoesNotExist()
        rule.onNodeWithText(L.browseMoreChats).assertDoesNotExist()
        assertEquals(1, countWithText("Saved Messages"))
        assertEquals(1, countWithText("TMPlayer Chat"))
    }

    @Test
    fun `phone Chats sorted by name shows Jump back in above More chats without archived chats`() {
        Motion.reduced = true
        FormFactor.override(false)
        val all = sampleChats()
        val visible = filterChats(all, chatsTab, emptySet(), "", ChatFilter.All, ChatSort.Name)
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize()) {
                    ChatSection(
                        chats = visible,
                        favorites = emptySet(),
                        recentChats = recentOf(all),
                        insets = TouchInsets,
                        autoFocus = false,
                        sort = ChatSort.Name,
                        onOpenChat = {},
                        onHold = {},
                        launchChatId = 0,
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(L.browseJumpBackIn).assertIsDisplayed()
        val moreTop = rule.onNodeWithText(L.browseMoreChats).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        val savedInStripTop = rule.onAllNodes(hasText("Saved Messages")).fetchSemanticsNodes().minOf { it.boundsInRoot.top }
        assertTrue("Saved Messages appears in Jump back in above More chats", savedInStripTop < moreTop)
        val alphaTop = rule.onNodeWithText("Alpha Desk").assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        assertTrue("Alpha Desk leads More chats below its heading", alphaTop > moreTop)
        rule.onNodeWithText("Old Vault").assertDoesNotExist()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `TV Chats hides Jump back in when sorted by recency and shows it when sorted by name`() {
        Motion.reduced = true
        FormFactor.override(true)
        val all = sampleChats()
        var sort = androidx.compose.runtime.mutableStateOf(ChatSort.Recent)
        rule.setContent {
            TMPlayerTheme {
                val currentSort = sort.value
                val visible = filterChats(all, chatsTab, emptySet(), "", ChatFilter.All, currentSort)
                Box(Modifier.fillMaxSize()) {
                    ChatSection(
                        chats = visible,
                        favorites = emptySet(),
                        recentChats = recentOf(all),
                        insets = TouchInsets,
                        autoFocus = true,
                        sort = currentSort,
                        onOpenChat = {},
                        onHold = {},
                        launchChatId = 0,
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(L.browseJumpBackIn).assertDoesNotExist()
        assertEquals(1, countWithText("Saved Messages"))
        assertEquals(1, countWithText("TMPlayer Chat"))

        sort.value = ChatSort.Name
        rule.waitForIdle()
        rule.onNodeWithText(L.browseJumpBackIn).assertIsDisplayed()
    }
}
