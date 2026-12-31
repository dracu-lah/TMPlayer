package com.tmplayer.desktop.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.dp
import com.tmplayer.player.Chapter
import com.tmplayer.ui.i18n.ProvideStrings
import org.junit.Assert.assertEquals
import org.junit.Test

/** The running time has figures of one width, so the chapter named after it does not shift (X4). */
@OptIn(ExperimentalTestApi::class)
class PlayerClockWidthTest {

    private val proportional = FontFamily(
        Font("manrope-500", javaClass.getResourceAsStream("/fonts/Manrope-500.ttf")!!.use { it.readBytes() }, FontWeight.Medium),
    )

    @Test
    fun `the chapter's left edge is the same at 0-11 and 0-48`() = runComposeUiTest {
        var position by mutableStateOf(11_000L)
        setContent {
            ProvideStrings {
                PlayerTheme {
                    // Manrope's figures differ in width, as Adwaita Sans's and many a system face's do.
                    CompositionLocalProvider(LocalTextStyle provides LocalTextStyle.current.copy(fontFamily = proportional)) {
                    Box(Modifier.size(1280.dp, 720.dp)) {
                        PlayerOverlay(
                            visible = true,
                            status = PlaybackStatus(
                                opened = true, durationMs = 2_634_000, positionMs = position, playing = true,
                                chapters = listOf(Chapter(0, "Opening"), Chapter(600_000, "Later")),
                            ),
                            title = "Night Train", subtitle = "Pilot", episodes = Episodes(), tracks = emptyList(), downloaded = null,
                            showRemaining = false, fullscreen = false, menu = null, ignoreClicks = false,
                            miniPlayerAvailable = false, alwaysOnTopAvailable = false, fromTelegram = true, watchedLabel = null,
                            sleepTimer = null, bookmarks = emptyList(), onHoverControls = {}, onBack = {}, onTogglePlay = {},
                            onSeekBy = {}, onSeekTo = {}, onEpisode = {}, onToggleRemaining = {}, onVolume = {}, onToggleMute = {},
                            onToggleFullscreen = {}, onMiniPlayer = {}, onOpenMenu = {}, onCloseMenu = {}, onMenuAction = {},
                        )
                    }
                    }
                }
            }
        }
        fun left() = onNodeWithText("Opening", substring = true, useUnmergedTree = true).getBoundsInRoot().left
        val at11 = left()
        position = 48_000L
        waitForIdle()
        onNodeWithText("0:48", useUnmergedTree = true).assertExists()
        assertEquals(at11, left())
    }
}
