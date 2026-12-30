package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FeaturedPick
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ShelfEntry
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * A phone's carousel never rests between two pages. A turn cut off because Home stopped being in
 * front (the notification shade, a dialog) left a sliver of the slide before beside the side rail.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w873dp-h393dp-land-night-440dpi")
class FeaturedCarouselRestTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val picks = listOf("First.Clip.2019.mp4", "Second.Clip.2020.mp4", "Third.Clip.2021.mp4").mapIndexed { at, name ->
        FeaturedPick(
            ShelfEntry.File(
                MediaItem(
                    chatId = 7, messageId = 10L + at, fileId = 0, title = name, sizeBytes = 100L * 1024 * 1024,
                    durationSec = 5400, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
                    date = 1_780_000_000 - at, fileName = name,
                ),
            ),
        )
    }

    /** The start edge of the page that speaks for itself, the one the carousel calls current. */
    private fun edge(): Float =
        rule.onNode(hasContentDescription("Clip", substring = true), useUnmergedTree = true).getUnclippedBoundsInRoot().left.value

    @Test
    fun `a turn cut off half way still lands on a page`() {
        var active by mutableStateOf(true)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            TMPlayerTheme {
                FeaturedCarousel(
                    picks = picks, height = 260.dp, under = 0.dp, start = 16.dp, end = 16.dp,
                    watch = SeriesWatch(point = { null }, finished = { false }), chatTitle = { "Weekend" },
                    active = active, onPlay = { _, _ -> }, onDetails = {},
                )
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        assertEquals(0f, edge(), 0.5f)
        // To the first frames of the turn.
        var frames = 0
        while (abs(edge()) < 1f && frames++ < Motion.HeroAdvanceMs * 2 / 16) rule.mainClock.advanceTimeByFrame()
        assertTrue("a turn began", abs(edge()) >= 1f)
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        active = false
        rule.mainClock.advanceTimeBy(3_000)
        assertEquals(0f, edge(), 0.5f)
    }
}
