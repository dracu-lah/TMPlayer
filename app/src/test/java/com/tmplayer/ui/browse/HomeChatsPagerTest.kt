package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.tmplayer.ui.DrainMainLooperRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Chats stays uncomposed until Home's slide is over, unless a swipe asks for it sooner. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-port")
class HomeChatsPagerTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private fun setPager() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            HomeChatsPager(
                tab = BrowseSection.of(BrowseTab.Home),
                chats = BrowseSection.of(BrowseTab.Chats),
                onSettle = {},
                onState = {},
            ) { section -> Box(Modifier.fillMaxSize().testTag(if (section.isHome) "home" else "chats")) }
        }
    }

    @Test
    fun `chats is composed only after the slide`() {
        setPager()
        rule.mainClock.advanceTimeBy(100)
        rule.onNodeWithTag("chats").assertDoesNotExist()
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithTag("chats").assertExists()
        rule.mainClock.autoAdvance = true
    }

    @Test
    fun `an early swipe still reaches chats`() {
        setPager()
        rule.mainClock.advanceTimeBy(50)
        rule.onRoot().performTouchInput { swipeLeft() }
        rule.mainClock.advanceTimeBy(100)
        rule.onNodeWithTag("chats").assertExists()
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onNodeWithTag("chats").assertIsDisplayed()
    }
}
