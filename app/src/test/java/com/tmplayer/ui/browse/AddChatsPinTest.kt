package com.tmplayer.ui.browse

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.tmplayer.data.ChatsUnlock
import com.tmplayer.data.SettingsStore
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.i18n.L
import com.tmplayer.ui.theme.TMPlayerTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** With a PIN set, Choose chats asks for it before it lists a chat. */
@RunWith(RobolectricTestRunner::class)
class AddChatsPinTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val settings by lazy { SettingsStore(rule.activity.applicationContext) }

    @After
    fun tearDown() = runBlocking {
        ChatsUnlock.lock()
        settings.removePin()
    }

    @Test
    fun `the picker stands behind the PIN pad`() {
        ChatsUnlock.lock()
        open()
        await(L.lockEnterPin)
        rule.onNodeWithText(L.pickerChooseChats).assertDoesNotExist()
    }

    @Test
    fun `the PIN given for this visit to Chats is not asked again`() {
        ChatsUnlock.unlock()
        open()
        await(L.pickerChooseChats)
        rule.onNodeWithText(L.lockEnterPin).assertDoesNotExist()
    }

    private fun open() {
        runBlocking { settings.setPin("1234") }
        rule.setContent {
            TMPlayerTheme {
                AddChatsPage(settings = settings, chatsViewModel = ChatListViewModel(settings), run = 1, onClose = {})
            }
        }
    }

    private fun await(text: String) {
        repeat(100) {
            shadowOf(Looper.getMainLooper()).idle()
            rule.waitForIdle()
            if (rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()) return
            Thread.sleep(50)
        }
        rule.onNodeWithText(text).assertExists()
    }
}
