package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.tmplayer.data.ChatGate
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.i18n.L
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Under the kids lock the chat hold menu changes nothing before the PIN. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-port-xhdpi")
class ChatMenuKidsPinTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() = ChatGate.set(null)

    @Test
    fun `turning off All chats asks for the PIN first`() {
        ChatGate.set(setOf(1L))
        var done = 0
        val menus = BrowseMenus()
        menus.chatMenu = ChatSummary(id = 1, title = "Quiet", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel)
        rule.setContent {
            TMPlayerTheme { BrowseChatMenus(menus, emptySet(), {}, {}, { done++ }, { done++ }, {}) }
        }
        rule.waitForIdle()
        rule.onNodeWithText(L.browseTurnOffAllChats).performClick()
        rule.waitForIdle()
        assertEquals(0, done)
        rule.onNodeWithText(L.lockEnterPin).assertExists()
    }
}
