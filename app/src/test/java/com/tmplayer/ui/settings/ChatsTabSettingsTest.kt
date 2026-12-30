package com.tmplayer.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasScrollToNodeAction
import com.tmplayer.data.ChatsTab
import com.tmplayer.data.SettingsStore
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings, Privacy and lock: "Asks for the PIN" with no PIN chooses one first. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-port-xhdpi")
class ChatsTabSettingsTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val settings by lazy { SettingsStore(rule.activity.applicationContext) }

    @After
    fun tearDown() = runBlocking {
        settings.removePin()
        settings.setChatsTab(ChatsTab.Shown)
    }

    private fun open() {
        rule.setContent {
            TMPlayerTheme { SettingsScreen(chats = emptyList(), onLoggedOut = {}, initialPage = SettingsPage.Privacy, accountFolders = emptyList()) }
        }
        rule.waitForIdle()
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(L.lockChatsTabPin))
        rule.onNodeWithText(L.lockChatsTabPin).performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText(L.lockNewPin).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun stored() = runBlocking { settings.appLock.first().chatsTab }

    private fun type() {
        for (digit in "1234") rule.onNodeWithText(digit.toString()).performClick()
        rule.waitForIdle()
    }

    @Test
    fun `choosing the PIN option without a PIN sets one, then the option`() {
        open()
        type()
        type()
        rule.waitUntil(10_000) { stored() == ChatsTab.Pin }
    }

    @Test
    fun `Cancel on that pad changes nothing`() {
        open()
        rule.onNodeWithText(L.commonCancel).performClick()
        rule.waitForIdle()
        assertEquals(ChatsTab.Shown, stored())
    }
}
