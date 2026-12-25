package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Picking a recent search, a suggestion or "Search my other chats" takes the pill away. The remote
 * must not fall to the top bar with it: it waits on the search field, goes to the first result, and
 * stays there while later answers move that card (TV, build 20).
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvSearchPillFocusTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    private val words = "night harbour"
    private var state by mutableStateOf(GlobalSearchState())
    private var text by mutableStateOf("")

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun card(n: Long): ResultGroup {
        val name = "Night.Harbour.Part.$n.2021.1080p.mkv"
        return ResultGroup(
            "video:$n",
            listOf(
                MediaItem(
                    chatId = 7, messageId = n, fileId = n.toInt(), title = name, sizeBytes = 900_000_000, durationSec = 5_400,
                    mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = (1000 - n).toInt(), fileName = name,
                ),
            ),
        )
    }

    private fun answer(vararg cards: ResultGroup, stillSearching: Boolean = false) {
        rule.runOnUiThread {
            state = GlobalSearchState(query = GlobalSearch.parse(words), groups = cards.toList(), stillSearching = stillSearching)
        }
        rule.waitForIdle()
    }

    private fun open(recent: List<String> = emptyList()) {
        FormFactor.override(true)
        Motion.reduced = true
        rule.setContent {
            TMPlayerTheme {
                Column(Modifier.fillMaxSize().background(Tone.background).padding(end = Tv.SafeH)) {
                    // The top bar's tab: where the window puts a remote that was left on nothing.
                    Box(Modifier.size(20.dp).testTag("tab").focusable())
                    TvSearchScreen(
                        state = state,
                        text = text,
                        onText = { text = it },
                        onSubmit = { state = GlobalSearchState(query = GlobalSearch.parse(it), searching = true) },
                        chats = emptyList(),
                        favourites = emptySet(),
                        recentSearches = recent,
                        suggestions = emptyList(),
                        progress = { null },
                        onOpenChat = {},
                        onOpenGroup = {},
                        onFilters = {},
                        onSort = {},
                        onLoadMore = {},
                        onRetry = {},
                        onSearchOthers = { state = state.copy(everyChat = true, searching = true) },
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

    private fun press(node: androidx.compose.ui.test.SemanticsNodeInteraction) {
        node.requestFocus()
        rule.waitForIdle()
        node.performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
    }

    private fun field() = rule.onNode(hasText(words) and hasClickAction() and !hasSetTextAction())

    private fun poster(n: Long) = rule.onNodeWithContentDescription(GlobalSearch.titleOf(card(n)))

    private fun top(n: Long) = rule.onNode(
        hasContentDescription(GlobalSearch.titleOf(card(n)), substring = true) and
            hasAnyAncestor(hasTestTag("search-top-result")) and hasClickAction(),
    )

    @Test
    fun `a recent search picked waits on the field, then goes to the first result and follows it`() {
        open(recent = listOf(words))
        press(rule.onNodeWithText(words))
        field().assertIsFocused()
        answer(card(1), stillSearching = true)
        poster(1).assertIsFocused()
        // A second card draws the first one as the top card.
        answer(card(1), card(2))
        top(1).assertIsFocused()
    }

    /** Round 22: rows that come in over the first result pushed it under the details strip. */
    @Test
    fun `the first result stays whole above the details strip as rows come in over it`() {
        open(recent = listOf(words))
        press(rule.onNodeWithText(words))
        answer(card(1), card(2))
        top(1).assertIsFocused()
        rule.runOnUiThread { state = state.copy(suggestions = listOf("night harbour two"), titleLookup = TitleLookup.Unavailable) }
        rule.waitForIdle()
        val card = rule.onNodeWithTag("search-top-result").getUnclippedBoundsInRoot()
        val strip = rule.onNodeWithTag(SEARCH_STRIP_TAG).getUnclippedBoundsInRoot()
        assertTrue("card ends at ${card.bottom}, strip begins at ${strip.top}", card.bottom <= strip.top)
    }

    @Test
    fun `a suggestion picked goes to its first result`() {
        text = "night"
        state = GlobalSearchState(query = GlobalSearch.parse("night"), suggestions = listOf(words))
        open()
        press(rule.onNodeWithTag("search-suggestion"))
        field().assertIsFocused()
        answer(card(1))
        poster(1).assertIsFocused()
    }

    @Test
    fun `search my other chats keeps the remote on the page, and on the field when nothing is found`() {
        text = words
        state = GlobalSearchState(query = GlobalSearch.parse(words), addedOnly = true)
        open()
        press(rule.onNodeWithTag("search-other-chats"))
        field().assertIsFocused()
        answer()
        field().assertIsFocused()
        rule.onNodeWithTag("tab").assertIsNotFocused()
    }

    @Test
    fun `a viewer who has moved on is not taken to the results`() {
        open(recent = listOf(words))
        press(rule.onNodeWithText(words))
        field().performKeyInput { pressKey(Key.DirectionLeft) }
        rule.waitForIdle()
        answer(card(1))
        poster(1).assertIsNotFocused()
    }
}
