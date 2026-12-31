package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.tmplayer.data.DetailAction
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.i18n.L
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.MenuAction
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A phone's held menu is one line a row; a figure or a state stays. A television's keeps every sentence. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-port-xhdpi")
class HeldMenuDetailTest {

    @get:Rule(order = 0)
    val drain = DrainMainLooperRule()

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun phone() {
        FormFactor.override(false)
        Motion.reduced = true
        OnlineMetadata.current = null
    }

    @After
    fun tearDown() {
        Motion.reduced = false
    }

    @Test
    fun `on touch only the room left and a download's state stay`() {
        assertNull(heldDetail(DetailAction.Play, "words", oneLine = true, figure = "4 GB free"))
        assertEquals("words", heldDetail(DetailAction.RemoveFromHistory, "words", oneLine = true, figure = null))
        assertNull(heldDetail(DetailAction.StartOver, "words", oneLine = true, figure = null))
        assertEquals("4 GB free", heldDetail(DetailAction.Download, "words  ·  4 GB free", oneLine = true, figure = "4 GB free"))
        assertNull(heldDetail(DetailAction.Download, "words", oneLine = true, figure = null))
        assertEquals("No Wi-Fi", heldDetail(DetailAction.CancelDownload, "No Wi-Fi", oneLine = true, figure = null))
        assertEquals("words", heldDetail(DetailAction.Play, "words", oneLine = false, figure = null))
    }

    private fun menu(font: Float) {
        RuntimeEnvironment.setFontScale(font)
        val item = MediaItem(
            chatId = 7, messageId = 1, fileId = 1, title = "Harbour.2024.1080p.mkv", sizeBytes = 8L * 1024 * 1024, durationSec = 3_000,
            mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0,
        )
        rule.setContent {
            TMPlayerTheme {
                MediaDetailOpened(
                    item = item, chatTitle = "Travel clips", watched = null, finished = false,
                    onPlay = {}, onSetWatched = {}, onDownload = {}, onDismiss = {}, onOpenDetails = {}, asMenu = true,
                )
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText(L.commonPlay).assertIsDisplayed()
        rule.onNodeWithText(L.detailOpenDetails).assertExists()
        rule.onNodeWithText(L.detailOpenDetailsDetail).assertDoesNotExist()
        rule.onNodeWithText(L.gridMarkWatchedDetail).assertDoesNotExist()
    }

    @Test
    fun `More stands above a Remove at the foot`() {
        val item = MediaItem(
            chatId = 7, messageId = 1, fileId = 1, title = "Harbour.2024.1080p.mkv", sizeBytes = 8L * 1024 * 1024, durationSec = 3_000,
            mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0,
        )
        val remove = MenuAction(L.browseRemoveFromHistory, TmIcons.History, destructive = true) {}
        rule.setContent {
            TMPlayerTheme {
                MediaDetailOpened(
                    item = item, chatTitle = "Travel clips", watched = null, finished = false,
                    onPlay = {}, onSetWatched = {}, onDownload = {}, onDismiss = {}, onOpenDetails = {}, asMenu = true,
                    pageLines = PageLines(remove, drop = setOf(DetailAction.RemoveFromHistory)),
                )
            }
        }
        rule.waitForIdle()
        fun top(text: String) = rule.onNodeWithText(text).fetchSemanticsNode().positionInRoot.y
        assertTrue(top(L.commonMore) < top(L.browseRemoveFromHistory))
    }

    @Test
    fun `the phone menu is short`() = menu(1f)

    @Test
    fun `the phone menu is short at twice the text size`() = menu(2f)
}
