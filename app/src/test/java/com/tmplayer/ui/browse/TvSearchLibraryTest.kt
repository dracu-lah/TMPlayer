package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import com.tmplayer.data.Accounts
import com.tmplayer.data.AddedChats
import com.tmplayer.data.AddedChoice
import com.tmplayer.data.AddedMode
import com.tmplayer.data.ChatGate
import com.tmplayer.data.FormFactor
import com.tmplayer.data.GlobalSearch
import com.tmplayer.data.LibraryIndex
import com.tmplayer.data.MediaItem
import com.tmplayer.online.KnownMedia
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.Tv
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The chips and "Pick one for me" on the television's Search page: one focus row, and Back. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvSearchLibraryTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val videos = (1L..25L).map {
        MediaItem(
            chatId = 7, messageId = it, fileId = it.toInt(), title = "clip $it.mp4", sizeBytes = 1, durationSec = 600,
            mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = it.toInt(), fileName = "clip $it.mp4",
        )
    }

    @Before
    fun fill() {
        ChatGate.set(null)
        AddedChats.set(AddedChoice(AddedMode.All))
        LibraryIndex.resetForTest(Accounts.stamp)
        KnownMedia.clear()
        KnownMedia.note(videos)
        LibraryIndex.note(videos)
    }

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
        LibraryIndex.resetForTest(Accounts.stamp)
        KnownMedia.clear()
    }

    private fun open() {
        FormFactor.override(true)
        Motion.reduced = true
        // A television is out of touch mode in every window, the pick card's dialog too.
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val browse = LibraryBrowse(open = { _, message -> videos.firstOrNull { it.messageId == message } })
        rule.setContent {
            TMPlayerTheme {
                Column(Modifier.fillMaxSize().background(Tone.background).padding(top = TV_BAR_HEIGHT, end = Tv.SafeH)) {
                    TvSearchScreen(
                        state = GlobalSearchState(query = GlobalSearch.parse("")),
                        text = "",
                        onText = {},
                        onSubmit = {},
                        chats = emptyList(),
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
                        libraryBrowse = browse,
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
        await("library-chip-unwatched")
    }

    private fun await(tag: String) = rule.waitUntil(5_000) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    private fun narrowed() = rule.onAllNodesWithText("25 videos in your chats").fetchSemanticsNodes().isNotEmpty()

    private fun press(key: Key) {
        rule.onAllNodes(isRoot())[0].performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    private fun back() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    @Test
    fun `Down goes to the videos, Up comes back to the same chip, Back takes the chips off`() {
        open()
        rule.onNodeWithTag("library-chip-unwatched").requestFocus()
        press(Key.DirectionCenter)
        rule.waitUntil(5_000) { narrowed() }
        rule.onNodeWithTag("library-chip-unwatched").assertIsFocused()
        press(Key.DirectionDown)
        press(Key.DirectionUp)
        rule.onNodeWithTag("library-chip-unwatched").assertIsFocused()
        back()
        rule.waitUntil(5_000) { !narrowed() }
    }

    @Test
    fun `Pick one stands on the chips' row and its card opens on Play`() {
        open()
        rule.onNodeWithTag("library-pick").requestFocus()
        press(Key.DirectionCenter)
        await("pick-play")
        rule.onNodeWithTag("pick-play").assertIsFocused()
    }
}
