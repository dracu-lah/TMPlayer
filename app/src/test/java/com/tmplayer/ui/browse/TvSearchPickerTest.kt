package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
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
import com.tmplayer.online.Genre
import com.tmplayer.data.GlobalSearch
import com.tmplayer.data.LibraryIndex
import com.tmplayer.data.MediaItem
import com.tmplayer.data.PlayPolicy
import com.tmplayer.online.KnownMedia
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.Tv
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * The pickers of the Length, Language, Year and Genre chips on the television's Search page, inside
 * the column BrowseScreen puts the page in: seen, holding the remote, and giving it back to the chip.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvSearchPickerTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    /** Thirty videos of thirty years, more than a screen of lines, in one language and one genre. */
    private val videos = (1L..30L).map {
        val name = "clip $it (${1980 + it}) Hindi.mp4"
        MediaItem(
            chatId = 7, messageId = it, fileId = it.toInt(), title = name, sizeBytes = 1, durationSec = 600,
            mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = it.toInt(), fileName = name,
        )
    }

    @Before
    fun fill() {
        PlayPolicy.storeBuild = false
        ChatGate.set(null)
        AddedChats.set(AddedChoice(AddedMode.All))
        LibraryIndex.resetForTest(Accounts.stamp)
        LibraryIndex.genresOn = true
        KnownMedia.clear()
        KnownMedia.note(videos)
        LibraryIndex.note(videos)
        LibraryIndex.setGenres(videos.associate { "7:${it.messageId}" to (1L shl Genre.Comedy.bit) }, (System.currentTimeMillis() / 1000).toInt())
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
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val browse = LibraryBrowse(open = { _, message -> videos.firstOrNull { it.messageId == message } })
        rule.setContent {
            TMPlayerTheme {
                Column(Modifier.fillMaxSize().background(Tone.background).padding(top = TV_BAR_HEIGHT, end = Tv.SafeH).clipToBounds()) {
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
    }

    private fun press(key: Key) {
        // The page's window remembers its chip while a picker's window is up: the keys are the picker's.
        val open = rule.onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty()
        rule.onNode(if (open) isFocused() and hasAnyAncestor(isDialog()) else isFocused()).performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    private fun line(label: String): SemanticsNodeInteraction =
        rule.onNode(hasText(label) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected) and hasAnyAncestor(isDialog()))

    private fun chip(tag: String) = rule.onNodeWithTag("library-chip-$tag")

    private fun openPicker(tag: String) {
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("library-chip-$tag").fetchSemanticsNodes().isNotEmpty() }
        chip(tag).requestFocus()
        press(Key.DirectionCenter)
    }

    private fun back() {
        rule.runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    private fun assertSeenAndFocused(label: String) {
        line(label).assertIsDisplayed()
        line(label).assertIsFocused()
        val at = line(label).fetchSemanticsNode().boundsInRoot
        val screen = rule.activity.resources.displayMetrics
        assertTrue("$label stands at $at", at.width > 0 && at.height > 0 && at.top >= 0 && at.bottom <= screen.heightPixels)
    }

    private fun assertRemoteStaysInside() {
        for (key in listOf(Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown)) {
            repeat(40) { press(key) }
            rule.onNode(isFocused() and hasAnyAncestor(isDialog())).assertIsDisplayed()
        }
    }

    /** Opens, checks the line in force, shuts the remote in, backs out; then opens again and picks [pick]. */
    private fun walk(tag: String, pick: String, downs: Int) {
        open()
        openPicker(tag)
        assertSeenAndFocused("Any")
        press(Key.DirectionUp)
        assertSeenAndFocused("Any")
        assertRemoteStaysInside()
        back()
        rule.onNode(isDialog()).assertDoesNotExist()
        chip(tag).assertIsFocused()

        press(Key.DirectionCenter)
        repeat(downs) { press(Key.DirectionDown) }
        assertSeenAndFocused(pick)
        press(Key.DirectionCenter)
        rule.onNode(isDialog()).assertDoesNotExist()
        chip(tag).assertIsFocused()

        // Opened again, the remote starts on what was picked.
        press(Key.DirectionCenter)
        assertSeenAndFocused(pick)
    }

    @Test
    fun `Length opens in sight, holds the remote and gives it back`() = walk("length", "An hour or more", 2)

    @Test
    fun `Language opens in sight, holds the remote and gives it back`() = walk("language", "Hindi", 1)

    @Test
    fun `Year scrolls to its last line with the remote`() = walk("year", "1981", 30)

    @Test
    fun `Genre opens in sight, holds the remote and gives it back`() = walk("genre", "Comedy", 1)
}
