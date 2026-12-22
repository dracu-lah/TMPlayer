package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.WatchedStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/**
 * Back from the player on the desktop stops the video and returns to the page that opened it, as
 * the phone does (T12). There is no bar that keeps a video playing over a page; Ctrl+P, the small
 * always on top window, is the player's own and not Back.
 */
@OptIn(ExperimentalTestApi::class)
class ShellBackFromPlayerTest {

    private val shell = ShellState(
        SettingsStore(SettingsStore.openDataStore(Files.createTempDirectory("tm-back").resolve(SettingsStore.FILE_NAME).toFile())),
        object : DownloadRunner {
            override fun download(request: DownloadRequest) = Unit
            override fun cancel(fileId: Int) = Unit
            override fun pause(fileId: Int) = Unit
        },
        WatchedStore(WatchedStore.openDataStore(Files.createTempDirectory("tm-back-watched").resolve(WatchedStore.FILE_NAME).toFile())),
        services = { error("not used by these tests") },
    )

    private fun video(n: Long) = MediaItem(
        chatId = 2, messageId = n, fileId = 0, title = "Video $n", sizeBytes = 300L * 1024 * 1024,
        durationSec = 1500, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0,
        fileName = "Video $n.mkv",
    )

    @Test
    fun `back from a playing video closes the player and the page that opened it is what is left`() {
        shell.openPlayer(video(1), startFromBeginning = false)
        assertTrue(shell.playerUp)
        shell.closePlayer()
        assertNull(shell.nowPlaying)
        assertFalse(shell.playerUp)
    }

    @Test
    fun `two quick backs close it once and leave nothing behind`() {
        shell.openPlayer(video(1), startFromBeginning = false)
        shell.closePlayer()
        shell.closePlayer()
        assertNull(shell.nowPlaying)
        assertFalse(shell.fullscreen)
    }

    @Test
    fun `back leaves fullscreen, as a close always did`() {
        shell.openPlayer(video(1), startFromBeginning = false)
        shell.fullscreen = true
        shell.closePlayer()
        assertFalse(shell.fullscreen)
    }

    @Test
    fun `another video replaces the open one in the same player, never a second`() {
        shell.openPlayer(video(1), startFromBeginning = false)
        shell.openPlayer(video(2), startFromBeginning = false)
        assertEquals(2L, shell.nowPlaying?.item?.messageId)
        assertTrue(shell.playerUp)
    }

    @Test
    fun `the page under the player is not drawn, and is back where it was at once`() = runComposeUiTest {
        var draws = 0
        var frame by mutableStateOf(0)
        lateinit var list: LazyListState
        setContent {
            list = rememberLazyListState()
            Box(Modifier.size(200.dp)) {
                Box(Modifier.fillMaxSize().underPlayer(shell)) {
                    LazyColumn(Modifier.fillMaxSize().drawBehind { draws++ }, state = list) {
                        items(40) { Box(Modifier.size(200.dp, 40.dp)) }
                    }
                }
                // The player's picture, a new one every frame.
                if (shell.playerUp) Box(Modifier.fillMaxSize().drawBehind { drawRect(Color(0xFF000000 + frame)) })
            }
        }
        runOnIdle { list.requestScrollToItem(12) }
        onRoot().captureToImage()
        shell.openPlayer(video(1), startFromBeginning = false)
        waitForIdle()
        onRoot().captureToImage()
        draws = 0
        repeat(3) {
            frame++
            onRoot().captureToImage()
        }
        assertEquals(0, draws)
        shell.closePlayer()
        waitForIdle()
        onRoot().captureToImage()
        assertTrue("the page was not drawn again", draws > 0)
        assertEquals(12, list.firstVisibleItemIndex)
    }

    @Test
    fun `no dock code is left on the desktop`() {
        val dir = java.io.File("src/main/kotlin/com/tmplayer/desktop")
        val left = dir.walkTopDown().filter { it.extension == "kt" }
            .filter { f -> f.readText().let { "MiniPlayerState" in it || "MiniBarHost" in it || "MiniLink" in it || "MiniPhase" in it } }
            .map { it.name }.toList()
        assertEquals(emptyList<String>(), left)
    }
}
