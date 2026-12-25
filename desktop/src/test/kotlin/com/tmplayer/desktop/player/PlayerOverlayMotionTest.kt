package com.tmplayer.desktop.player

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Effects
import com.tmplayer.desktop.assumeShots
import com.tmplayer.ui.i18n.ProvideStrings
import com.tmplayer.ui.theme.Motion
import java.io.File
import org.jetbrains.skia.EncodedImageFormat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** The desktop player's moves are the roles of docs/agents/motion.md: what moves at which level, and that it leaves. */
@OptIn(ExperimentalTestApi::class)
class PlayerOverlayMotionTest {

    @After
    fun restore() {
        Motion.level = Effects.Full
    }

    @Test
    fun `nothing slides or grows below Full, and Off is at once`() {
        val origin = TransformOrigin(1f, 1f)
        for (shown in listOf(Effects.Subtle, Effects.Off)) {
            assertEquals(EnterTransition.None, PlayerMotion.barIn(shown, 10))
            assertEquals(ExitTransition.None, PlayerMotion.barOut(shown, 10))
        }
        assertEquals(EnterTransition.None, PlayerMotion.panelIn(Effects.Off, rtl = false))
        assertEquals(ExitTransition.None, PlayerMotion.panelOut(Effects.Off, rtl = false))
        assertEquals(EnterTransition.None, PlayerMotion.chipIn(Effects.Off, origin))
        assertEquals(ExitTransition.None, PlayerMotion.chipOut(Effects.Off, origin))
        assertNotEquals(EnterTransition.None, PlayerMotion.barIn(Effects.Full, 10))
        assertNotEquals(EnterTransition.None, PlayerMotion.panelIn(Effects.Subtle, rtl = false))
    }

    @Test
    fun `a chip stays while it leaves and is gone after`() = runComposeUiTest {
        var up by mutableStateOf(true)
        setContent { Stage { UndoSeekChip(backToMs = 60_000, lifted = false, onUndo = {}, visible = up) } }
        waitForIdle()
        mainClock.autoAdvance = false
        up = false
        mainClock.advanceTimeBy(48)
        onNodeWithTag("undo-seek").assertExists()
        mainClock.advanceTimeBy(1_000)
        onNodeWithTag("undo-seek").assertDoesNotExist()
    }

    /** Filmstrips, one frame every 40 ms of each way in and out: build/shots or TMPLAYER_SHOTS. */
    @Test
    fun filmstrips() {
        assumeShots()
        film("chip") { up -> UndoSeekChip(backToMs = 60_000, lifted = false, onUndo = {}, visible = up) }
        film("next-up") { up -> NextUpCard("S01E05", 12, lifted = false, onPlayNow = {}, onHide = {}, visible = up) }
        film("controls") { up -> Overlay(visible = up, menu = null) }
        film("menu") { up -> Overlay(visible = false, menu = if (up) MenuAt(MenuPage.Main, MenuAt.Anchor.Overflow) else null) }
    }

    @Composable
    private fun Stage(content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
        ProvideStrings {
            PlayerTheme {
                Box(Modifier.size(1280.dp, 720.dp).background(Color(0xFF203040)), content = content)
            }
        }
    }

    @Composable
    private fun androidx.compose.foundation.layout.BoxScope.Overlay(visible: Boolean, menu: MenuAt?) {
        PlayerOverlay(
            visible = visible,
            status = PlaybackStatus(opened = true, durationMs = 600_000, positionMs = 60_000, playing = true),
            title = "Night Train",
            subtitle = "S01E04",
            episodes = Episodes(),
            tracks = emptyList(),
            downloaded = null,
            showRemaining = false,
            fullscreen = true,
            menu = menu,
            ignoreClicks = false,
            miniPlayerAvailable = true,
            alwaysOnTopAvailable = true,
            fromTelegram = true,
            watchedLabel = "Mark as watched",
            onHoverControls = {},
            onBack = {},
            onTogglePlay = {},
            onSeekBy = {},
            onSeekTo = {},
            onEpisode = {},
            onToggleRemaining = {},
            onVolume = {},
            onToggleMute = {},
            onToggleFullscreen = {},
            onMiniPlayer = {},
            onOpenMenu = {},
            onCloseMenu = {},
            onMenuAction = {},
        )
    }

    private fun film(name: String, content: @Composable androidx.compose.foundation.layout.BoxScope.(Boolean) -> Unit) {
        var up by mutableStateOf(false)
        val dir = File(System.getenv("TMPLAYER_SHOTS")?.takeIf { it.isNotBlank() } ?: "build/shots").apply { mkdirs() }
        ImageComposeScene(1280, 720, Density(1f)) { Stage { content(up) } }.use { scene ->
            var at = 0L
            fun frame(tag: String) {
                val png = scene.render(at * 1_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes
                dir.resolve("film-$name-$tag.png").writeBytes(png)
            }
            scene.render(0)
            for (way in listOf("in", "out")) {
                up = way == "in"
                // The first frame after the change starts the clock of the move.
                at += 16
                scene.render(at * 1_000_000)
                for (ms in 0..240 step 40) {
                    frame("$way-${ms.toString().padStart(3, '0')}")
                    at += 40
                }
                at += 1_000
                scene.render(at * 1_000_000)
                frame("$way-rest")
            }
        }
    }
}
