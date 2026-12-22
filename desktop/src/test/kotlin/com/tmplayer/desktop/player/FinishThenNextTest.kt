package com.tmplayer.desktop.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.WatchedStore
import com.tmplayer.desktop.DesktopPrefs
import java.nio.file.Files
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** The player's own order of calls at timed credits: the finish noted, then the hand over to the next episode. */
@OptIn(ExperimentalTestApi::class)
class FinishThenNextTest {

    private val dir = Files.createTempDirectory("tm-finish").toFile()
    private val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
    private val prefs = DesktopPrefs(dir.resolve("desktop.properties"))
    private val watched = WatchedStore(WatchedStore.openDataStore(dir.resolve(WatchedStore.FILE_NAME)))
    private val engine = PlayerMouseTest.FakeEngine()
    private val media = PlayerMouseTest.FakeMedia()

    private fun ComposeUiTest.open() {
        setContent {
            Box(Modifier.size(1280.dp, 720.dp)) {
                PlayerScreen(
                    media = media,
                    startFromBeginning = true,
                    screenshotDir = { dir },
                    watched = watched,
                    onBack = {},
                    fullscreen = false,
                    onToggleFullscreen = {},
                    settings = settings,
                    prefs = prefs,
                    engineFactory = { engine },
                )
            }
        }
        waitUntil(timeoutMillis = 5_000) { engine.state.value.opened }
        waitForIdle()
    }

    /** Timed credits note the finish, then the hand over to the next episode saves the place again. */
    @Test
    fun `the hand over after timed credits does not bring the finished episode back`() = runComposeUiTest {
        val next = media.item.copy(messageId = 10, fileId = 4, title = "Night Train 2", fileName = "Night Train 2.mkv")
        media.steps = Episodes(next = next)
        engine.chapters = listOf(com.tmplayer.player.Chapter(0, "Story"), com.tmplayer.player.Chapter(480_000, "Credits"))
        open()
        engine.seekTo(490_000)
        waitForIdle()
        engine.seekTo(500_000)
        waitUntil(timeoutMillis = 10_000) { media.switchedTo.isNotEmpty() }
        waitForIdle()
        Thread.sleep(1_500)
        assertEquals(emptyList<Long>(), runBlocking { settings.continueWatching.first() }.map { it.messageId })
    }
}
