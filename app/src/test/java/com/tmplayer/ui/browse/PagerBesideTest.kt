package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The page beside the one on screen waits for the slide in to end. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-port")
class PagerBesideTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val home = BrowseSection.of(BrowseTab.Home)
    private var tab by mutableStateOf(BrowseSection.of(BrowseTab.History))
    private val composed = mutableSetOf<BrowseSection>()

    private fun open(entered: Boolean? = null) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            AnimatedContent(
                targetState = tab,
                contentKey = { swipePage(it) != null },
                transitionSpec = {
                    slideInHorizontally(tween(300)) { it } togetherWith slideOutHorizontally(tween(300)) { -it }
                },
                label = "page",
            ) { page ->
                if (swipePage(page) != null) {
                    HomeChatsPager(
                        tab = home,
                        chats = BrowseSection.of(BrowseTab.Chats),
                        chatsOpen = true,
                        onSettle = {},
                        onState = {},
                        entered = { entered ?: wayInEnded() },
                    ) { section ->
                        DisposableEffect(section) {
                            composed += section
                            onDispose { composed -= section }
                        }
                        Box(Modifier.fillMaxSize().testTag("page-${section.navSection}"))
                    }
                } else {
                    Box(Modifier.fillMaxSize())
                }
            }
        }
    }

    /** A frame and the layout pass after it, which is where a pager composes its pages. */
    private fun frames(n: Int) = repeat(n) {
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
    }

    @Test
    fun `while a slide runs one page is composed, and two after it`() {
        open()
        frames(2)
        rule.runOnUiThread { tab = home }
        frames(8)
        assertEquals(1, composed.size)
        rule.mainClock.advanceTimeBy(600)
        frames(3)
        assertEquals(2, composed.size)
    }

    @Test
    fun `with no slide both are composed a frame later`() {
        tab = home
        open()
        frames(3)
        assertEquals(2, composed.size)
    }

    @Test
    fun `a swipe during the slide builds the other page at once`() {
        tab = home
        open(entered = false)
        frames(5)
        assertEquals(1, composed.size)
        rule.onNodeWithTag("page-${home.navSection}").performTouchInput { swipeLeft() }
        frames(3)
        assertEquals(2, composed.size)
    }
}
