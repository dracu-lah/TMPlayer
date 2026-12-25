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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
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
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The television's search box with words in it: the remote reaches the clear control with Right
 * from the field, OK empties the field, and the remote lands back on the field.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvSearchClearFocusTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    private var words = "night harbour"
    private var filtersReset = 0

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun open(groups: List<ResultGroup> = emptyList()) {
        FormFactor.override(true)
        Motion.reduced = true
        rule.setContent {
            TMPlayerTheme {
                var text by remember { mutableStateOf(words) }
                Column(Modifier.fillMaxSize().background(Tone.background).padding(top = TV_BAR_HEIGHT, end = Tv.SafeH)) {
                    TvSearchScreen(
                        state = GlobalSearchState(
                            query = GlobalSearch.parse(text),
                            groups = if (text.isBlank()) emptyList() else groups,
                            endReached = true,
                        ),
                        text = text,
                        onText = { text = it; words = it },
                        onSubmit = {},
                        chats = emptyList(),
                        favourites = emptySet(),
                        recentSearches = emptyList(),
                        suggestions = emptyList(),
                        progress = { null },
                        onOpenChat = {},
                        onOpenGroup = {},
                        onFilters = { filtersReset++ },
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

    private fun press(key: Key) {
        rule.onAllNodes(isRoot())[0].performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    @Test
    fun `Right from the field reaches the clear control, OK empties the field and the remote returns to it`() {
        open()
        rule.onNodeWithText("night harbour").requestFocus()
        rule.onNodeWithText("night harbour").assertIsFocused()
        press(Key.DirectionRight)
        rule.onNodeWithContentDescription("Clear search").assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals("", words)
        assertEquals("the filters are this TV's and stay (SRCH)", 0, filtersReset)
        // The control left with the words; the remote is back on the (empty) field.
        rule.onAllNodesWithContentDescription("Clear search").assertCountEquals(0)
    }

    @Test
    fun `Back from a card further down empties the field and lands on the keys, the list at its top`() {
        val groups = (1L..12L).map { id ->
            val name = "Night harbour $id.mkv"
            ResultGroup(
                "g$id",
                listOf(
                    MediaItem(
                        chatId = 7, messageId = id, fileId = id.toInt(), title = name, sizeBytes = 900_000_000,
                        durationSec = 5_400, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
                        date = (1000 - id).toInt(), fileName = name,
                    ),
                ),
            )
        }
        open(groups)
        rule.onNodeWithText("night harbour").requestFocus()
        // Down past the field's row and any pills, to the third row of cards.
        var presses = 0
        while (presses++ < 8 && rule.onAllNodesWithText("night harbour").fetchSemanticsNodes().isNotEmpty()) {
            press(Key.DirectionDown)
        }
        press(Key.DirectionDown)
        rule.onAllNodesWithText("night harbour").assertCountEquals(0)
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        assertEquals("", words)
        rule.onNodeWithText("A").assertIsFocused()
        rule.onNodeWithTag("search-field-row").assertIsDisplayed()
    }
}
