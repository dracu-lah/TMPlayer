package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeRow
import com.tmplayer.data.OfflineHome
import com.tmplayer.data.ResumeRecord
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
import org.robolectric.shadows.ShadowLooper

/**
 * On a television's cold start Home is drawn from the saved rows while the chat list is still on
 * its way. The page's place under the top bar must not depend on that list: the list arriving moved
 * the page up by the bar's height, and the frame before it had taken 52 dp off the carousel
 * (emulator, 2026-12-24). The carousel here is the downloaded video's, which needs no lookups.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvHomeChatListArrivesTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private var list by mutableStateOf<UiState<BrowseData>>(UiState.Loading())

    @After
    fun tearDown() {
        HomeFocusMemory.forget()
        FormFactor.override(false)
        Motion.reduced = false
    }

    private val record = ResumeRecord(
        chatId = -1L, messageId = 900, fileId = 900, title = "Harbour Notes", chatTitle = "Films",
        sizeBytes = 900_000_000, durationSec = 6_000, positionMs = 600_000, durationMs = 6_000_000, updatedAt = 3,
    )

    private val rows = listOf(HomeRow.Continue(listOf(record)))

    private fun rowTop(): Float? =
        rule.onAllNodes(hasText("900 MB", substring = true)).fetchSemanticsNodes().maxOfOrNull { it.boundsInRoot.top }

    private fun tops(frames: Int): List<Float> = buildList {
        repeat(frames) {
            rule.mainClock.advanceTimeByFrame()
            Thread.sleep(5)
            ShadowLooper.idleMainLooper()
            rowTop()?.let(::add)
        }
    }

    @Test
    fun `the first row stays where the first frame drew it when the chat list arrives`() {
        FormFactor.override(true)
        Motion.reduced = true
        val nav = TouchNav(
            account = null, favoriteCount = 0, downloadCount = 0, updateVersion = null,
            onHome = {}, onChats = {}, onSearch = {}, onSettings = {},
            onFavourites = {}, onDownloads = {}, onHistory = {}, onUpdate = {},
        )
        rule.mainClock.autoAdvance = false
        rule.setContent {
            TMPlayerTheme {
                CompositionLocalProvider(LocalOfflineHome provides OfflineHome(true, downloads = listOf(record))) {
                    BrowseScreen(
                        state = list,
                        favorites = emptySet(),
                        continueWatching = emptyList(),
                        onRetry = {}, onOpenChat = {}, onResumeMedia = {}, onOpenSettings = {},
                        tvNav = nav,
                        picked = BrowseSection.of(BrowseTab.Home),
                        homeRows = rows,
                        homeWatch = SeriesWatch.None,
                    )
                }
            }
        }
        val waiting = tops(40)
        assertTrue("the saved rows are drawn while the list is on its way", waiting.isNotEmpty())
        list = UiState.Content(BrowseData(emptyList()))
        val listed = tops(40)
        assertEquals("one place from the first frame on, got ${(waiting + listed).distinct()}", 1, (waiting + listed).distinct().size)
    }
}
