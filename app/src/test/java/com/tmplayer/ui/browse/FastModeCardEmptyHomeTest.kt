package com.tmplayer.ui.browse

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import com.tmplayer.data.CardIds
import com.tmplayer.data.FormFactor
import com.tmplayer.data.SettingsStore
import com.tmplayer.i18n.L
import com.tmplayer.tvux.TvUxChecklist
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.UiState
import com.tmplayer.ui.theme.FastNotice
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Fast mode's card on a Home with no rows: it shows, both answers are reachable, and only while up does it hold other questions. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class FastModeCardEmptyHomeTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val lowEnd = Motion.lowEnd

    @After
    fun tearDown() {
        HomeFocusMemory.forget()
        FormFactor.override(false)
        Motion.lowEnd = lowEnd
        FastNotice.due = false
    }

    @Test
    fun `an empty Home on a television shows the card, and the remote reaches both answers`() {
        FormFactor.override(true)
        FastNotice.due = true
        val nav = TouchNav(
            account = null, favoriteCount = 0, downloadCount = 0, updateVersion = null,
            onHome = {}, onChats = {}, onSearch = {}, onSettings = {},
            onFavourites = {}, onDownloads = {}, onHistory = {}, onUpdate = {},
        )
        val ux = TvUxChecklist(rule, "fast-mode-card-empty")
        rule.mainClock.autoAdvance = false
        rule.setContent {
            TMPlayerTheme {
                BrowseScreen(
                    state = UiState.Content(BrowseData(emptyList())),
                    favorites = emptySet(),
                    continueWatching = emptyList(),
                    onRetry = {}, onOpenChat = {}, onResumeMedia = {}, onOpenSettings = {},
                    tvNav = nav,
                    picked = BrowseSection.of(BrowseTab.Home),
                    homeRows = emptyList(),
                    homeWatch = SeriesWatch.None,
                )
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
        assertTrue("the card is on the page", rule.onAllNodesWithText(L.settingsFastModeCardTitle).fetchSemanticsNodes().isNotEmpty())
        assertTrue("it holds other questions while up", FastNotice.cardUp)
        assertTrue("never the opening focus: ${focused()}", L.gridMetaNoticeKeep !in focused() && L.gridMetaNoticeTurnOff !in focused())
        repeat(4) { if (L.gridMetaNoticeKeep !in focused()) press(KeyEvent.KEYCODE_DPAD_DOWN) }
        // Down from the top bar may land on the empty card's button first: Up is the card.
        repeat(2) { if (L.gridMetaNoticeKeep !in focused() && L.gridMetaNoticeTurnOff !in focused()) press(KeyEvent.KEYCODE_DPAD_UP) }
        if (L.gridMetaNoticeKeep !in focused()) press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertTrue("on Keep: ${focused()}", L.gridMetaNoticeKeep in focused())
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue("on Turn off: ${focused()}", L.gridMetaNoticeTurnOff in focused())
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        val settings = SettingsStore(rule.activity.applicationContext)
        repeat(20) { if (!runBlocking { settings.cardDismissed(CardIds.FAST_MODE).first() }) settle() }
        assertEquals(true, runBlocking { settings.cardDismissed(CardIds.FAST_MODE).first() })
        FastNotice.due = false
        settle()
        assertFalse("nothing held once it is gone", FastNotice.cardUp)
        assertTrue("the remote is still somewhere", focused().isNotEmpty())
    }

    @Test
    @Config(qualifiers = "w320dp-h480dp-port-night-xhdpi")
    fun `at twice the text size on a small phone both answers scroll into view`() {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                TMPlayerTheme {
                    Box(Modifier.fillMaxSize()) {
                        FirstVideoEmpty(onOpen = {}, above = {
                            com.tmplayer.ui.browse.FastModeCard(onKeep = {}, onTurnOff = {}, start = androidx.compose.ui.unit.Dp(0f), end = androidx.compose.ui.unit.Dp(0f))
                        })
                    }
                }
            }
        }
        rule.onNodeWithText(L.gridMetaNoticeKeep).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(L.gridMetaNoticeTurnOff).performScrollTo().assertIsDisplayed()
    }
}
