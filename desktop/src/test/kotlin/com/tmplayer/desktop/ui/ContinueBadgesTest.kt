package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.WatchedStore
import com.tmplayer.data.UpdateScheduler
import com.tmplayer.desktop.DesktopPrefs
import com.tmplayer.desktop.DesktopWatchCache
import com.tmplayer.data.MediaItem
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.DownloadRunner
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.Assert.assertFalse
import org.junit.Test
import java.nio.file.Files

/** A Continue watching card's "Part 4 of 7" mark and its time-left chip never sit on each other. */
@OptIn(ExperimentalTestApi::class)
class ContinueBadgesTest {
    private val settings = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-badges").resolve(SettingsStore.FILE_NAME).toFile()),
    )
    private val dir = Files.createTempDirectory("tm-badges-extras").toFile()
    private val shell = ShellState(
        settings,
        object : DownloadRunner {
            override fun download(request: DownloadRequest) = Unit
            override fun cancel(fileId: Int) = Unit
            override fun pause(fileId: Int) = Unit
        },
        WatchedStore(WatchedStore.openDataStore(Files.createTempDirectory("tm-badges-watched").resolve(WatchedStore.FILE_NAME).toFile())),
        services = {
            DesktopExtras(
                prefs = DesktopPrefs(dir.resolve("desktop.properties")),
                updates = UpdateScheduler(settings.updatePrefs, check = { _, _ -> false }, onSkip = {}),
                watchCache = DesktopWatchCache(settings, { dir.resolve("cache") }),
            )
        },
    )

    @Test
    fun `the part mark and the time left do not overlap`() = runComposeUiTest {
        val name = "Silver.Surfer.Part 4 of 7.mkv"
        val item = MediaItem(
            chatId = 2, messageId = 9, fileId = 0, title = name, sizeBytes = 3L shl 30, durationSec = 8000,
            mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0, fileName = name,
        )
        val record = ResumeRecord(
            chatId = 2, messageId = 9, fileId = 1, title = name, chatTitle = "Film Club", sizeBytes = item.sizeBytes,
            durationSec = item.durationSec, positionMs = 800_000L, durationMs = 8_000_000L, updatedAt = 1L,
        )
        setContent {
            TmMaterialTheme(dark = true) {
                Box(Modifier.size(280.dp, 260.dp)) {
                    ContinueCell(shell, record, mapOf(SettingsStore.progressKey(2, 9) to item), emptyMap(), onArtWanted = {})
                }
            }
        }
        mainClock.autoAdvance = false
        mainClock.advanceTimeBy(1_000)
        val part = onNode(hasText("Part 4 of 7", substring = true), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val left = onNode(hasText("left", substring = true), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertFalse("part $part overlaps time left $left", part.overlaps(left))
    }
}
