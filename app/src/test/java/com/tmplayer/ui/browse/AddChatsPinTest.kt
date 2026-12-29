package com.tmplayer.ui.browse

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.tmplayer.data.SettingsStore
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.i18n.L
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
    fun tearDown() = runBlocking { settings.removePin() }

    @Test
    fun `the picker stands behind the PIN pad`() {
        runBlocking { settings.setPin("1234") }
        rule.setContent {
            TMPlayerTheme {
                AddChatsPage(settings = settings, chatsViewModel = ChatListViewModel(settings), run = 1, onClose = {})
            }
        }
        repeat(100) {
            shadowOf(Looper.getMainLooper()).idle()
            rule.waitForIdle()
            if (rule.onAllNodesWithText(L.lockEnterPin).fetchSemanticsNodes().isNotEmpty()) return
            Thread.sleep(50)
        }
        rule.onNodeWithText(L.lockEnterPin).assertExists()
    }
}
