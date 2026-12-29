package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeRow
import com.tmplayer.data.MediaItem
import com.tmplayer.data.Series
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.ShelfEntry
import com.tmplayer.i18n.L
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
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
}
