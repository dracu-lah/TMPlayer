package com.tmplayer.ui.browse

import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import com.tmplayer.data.HomeRow
import com.tmplayer.ui.components.UiState
import com.tmplayer.data.OfflineHome
import com.tmplayer.data.FormFactor
import com.tmplayer.data.ResumeRecord
import com.tmplayer.i18n.L
import com.tmplayer.tvux.TvUxChecklist
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import androidx.compose.ui.test.ExperimentalTestApi
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import com.tmplayer.ui.theme.FastNotice
import com.tmplayer.data.FastChoice
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.tmplayer.data.CardIds
import com.tmplayer.data.Effects
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ShelfEntry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import androidx.compose.ui.test.onAllNodesWithText

/** Fast mode's card on the television's real Home: carousel, card, its two answers, the first row and back. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class FastModeCardHomeTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private var lowEnd = false

    @org.junit.Before
    fun setUp() {
        lowEnd = Motion.lowEnd
    }

    @After
    fun tearDown() {
        HomeFocusMemory.forget()
        FormFactor.override(false)
        Motion.level = Effects.Full
        Motion.lowEnd = lowEnd
        FastNotice.due = false
    }

    private fun shelf(n: Int) = ShelfEntry.File(
        MediaItem(
            chatId = -5L, messageId = n.toLong(), fileId = n, title = "Clip $n", sizeBytes = 1_000_000_000, durationSec = 5_000,
            mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1_000, fileName = "Clip $n.mp4",
        ),
    )

    @Test
    fun `Down reaches Keep, which answers once and leaves the remote on the first row`() = walk(LayoutDirection.Ltr, turnOff = false)

    @Test
    fun `Right goes to Turn off, which switches Fast mode off and leaves the remote on the first row`() = walk(LayoutDirection.Ltr, turnOff = true)

    @Test
    fun `right to left, Left goes to Turn off`() = walk(LayoutDirection.Rtl, turnOff = true)

    private fun walk(direction: LayoutDirection, turnOff: Boolean) {
        FormFactor.override(true)
        Motion.level = Effects.Full
        Motion.lowEnd = true
        FastNotice.due = true
        val record = ResumeRecord(
            chatId = -1L, messageId = 900, fileId = 900, title = "Harbour Notes", chatTitle = "Films",
            sizeBytes = 900_000_000, durationSec = 6_000, positionMs = 600_000, durationMs = 6_000_000, updatedAt = 3,
        )
        val nav = TouchNav(
            account = null, favoriteCount = 0, downloadCount = 0, updateVersion = null,
            onHome = {}, onChats = {}, onSearch = {}, onSettings = {},
            onFavourites = {}, onDownloads = {}, onHistory = {}, onUpdate = {},
        )
        val settings = SettingsStore(rule.activity.applicationContext)
        runBlocking { settings.setKeepPlaceCardSeen() }
        val ux = TvUxChecklist(rule, "fast-mode-card")
        rule.mainClock.autoAdvance = false
        rule.setContent {
            TMPlayerTheme {
                CompositionLocalProvider(LocalLayoutDirection provides direction, LocalOfflineHome provides OfflineHome(true, downloads = listOf(record))) {
                    BrowseScreen(
                        state = UiState.Content(BrowseData(emptyList())),
                        favorites = emptySet(),
                        continueWatching = emptyList(),
                        onRetry = {}, onOpenChat = {}, onResumeMedia = {}, onOpenSettings = {},
                        tvNav = nav,
                        picked = BrowseSection.of(BrowseTab.Home),
                        homeRows = listOf(HomeRow.Chat(-5L, "Clips", (1..6).map(::shelf), loaded = true)),
                        homeWatch = SeriesWatch.None,
                    )
                }
            }
        }
        fun settle() = repeat(6) { Thread.sleep(60); ux.settle(300) }
        settle()
        ux.windowForRemote()
        settle()
        fun focused() = ux.focused().joinToString { ux.nameOf(it) }
        fun press(code: Int) {
            ux.key(code, 500)
            settle()
        }
        fun onKeep() = L.gridMetaNoticeKeep in focused()
        fun onTurnOff() = L.gridMetaNoticeTurnOff in focused()
        // Offline, the first row under the carousel is the downloaded video.
        fun onRow() = "900 MB" in focused() && L.commonPlay !in focused()

        assertTrue("the card is on the page", rule.onAllNodesWithText(L.settingsFastModeCardTitle).fetchSemanticsNodes().isNotEmpty())
        assertTrue("the card never takes the opening focus: ${focused()}", !onKeep() && !onTurnOff())
        // Home opens with the remote on the top bar: Down to the carousel's Play first.
        if (L.commonPlay !in focused()) press(KeyEvent.KEYCODE_DPAD_DOWN)
        val opening = focused()
        assertTrue("the carousel: $opening", L.commonPlay in opening)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue("Down from the carousel ($opening) reaches Keep: ${focused()}", onKeep())
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue("Down from the card reaches the first row: ${focused()}", onRow())
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertTrue("Up from the row reaches the card: ${focused()}", onKeep() || onTurnOff())
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertTrue("Up from the card reaches the carousel: ${focused()}", L.commonPlay in focused())
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        if (!onKeep()) press(if (direction == LayoutDirection.Ltr) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue("on Keep: ${focused()}", onKeep())
        if (turnOff) {
            press(if (direction == LayoutDirection.Ltr) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT)
            assertTrue("on Turn off: ${focused()}", onTurnOff())
        }
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        repeat(20) { if (!runBlocking { settings.cardDismissed(CardIds.FAST_MODE).first() }) settle() }
        assertTrue("the card is closed for good", runBlocking { settings.cardDismissed(CardIds.FAST_MODE).first() })
        assertTrue(
            "Turn off writes Off, Keep leaves Automatic",
            runBlocking { settings.fastChoice.first() } == if (turnOff) FastChoice.Off else FastChoice.Automatic,
        )
        FastNotice.due = false
        settle()
        assertTrue("the remote is on the first row after the card closes: ${focused()}", onRow())
    }
}
