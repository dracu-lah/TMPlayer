package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.ShelfEntry
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.Assert.assertEquals
import org.junit.Test
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.WatchedStore
import java.nio.file.Files

/** A show whose chat cannot be searched says so, with Try again, rather than looking for ever. */
@OptIn(ExperimentalTestApi::class)
class SeriesPageCheckAgainTest {

    @Test
    fun `a search that cannot run ends in Try again, which searches once more`() = runComposeUiTest {
        val items = (1..3).map { n ->
            MediaItem(
                chatId = 4_711, messageId = n.toLong(), fileId = 0, title = "Signal Tower S01E0$n",
                sizeBytes = 300L * 1024 * 1024, durationSec = 1500, mimeType = "video/mp4", thumbnailFileId = 0,
                miniThumbnail = null, date = n, fileName = "Signal.Tower.S01E0$n.mkv",
            )
        }
        val show = SeriesShelf.arrange(items).filterIsInstance<ShelfEntry.Show>().single().series
        val dir = Files.createTempDirectory("tm-check-again").toFile()
        val shell = ShellState(
            SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME))),
            object : DownloadRunner {
                override fun download(request: DownloadRequest) = Unit
                override fun cancel(fileId: Int) = Unit
                override fun pause(fileId: Int) = Unit
            },
            WatchedStore(WatchedStore.openDataStore(dir.resolve(WatchedStore.FILE_NAME))),
            services = { error("not used by this page") },
        )
        // Stepped by hand: the page's loader never rests, and a clock left running draws it for ever.
        mainClock.autoAdvance = false
        setContent {
            TmMaterialTheme(dark = true) {
                Box(Modifier.size(1200.dp, 1600.dp)) { SeriesPage(shell, show, rememberSeriesWatch(shell), onClose = {}) }
            }
        }
        mainClock.advanceTimeByFrame()
        // No Telegram here: the search gives up once its wait for a connection has passed.
        mainClock.advanceTimeBy(40_000, ignoreFrameDuration = true)
        repeat(3) { mainClock.advanceTimeByFrame() }
        onNodeWithText("Try again").performClick()
        repeat(3) { mainClock.advanceTimeByFrame() }
        assertEquals(1, onAllNodesWithText("Looking for more episodes", substring = true).fetchSemanticsNodes().size)
    }
}
