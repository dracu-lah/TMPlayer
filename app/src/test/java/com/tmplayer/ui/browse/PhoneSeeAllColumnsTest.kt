package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeRow
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ShelfEntry
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Recently added's See all on a phone has as many posters across as a chat's grid: three, not two. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-port-night-xhdpi")
class PhoneSeeAllColumnsTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val chatId = -7_025L

    @After
    fun tearDown() {
        FormFactor.override(false)
        HomeFocusMemory.forget()
        Motion.reduced = false
    }

    private fun film(n: Int) = "Harbour${'a' + n} (2019).mp4".let { name ->
        MediaItem(
            chatId = chatId, messageId = (100 - n).toLong() * 16, fileId = n + 1, title = name, sizeBytes = 900L * 1024 * 1024,
            durationSec = 5_000, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
            date = 1_700_000_000 - n, fileName = name,
        )
    }

    @Test
    fun threeAcross() {
        Motion.reduced = true
        val rows = listOf<HomeRow>(
            HomeRow.Recent((0..2).map { ShelfEntry.File(film(it)) }, loaded = true, chatIds = listOf(chatId), asRow = true),
        )
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize()) {
                    HomePane(
                        rows = rows,
                        watch = SeriesWatch(point = { null }, finished = { false }),
                        art = emptyMap(),
                        chatTitle = { "Harbour" },
                        start = 16.dp, end = 16.dp, bottom = 0.dp,
                        onRowShown = {}, onArtWanted = {}, onResume = {}, onPlay = { _, _ -> },
                        onHoldMedia = { _, _ -> }, onSeeContinue = {}, onOpenChat = {},
                        carouselOn = false,
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.onNode(hasText("See all")).performClick()
        rule.mainClock.advanceTimeBy(1_500)
        rule.waitForIdle()
        // The page's tiles lie over the row's own: the lowest node of each name is the grid's.
        val tops = (0..2).map { n ->
            rule.onAllNodes(hasText("Harbour${'a' + n}", substring = true), useUnmergedTree = true).fetchSemanticsNodes().last().positionInRoot.y
        }
        // Within a dp or two of one another: the tile under the focus is drawn a pixel off.
        assertTrue("one line of three, got $tops", tops.max() - tops.min() < 8f)
    }
}
