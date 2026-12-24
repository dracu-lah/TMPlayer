package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.tmplayer.PhonePages
import com.tmplayer.Screen
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeRow
import com.tmplayer.data.MediaItem
import com.tmplayer.data.OfflineHome
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.ShelfEntry
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.UiState
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A phone's Home keeps its scroll place while another screen (a folder's page, a chat) is over it. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h873dp-xxhdpi")
class HomeKeepsPlaceAcrossScreensTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private var screen by mutableStateOf<Screen>(Screen.Chats)
    private var tab by mutableStateOf(BrowseSection.of(BrowseTab.Home))

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun shelf(n: Int) = ShelfEntry.File(
        MediaItem(
            chatId = -5L, messageId = n.toLong(), fileId = n, title = "Clip $n", sizeBytes = 1_000_000_000, durationSec = 5_000,
            mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1_000, fileName = "Clip $n.mp4",
        ),
    )

    private fun top(name: String): Float? = rule.onAllNodesWithText(name).fetchSemanticsNodes().firstOrNull()?.boundsInRoot?.top

    private fun record() = ResumeRecord(
        chatId = -1L, messageId = 900, fileId = 900, title = "Harbour Notes", chatTitle = "Clips",
        sizeBytes = 900_000_000, durationSec = 6_000, positionMs = 600_000, durationMs = 6_000_000, updatedAt = 3,
    )

    /** The headings on screen and where: a row kept composed above the screen reports its top as 0. */
    private fun places() = (1..8).map { "Row $it" }.mapNotNull { name -> top(name)?.takeIf { it > 0f }?.let { name to it } }

    /** The headings and the card above the end: under the cards asked at the end, no heading need be left on screen. */
    private fun placesAtEnd() = places() + listOfNotNull(
        com.tmplayer.i18n.L.messages.homeFavouritesStar.let { hint -> top(hint)?.takeIf { it > 0f }?.let { hint to it } },
    )

    /** Home over eight rows, scrolled down past its first; [carousel]: under a carousel, the first video on the phone. */
    private fun showScrolled(carousel: Boolean, hint: Boolean = false, toEnd: Boolean = false): List<Pair<String, Float>> {
        FormFactor.override(false)
        Motion.reduced = true
        val rows = buildList {
            if (carousel) add(HomeRow.Continue(listOf(record())))
            addAll((1..8).map { HomeRow.Chat(-it.toLong(), "Row $it", (1..4).map { n -> shelf(it * 10 + n) }, loaded = true) })
        }
        val offline = if (carousel) OfflineHome(true, downloads = listOf(record())) else OfflineHome.Online
        rule.setContent {
            TMPlayerTheme {
                val holder = rememberSaveableStateHolder()
                CompositionLocalProvider(LocalOfflineHome provides offline) {
                    PhonePages(screen, pickedTab = tab, reducedMotion = true, endSign = 1) { shown ->
                        holder.SaveableStateProvider(if (shown is Screen.Chats) "chats" else "folder") {
                            if (shown is Screen.Chats) {
                                BrowseScreen(
                                    state = UiState.Content(BrowseData(emptyList())),
                                    favorites = emptySet(),
                                    continueWatching = emptyList(),
                                    onRetry = {}, onOpenChat = {}, onResumeMedia = {}, onOpenSettings = {},
                                    picked = tab,
                                    homeRows = rows,
                                    homeWatch = SeriesWatch(point = { null }, finished = { false }),
                                )
                            } else {
                                Box(Modifier.fillMaxSize())
                            }
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        repeat(if (toEnd) 14 else if (hint) 8 else if (carousel) 4 else 2) {
            rule.onRoot().performTouchInput { swipeUp(startY = height * 0.7f, endY = height * 0.35f, durationMillis = 600) }
            rule.waitForIdle()
        }
        if (hint) {
            // The card shows once the store answered: scroll on to the end under it.
            rule.waitUntil(5_000) { rule.onAllNodesWithText("Not now").fetchSemanticsNodes().isNotEmpty() }
            rule.onRoot().performTouchInput { swipeUp(startY = height * 0.7f, endY = height * 0.2f, durationMillis = 600) }
            rule.waitForIdle()
        }
        // At the very end no heading is on screen: that test reads the cards instead.
        if (toEnd) return emptyList()
        val seen = if (hint) placesAtEnd() else places()
        return seen.also { assertTrue("scrolled past Row 1: $it", it.isNotEmpty() && it.first().first != "Row 1") }
    }

    private fun leaveAndReturn(leave: () -> Unit, back: () -> Unit) {
        leave()
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        back()
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
    }

    @Test
    fun `Home is where it was left after a folder's page`() {
        val seen = showScrolled(carousel = false)
        leaveAndReturn({ screen = Screen.Folder(3) }, { screen = Screen.Chats })
        assertEquals(seen, places())
    }

    @Test
    fun `Home under a carousel is where it was left after a folder's page`() {
        val seen = showScrolled(carousel = true)
        leaveAndReturn({ screen = Screen.Folder(3) }, { screen = Screen.Chats })
        assertEquals(seen, places())
    }

    @Test
    fun `Home left at its very end, under a closable card, is where it was after a folder's page`() {
        val seen = showScrolled(carousel = false, hint = true)
        leaveAndReturn({ screen = Screen.Folder(3) }, { screen = Screen.Chats })
        assertEquals(seen, placesAtEnd())
    }

    @Test
    fun `Home is where it was left after Continue watching's See all`() {
        val seen = showScrolled(carousel = true)
        leaveAndReturn({ tab = BrowseSection.of(BrowseTab.History) }, { tab = BrowseSection.of(BrowseTab.Home) })
        assertEquals(seen, places())
    }

    /** The card under the last row ("Star a chat...") is read from the store after the page is drawn. */
    @Test
    fun `Home's very end stays put after a folder's page, under the card that says how to star a chat`() {
        showScrolled(carousel = false, toEnd = true)
        val hint = com.tmplayer.i18n.L.messages.homeFavouritesStar
        rule.waitUntil(5_000) { rule.onAllNodesWithText(hint).fetchSemanticsNodes().isNotEmpty() }
        rule.onRoot().performTouchInput { swipeUp(startY = height * 0.7f, endY = height * 0.2f, durationMillis = 600) }
        rule.waitForIdle()
        val seen = top(hint)
        assertTrue("the card is on screen: $seen", seen != null && seen > 0f)
        leaveAndReturn({ screen = Screen.Folder(3) }, { screen = Screen.Chats })
        assertEquals(seen, top(hint))
    }
}
