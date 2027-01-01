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
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeRow
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ShelfEntry
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import kotlinx.coroutines.CompletableDeferred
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

    /** RowFeed.STEPS, which a test outside its module cannot name. */
    private val STEPS = 6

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

    private fun open(
        feed: RowFeed? = null,
        shelf: List<MediaItem> = listOf(watched, fresh),
        seen: (MediaItem) -> Boolean = { it == watched },
        font: Float = 1f,
    ) {
        Motion.reduced = true
        rule.setContent {
            val base = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(base.density, font),
            ) {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize()) {
                    HomePane(
                        rows = listOf(SeeAllFixture.row(shelf, chats)),
                        watch = SeriesWatch(point = { null }, finished = seen),
                        feedOf = { feed },
                        art = emptyMap(),
                        chatTitle = { if (it == -1L) "Weekend" else "Garden club" },
                        start = 16.dp, end = 16.dp, bottom = 0.dp,
                        onRowShown = {}, onArtWanted = {}, onResume = {}, onPlay = { _, _ -> },
                        onHoldMedia = { _, _ -> }, onSeeContinue = {}, onOpenChat = {},
                        carouselOn = false,
                    )
                }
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
    fun atTheLargestFontTheTitleWrapsWholeWithAFilterOn() {
        open(font = 2f)
        unwatched()
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        // The page's title is drawn after the Home row's own, which lies under it.
        val titles = rule.onAllNodes(hasText("Recently added", substring = true), useUnmergedTree = true)
        titles[titles.fetchSemanticsNodes().lastIndex].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val title = layouts.single()
        val words = title.layoutInput.text.text
        assertEquals("cut short", false, title.isLineEllipsized(title.lineCount - 1))
        for (line in 1 until title.lineCount) assertEquals("broken inside a word", ' ', words[title.getLineStart(line) - 1])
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

    private val older = (1..200).map { SeeAllFixture.plain(-1, 10 + it) }
    private val seenShelf = listOf(SeeAllFixture.plain(-1, 1), SeeAllFixture.plain(-1, 2))

    private fun openFeed(before: suspend () -> Unit = {}, more: List<MediaItem> = older) {
        chats = listOf(-1L)
        open(SeeAllFixture.feed(SeeAllFixture.row(seenShelf, chats), more, before = before), seenShelf, seen = { true })
    }

    private fun said(text: String) = count(hasText(text, substring = true))

    @Test
    fun aFilteredPageReadsOneGoThenOffersKeepLooking() {
        var reads = 0
        openFeed(before = { reads++ })
        val opened = reads
        unwatched()
        val stopped = reads
        assertEquals(STEPS, stopped - opened)
        assertEquals(1, said("read so far fits"))
        assertEquals(1, said("Clear filters"))
        press(hasText("Keep looking"))
        assertEquals(STEPS, reads - stopped)
        assertEquals(1, said("read so far fits"))
    }

    @Test
    fun allReadAndNothingFitsSaysSoWithoutKeepLooking() {
        openFeed(more = older.take(4))
        unwatched()
        assertEquals(1, said("No video in your chats fits these filters."))
        assertEquals(0, said("Keep looking"))
        press(hasText("Clear filters"))
        assertEquals(0, said("No video in your chats"))
    }

    @Test
    fun whileStillReadingNothingIsSaid() {
        val held = CompletableDeferred<Unit>()
        openFeed(before = { held.await() })
        unwatched()
        assertEquals(0, said("fits"))
        assertEquals(0, said("Keep looking"))
        held.complete(Unit)
    }

    @Test
    fun aFailedReadKeepsTryAgain() {
        openFeed(before = { throw java.io.IOException("offline") })
        unwatched()
        assertEquals(1, said("Try again"))
        assertEquals(0, said("fits"))
    }

    @Test
    fun kidsLockWithAChatChosenEmptiesThePageAtOnce() {
        open()
        press(hasTestTag("see-all-sort"))
        press(hasText("Chat"))
        press(hasText("Garden club") and androidx.compose.ui.test.hasClickAction())
        assertEquals(1, listed("Harbour talk"))
        assertEquals(0, listed("Harbour walk"))
        press(hasText("Done"))
        // The lock hides the chosen chat: its videos go at once, and its name with them.
        rule.runOnUiThread { chats = listOf(-1L) }
        rule.waitForIdle()
        assertEquals(0, listed("Harbour talk"))
        assertEquals(0, said("Garden club"))
    }
}
