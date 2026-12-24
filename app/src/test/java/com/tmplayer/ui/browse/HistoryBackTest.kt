package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import com.tmplayer.data.ResumeRecord
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.components.UiState
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A phone's Back on History, Favourites, Saved or Chats goes to a page, never out of the app. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h873dp-xxhdpi")
class HistoryBackTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val home = BrowseSection.of(BrowseTab.Home)
    private val chats = BrowseSection.of(BrowseTab.Chats)
    private val history = BrowseSection.of(BrowseTab.History)
    private val favourites = BrowseSection.of(BrowseTab.Favorites)

    private var tab by mutableStateOf(home)

    @Before
    fun phone() = FormFactor.override(false)

    @After
    fun reset() = FormFactor.override(false)

    private val record = ResumeRecord(
        chatId = -1L, messageId = 900, fileId = 900, title = "Harbour Notes", chatTitle = "Clips",
        sizeBytes = 900_000_000, durationSec = 6_000, positionMs = 600_000, durationMs = 6_000_000, updatedAt = 3,
    )

    private fun show(start: BrowseSection) {
        tab = start
        rule.setContent {
            TMPlayerTheme {
                BrowseScreen(
                    state = UiState.Content(BrowseData(emptyList())),
                    favorites = emptySet(),
                    continueWatching = listOf(record),
                    onRetry = {}, onOpenChat = {}, onResumeMedia = {}, onOpenSettings = {},
                    picked = tab,
                    onPickTab = { tab = it },
                )
            }
        }
        rule.waitForIdle()
    }

    private fun go(section: BrowseSection) {
        tab = section
        rule.waitForIdle()
    }

    private fun back() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        assertFalse("Back closed the app", rule.activity.isFinishing)
    }

    @Test
    fun `back on History goes Home`() {
        show(home)
        go(history)
        back()
        assertEquals(home, tab)
    }

    @Test
    fun `back on History opened from Chats goes to Chats, then Home`() {
        show(chats)
        go(history)
        back()
        assertEquals(chats, tab)
        back()
        assertEquals(home, tab)
    }

    @Test
    fun `a cold start on History goes Home`() {
        show(history)
        back()
        assertEquals(home, tab)
    }

    @Test
    fun `two sections never send Back to each other`() {
        show(home)
        go(history)
        go(favourites)
        back()
        assertEquals(home, tab)
    }

    @Test
    fun `the first Back in select mode only leaves it`() {
        show(home)
        go(history)
        val select = com.tmplayer.i18n.L.messages.browseSelect
        val named = rule.onAllNodesWithContentDescription(select)
        (if (named.fetchSemanticsNodes().isNotEmpty()) named else rule.onAllNodesWithText(select)).onFirst().performClick()
        rule.waitForIdle()
        back()
        assertEquals(history, tab)
        back()
        assertTrue(tab == home)
    }
}
