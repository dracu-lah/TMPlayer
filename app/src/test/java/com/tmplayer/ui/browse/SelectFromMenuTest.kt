package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.tmplayer.data.AccountStamp
import com.tmplayer.data.Accounts
import com.tmplayer.data.FormFactor
import com.tmplayer.data.GoneReason
import com.tmplayer.data.HomeRow
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MessageLookup
import com.tmplayer.data.Series
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.ShelfEntry
import com.tmplayer.i18n.L
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A phone's held menu starts multi select, on a show's page and on Home's shelves. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class SelectFromMenuTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private var metadata: OnlineMetadata? = null

    @Before
    fun setUp() {
        FormFactor.override(false)
        Motion.reduced = true
        metadata = OnlineMetadata.current
        OnlineMetadata.current = null
    }

    @After
    fun tearDown() {
        HomeFocusMemory.forget()
        Motion.reduced = false
        OnlineMetadata.current = metadata
    }

    private fun video(n: Int, name: String, saveable: Boolean = true) = MediaItem(
        chatId = 7, messageId = n.toLong(), fileId = n, title = name, sizeBytes = 400_000_000, durationSec = 2600,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1000 - n, fileName = name, canBeSaved = saveable,
    )

    private fun settle() {
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
    }

    private fun tap(text: String) {
        rule.onAllNodes(hasText(text, substring = true))[0].performTouchInput { click() }
        settle()
    }

    private fun hold(text: String) {
        rule.onAllNodes(hasText(text, substring = true))[0].performTouchInput { longClick() }
        settle()
    }

    /**
     * The selection bar floats over the list's foot, and a row under it takes no touch: the bar's button
     * does. Scrolls to the end, where the list's own room for the bar holds the last episode above it.
     */
    private fun clearOfBar(text: String) {
        rule.onNode(hasScrollToIndexAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 10_000f) }
        settle()
        val row = rule.onAllNodes(hasText(text, substring = true))[0].fetchSemanticsNode().boundsInRoot
        val bar = count(1).fetchSemanticsNodes().single().boundsInRoot
        assertTrue("$text is above the bar: $row, $bar", row.center.y < bar.top - row.height / 2)
    }

    private fun count(n: Int) = rule.onAllNodes(hasText(L.messages.gridSelectedCount(n)))

    private fun download() = rule.onAllNodesWithContentDescription(L.gridDownloadSelected)

    private fun openShow(videos: List<MediaItem>, played: MutableList<MediaItem>, closed: MutableList<Unit>) {
        val series: Series = SeriesShelf.arrange(videos).filterIsInstance<ShelfEntry.Show>().single().series
        rule.setContent {
            TMPlayerTheme {
                SeriesOpened(
                    series = series,
                    watch = SeriesWatch(point = { null }, finished = { false }),
                    onPlay = { played += it },
                    onDismiss = { closed += Unit },
                    onDownload = null,
                    chatTitle = "Shows",
                )
            }
        }
        settle()
    }

    @Test
    fun `an episode's menu starts selecting, taps tick, and Back leaves the selection before the page`() {
        val played = mutableListOf<MediaItem>()
        val closed = mutableListOf<Unit>()
        // The second episode was posted twice: one line, one tick.
        openShow(
            listOf(video(1, "Harbour.Notes.S01E01.mkv"), video(2, "Harbour.Notes.S01E02.1080p.mkv"), video(3, "Harbour.Notes.S01E02.720p.mkv")),
            played, closed,
        )
        hold("S1 E1")
        tap(L.gridSelectVideos)
        count(1).assertCountEquals(1)
        download().assertCountEquals(1)
        clearOfBar("S1 E2")
        tap("S1 E2")
        count(2).assertCountEquals(1)
        tap("S1 E2")
        count(1).assertCountEquals(1)
        // While selecting, a hold opens no menu.
        hold("S1 E2")
        rule.onAllNodes(hasText(L.seriesMarkThrough)).assertCountEquals(0)
        // The page is a window of its own: Back is its dialog's.
        @Suppress("DEPRECATION")
        org.robolectric.shadows.ShadowDialog.getShownDialogs().last { it.isShowing }.let { rule.runOnUiThread { it.onBackPressed() } }
        settle()
        count(1).assertCountEquals(0)
        org.junit.Assert.assertTrue("the page stays", closed.isEmpty())
        org.junit.Assert.assertTrue("nothing played while ticking", played.isEmpty())
    }

    @Test
    fun `episodes of a chat that restricts saving can be ticked, with no download`() {
        openShow(listOf(video(1, "Harbour.Notes.S01E01.mkv", false), video(2, "Harbour.Notes.S01E02.mkv", false)), mutableListOf(), mutableListOf())
        hold("S1 E1")
        tap(L.gridSelectVideos)
        count(1).assertCountEquals(1)
        download().assertCountEquals(0)
    }

    @Test
    fun `a shelf video ticked from its menu stays ticked after it leaves the shelf`() {
        val picking = HomePicking()
        val videos = listOf(video(1, "Alpha.mp4"), video(2, "Bravo.mp4"), video(3, "Charlie.mp4"))
        fun row(list: List<MediaItem>) = listOf<HomeRow>(HomeRow.Chat(7, "Shows", list.map { ShelfEntry.File(it) }, loaded = true))
        val rows = mutableStateOf(row(videos))
        val held = mutableListOf<MediaItem>()
        val played = mutableListOf<MediaItem>()
        rule.setContent {
            TMPlayerTheme {
                CompositionLocalProvider(LocalHomePicking provides picking) {
                    Box(Modifier.fillMaxSize()) {
                        HomePane(
                            rows = rows.value,
                            watch = SeriesWatch(point = { null }, finished = { false }),
                            art = emptyMap(),
                            chatTitle = { "Shows" },
                            start = 16.dp, end = 16.dp, bottom = 0.dp,
                            onRowShown = {}, onArtWanted = {}, onResume = {}, onPlay = { item, _ -> played += item },
                            onHoldMedia = { item, _ -> held += item }, onSeeContinue = {}, onOpenChat = {},
                            carouselOn = false,
                        )
                        Box(Modifier.align(Alignment.BottomCenter)) {
                            HomePickBar(picking, rows.value, emptyMap(), { "Shows" }, onMore = {}, onMessage = {})
                        }
                    }
                }
            }
        }
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Alpha", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        settle()
        hold("Alpha")
        // The hold still asks for the menu, and that menu alone offers Select.
        org.junit.Assert.assertEquals(listOf(videos[0]), held)
        org.junit.Assert.assertNull(picking.selectOf(videos[1]))
        rule.runOnIdle { picking.selectOf(videos[0])!!.invoke() }
        settle()
        count(1).assertCountEquals(1)
        tap("Bravo")
        count(2).assertCountEquals(1)
        org.junit.Assert.assertTrue(played.isEmpty())
        rule.runOnIdle { rows.value = row(videos.drop(1)) }
        settle()
        count(2).assertCountEquals(1)
        download().assertCountEquals(1)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        settle()
        count(2).assertCountEquals(0)
    }

    @Test
    fun `Select all on another season adds to the ticks`() {
        openShow(
            listOf(video(1, "Harbour.Notes.S01E01.mkv"), video(2, "Harbour.Notes.S02E01.mkv"), video(3, "Harbour.Notes.S02E02.mkv")),
            mutableListOf(), mutableListOf(),
        )
        tap("Season 1")
        hold("S1 E1")
        tap(L.gridSelectVideos)
        tap("Season 2")
        rule.onAllNodesWithContentDescription(L.messages.gridSelectAllShown(2))[0].performTouchInput { click() }
        settle()
        count(3).assertCountEquals(1)
    }

    @Test
    fun `an episode ticked as one copy is not ticked again as another`() {
        val series = SeriesShelf.arrange(listOf(video(1, "Harbour.Notes.S01E01.1080p.mkv"), video(2, "Harbour.Notes.S01E01.720p.mkv"), video(3, "Harbour.Notes.S01E02.mkv")))
            .filterIsInstance<ShelfEntry.Show>().single().series
        val copies = series.episodes.first { it.copies.size == 2 }.copies
        val ticked = mapOf(copies[1].id to Picked(copies[1], "Shows"))
        val all = withEpisodes(ticked, listOf(Picked(copies[0], "Shows")), series.episodes)
        org.junit.Assert.assertEquals(setOf(copies[1].id), all.keys)
    }

    @Test
    fun `a record's stub is asked for again before it downloads`() = kotlinx.coroutines.runBlocking {
        val cut = listOf(video(1, "Night.Train.mkv.001"), video(2, "Night.Train.mkv.002"))
        val real = mapOf(1L to cut[0], 3L to video(3, "Kept.Close.mp4", saveable = false))
        val fresh = freshPicks(
            listOf(stub(1, "Night.Train.mkv.001"), stub(3, "Kept.Close.mp4"), stub(4, "Deleted.mp4")).map { Picked(it, "Shows") },
            lookup = { asked ->
                real[asked.messageId]?.let { com.tmplayer.data.MessageLookup.Found(it) }
                    ?: com.tmplayer.data.MessageLookup.Gone(com.tmplayer.data.GoneReason.NotVideo)
            },
            pieces = { cut },
        )
        org.junit.Assert.assertEquals(listOf(2, false), listOf(fresh[0].item.pieces.size, fresh[1].item.canBeSaved))
        org.junit.Assert.assertEquals(2, fresh.size)
    }

    private fun stub(n: Int, name: String) = video(n, name).copy(date = 0)

    private fun picks(vararg items: MediaItem) = items.map { Picked(it, "Shows") }

    @Test
    fun `a profile switched during the lookups queues nothing`() = kotlinx.coroutines.runBlocking {
        val turn = Class.forName("com.tmplayer.data.ProfileTurn")
        val set = turn.getMethod("setNow", AccountStamp::class.java)
        val instance = turn.getField("INSTANCE").get(null)
        val before = Accounts.stamp
        val asked = mutableListOf<Long>()
        val queued = mutableListOf<List<Picked>>()
        try {
            downloadPicks(
                picks(*(1..9).map { stub(it, "Clip $it.mp4") }.toTypedArray()),
                say = {},
                lookup = {
                    asked += it.messageId
                    set.invoke(instance, AccountStamp(before.generation + 1, "other"))
                    MessageLookup.Found(video(it.messageId.toInt(), it.fileName))
                },
                queue = { queued += it; null },
            )
        } finally {
            set.invoke(instance, before)
        }
        assertEquals(emptyList<List<Picked>>(), queued)
        assertTrue("no more is asked: $asked", asked.size <= 3)
    }

    @Test
    fun `an unanswered lookup stops the asking and says it is preparing`() = kotlinx.coroutines.runBlocking {
        var asked = 0
        val said = mutableListOf<String>()
        var queued = 0
        downloadPicks(
            picks(*(1..20).map { stub(it, "Clip $it.mp4") }.toTypedArray()),
            say = { said += it },
            lookup = { asked++; MessageLookup.Unreachable },
            queue = { queued = it.size; null },
        )
        assertTrue("asked for $asked", asked <= 3)
        assertEquals(20, queued)
        assertEquals(listOf(L.commonLoading), said)
    }

    @Test
    fun `offline no piece of a cut video is queued alone`() = kotlinx.coroutines.runBlocking {
        // A stub with no answer, and a listed piece whose search has none.
        for (piece in listOf(stub(1, "Night.Train.mkv.001"), video(1, "Night.Train.mkv.001"))) {
            val queued = mutableListOf<String>()
            val said = mutableListOf<String>()
            downloadPicks(
                picks(piece, video(5, "Whole.mp4")),
                say = { said += it },
                lookup = { MessageLookup.Unreachable },
                pieces = { null },
                queue = { list -> queued += list.map { it.item.fileName }; null },
            )
            assertEquals(listOf("Whole.mp4"), queued)
            assertEquals(L.accountsResetOffline, said.last())
        }
    }

    @Test
    fun `ticked videos that were all deleted say so`() = kotlinx.coroutines.runBlocking {
        val said = mutableListOf<String>()
        downloadPicks(
            picks(stub(1, "A.mp4"), stub(2, "B.mp4")),
            say = { said += it },
            lookup = { MessageLookup.Gone(GoneReason.Deleted) },
            queue = { error("nothing to queue") },
        )
        assertEquals(L.continueGoneLeftYourLists(2), said.last())
    }

    @Test
    fun `Back on See all leaves the selection before the page`() {
        val picking = HomePicking()
        val videos = (1..30).map { video(it, "Clip $it.mp4") }
        val rows = listOf<HomeRow>(HomeRow.Recent(videos.map { ShelfEntry.File(it) }, loaded = true, chatIds = listOf(7L)))
        rule.setContent {
            TMPlayerTheme {
                CompositionLocalProvider(LocalHomePicking provides picking) {
                    Box(Modifier.fillMaxSize()) {
                        HomePane(
                            rows = rows,
                            watch = SeriesWatch(point = { null }, finished = { false }),
                            art = emptyMap(),
                            chatTitle = { "Shows" },
                            start = 16.dp, end = 16.dp, bottom = 0.dp,
                            onRowShown = {}, onArtWanted = {}, onResume = {}, onPlay = { _, _ -> },
                            onHoldMedia = { _, _ -> }, onSeeContinue = {}, onOpenChat = {},
                            carouselOn = false,
                        )
                        Box(Modifier.align(Alignment.BottomCenter)) {
                            HomePickBar(picking, rows, emptyMap(), { "Shows" }, onMore = {}, onMessage = {})
                        }
                    }
                }
            }
        }
        settle()
        rule.runOnIdle { picking.tick(Picked(videos[0], "Shows")) }
        settle()
        tap(L.homeSeeAll)
        org.junit.Assert.assertNotNull("See all is open", picking.seeAll)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        settle()
        org.junit.Assert.assertFalse(picking.picks.on)
        org.junit.Assert.assertNotNull("the page stays", picking.seeAll)
    }
}
