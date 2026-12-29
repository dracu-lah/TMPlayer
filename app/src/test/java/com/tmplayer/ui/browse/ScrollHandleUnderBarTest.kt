package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.ShelfEntry
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.FAST_SCROLLER_TAG
import com.tmplayer.ui.settings.SETTINGS_BAR_HEIGHT
import com.tmplayer.ui.settings.SettingsScreen
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A phone's fast scroll handle starts below the top bar, never half under it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScrollHandleUnderBarTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private var metadata: OnlineMetadata? = null

    @Before
    fun setUp() {
        FormFactor.override(false)
        Motion.reduced = true
        metadata = OnlineMetadata.current
        OnlineMetadata.current = null
    }

    @After
    fun tearDown() {
        Motion.reduced = false
        OnlineMetadata.current = metadata
    }

    /** Scrolls the page a little with the finger still down, and reads where the handle stands. */
    private fun handleTopAfterScroll(by: Float): Float {
        rule.onAllNodes(hasScrollAction())[0].performTouchInput {
            down(Offset(centerX, bottom * 0.9f))
            repeat(10) { moveBy(Offset(0f, -by / 10)) }
        }
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
        return rule.onNode(hasTestTag(FAST_SCROLLER_TAG), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
    fun `on a scrolled show page`() {
        val videos = (1..90).map {
            val name = "Harbour.S01E%02d.mkv".format(it)
            MediaItem(
                chatId = 7, messageId = it.toLong(), fileId = it, title = name, sizeBytes = 400_000_000, durationSec = 2600,
                mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1000 - it, fileName = name,
            )
        }
        val series = SeriesShelf.arrange(videos).filterIsInstance<ShelfEntry.Show>().single().series
        rule.setContent {
            TMPlayerTheme {
                SeriesOpened(
                    series = series,
                    watch = SeriesWatch(point = { null }, finished = { false }),
                    onPlay = {},
                    onDismiss = {},
                    onDownload = null,
                    chatTitle = "Shows",
                )
            }
        }
        rule.waitForIdle()
        val top = handleTopAfterScroll(1200f)
        val bar = with(rule.density) { com.tmplayer.ui.components.FloatingChrome.Bar.toPx() }
        assertTrue("the handle at $top is under the bar ($bar)", top >= bar)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h360dp-xxhdpi")
    fun `on the settings list`() {
        rule.setContent { TMPlayerTheme { SettingsScreen(chats = emptyList(), onLoggedOut = {}, accountFolders = emptyList()) } }
        rule.waitForIdle()
        val top = handleTopAfterScroll(300f)
        val bar = with(rule.density) { SETTINGS_BAR_HEIGHT.toPx() }
        assertTrue("the handle at $top is under the buttons ($bar)", top >= bar)
    }
}
