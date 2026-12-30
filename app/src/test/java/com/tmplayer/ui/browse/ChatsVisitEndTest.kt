package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.tmplayer.chatsVisitEndsOnStop
import com.tmplayer.data.ChatsUnlock
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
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

/** What ends the visit the PIN was given for, and where Back goes once it has ended. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h873dp-xxhdpi")
class ChatsVisitEndTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val home = BrowseSection.of(BrowseTab.Home)
    private val chats = BrowseSection.of(BrowseTab.Chats)

    private var tab by mutableStateOf(home)
    private var open by mutableStateOf(true)

    @Before
    fun phone() = FormFactor.override(false)

    @After
    fun reset() {
        FormFactor.override(false)
        ChatsUnlock.lock()
    }

    private fun show() {
        rule.setContent {
            TMPlayerTheme {
                CompositionLocalProvider(LocalChatsAccess provides ChatsAccess(open = open)) {
                    BrowseScreen(
                        state = UiState.Content(BrowseData(emptyList())),
                        favorites = emptySet(),
                        continueWatching = emptyList(),
                        onRetry = {}, onOpenChat = {}, onResumeMedia = {}, onOpenSettings = {},
                        picked = tab,
                        onPickTab = { tab = it },
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    private fun go(section: BrowseSection) {
        tab = section
        rule.waitForIdle()
    }

    @Test
    fun `Back from a list opened from Chats goes Home once the visit is over`() {
        for (list in listOf(BrowseTab.History, BrowseTab.Favorites, BrowseTab.Saved)) {
            if (list == BrowseTab.History) show() else go(home)
            open = true
            go(chats)
            go(BrowseSection.of(list))
            open = false
            rule.waitForIdle()
            rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
            rule.waitForIdle()
            assertEquals(list.name, home, tab)
        }
    }

    @Test
    fun `Search all chats ends the visit`() {
        show()
        ChatsUnlock.unlock()
        SearchRequest.ask("harbour")
        rule.waitForIdle()
        assertFalse(ChatsUnlock.unlocked.value)
    }

    @Test
    fun `leaving the app ends the visit, a rotation or our own player does not`() {
        assertTrue(chatsVisitEndsOnStop(main = true, rotating = false, playerOver = false))
        assertFalse(chatsVisitEndsOnStop(main = true, rotating = true, playerOver = false))
        assertFalse(chatsVisitEndsOnStop(main = true, rotating = false, playerOver = true))
        assertFalse(chatsVisitEndsOnStop(main = false, rotating = false, playerOver = false))
    }

    @Test
    fun `no recents picture only while the PIN is asked for and Chats is up`() {
        assertTrue(com.tmplayer.hidesFromRecents(com.tmplayer.data.ChatsTab.Pin, chatsUp = true))
        assertFalse(com.tmplayer.hidesFromRecents(com.tmplayer.data.ChatsTab.Pin, chatsUp = false))
        assertFalse(com.tmplayer.hidesFromRecents(com.tmplayer.data.ChatsTab.Shown, chatsUp = true))
        assertFalse(com.tmplayer.hidesFromRecents(com.tmplayer.data.ChatsTab.Hidden, chatsUp = true))
    }
}
