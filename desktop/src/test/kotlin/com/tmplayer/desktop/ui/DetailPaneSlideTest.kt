package com.tmplayer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.WatchedStore
import com.tmplayer.ui.components.Origin
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.file.Files

/**
 * T3.34: Desktop [DetailPaneHost] opens on the click frame (already part of the way on the very
 * first frame), settles fully open, and closes on Escape into the poster it came from.
 */
@OptIn(ExperimentalTestApi::class)
class DetailPaneSlideTest {

    private val dir = Files.createTempDirectory("tmplayer-detail-slide-test").toFile()
    private val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
    private val shell = ShellState(
        settings,
        object : DownloadRunner {
            override fun download(request: DownloadRequest) = Unit
            override fun cancel(fileId: Int) = Unit
            override fun pause(fileId: Int) = Unit
        },
        WatchedStore(WatchedStore.openDataStore(dir.resolve(WatchedStore.FILE_NAME))),
    )

    private val sample = MediaItem(
        chatId = 11L,
        messageId = 77L,
        fileId = 77,
        title = "Harbour.Chronicle.2024.1080p.mkv",
        sizeBytes = 920L * 1024L * 1024L,
        durationSec = 3_600,
        mimeType = "video/x-matroska",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = 1_720_000_000,
        fileName = "Harbour.Chronicle.2024.1080p.mkv",
        width = 1920,
        height = 1080,
    )

    @Before
    fun setUp() {
        Motion.reduced = false
    }

    @After
    fun tearDown() {
        Motion.reduced = false
        dir.deleteRecursively()
    }

    @Test
    fun `on the desktop the sheet still grows out of the poster pressed`() =
        runDesktopComposeUiTest(1280, 800) {
            mainClock.autoAdvance = false
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f)) {
                    TmMaterialTheme(dark = true) {
                        Box(Modifier.size(1280.dp, 800.dp).background(Color.Magenta)) {
                            DetailPaneHost(shell)
                        }
                    }
                }
            }
            mainClock.advanceTimeByFrame()
            val poster = Rect(40f, 560f, 200f, 700f)
            runOnUiThread {
                Origin.leave(Origin(poster) { poster })
                shell.openDetail(DetailRequest(sample, "Cinema Club", outsideChat = true))
            }
            mainClock.advanceTimeByFrame()
            mainClock.advanceTimeBy(80L)

            val share = onNodeWithTag(DETAIL_PANE_SHEET_TAG).fetchSemanticsNode().config[DetailPaneShareKey]
            assertTrue("opaque and still on its way ($share)", share > 0.35f && share < 0.95f)
            // Far from the poster the window has not arrived: the page behind shows, dimmed.
            val corner = onRoot().captureToImage().toPixelMap()[1270, 10]
            assertTrue("clipped to the growing window ($corner)", corner.red > 0.3f && corner.blue > 0.3f && corner.green < 0.05f)
        }

    @Test
    fun `the sheet is already opening on the first frame and Escape closes it`() =
        runDesktopComposeUiTest(1280, 800) {
            mainClock.autoAdvance = false
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f)) {
                    TmMaterialTheme(dark = true) {
                        Surface(Modifier.size(1280.dp, 800.dp), color = Tone.background) {
                            Box(Modifier.fillMaxSize()) {
                                DetailPaneHost(shell)
                            }
                        }
                    }
                }
            }
            mainClock.advanceTimeByFrame()
            assertTrue(onAllNodesWithTag(DETAIL_PANE_SHEET_TAG).fetchSemanticsNodes().isEmpty())

            // Click opens detail: on the very first frame the sheet is mounted and part of the way.
            runOnUiThread {
                shell.openDetail(DetailRequest(sample, "Cinema Club", outsideChat = true))
            }
            mainClock.advanceTimeByFrame()

            val first = onNodeWithTag(DETAIL_PANE_SHEET_TAG).fetchSemanticsNode().config[DetailPaneShareKey]
            assertTrue("part of the way on the first frame ($first)", first > 0f && first < 1f)

            mainClock.advanceTimeBy(Motion.Long.toLong() + 100L)
            assertEquals(1f, onNodeWithTag(DETAIL_PANE_SHEET_TAG).fetchSemanticsNode().config[DetailPaneShareKey], 0.01f)

            mainClock.autoAdvance = true
            waitForIdle()
            onNode(isFocused()).performKeyInput { pressKey(Key.Escape) }
            waitForIdle()
            assertNull(shell.detail)
        }
}
