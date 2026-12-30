package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.foundation.clickable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.HomeLayout
import com.tmplayer.data.SettingsStore
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Choose chats from a Home folder tile: the picker asks for the PIN, so the menu does not ask as well. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-port-xhdpi")
class HomeTileChooseChatsPinTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val settings by lazy { SettingsStore(rule.activity.applicationContext) }

    @Before
    fun kidsLock() = runBlocking {
        settings.setPin("1234")
        settings.setKidsLock(true)
        val _ = AddChatsRequest.take()
    }

    @After
    fun tearDown() = runBlocking {
        val _ = AddChatsRequest.take()
        settings.removePin()
    }

    @Test
    fun `one pad, not two`() {
        rule.setContent {
            TMPlayerTheme {
                HomeEditHost(settings, emptyList(), HomeLayout(), onEditHome = {}, undoToast = null, remote = false) {
                    val edit = LocalHomeEdit.current
                    val folder = ChatFolderSummary(1, "Recipes")
                    Text("open", Modifier.clickable { edit?.openFolder("folders", "Folders", folder, listOf(folder)) })
                }
            }
        }
        rule.onNodeWithText("open").performClick()
        rule.waitForIdle()
        rule.onNodeWithText(L.pickerChooseChats).performScrollTo().performClick()
        rule.waitUntil(10_000) { AddChatsRequest.pending.value }
        rule.waitForIdle()
        assertEquals(true, AddChatsRequest.pending.value)
        rule.onNodeWithText(L.lockEnterForSettings).assertDoesNotExist()
    }
}
