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
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeRow
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.AddedChats
import com.tmplayer.data.AddedChoice
import com.tmplayer.data.AddedMode
import com.tmplayer.data.ChatGate
import com.tmplayer.data.LibraryIndex
import com.tmplayer.data.PlayPolicy
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.VideoSort
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Before
import java.util.Calendar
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

/** Recently added's See all: the New releases chip and the remembered Release date order. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-port-night-xhdpi")
class PhoneSeeAllReleaseTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val year = Calendar.getInstance().get(Calendar.YEAR)

    private fun video(n: Int, name: String) = MediaItem(
        chatId = -1, messageId = (100 - n).toLong() * 16, fileId = n, title = name, sizeBytes = 900L * 1024 * 1024,
        durationSec = 5_000, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
        date = (System.currentTimeMillis() / 1000).toInt() - n, fileName = name,
    )

    // The older release arrived last.
    private val old = video(1, "Harbour walk 1990.mp4")
    private val new = video(2, "Harbour talk $year.mp4")

    private val settings get() = SettingsStore(rule.activity)

    @Before
    fun index() {
        PlayPolicy.storeBuild = false
        ChatGate.set(setOf(-1L))
        AddedChats.set(AddedChoice(AddedMode.All))
        LibraryIndex.note(listOf(old, new))
        runBlocking { settings.setRecentSort(VideoSort.Newest) }
    }

    @After
    fun tearDown() {
        runBlocking { settings.setRecentSort(VideoSort.Newest) }
        PlayPolicy.storeBuild = false
        ChatGate.set(null)
        FormFactor.override(false)
        HomeFocusMemory.forget()
        Motion.reduced = false
    }

    private fun open(shelf: List<MediaItem> = listOf(old, new), feed: RowFeed? = null, chrome: androidx.compose.ui.unit.Dp = 0.dp) {
        Motion.reduced = true
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize()) {
                    androidx.compose.runtime.CompositionLocalProvider(com.tmplayer.ui.components.LocalBottomChrome provides chrome) {
                    HomePane(
                        rows = listOf(HomeRow.Recent(shelf.map { ShelfEntry.File(it) }, loaded = true, chatIds = listOf(-1L), asRow = true)),
                        feedOf = { feed },
                        watch = SeriesWatch(point = { null }, finished = { false }),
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
        }
        rule.waitForIdle()
        press(hasText("See all"))
    }

    private fun press(node: androidx.compose.ui.test.SemanticsMatcher) {
        rule.onNode(node).performClick()
        settle()
    }

    private fun settle() {
        rule.mainClock.advanceTimeBy(1_500)
        rule.waitForIdle()
    }

    private fun count(node: androidx.compose.ui.test.SemanticsMatcher) =
        rule.onAllNodes(node, useUnmergedTree = true).fetchSemanticsNodes().size

    /** The row under the page holds both names once; the page's grid adds one for each it lists. */
    private fun listed(name: String) = count(hasText(name, substring = true)) - 1

    /** How far along its line the page's tile for [name] stands; the page's lies lower than the row's under it. */
    private fun place(name: String) = rule.onAllNodes(hasText(name, substring = true), useUnmergedTree = true)
        .fetchSemanticsNodes().map { it.boundsInRoot }.maxBy { it.top }.left

    @Test
    fun theChipKeepsNewReleasesAlone() {
        open()
        press(androidx.compose.ui.test.hasAnyAncestor(hasTestTag("see-all-fresh")) and hasText("New releases"))
        rule.waitUntil(5_000) { listed("Harbour talk") == 1 }
        assertEquals(0, listed("Harbour walk"))
        press(hasTestTag("see-all-clear"))
        assertEquals(1, listed("Harbour walk"))
    }

    /** A page read after the chip went on is asked of the index, so its new releases count. */
    @Test
    fun newReleasesOfThePagesJustReadCountTowardsTheScreenful() {
        var reads = 0
        val shelf = (1..8).map { SeeAllFixture.plain(-1, it) }
        val older = (1..200).map { video(20 + it, "Harbour day ${'a' + it / 26}${'a' + it % 26} $year.mp4") }
        // As the app: a page's videos are in the index once it has been read.
        val feed = SeeAllFixture.feed(SeeAllFixture.row(shelf, listOf(-1L)), older, before = { LibraryIndex.note(older.drop(2 * reads++).take(2)) })
        open(shelf, feed)
        press(androidx.compose.ui.test.hasAnyAncestor(hasTestTag("see-all-fresh")) and hasText("New releases"))
        // Past the first go of pages: either more are still coming, or the page has given up.
        rule.waitUntil(5_000) {
            feed.state.value.resting || feed.state.value.entries.count { (it as ShelfEntry.File).item.title.startsWith("Harbour day") } >= 20
        }
        org.junit.Assert.assertFalse("rests at Keep looking though matches arrived", feed.state.value.resting)
    }

    @Test
    fun theReleaseDateOrderIsThereWhenThePageOpensAgain() {
        runBlocking { settings.setRecentSort(VideoSort.Released) }
        open()
        rule.waitUntil(5_000) { count(hasText("Release date, newest first", substring = true)) == 1 && place("Harbour talk") < place("Harbour walk") }
    }

    /** By release date no page joins under a finger: more is read only when asked. */
    @Test
    fun inReleaseDateOrderScrollingReadsNothingMore() {
        runBlocking { settings.setRecentSort(VideoSort.Released) }
        var reads = 0
        val shelf = (1..8).map { SeeAllFixture.plain(-1, it) }
        val older = (1..200).map { SeeAllFixture.plain(-1, 20 + it) }
        open(shelf, SeeAllFixture.feed(SeeAllFixture.row(shelf, listOf(-1L)), older, before = { reads++ }))
        settle()
        assertEquals("one go of pages", 6, reads)
        repeat(8) {
            rule.onAllNodes(isRoot()).onFirst().performTouchInput { swipeUp() }
            settle()
        }
        assertEquals(1, count(hasText("Keep looking")))
        assertEquals(6, reads)
    }

    private fun releases(count: Int) = (1..count).map { video(20 + it, "Harbour day ${'a' + it / 26}${'a' + it % 26} $year.mp4") }

    /** Cards that go in above what stood first leave an unscrolled page at its top. */
    @Test
    fun theReleaseDateOrderStaysAtTheTopAsItsPagesArrive() {
        runBlocking { settings.setRecentSort(VideoSort.Released) }
        var reads = 0
        val shelf = (1..8).map { SeeAllFixture.plain(-1, it) }
        val older = releases(60)
        val feed = SeeAllFixture.feed(SeeAllFixture.row(shelf, listOf(-1L)), older, page = 10, before = { LibraryIndex.note(older.drop(10 * reads++).take(10)) })
        open(shelf, feed)
        rule.waitUntil(5_000) { feed.state.value.entries.size > 60 && !feed.state.value.loading }
        settle()
        // The dated videos lead this order, and the page was never scrolled.
        // The dates are read off the test's clock.
        rule.waitUntil(5_000) { rule.onNode(hasText("Harbour day ab", substring = true), useUnmergedTree = true).isDisplayed() }
    }

    /** The app's bar covers the foot of Home: the Sort and filter card ends above it, Done in reach. */
    private fun sortCardEndsAboveTheBar() {
        open(chrome = 100.dp)
        press(hasTestTag("see-all-sort"))
        val done = rule.onNode(hasText("Done")).fetchSemanticsNode().boundsInRoot.bottom
        val root = rule.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().boundsInRoot.bottom
        val bar = with(rule.density) { 100.dp.toPx() }
        assertTrue("Done ends at $done, under the bar at ${root - bar}", done <= root - bar)
    }

    @Test
    fun theSortCardEndsAboveTheBottomBar() = sortCardEndsAboveTheBar()

    @Test
    @Config(qualifiers = "w640dp-h360dp-land-night-xhdpi", fontScale = 2f)
    fun theSortCardEndsAboveTheBottomBarOnASmallScreenSidewaysWithLargeText() = sortCardEndsAboveTheBar()

    @Test
    fun thePlayBuildOffersNoChipAndReadsTheKeptOrderAsNewestAdded() {
        runBlocking { settings.setRecentSort(VideoSort.Released) }
        PlayPolicy.storeBuild = true
        open()
        assertEquals(0, count(hasTestTag("see-all-fresh")))
        assertTrue(place("Harbour walk") < place("Harbour talk"))
    }
}
