package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import com.tmplayer.data.FormFactor
import com.tmplayer.data.WatchedStore
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.UiState
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** "Your lists" from the account sheet on Home: Back closes it onto Home, not onto History. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h873dp-xxhdpi")
class ListsFromHomeBackTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private var tab by mutableStateOf(BrowseSection.of(BrowseTab.Home))

    @After
    fun tearDown() {
        ListsPageRequest.taken()
        FormFactor.override(false)
    }

    private fun lists() = rule.onAllNodesWithTag(LIST_PAGE_TAG).fetchSemanticsNodes().size

    @Test
    fun `Back from Your lists opened on Home lands on Home`() {
        FormFactor.override(false)
        val store = WatchedStore(rule.activity).lists
        rule.setContent {
            TMPlayerTheme {
                BrowseScreen(
                    state = UiState.Content(BrowseData(emptyList())),
                    favorites = emptySet(),
                    continueWatching = emptyList(),
                    onRetry = {}, onOpenChat = {}, onResumeMedia = {}, onOpenSettings = {},
                    picked = tab,
                    listsStore = store,
                )
            }
        }
        rule.waitForIdle()
        rule.runOnUiThread { ListsPageRequest.open { tab = BrowseSection.of(BrowseTab.History) } }
        rule.waitForIdle()
        assertEquals(1, lists())
        @Suppress("DEPRECATION")
        rule.runOnUiThread { (ShadowDialog.getLatestDialog() as androidx.activity.ComponentDialog).onBackPressed() }
        rule.waitForIdle()
        assertEquals(0, lists())
        assertEquals(BrowseSection.of(BrowseTab.Home), tab)
    }
}
