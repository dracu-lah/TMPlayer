package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.SettingsStore
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.downloads.DownloadsScreen
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** What the phone round of build 18 found: History's chat name, and Select over a download's Cancel. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
class PhoneRound18FaultsTest {

    @get:Rule(order = 0)
    val drain = DrainMainLooperRule()

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<ComponentActivity>()

    @After
    fun tearDown() {
        OfflineDownloads.active.value.keys.forEach(OfflineDownloads::forget)
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun layoutOf(text: String): TextLayoutResult {
        val found = mutableListOf<TextLayoutResult>()
        rule.onNode(hasText(text, substring = true), useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(found) }
        return found.single()
    }

    @Test
    fun `a narrow row keeps a chat name that can be read`() {
        FormFactor.override(false)
        var width by mutableStateOf(175)
        var scale by mutableStateOf(1f)
        var direction by mutableStateOf(LayoutDirection.Ltr)
        rule.setContent {
            val base = LocalDensity.current
            TMPlayerTheme {
                // Inside the theme, which sets the direction of the app's own language.
                CompositionLocalProvider(LocalDensity provides Density(base.density, scale), LocalLayoutDirection provides direction) {
                    Box(Modifier.width(width.dp)) { VideoRowFacts("Introductions and more", "54:12  ·  1h 21m left", Color.White) }
                }
            }
        }
        val density = rule.activity.resources.displayMetrics.density
        // The text's room on 320, 360 and 393 dp phones, and on its side.
        for (w in listOf(100, 140, 175, 500)) for (s in listOf(1f, 1.3f, 2f)) for (d in LayoutDirection.entries) {
            width = w
            scale = s
            direction = d
            rule.waitForIdle()
            val name = layoutOf("Introductions")
            val wide = name.size.width / density
            assertTrue("name only $wide dp at $w dp, font $s, $d", !name.isLineEllipsized(0) || wide >= 90f)
        }
    }

    private fun bounds(label: String): Rect =
        rule.onAllNodes(hasText(label) or hasContentDescription(label), useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot

    private fun selectClearsCancel(direction: LayoutDirection, scale: Float) {
        FormFactor.override(false)
        Motion.reduced = true
        val item = MediaItem(
            chatId = 7, messageId = 90, fileId = 90, title = "Mountain railway", sizeBytes = 8L * 1024 * 1024, durationSec = 3_000,
            mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0,
        )
        // A kept video too: Select is offered only where there is something to choose.
        val settings = SettingsStore(rule.activity.applicationContext)
        val kept = File(rule.activity.filesDir, "kept.mp4").apply { java.io.RandomAccessFile(this, "rw").use { it.setLength(1024L * 1024) } }
        runBlocking { settings.noteDownload(item.copy(messageId = 91, fileId = 91, title = "Harbour Lights"), "Travel clips", kept.absolutePath) }
        OfflineDownloads.note(
            OfflineDownloads.Progress(
                request = DownloadRequest.from(item, "Travel clips"),
                downloadedBytes = 5L * 1024 * 1024, totalBytes = 8L * 1024 * 1024, stage = OfflineDownloads.Stage.Paused,
            ),
        )
        val nav = TouchNav(
            account = null, favoriteCount = 0, downloadCount = 1, watchingCount = 0, watchedCount = 0, updateVersion = null,
            onHome = {}, onChats = {}, onSearch = {}, onSettings = {},
            onFavourites = {}, onDownloads = {}, onHistory = {}, onUpdate = {},
            onSwitchOrAdd = {}, onSignOut = {},
        )
        rule.setContent {
            val base = LocalDensity.current
            TMPlayerTheme {
                CompositionLocalProvider(LocalDensity provides Density(base.density, scale), LocalLayoutDirection provides direction) {
                    TouchNavHost(nav, TouchChrome(), "page") {
                        CompositionLocalProvider(LocalTouchPageKey provides "page") {
                            DownloadsScreen(onPlay = {}, onBack = {}, onBrowse = {}, onDownloadSeason = {})
                        }
                    }
                }
            }
        }
        // The disk is measured off the main thread.
        repeat(12) {
            Thread.sleep(80)
            rule.waitForIdle()
        }
        assertTrue("Select is up", rule.onAllNodes(hasContentDescription(L.downloadsSelect)).fetchSemanticsNodes().isNotEmpty())
        // At a large font on a short screen the card's buttons start below the foot.
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(L.commonCancel))
        rule.waitForIdle()
        val cancel = bounds(L.commonCancel)
        assertTrue("Cancel is drawn", cancel.width > 0f)
        val select = bounds(L.downloadsSelect)
        val card = rule.onAllNodesWithText(L.commonCancel).fetchSemanticsNodes().first().boundsInRoot
        val clear = if (direction == LayoutDirection.Ltr) card.right <= select.left else card.left >= select.right
        assertTrue("Cancel $cancel (button $card) runs under Select $select", clear)
    }

    @Test
    fun `Select stands clear of Cancel on a phone on its side`() = selectClearsCancel(LayoutDirection.Ltr, 1f)

    @Test
    @Config(qualifiers = "w640dp-h360dp-land-night-xhdpi")
    fun `Select stands clear of Cancel right to left at a large font`() = selectClearsCancel(LayoutDirection.Rtl, 2f)
}
