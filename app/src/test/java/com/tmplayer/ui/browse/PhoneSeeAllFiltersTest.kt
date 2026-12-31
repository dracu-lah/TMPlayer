package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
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
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Recently added's See all on a phone: a chip filters, Clear takes it off, and a page left forgets it. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-port-night-xhdpi")
class PhoneSeeAllFiltersTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private var chats by mutableStateOf(listOf(-1L, -2L))

    @After
    fun tearDown() {
        FormFactor.override(false)
        HomeFocusMemory.forget()
        Motion.reduced = false
    }

    private fun video(chatId: Long, n: Int, name: String) = MediaItem(
        chatId = chatId, messageId = (100 - n).toLong() * 16, fileId = n, title = name, sizeBytes = 900L * 1024 * 1024,
        durationSec = 5_000, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
        date = 1_700_000_000 - n, fileName = name,
    )

    private val watched = video(-1, 1, "Harbour walk.mp4")
    private val fresh = video(-2, 2, "Harbour talk.mp4")

    private fun open() {
        Motion.reduced = true
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize()) {
                    HomePane(
                        rows = listOf(HomeRow.Recent(listOf(watched, fresh).map { ShelfEntry.File(it) }, loaded = true, chatIds = chats, asRow = true)),
                        watch = SeriesWatch(point = { null }, finished = { it == watched }),
                        art = emptyMap(),
                        chatTitle = { "Weekend" },
                        start = 16.dp, end = 16.dp, bottom = 0.dp,
                        onRowShown = {}, onArtWanted = {}, onResume = {}, onPlay = { _, _ -> },
                        onHoldMedia = { _, _ -> }, onSeeContinue = {}, onOpenChat = {},
                        carouselOn = false,
                    )
                }
            }
        }
        rule.waitForIdle()
        press(hasText("See all"))
    }

    private fun press(node: androidx.compose.ui.test.SemanticsMatcher) {
        rule.onNode(node).performClick()
        rule.mainClock.advanceTimeBy(1_500)
        rule.waitForIdle()
    }

    private fun count(node: androidx.compose.ui.test.SemanticsMatcher) =
        rule.onAllNodes(node, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun unwatched() = press(androidx.compose.ui.test.hasAnyAncestor(hasTestTag("see-all-unwatched")) and hasText("Unwatched"))

    /** The row under the page holds both names once; the page's grid adds one for each it lists. */
    private fun listed(name: String) = count(hasText(name, substring = true)) - 1

    @Test
    fun aChipFiltersAndClearTakesItOff() {
        open()
        assertEquals(1, listed("Harbour walk"))
        unwatched()
        assertEquals(0, listed("Harbour walk"))
        assertEquals(1, listed("Harbour talk"))
        press(hasTestTag("see-all-clear"))
        assertEquals(1, listed("Harbour walk"))
    }

    @Test
    fun aPageLeftAndOpenedAgainHasNoFilter() {
        open()
        unwatched()
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.mainClock.advanceTimeBy(1_500)
        rule.waitForIdle()
        press(hasText("See all"))
        assertEquals(0, count(hasTestTag("see-all-clear")))
        assertEquals(1, listed("Harbour walk"))
    }
}
