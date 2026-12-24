package com.tmplayer.ui.browse

import android.content.ComponentCallbacks2
import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.unit.dp
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeRow
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ShelfEntry
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.UiState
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

/** A television's Home stays composed behind the other tabs, out of reach, and is given up when asked. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvKeptHomeTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
        HomeFolderReturn.opened = null
        HomeFolderReturn.landing = null
    }

    private var shown by mutableStateOf(true)
    private var dropKey by mutableStateOf(1)
    private var room = true
    private var built = 0
    private var gone = 0
    private val spot = FocusRequester()
    private var focused = false

    private fun pane() {
        rule.setContent {
            KeptPane(shown = shown, dropKey = dropKey, mayKeep = { room }) {
                DisposableEffect(Unit) {
                    built++
                    onDispose { gone++ }
                }
                Box(Modifier.testTag("kept").size(40.dp).focusRequester(spot).onFocusChanged { focused = it.isFocused }.focusable())
            }
        }
        rule.waitForIdle()
    }

    private fun show(value: Boolean) {
        shown = value
        rule.waitForIdle()
    }

    private fun inTree() = rule.onAllNodesWithTag("kept").fetchSemanticsNodes().size

    @Test
    fun `a page left behind is kept, unheard and out of the remote's reach`() {
        pane()
        rule.runOnUiThread { spot.requestFocus() }
        rule.waitForIdle()
        assertTrue(focused)
        show(false)
        assertEquals("heard behind the other page", 0, inTree())
        assertFalse("the remote stayed behind", focused)
        rule.runOnUiThread { runCatching { spot.requestFocus() } }
        rule.waitForIdle()
        assertFalse("the remote reached a page that is not drawn", focused)
        show(true)
        assertEquals(1, built)
        assertEquals(0, gone)
        assertEquals(1, inTree())
    }

    @Test
    fun `it is given up when memory is short, when the account or lock changes and when there is no room`() {
        pane()
        show(false)
        rule.activity.application.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        rule.waitForIdle()
        assertEquals(1, gone)
        show(true)
        show(false)
        dropKey = 2
        rule.waitForIdle()
        assertEquals(2, gone)
        show(true)
        room = false
        show(false)
        assertEquals(3, gone)
        assertEquals(3, built)
    }

    private fun shelf(n: Int) = ShelfEntry.File(
        MediaItem(
            chatId = -5L, messageId = n.toLong(), fileId = n, title = "Clip $n", sizeBytes = 1_000_000_000, durationSec = 5_000,
            mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1_000, fileName = "Clip $n.mp4",
        ),
    )

    private var tab by mutableStateOf(BrowseSection.of(BrowseTab.Home))

    private fun browse() {
        FormFactor.override(true)
        Motion.reduced = true
        val rows = listOf(
            HomeRow.Folders(listOf(ChatFolderSummary(1, "Harbour"), ChatFolderSummary(2, "Orchard"))),
            HomeRow.Chat(-1L, "Row 1", (1..4).map { shelf(it) }, loaded = true),
        )
        rule.setContent {
            TMPlayerTheme {
                BrowseScreen(
                    state = UiState.Content(BrowseData(emptyList())),
                    favorites = emptySet(),
                    continueWatching = emptyList(),
                    onRetry = {}, onOpenChat = {}, onResumeMedia = {}, onOpenSettings = {},
                    tvNav = TouchNav(
                        account = null, favoriteCount = 0, downloadCount = 0, updateVersion = null,
                        onHome = {}, onChats = {}, onSearch = {}, onSettings = {},
                        onFavourites = {}, onDownloads = {}, onHistory = {}, onUpdate = {},
                    ),
                    picked = tab,
                    onPickTab = { tab = it },
                    homeRows = rows,
                    homeWatch = SeriesWatch(point = { null }, finished = { false }),
                )
            }
        }
        rule.waitForIdle()
    }

    private fun go(to: BrowseTab) {
        tab = BrowseSection.of(to)
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
    }

    private fun ids(text: String) = rule.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().map { it.id }

    @Test
    fun `Home is the same page on the way back from another tab`() {
        browse()
        val row = ids("Row 1")
        assertTrue("Home is up: ${rule.onRoot(true).printToString()}", row.isNotEmpty())
        go(BrowseTab.History)
        assertTrue("Home heard from History", ids("Row 1").isEmpty())
        go(BrowseTab.Home)
        assertEquals("Home was built again", row, ids("Row 1"))
    }

    @Test
    fun `Back from a folder opened from a kept Home lands on its tile`() {
        browse()
        HomeFolderReturn.opened = 2
        go(BrowseTab.Chats)
        rule.runOnUiThread { HomeFolderReturn.back() }
        go(BrowseTab.Home)
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        val focusedNodes = rule.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes()
        val said = focusedNodes.flatMap { node ->
            node.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() }.map { it.text } +
                node.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription) { emptyList() }
        }
        assertTrue("focus is on $said", said.any { "Orchard" in it })
    }
}
