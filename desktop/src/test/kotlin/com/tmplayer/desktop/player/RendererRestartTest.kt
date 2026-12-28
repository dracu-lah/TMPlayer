package com.tmplayer.desktop.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.tmplayer.data.SettingsStore
import com.tmplayer.desktop.DesktopPrefs
import com.tmplayer.desktop.cast.SwitchingEngine
import com.tmplayer.desktop.os.RendererChanges
import com.tmplayer.i18n.L
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** The player after Skiko changed renderer, as after a lost graphics device. */
@OptIn(ExperimentalTestApi::class)
class RendererRestartTest {

    private val dir = Files.createTempDirectory("tm-renderer").toFile()
    private val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
    private val prefs = DesktopPrefs(dir.resolve("desktop.properties"))
    private val engines = mutableListOf<PlayerMouseTest.FakeEngine>()
    private val media = PlayerMouseTest.FakeMedia()

    /** Set to hold the next engine's open back. */
    private var holdNext: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    private fun ComposeUiTest.open() {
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
                    engineFactory = { PlayerMouseTest.FakeEngine().also { it.gate = holdNext; holdNext = null; engines += it } },
                )
            }
        }
        waitUntil(timeoutMillis = 5_000) { engines.lastOrNull()?.state?.value?.opened == true }
        waitForIdle()
    }

    private fun ComposeUiTest.loseRenderer() {
        runOnIdle { RendererChanges.note(releasePool = {}) }
        waitForIdle()
    }

    private fun ComposeUiTest.awaitOpen(number: Int) {
        waitUntil(timeoutMillis = 10_000) { engines.size == number && engines.last().state.value.opened }
        waitForIdle()
    }

    @Test
    fun `the video goes on at its place on a new engine`() = runComposeUiTest {
        open()
        engines.last().seekTo(120_000)
        engines.last().setSpeed(1.5f)
        engines.last().setVolume(40)
        loseRenderer()
        awaitOpen(2)
        val now = engines.last().state.value
        assertEquals(120_000L, now.positionMs)
        assertEquals(1.5f, now.speed)
        assertEquals(40, now.volume)
        assertTrue(now.playing)
    }

    @Test
    fun `a paused video stays paused`() = runComposeUiTest {
        open()
        engines.last().pause()
        loseRenderer()
        awaitOpen(2)
        assertFalse(engines.last().state.value.playing)
    }

    @Test
    fun `a second loss while the video is still opening keeps its place and pause`() = runComposeUiTest {
        open()
        engines.last().seekTo(120_000)
        engines.last().pause()
        holdNext = kotlinx.coroutines.CompletableDeferred()
        // Not waiting for idle: the loader of an open that is held back never stops moving.
        runOnUiThread { RendererChanges.note(releasePool = {}) }
        waitUntil(timeoutMillis = 10_000) { engines.size == 2 && "open" in engines.last().calls }
        runOnUiThread { RendererChanges.note(releasePool = {}) }
        awaitOpen(3)
        assertEquals(120_000L, engines.last().state.value.positionMs)
        assertFalse(engines.last().state.value.playing)
    }

    @Test
    fun `a loss during the next episode countdown does not leave it standing`() = runComposeUiTest {
        media.steps = Episodes(next = media.item.copy(messageId = 10, fileId = 4, title = "Night Train 2"))
        open()
        engines.last().end()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(L.playerPlayNow).fetchSemanticsNodes().isNotEmpty() }
        loseRenderer()
        onNodeWithText("You finished", substring = true).assertExists()
        assertEquals(0, onAllNodesWithText(L.playerPlayNow).fetchSemanticsNodes().size)
    }

    @Test
    fun `an error mpv reports just before the change does not stop the restart`() = runComposeUiTest {
        open()
        engines.last().seekTo(120_000)
        waitForIdle()
        runOnIdle { engines.last().stopForFailure() }
        waitForIdle()
        runOnIdle {
            engines.last().fail("surface lost")
            RendererChanges.note(releasePool = {})
        }
        awaitOpen(2)
        assertEquals(120_000L, engines.last().state.value.positionMs)
        assertTrue(engines.last().state.value.playing)
    }

    @Test
    fun `the third loss says so instead of starting again`() = runComposeUiTest {
        open()
        loseRenderer()
        awaitOpen(2)
        loseRenderer()
        awaitOpen(3)
        loseRenderer()
        waitUntil(timeoutMillis = 10_000) { engines.size == 4 }
        waitForIdle()
        onNodeWithText(L.playerMpvVideoFailed, substring = true).assertExists()
        assertFalse(engines.last().state.value.opened)
    }

    @Test
    fun `an engine that is not this computer's stays in front`() {
        val elsewhere = PlayerMouseTest.FakeEngine()
        val next = PlayerMouseTest.FakeEngine()
        val engine = SwitchingEngine(PlayerMouseTest.FakeEngine())
        engine.switchTo(elsewhere)
        engine.replaceLocal(next)
        assertSame(elsewhere, engine.active)
        assertSame(next, engine.local)
    }

    @Test
    fun `restarts are given again after five minutes`() {
        var now = 0L
        val budget = RestartBudget { now }
        assertEquals(listOf(true, true, false), List(3) { budget.allow() })
        now = 6 * 60_000L
        assertTrue(budget.allow())
    }
}
