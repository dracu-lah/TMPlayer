package com.tmplayer.desktop.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.tmplayer.player.VideoScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.ceil

class SurfaceSizeTest {
    @get:Rule
    val compose = createComposeRule()

    private fun of(w: Int, h: Int, rotate: Int = 0) = SourceSize(w, h, w, h, rotate)

    private fun copied(
        boxW: Int,
        boxH: Int,
        source: SourceSize?,
        scale: VideoScale = VideoScale.Fit,
        turn: Int = 0,
        stereo: Boolean = false,
    ): IntSize {
        val share = SurfaceSize.share(boxW, boxH, source, true, scale, turn, stereo)
        return IntSize(ceil(boxW * share - 0.001f).toInt(), ceil(boxH * share - 0.001f).toInt())
    }

    @Test
    fun theFrameIsNoLargerThanTheVideoFillsIt() {
        assertEquals(IntSize(1280, 720), copied(1920, 1080, of(1280, 720)))
        assertEquals(IntSize(1920, 1080), copied(3840, 2160, of(1920, 1080)))
        assertEquals(IntSize(1920, 1080), copied(1920, 1080, of(3840, 2160)))
        assertEquals(IntSize(1920, 1080), copied(1920, 1080, of(1920, 1080)))
    }

    @Test
    fun aSmallVideoStopsAtTheFloorForItsSubtitles() {
        assertEquals(IntSize(1280, 720), copied(1920, 1080, of(640, 360)))
        assertEquals(IntSize(1280, 720), copied(3840, 2160, of(640, 360)))
        // A window under the floor is drawn as it is.
        assertEquals(IntSize(960, 540), copied(960, 540, of(640, 360)))
    }

    @Test
    fun everyShapeKeepsEveryPixelOfTheVideoThatTheScreenShows() {
        val boxes = listOf(3840 to 2160, 2560 to 1080, 1080 to 1920, 1367 to 769)
        val videos = listOf(of(1920, 800), of(1280, 720), of(1080, 1920), SourceSize(720, 576, 1024, 576))
        for ((bw, bh) in boxes) for (video in videos) for (scale in VideoScale.entries) {
            val out = copied(bw, bh, video, scale)
            val aspect = video.displayWidth.toDouble() / video.displayHeight
            val onScreen = scale.pictureSize(bw, bh, aspect)
            val inFrame = scale.pictureSize(out.width, out.height, aspect)
            assertTrue("$bw x $bh $video $scale $out", inFrame.first >= minOf(video.width, onScreen.first) - 1)
            assertTrue("$bw x $bh $video $scale $out", inFrame.second >= minOf(video.height, onScreen.second) - 1)
        }
    }

    @Test
    fun aTurnedVideoIsMeasuredAsItIsShown() {
        assertEquals(IntSize(3414, 1920), copied(3840, 2160, of(1920, 1080, rotate = 90)))
        assertEquals(IntSize(3414, 1920), copied(3840, 2160, of(1920, 1080), turn = 270))
        assertEquals(IntSize(1920, 1080), copied(3840, 2160, of(1920, 1080, rotate = 90), turn = 90))
    }

    @Test
    fun unknownStrangeAndCopyFreeAllDrawAtFullSize() {
        val full = IntSize(3840, 2160)
        assertEquals(full, copied(3840, 2160, null))
        assertEquals(full, copied(3840, 2160, of(0, 0)))
        assertEquals(full, copied(3840, 2160, of(-5, 1080)))
        assertEquals(full, copied(3840, 2160, SourceSize(1920, 1080, 0, 0)))
        assertEquals(full, copied(3840, 2160, of(1920, 1080, rotate = 45)))
        assertEquals(full, copied(3840, 2160, of(1920, 1080), stereo = true))
        assertEquals(full, copied(3840, 2160, of(1920, 1080), VideoScale.entries.first { it.ratio != null }, turn = 90))
        assertEquals(1f, SurfaceSize.share(0, 0, of(1920, 1080), true))
        assertEquals(1f, SurfaceSize.share(3840, 2160, of(1920, 1080), false))
    }

    @Test
    fun onlyWindowsReadbackCounts() {
        assertTrue(SurfaceSize.copies(true, "OpenGL/WGL readback"))
        assertTrue(SurfaceSize.copies(true, "D3D11 readback"))
        for ((windows, surface) in listOf(true to "D3D12", true to null, true to "", false to "Metal readback", false to "OpenGL/GLX")) {
            assertEquals("$windows $surface", false, SurfaceSize.copies(windows, surface))
        }
    }

    @Test
    fun theSmallerSurfaceStillCoversTheWholeArea() {
        var measured = IntSize.Zero
        var covered = androidx.compose.ui.geometry.Rect.Zero
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.size(400.dp, 200.dp)) {
                    Box(
                        Modifier.fillMaxSize().copiedAt(0.5f)
                            .onSizeChanged { measured = it }
                            .onGloballyPositioned { covered = it.boundsInRoot() },
                    )
                }
            }
        }
        compose.waitForIdle()
        assertEquals(IntSize(200, 100), measured)
        assertEquals(androidx.compose.ui.geometry.Rect(0f, 0f, 400f, 200f), covered)
    }
}
