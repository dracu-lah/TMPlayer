package com.tmplayer.desktop.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.tmplayer.data.MediaItem
import com.tmplayer.desktop.assumeShots
import com.tmplayer.ui.theme.TmMaterialTheme
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The mini player's controls fit its smallest and usual windows; pictures with `-Pshots=true`. */
@OptIn(ExperimentalTestApi::class)
class MiniControlsTest {

    private val tags = listOf("mini-expand", "mini-close", "mini-previous", "play-pause", "mini-next", "timebar")

    @Test
    fun `no two controls overlap, all are inside and big enough to hit`() {
        for ((w, h) in SIZES + listOf(320 to 180, 180 to 320, 180 to 180)) {
            for (fontScale in listOf(1f, 1.5f)) {
                for (rtl in listOf(false, true)) layout(w, h, fontScale, rtl)
            }
        }
    }

    private fun layout(w: Int, h: Int, fontScale: Float, rtl: Boolean) = runComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                TmMaterialTheme(dark = true) {
                    // Inside the theme, which sets the direction of its language itself.
                    Directed(rtl) {
                        Box(Modifier.requiredSize(w.dp, h.dp).testTag("window")) { Overlay(mini = true, playing = false) }
                    }
                }
            }
        }
        waitForIdle()
        val at = "${w}x$h x$fontScale rtl=$rtl"
        val window = onNodeWithTag("window").fetchSemanticsNode().boundsInRoot
        val boxes = tags.associateWith { onNodeWithTag(it).fetchSemanticsNode().boundsInRoot }
        for ((tag, box) in boxes) {
            assertTrue("$tag outside at $at: $box in $window", box.left >= window.left && box.top >= window.top && box.right <= window.right && box.bottom <= window.bottom)
            if (tag != "timebar") assertTrue("$tag small at $at: $box", box.width >= 40f && box.height >= 40f)
        }
        for (i in tags.indices) {
            for (j in i + 1 until tags.size) assertTrue("${tags[i]} on ${tags[j]} at $at", !boxes.getValue(tags[i]).overlaps(boxes.getValue(tags[j])))
        }
        // Right to left, the way back sits at the right.
        assertEquals(rtl, boxes.getValue("mini-expand").left > boxes.getValue("mini-close").left)
        // Paused, and still no words over the picture.
        assertEquals(0, onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `a drag that may move the window is no click`() = runComposeUiTest {
        var clicks = 0
        var starts = 0
        var steps = 0
        setContent {
            Box(Modifier.requiredSize(400.dp, 225.dp)) {
                VideoGestures(
                    onClick = { clicks++ },
                    onDoubleClick = {},
                    onRightClick = {},
                    onMouseBack = {},
                    scope = rememberCoroutineScope(),
                    canPan = { true },
                    onPanStart = { starts++ },
                    onPan = { steps++ },
                )
            }
        }
        onNodeWithTag("video").performMouseInput {
            moveTo(Offset(100f, 100f))
            press(MouseButton.Primary)
            moveTo(Offset(120f, 100f))
            moveTo(Offset(140f, 100f))
            release(MouseButton.Primary)
        }
        mainClock.advanceTimeBy(2_000)
        waitForIdle()
        assertEquals(1, starts)
        assertTrue(steps > 0)
        assertEquals(0, clicks)
    }

    /** Before and after at the three sizes: today's overlay is what a mini window draws without [mini]. */
    @Test
    fun pictures() {
        assumeShots()
        val out = File("build/mini-shots").apply { mkdirs() }
        for ((w, h) in SIZES) {
            for ((look, mini) in listOf("before" to false, "after" to true)) {
                for (state in listOf("playing", "paused", "away", "rtl")) {
                    out.resolve("$look-${w}x$h-$state.png").writeBytes(
                        shot(w, h, state == "rtl") {
                            Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                                TestPicture(w, h)
                                Overlay(mini, playing = state != "paused", visible = state != "away")
                            }
                        },
                    )
                }
            }
        }
    }

    private fun shot(w: Int, h: Int, rtl: Boolean, content: @Composable () -> Unit): ByteArray =
        ImageComposeScene(w, h, Density(1f)) {
            PlayerTheme { Directed(rtl, content) }
        }.use { scene ->
            scene.render(0)
            Thread.sleep(300)
            scene.render(500_000_000)
            Thread.sleep(200)
            scene.render(1_000_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes
        }

    @Composable
    private fun Directed(rtl: Boolean, content: @Composable () -> Unit) =
        CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr, content = content)

    /** A made up picture: sky, sun and ground, upright in a window that is. */
    @Composable
    private fun TestPicture(w: Int, h: Int) {
        Canvas(Modifier.aspectRatio(if (h > w) 9f / 16f else 16f / 9f)) {
            drawRect(Brush.verticalGradient(listOf(Color(0xFF24466E), Color(0xFFE7B27A))))
            drawCircle(Color(0xFFFFF2C4), radius = size.minDimension * 0.16f, center = Offset(size.width * 0.72f, size.height * 0.34f))
            drawRect(Color(0xFF2F5D45), topLeft = Offset(0f, size.height * 0.7f), size = Size(size.width, size.height * 0.3f))
        }
    }

    @Composable
    private fun Overlay(mini: Boolean, playing: Boolean, visible: Boolean = true) {
        Box(Modifier.fillMaxSize()) {
            PlayerOverlay(
                visible = visible,
                status = PlaybackStatus(playing = playing, opened = true, positionMs = 754_000, durationMs = 2_820_000, bufferedMs = 1_100_000),
                title = "Test picture",
                subtitle = "Sample chat",
                episodes = Episodes(previous = item(3), next = item(5)),
                tracks = emptyList(),
                downloaded = null,
                showRemaining = false,
                fullscreen = false,
                menu = null,
                ignoreClicks = false,
                miniPlayerAvailable = true,
                alwaysOnTopAvailable = true,
                fromTelegram = true,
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
                mini = mini,
            )
        }
    }

    private fun item(id: Long) = MediaItem(
        chatId = 1, messageId = id, fileId = id.toInt(), title = "Part $id", sizeBytes = 1, durationSec = 60,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0,
    )

    private companion object {
        val SIZES = listOf(400 to 225, 480 to 270, 225 to 400)
    }
}
