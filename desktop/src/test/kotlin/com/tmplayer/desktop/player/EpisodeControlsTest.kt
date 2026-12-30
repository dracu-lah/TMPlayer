package com.tmplayer.desktop.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.tmplayer.data.SettingsStore
import com.tmplayer.desktop.DesktopPrefs
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the player tells the media controls, and what their Next does. */
@OptIn(ExperimentalTestApi::class)
class EpisodeControlsTest {

    private val dir = Files.createTempDirectory("tm-episode-controls").toFile()
    private val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
    private val prefs = DesktopPrefs(dir.resolve("desktop.properties"))
    private val engine = PlayerMouseTest.FakeEngine()
    private val media = PlayerMouseTest.FakeMedia()

    @Test
    fun `the player tells what is either side, and Next moves there once`() = runComposeUiTest {
        val next = media.item.copy(messageId = 10, fileId = 4, title = "Night Train 2", fileName = "Night Train 2.mkv")
        media.steps = Episodes(next = next)
        var controls = EpisodeControls()
        setContent {
            Box(Modifier.size(1280.dp, 720.dp)) {
                PlayerScreen(
                    media = media,
                    startFromBeginning = true,
                    screenshotDir = { dir },
                    onBack = {},
                    fullscreen = false,
                    onToggleFullscreen = {},
                    settings = settings,
                    prefs = prefs,
                    engineFactory = { engine },
                    onEpisodeControls = { controls = it },
                )
            }
        }
        waitUntil(timeoutMillis = 5_000) { engine.state.value.opened && controls.next }
        waitForIdle()
        assertEquals(false, controls.previous)
        runOnIdle { controls.skip(PlayerAction.NextEpisode) }
        waitForIdle()
        assertEquals(listOf(10L), media.switchedTo.map { it.messageId })
    }
}
