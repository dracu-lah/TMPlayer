package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The bar and the page agree. Downloads is a screen of its own, so the browser is put away and
 * built again, with its pager's state kept, as MainActivity keeps each screen's.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-port")
class PagerBarAgreeTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val home = BrowseSection.of(BrowseTab.Home)
    private val chats = BrowseSection.of(BrowseTab.Chats)
    private var tab by mutableStateOf(home)
    private var downloads by mutableStateOf(false)
    private var pager: PagerState? = null

    /** As the Chats page does with its chosen chip: brought into view whenever it is the page on screen. */
    @Composable
    private fun Page(section: BrowseSection) {
        val view = remember { BringIntoViewRequester() }
        if (section.onChatsPage && LocalPageOnScreen.current) {
            LaunchedEffect(Unit) {
                // Laid out a few frames later, by when a scroll away may have begun.
                repeat(3) { withFrameNanos { } }
                view.bringIntoView()
            }
        }
        Box(Modifier.fillMaxSize().bringIntoViewRequester(view))
    }

    private fun open() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            val holder = rememberSaveableStateHolder()
            AnimatedContent(
                targetState = downloads,
                transitionSpec = {
                    slideInHorizontally(tween(300)) { it } togetherWith slideOutHorizontally(tween(300)) { -it }
                },
                label = "screens",
            ) { away ->
                holder.SaveableStateProvider(away) {
                    if (away) {
                        Box(Modifier.fillMaxSize())
                    } else {
                        AnimatedContent(targetState = tab, contentKey = { swipePage(it) != null }, label = "page") { page ->
                            if (swipePage(page) != null) {
                                HomeChatsPager(
                                    tab = tab,
                                    chats = chats,
                                    chatsOpen = true,
                                    onSettle = { if (it != tab) tab = it },
                                    onState = { pager = it },
                                    entered = { wayInEnded() },
                                ) { section -> Page(section) }
                            }
                        }
                    }
                }
            }
        }
        frames(5)
    }

    private fun frames(n: Int) = repeat(n) {
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
    }

    private fun tapDownloads(wait: Int) {
        rule.runOnUiThread { downloads = true }
        frames(wait)
    }

    private fun tap(section: BrowseSection, wait: Int) {
        rule.runOnUiThread {
            tab = section
            downloads = false
        }
        frames(wait)
    }

    private fun assertAgree(section: BrowseSection) {
        frames(120)
        assertEquals("bar", section, tab)
        assertEquals("page", swipePage(section), pager?.currentPage)
        assertEquals("at rest", 0f, pager?.currentPageOffsetFraction)
    }

    private fun steps(wait: Int) {
        open()
        tapDownloads(wait)
        tap(chats, wait)
        tapDownloads(wait)
        tap(home, wait)
        assertAgree(home)
    }

    @Test
    fun `back from Downloads the pager starts on the tab's page, not the one it was left on`() {
        open()
        tap(chats, wait = 60)
        tapDownloads(60)
        tap(home, wait = 2)
        assertEquals(0, pager?.currentPage)
    }

    @Test
    fun `Downloads, Chats, Downloads, Home ends on Home`() = steps(wait = 60)

    @Test
    fun `the same taps during the slides end on Home`() = steps(wait = 4)

    @Test
    fun `quick taps inside the browser end where the last one asked`() {
        open()
        for (section in listOf(chats, home, chats, home)) tap(section, wait = 3)
        assertAgree(home)
        tapDownloads(3)
        tap(chats, wait = 1)
        tap(home, wait = 1)
        tap(chats, wait = 1)
        assertAgree(chats)
    }

    @Test
    fun `a swipe moves the bar, also while a tapped turn is under way`() {
        open()
        rule.onRoot().performTouchInput { swipeLeft() }
        assertAgree(chats)
        rule.onRoot().performTouchInput { swipeRight() }
        assertAgree(home)
        tap(chats, wait = 3)
        rule.onRoot().performTouchInput { swipeRight() }
        assertAgree(home)
    }
}
