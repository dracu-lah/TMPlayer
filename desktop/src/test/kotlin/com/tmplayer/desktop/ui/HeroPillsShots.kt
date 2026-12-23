package com.tmplayer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FeaturedPick
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ShelfEntry
import com.tmplayer.ui.browse.SeriesWatch
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import java.io.File
import kotlin.time.Duration.Companion.minutes
import org.junit.Test

/** The desktop carousel's pills with the second page part filled, into design/hero-pills-2026-12-23/. */
@OptIn(ExperimentalTestApi::class)
class HeroPillsShots {

    private val picks = (0..4).map { at ->
        val name = "Clip.$at.mp4"
        FeaturedPick(
            ShelfEntry.File(
                MediaItem(
                    chatId = 2, messageId = 10L + at, fileId = 0, title = name, sizeBytes = 100L * 1024 * 1024,
                    durationSec = 5400, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
                    date = 1_780_000_000 - at, fileName = name,
                ),
            ),
        )
    }

    @Test
    fun desktop() = runComposeUiTest(testTimeout = 5.minutes) {
        Motion.reduced = false
        mainClock.autoAdvance = false
        var shown = androidx.compose.runtime.mutableStateOf(true)
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                TmMaterialTheme(dark = true) {
                    if (shown.value) {
                        Box(Modifier.size(1280.dp, 480.dp).background(Tone.background)) {
                            FeaturedCarousel(
                                picks = picks, height = 480.dp, side = 32.dp, watch = SeriesWatch.None,
                                chatTitle = { "Film Club" }, onPlay = {}, onDetails = {},
                            )
                        }
                    }
                }
            }
        }
        mainClock.advanceTimeBy(Motion.HeroAdvanceMs + 1_000)
        mainClock.advanceTimeBy(Motion.HeroAdvanceMs / 2)
        val file = File("../design/hero-pills-2026-12-23/desktop.png").absoluteFile
        file.parentFile?.mkdirs()
        javax.imageio.ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", file)
        shown.value = false
        mainClock.advanceTimeByFrame()
        mainClock.autoAdvance = true
        waitForIdle()
    }
}
