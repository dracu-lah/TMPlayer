package com.tmplayer.ui.browse

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import com.tmplayer.data.ChatsTab
import com.tmplayer.data.ChatsUnlock
import com.tmplayer.data.FormFactor
import com.tmplayer.data.SettingsStore
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The bar with the Chats tab hidden, and the pad over the television's bar. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-port-xhdpi")
class ChatsTabBarTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val settings by lazy { SettingsStore(rule.activity.applicationContext) }

    @After
    fun tearDown() {
        runBlocking { settings.removePin() }
        ChatsUnlock.lock()
        FormFactor.override(false)
    }

    private val nav = TouchNav(
        account = null, favoriteCount = 0, downloadCount = 0, updateVersion = null,
        onHome = {}, onChats = {}, onSearch = {}, onSettings = {}, onFavourites = {},
        onDownloads = {}, onHistory = {}, onUpdate = {},
    )

    private fun showPhone(chats: Boolean) {
        rule.setContent {
            TMPlayerTheme {
                CompositionLocalProvider(LocalChatsAccess provides ChatsAccess(inBar = chats, open = chats)) {
                    Box(Modifier.fillMaxSize()) {
                        TouchNavHost(nav, TouchChrome(), "page") {
                            CompositionLocalProvider(LocalTouchPageKey provides "page") {
                                TouchPage(TouchPageSpec(current = TouchDestination.Downloads))
                                Box(Modifier.fillMaxSize())
                            }
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun places(count: Int) = SemanticsMatcher("a bar of $count") {
        it.config.getOrNull(SemanticsProperties.CollectionInfo)?.let { info -> maxOf(info.rowCount, info.columnCount) == count } == true
    }

    private fun assertThreePlaces() {
        rule.onNode(places(3)).assertExists()
        rule.onNodeWithContentDescription(L.browseTabChats).assertDoesNotExist()
        val item = rule.onNodeWithContentDescription(L.navDownloads).fetchSemanticsNode().config[SemanticsProperties.CollectionItemInfo]
        assertEquals("Downloads is the third", 2, maxOf(item.rowIndex, item.columnIndex))
    }

    @Test
    fun `the phone's bar has three places`() {
        showPhone(chats = false)
        assertThreePlaces()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun `the tablet's rail has three places`() {
        showPhone(chats = false)
        assertThreePlaces()
    }

    @Test
    fun `shown, the bar has four`() {
        showPhone(chats = true)
        rule.onNode(places(4)).assertExists()
        val home = rule.onNodeWithContentDescription(L.browseTabHome).getUnclippedBoundsInRoot()
        val chats = rule.onNodeWithContentDescription(L.browseTabChats).getUnclippedBoundsInRoot()
        assertTrue(home.left < chats.left)
    }

    @Test
    fun `without Chats the highlight follows the closed up places`() {
        assertEquals(0, barHighlightIndex(TouchDestination.Home, chats = false))
        assertEquals(2, barHighlightIndex(TouchDestination.Downloads, chats = false))
        assertEquals(null, barHighlightIndex(TouchDestination.Chats, chats = false))
    }

    private fun key(code: Int) {
        rule.runOnUiThread {
            rule.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            rule.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
        rule.waitForIdle()
    }

    private fun focusMode() {
        val root = rule.activity.window.decorView.parent
        for ((method, value) in listOf("ensureTouchMode" to false, "windowFocusChanged" to true)) {
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                root, method,
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, value),
            )
        }
    }

    private fun showTv(tab: ChatsTab, door: ChatsDoor, barFocus: FocusRequester) {
        FormFactor.override(true)
        focusMode()
        door.mode = tab
        rule.setContent {
            TMPlayerTheme {
                CompositionLocalProvider(LocalChatsAccess provides chatsAccess(tab, unlocked = false, safeMode = false)) {
                    TvTopBar(
                        nav = nav, current = TvBarTab.Home, inProfile = false, searchOpen = false,
                        onHome = {}, onChats = { door.go(BrowseSection.of(BrowseTab.Chats)) {} }, onSearch = {}, onRefresh = null,
                        currentFocus = barFocus, contentFocus = FocusRequester(), overArt = false,
                        onChooseChats = {},
                    )
                    ChatsPadWindow(door, settings)
                }
            }
        }
        rule.runOnIdle { barFocus.requestFocus() }
        rule.onNodeWithText(L.browseTabHome).assertIsFocused()
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `on a television the remote walks past a hidden Chats both ways`() {
        showTv(ChatsTab.Hidden, ChatsDoor(), FocusRequester())
        rule.onNodeWithText(L.browseTabChats).assertDoesNotExist()
        rule.onNodeWithContentDescription(L.pickerChooseChats).assertDoesNotExist()
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        rule.onNodeWithText(L.navDownloads).assertIsFocused()
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        rule.onNodeWithText(L.browseTabHome).assertIsFocused()
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `on a television Back from the pad returns the remote to Chats`() {
        runBlocking { settings.setPin("1234") }
        showTv(ChatsTab.Pin, ChatsDoor(), FocusRequester())
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        rule.onNodeWithText(L.browseTabChats).assertIsFocused()
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        rule.waitUntil(10_000) { rule.onAllNodesWithText(L.lockEnterForChats).fetchSemanticsNodes().isNotEmpty() }
        @Suppress("DEPRECATION")
        rule.runOnUiThread { org.robolectric.shadows.ShadowDialog.getLatestDialog().onBackPressed() }
        rule.waitUntil(10_000) { rule.onAllNodesWithText(L.lockEnterForChats).fetchSemanticsNodes().isEmpty() }
        rule.waitForIdle()
        rule.onNodeWithText(L.browseTabChats).assertIsFocused()
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        rule.onNodeWithText(L.navDownloads).assertIsFocused()
    }
}
