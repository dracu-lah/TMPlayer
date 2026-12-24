package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.tmplayer.data.FormFactor
import com.tmplayer.data.GlobalSearch
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ResultGroup
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.Tv
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The television's search while chosen chats are streamed one by one (2026-12-06): the remote
 * stays on the field while cards come in (no new card takes the focus), the line counts the chats
 * off, and "Nothing found" never shows while a chat is still being read or was let go as slow.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvSearchStreamingTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    private val words = "night harbour"
    private var state by mutableStateOf(GlobalSearchState())
    private var text by mutableStateOf(words)
    private var chats by mutableStateOf(emptyList<com.tmplayer.data.ChatSummary>())

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    /** A name of its own for each card, so each poster's description is one node. */
    private fun nameOf(n: Long) = "Night.Harbour.${WORDS[((n - 1) % WORDS.size).toInt()]}.mkv"

    private fun card(n: Long) = ResultGroup(
        "video:$n",
        listOf(
            MediaItem(
                chatId = n, messageId = n, fileId = n.toInt(), title = nameOf(n),
                sizeBytes = 900L * 1024 * 1024, durationSec = 5_000, mimeType = "video/mp4",
                thumbnailFileId = 0, miniThumbnail = null, date = n.toInt(), fileName = nameOf(n),
            ),
        ),
    )

    private fun open() {
        FormFactor.override(true)
        Motion.reduced = true
        state = GlobalSearchState(query = GlobalSearch.parse(words), searching = true, chatsRead = 3, chatsTotal = 40)
        rule.setContent {
            TMPlayerTheme {
                Column(Modifier.fillMaxSize().background(Tone.background).padding(top = TV_BAR_HEIGHT, end = Tv.SafeH)) {
                    TvSearchScreen(
                        state = state,
                        text = text,
                        onText = { text = it },
                        onSubmit = {},
                        chats = chats,
                        favourites = emptySet(),
                        recentSearches = emptyList(),
                        suggestions = emptyList(),
                        progress = { null },
                        onOpenChat = {},
                        onOpenGroup = {},
                        onFilters = {},
                        onSort = {},
                        onLoadMore = {},
                        onRetry = {},
                    )
                }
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
        rule.waitForIdle()
    }

    @Test
    fun `cards streaming in never take the remote off the field, and the line counts the chats off`() {
        open()
        rule.onNodeWithText(words).requestFocus()
        rule.onNodeWithText(words).assertIsFocused()
        rule.onNodeWithText("Searching your chats: 3 of 40").assertExists()
        rule.onAllNodesWithText("Nothing found", substring = true).assertCountEquals(0)
        // One chat answers, then two more.
        rule.runOnUiThread { state = state.copy(groups = listOf(card(1)), searching = false, stillSearching = true, chatsRead = 9) }
        rule.waitForIdle()
        rule.onNodeWithText(words).assertIsFocused()
        rule.runOnUiThread { state = state.copy(groups = listOf(card(1), card(2), card(3)), chatsRead = 21) }
        rule.waitForIdle()
        rule.onNodeWithText(words).assertIsFocused()
        rule.onAllNodesWithText("Nothing found", substring = true).assertCountEquals(0)
    }

    @Test
    fun `suggestions arriving never take the remote off the field, and Down walks suggestions, then filters with Clear filters first`() {
        open()
        rule.onNodeWithText(words).requestFocus()
        rule.runOnUiThread {
            state = state.copy(
                searching = false, groups = listOf(card(1), card(2)), chatsRead = 40, endReached = true,
                suggestions = listOf("Night Harbour Returns"),
                filters = com.tmplayer.data.SearchFilters(kind = com.tmplayer.data.SearchKind.Videos),
            )
        }
        rule.waitForIdle()
        rule.onNodeWithText(words).assertIsFocused()
        rule.onAllNodes(androidx.compose.ui.test.isRoot())[0].performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionDown) }
        rule.waitForIdle()
        rule.onNodeWithTag("search-suggestion").assertIsFocused()
        rule.onAllNodes(androidx.compose.ui.test.isRoot())[0].performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionDown) }
        rule.waitForIdle()
        rule.onNodeWithTag("search-clear-filters").assertIsFocused()
        rule.onNodeWithTag("search-kind-Videos").assertExists()
    }

    @Test
    fun `every chat slow is said with Retry, never Nothing found`() {
        open()
        rule.runOnUiThread { state = state.copy(searching = false, chatsRead = 40, slowChats = 40, endReached = true) }
        rule.waitForIdle()
        rule.onNodeWithText("40 chats are slow to answer.").assertExists()
        rule.onNodeWithText("Try again").assertExists()
        rule.onAllNodesWithText("Nothing found", substring = true).assertCountEquals(0)
    }

    /**
     * Mi TV, 2026-12-07: the first cards showed, then the titles, "Searching your chats" and the
     * count came in over them and pushed them under the details strip for seconds, so they looked
     * gone. With the remote on the keyboard the first row of posters stays wholly in the list.
     */
    @Test
    fun `rows coming in over the cards never push the first row of posters out of sight`() {
        open()
        rule.runOnUiThread { state = state.copy(groups = (1L..6L).map(::card), searching = false, chatsRead = 1, chatsTotal = 40, stillSearching = true) }
        rule.waitForIdle()
        val first = GlobalSearch.titleOf(card(1))
        rule.onNode(isResult(first)).assertIsDisplayed()
        assertWhollyInList(first)
        // The chats row, a suggestion and the filters come in over the cards while chats are still read.
        rule.runOnUiThread {
            chats = (1L..6L).map { com.tmplayer.data.ChatSummary(100 + it, "Night Harbour Club $it", miniThumbnail = null, photoFileId = 0, kind = com.tmplayer.data.ChatKind.Channel) }
            state = state.copy(
                suggestions = listOf("Night Harbour Returns"), chatsRead = 9, slowChats = 2,
                filters = com.tmplayer.data.SearchFilters(kind = com.tmplayer.data.SearchKind.Videos),
            )
        }
        rule.waitForIdle()
        rule.onNode(isResult(first)).assertIsDisplayed()
        assertWhollyInList(first)
        // More cards and the end of the search: still there.
        rule.runOnUiThread { state = state.copy(groups = (1L..12L).map(::card), chatsRead = 40, stillSearching = false, endReached = true) }
        rule.waitForIdle()
        rule.onNode(isResult(first)).assertIsDisplayed()
        assertWhollyInList(first)
        rule.onAllNodesWithText("Nothing found", substring = true).assertCountEquals(0)
    }

    /** Cleared: no cards, and the list is back at its top with the field in sight. */
    @Test
    fun `clearing the words takes the list back to its top`() {
        open()
        rule.runOnUiThread {
            chats = (1L..6L).map { com.tmplayer.data.ChatSummary(100 + it, "Night Harbour Club $it", miniThumbnail = null, photoFileId = 0, kind = com.tmplayer.data.ChatKind.Channel) }
            state = state.copy(groups = (1L..6L).map(::card), searching = false, stillSearching = true, chatsRead = 9, slowChats = 2, suggestions = listOf("Night Harbour Returns"))
        }
        rule.waitForIdle()
        assertWhollyInList(GlobalSearch.titleOf(card(1)))
        rule.runOnUiThread { state = GlobalSearchState(); chats = emptyList(); text = "" }
        rule.waitForIdle()
        rule.onNodeWithTag("search-field-row").assertIsDisplayed()
    }

    /** The idle page's rows come from the videos listed so far, and fill in as more are (T3.52). */
    @Test
    fun `the idle rows fill in when videos are listed after the search opened`() {
        com.tmplayer.online.KnownMedia.clear()
        try {
            text = ""
            open()
            rule.runOnUiThread { state = GlobalSearchState() }
            rule.waitForIdle()
            rule.onNodeWithTag("search-browse-recent").assertDoesNotExist()
            rule.runOnUiThread { com.tmplayer.online.KnownMedia.note(listOf(card(1).lead)) }
            rule.waitForIdle()
            rule.onNodeWithTag("search-browse-recent").assertExists()
        } finally {
            com.tmplayer.online.KnownMedia.clear()
        }
    }

    /**
     * The result card named [title]: a poster says the title alone, the top card on a strong
     * title match (T3.49) the title, then its kind.
     */
    private fun isResult(title: String) = SemanticsMatcher("result card $title") { node ->
        node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)
            .orEmpty().any { it == title || it.startsWith("$title, ") }
    }

    private fun assertWhollyInList(description: String) {
        val card = rule.onNode(isResult(description)).fetchSemanticsNode().boundsInRoot
        val list = rule.onNodeWithTag("search-results").fetchSemanticsNode().boundsInRoot
        org.junit.Assert.assertTrue("card $card is wholly inside the list $list", card.top >= list.top - 1f && card.bottom <= list.bottom + 1f)
    }

    private companion object {
        val WORDS = listOf("Alpha", "Bravo", "Charlie", "Delta", "Echo", "Foxtrot", "Golf", "Hotel", "India", "Juliet", "Kilo", "Lima")
    }
}
