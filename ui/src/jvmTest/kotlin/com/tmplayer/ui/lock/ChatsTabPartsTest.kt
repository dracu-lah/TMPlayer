package com.tmplayer.ui.lock

import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.tmplayer.data.ChatsTab
import com.tmplayer.data.HomeLayout
import com.tmplayer.data.SettingsStore
import com.tmplayer.ui.browse.startOn
import com.tmplayer.ui.theme.TmMaterialTheme
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
class ChatsTabPartsTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun `a remote walks the three choices and picks one`() {
        var picked: ChatsTab? = null
        val first = FocusRequester()
        var focus: FocusManager? = null
        rule.setContent {
            focus = LocalFocusManager.current
            TmMaterialTheme(dark = true) { ChatsTabRow(ChatsTab.Shown, { picked = it }, chosenFocus = first) }
        }
        rule.runOnIdle { first.requestFocus() }
        rule.onNodeWithText("Shown").assertIsSelected().assertIsFocused()
        rule.runOnIdle { focus?.moveFocus(FocusDirection.Down) }
        rule.onNodeWithText("Asks for the PIN").assertIsFocused()
        rule.onNodeWithText("Hidden").performClick()
        assertEquals(ChatsTab.Hidden, picked)
    }

    @Test
    fun `a saved Chats start is Home while the tab is hidden, and is kept`() = runBlocking {
        val dir: File = createTempDirectory("chatstab").toFile()
        val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
        settings.setOpenOn(HomeLayout.OPEN_CHATS)
        assertEquals(HomeLayout.OPEN_CHATS, startOn(settings))
        settings.setChatsTab(ChatsTab.Hidden)
        assertEquals(HomeLayout.OPEN_HOME, startOn(settings))
        settings.setPin("1234")
        settings.setChatsTab(ChatsTab.Pin)
        assertEquals(HomeLayout.OPEN_HOME, startOn(settings))
        settings.setChatsTab(ChatsTab.Shown)
        assertEquals(HomeLayout.OPEN_CHATS, startOn(settings))
        val _ = dir.deleteRecursively()
    }
}
