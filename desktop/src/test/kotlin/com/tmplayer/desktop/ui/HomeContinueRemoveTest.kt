package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.WatchLaterRecord
import com.tmplayer.data.WatchedStore
import com.tmplayer.ui.components.LocalToastHost
import com.tmplayer.ui.theme.TmMaterialTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files

/**
 * Home's Continue watching card has Remove from history in its menu, opened here by the menu key:
 * that card alone leaves, Watch later stays, and Undo puts it back although the card is gone.
 */
@OptIn(ExperimentalTestApi::class)
class HomeContinueRemoveTest {

    private val settings = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-home-remove").resolve(SettingsStore.FILE_NAME).toFile()),
    )
    private val watched = WatchedStore(
        WatchedStore.openDataStore(Files.createTempDirectory("tm-home-remove-w").resolve(WatchedStore.FILE_NAME).toFile()),
    )
    private val shell = ShellState(
        settings,
        object : DownloadRunner {
            override fun download(request: DownloadRequest) = Unit
            override fun cancel(fileId: Int) = Unit
            override fun pause(fileId: Int) = Unit
        },
        watched,
    )

    private fun video(id: Long) = MediaItem(
        chatId = 2, messageId = id, fileId = 0, title = "Video $id", sizeBytes = 300L * 1024 * 1024,
        durationSec = 1500, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0,
        fileName = "Video $id.mkv",
    )

    @Test
    fun `Remove takes one card out, leaves the rest, and Undo brings it back`() = runComposeUiTest {
        runBlocking {
            for (id in 1L..2L) settings.saveResumePosition(2L, id, 600_000L, 1_500_000L, com.tmplayer.data.ResumeRecord.encode(1, "Video $id", "Clips", 300L * 1024 * 1024, 1500, id, fileName = "Video $id.mkv"))
            watched.watchLater.add(WatchLaterRecord.of(video(1L), "Clips", 1L))
        }
        val toasts = SnackbarHostState()
        setContent {
            TmMaterialTheme(dark = true) {
                CompositionLocalProvider(LocalToastHost provides toasts) {
                    val records by settings.continueWatching.collectAsState(initial = emptyList())
                    Row(Modifier.size(900.dp, 500.dp)) {
                        records.forEach { record ->
                            androidx.compose.runtime.key(record.messageId) {
                                Box(Modifier.width(300.dp)) {
                                    ContinueCell(shell, record, emptyMap(), emptyMap(), onArtWanted = {})
                                }
                            }
                        }
                    }
                }
            }
        }
        fun card(id: Long) = hasText("Video $id", substring = true) and hasClickAction()
        fun left() = runBlocking { settings.continueWatching.first() }.map { it.messageId }.sorted()

        waitUntil(timeoutMillis = 5_000) { onAllNodes(card(1L)).fetchSemanticsNodes().isNotEmpty() }
        onNode(card(1L)).requestFocus()
        onNode(isFocused()).performKeyInput { pressKey(Key.Menu) }
        onNodeWithText("Remove from history").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(card(1L)).fetchSemanticsNodes().isEmpty() }
        assertEquals(listOf(2L), left())
        assertEquals(listOf(1L), runBlocking { watched.watchLater.items.first() }.map { it.messageId })

        waitUntil(timeoutMillis = 5_000) { toasts.currentSnackbarData != null }
        toasts.currentSnackbarData!!.performAction()
        waitUntil(timeoutMillis = 5_000) { left() == listOf(1L, 2L) }
    }
}
