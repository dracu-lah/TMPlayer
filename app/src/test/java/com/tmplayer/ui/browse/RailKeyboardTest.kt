package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A phone on its side has no height for the rail and the keyboard together. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w873dp-h393dp-land-night-xxhdpi")
class RailKeyboardTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun restore() {
        Motion.reduced = false
    }

    @Test
    fun `the rail beside the search page goes away while the keyboard is up`() {
        Motion.reduced = true
        val nav = TouchNav(
            account = null, favoriteCount = 0, downloadCount = 0, watchingCount = 0, watchedCount = 0, updateVersion = null,
            onHome = {}, onChats = {}, onSearch = {}, onSettings = {},
            onFavourites = {}, onDownloads = {}, onHistory = {}, onUpdate = {},
        )
        val chrome = TouchChrome()
        rule.setContent {
            TMPlayerTheme {
                TouchNavHost(nav, chrome, "home") {
                    CompositionLocalProvider(LocalTouchPageKey provides "home") {
                        TouchPage(TouchPageSpec(current = TouchDestination.Home, closeSearch = {}))
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag(BAR_PILL_TAG).assertExists()
        rule.keyboardUp(250)
        rule.onNodeWithTag(BAR_PILL_TAG).assertDoesNotExist()
    }
}
