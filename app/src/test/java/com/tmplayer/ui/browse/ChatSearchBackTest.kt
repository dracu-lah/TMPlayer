package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.FakeKeyboard
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** A phone, searching inside a chat: Back leaves the search and never brings the keyboard back (2026-12-29). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatSearchBackTest {
    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @After
    fun tearDown() = FormFactor.override(false)

    @Test
    fun `Back with text in the search closes it without raising the keyboard`() {
        FormFactor.override(false)
        val keyboard = FakeKeyboard()
        val query = mutableStateOf("night")
        var left = 0
        rule.setContent {
            TMPlayerTheme {
                keyboard.Watch {
                    TouchMediaScaffold(
                        chatTitle = "Videos", chatPhotoFileId = 0, chatMiniThumbnail = null, isFavorite = false,
                        query = query.value, onQuery = { query.value = it }, onSubmit = {}, onBack = { left++ },
                        onToggleFavorite = {}, onRefresh = {}, startSearching = true,
                    ) {}
                }
            }
        }
        rule.waitForIdle()
        val opened = keyboard.opened
        rule.onNodeWithText("night").assertExists()

        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()

        assertEquals("", query.value)
        assertEquals(opened, keyboard.opened)
        assertEquals(0, rule.onAllNodesWithText(L.gridSearchThisChat).fetchSemanticsNodes().size)
        assertEquals("the chat stays", 0, left)
    }
}
