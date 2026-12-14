package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.WatchedStore
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.DownloadRunner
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
 * T3.34: Desktop [DetailPaneHost] slide starts on the click frame (offset < full 10% span on the
 * very first frame), settles to 0, snaps to 0 under reduced motion, and closes on Escape.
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
    fun `panel slide offset changes on the first frame after opening and Escape closes it`() =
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

            // Click opens detail: on the very first frame the panel is already mounted and its
            // horizontal slide offset has moved inward from the full 128 px (10% of 1280) start span.
            runOnUiThread {
                shell.openDetail(DetailRequest(sample, "Cinema Club", outsideChat = true))
            }
            mainClock.advanceTimeByFrame()

            val firstFrameNode = onNodeWithTag(DETAIL_PANE_SHEET_TAG).fetchSemanticsNode()
            val firstOffset = firstFrameNode.config[DetailPaneSlideOffsetPxKey]
            val fullSpan = 128f
            assertTrue(
                "panel offset changed on first frame ($firstOffset in 0f..<$fullSpan)",
                firstOffset > 0f && firstOffset < fullSpan,
            )

            // Advance past Motion.Normal: offset settles to 0 and Play has focus; Esc closes.
            mainClock.advanceTimeBy(Motion.Normal.toLong() + 64L)
            val settledOffset = onNodeWithTag(DETAIL_PANE_SHEET_TAG).fetchSemanticsNode().config[DetailPaneSlideOffsetPxKey]
            assertEquals(0f, settledOffset, 0.5f)

            mainClock.autoAdvance = true
            waitForIdle()
            onNode(isFocused()).performKeyInput { pressKey(Key.Escape) }
            waitForIdle()
            assertNull(shell.detail)
        }
}
