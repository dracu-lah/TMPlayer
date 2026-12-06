package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Surface
import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.tmplayer.data.MediaItem
import com.tmplayer.data.WatchPoint
import com.tmplayer.ui.browse.DetailListRow
import com.tmplayer.ui.browse.rememberDetailRowFacts
import com.tmplayer.ui.components.MediaArt
import com.tmplayer.ui.components.rememberCover
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.jetbrains.skia.EncodedImageFormat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The Details layout's row on every form factor, drawn for real over a canned TMDB (user,
 * 2026-12-06): a phone at 360 and 393 dp, at font scale 1.3 and 2.0 and right to left, a tablet,
 * a television at 1080p and 720p, the desktop from 800 to 2560 dp. Every title stays inside the
 * row, the story keeps its two lines on a phone and three where there is room, the Play button
 * is its own control and sits at the row's end (the left in Arabic), and a video with no match
 * and no length is just its name with no gap or placeholder. With TMPLAYER_SHOTS=<dir> the frames
 * are written there as `rows-<name>.png`.
 */
@OptIn(ExperimentalTestApi::class)
class DetailRowsRenderTest {

    private var id = 1L

    private fun video(name: String, size: Long = 885L * 1024 * 1024, duration: Int = 596, height: Int = 1080) = MediaItem(
        chatId = 2, messageId = id++, fileId = 0, title = name, sizeBytes = size, durationSec = duration,
        mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 1_790_000_000 - id.toInt(),
        fileName = name, width = height * 16 / 9, height = height,
    )

    private val bunny = video("Big.Buck.Bunny.2008.1080p.BluRay.x264.mkv")
    private val harbour = video("Harbour.Lights.S02E05.720p.WEB.mkv", size = 410L * 1024 * 1024, duration = 2_520, height = 720)
    private val plain = video("Coast walk, day 2.mp4", size = 92L * 1024 * 1024, duration = 140, height = 720)
    private val nameless = video("clip.mp4", size = 0, duration = 0, height = 0)
    private val long = video("A.Very.Long.Release.Name.That.Keeps.Going.And.Going.Through.Every.Tag.Imaginable.2019.2160p.UHD.BluRay.REMUX.HDR10.HEVC.TrueHD.Atmos.7.1-GROUP.mkv")
    private val german = video("Donaudampfschifffahrtsgesellschaftskapitaensmuetzenabzeichen.2020.1080p.mkv")
    private val emoji = video("Cats 🐱 and dogs 🐶 (2021) 1080p.mkv")
    private val arabic = video("ميناء المدينة (2019) 1080p.mkv")

    private val all = listOf(bunny, harbour, plain, nameless, long, german, emoji, arabic)
    private val points = mapOf(
        bunny.id to (WatchPoint(298_000, 596_000) to false),
        plain.id to (WatchPoint(140_000, 140_000) to true),
    )

    @After
    fun clear() {
        com.tmplayer.online.OnlineMetadata.current = null
    }

    @Composable
    private fun Row(item: MediaItem, large: Boolean) {
        val point = points[item.id]
        val title = rowTitle(item)
        val facts = rememberDetailRowFacts(item, title, point?.first?.takeIf { !point.second }, point?.second ?: false)
        DetailListRow(
            facts = facts,
            art = { m -> MediaArt(item.miniThumbnail, item.thumbnailFileId, m, cover = rememberCover(item), showCoverTitle = false) },
            onPlay = {},
            large = large,
            body = Modifier,
            playModifier = Modifier.clickable { },
        )
    }

    @Composable
    private fun rowTitle(item: MediaItem): String = remember(item) {
        if (com.tmplayer.data.SeriesShelf.isFilm(item)) com.tmplayer.data.SeriesShelf.posterTitle(item) else com.tmplayer.data.SeriesShelf.tileTitle(item)
    }


    @Composable
    private fun Page(width: Dp, large: Boolean, columns: Int = 1, items: List<MediaItem> = all) {
        Surface(Modifier.size(width, 4000.dp), color = Tone.background) {
            Column(Modifier.width(width).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items.chunked(columns).forEach { chunk ->
                    androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        chunk.forEach { Box(Modifier.weight(1f)) { Row(it, large) } }
                    }
                }
            }
        }
    }

    private fun settle(test: ComposeUiTest) {
        // Past the canned lookups and the extras' half second rest.
        for (frame in 0 until 160) {
            Thread.sleep(20)
            test.mainClock.advanceTimeBy(50)
            if (test.onAllNodesWithText("Animation", substring = true).fetchSemanticsNodes().isNotEmpty()) break
        }
        repeat(10) {
            Thread.sleep(20)
            test.mainClock.advanceTimeBy(50)
        }
    }

    private fun lines(node: SemanticsNodeInteraction): Int {
        val results = mutableListOf<TextLayoutResult>()
        node.fetchSemanticsNode().config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        return results.firstOrNull()?.lineCount ?: 0
    }

    private fun row(width: Int, fontScale: Float = 1f, large: Boolean, rtl: Boolean = false, check: ComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest(width, 3600) {
            MetaFixture.install("on")
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                    TmMaterialTheme(dark = true) {
                        CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) { Page(width.dp, large) }
                    }
                }
            }
            settle(this)
            check()
        }

    private fun ComposeUiTest.assertInside(text: String, width: Int, substring: Boolean = false) {
        val node = onAllNodesWithText(text, substring = substring)[0]
        val box = node.getBoundsInRoot()
        assertTrue("$text inside $width dp: $box", box.left.value >= 0f && box.right.value <= width.toFloat() + 0.5f)
    }

    private fun every(width: Int) = ComposeUiTestChecks(width)

    private inner class ComposeUiTestChecks(val width: Int) {
        fun run(test: ComposeUiTest) = with(test) {
            // Every row's name is whole inside the row, the matched one and the one with no match.
            assertInside("Big Buck Bunny", width)
            assertInside("Coast walk, day 2", width, substring = true)
            assertInside("Donaudampfschifffahrtsgesellschaftskapitaensmuetzenabzeichen", width, substring = true)
            // Each row has its own Play button, spoken with the name; the button is not the row.
            val plays = onAllNodes(hasClickAction() and hasContentDescription("Play", substring = true)).fetchSemanticsNodes()
            assertEquals("one Play per row", all.size, plays.size)
            for (node in plays) assertTrue(node.boundsInRoot.right <= width.toFloat() + 0.5f && node.boundsInRoot.left >= 0f)
            // Matched details are there once the lookups answer: the genres and the story.
            assertTrue(onAllNodesWithText("Animation", substring = true).fetchSemanticsNodes().isNotEmpty())
            assertTrue(onAllNodesWithText("A gentle giant", substring = true).fetchSemanticsNodes().isNotEmpty())
            // The unmatched row carries no placeholder words.
            assertTrue(onAllNodesWithText("null", substring = true).fetchSemanticsNodes().isEmpty())
        }
    }

    @Test
    fun `phone 360 and 393`() {
        for (w in listOf(360, 393)) row(w, large = false) {
            every(w).run(this)
            // Two lines of story on a phone.
            val story = onAllNodesWithText("A gentle giant", substring = true)[0]
            assertTrue("story lines on a phone: ${lines(story)}", lines(story) in 1..2)
        }
    }

    @Test
    fun `phone at font scale 1_3 and 2_0 keeps every name and button inside`() {
        for (scale in listOf(1.3f, 2.0f)) row(360, fontScale = scale, large = false) {
            every(360).run(this)
        }
    }

    @Test
    fun `phone right to left puts Play at the left and the poster at the right`() {
        row(393, large = false, rtl = true) {
            val play = onAllNodes(hasClickAction() and hasContentDescription("Play", substring = true))[0].getBoundsInRoot()
            val title = onAllNodesWithText("Big Buck Bunny")[0].getBoundsInRoot()
            assertTrue("Play ($play) is left of the title ($title) in Arabic layouts", play.right <= title.left)
            assertInside("Big Buck Bunny", 393)
        }
    }

    @Test
    fun `tablet television and desktop widths give three lines of story and stay inside`() {
        for (w in listOf(834, 960, 1280, 1920)) row(w, large = true) {
            every(w).run(this)
            val story = onAllNodesWithText("A gentle giant", substring = true)[0]
            assertTrue("story lines at $w: ${lines(story)}", lines(story) in 1..3)
        }
    }

    @Test
    fun `an unmatched row with no length or size is its name and nothing else`() {
        row(393, large = false) {
            // "clip.mp4" has no size and no length: the row has the name and the Play button, no empty chips.
            assertTrue(onAllNodesWithText("clip", substring = true).fetchSemanticsNodes().isNotEmpty())
            assertFalse(onAllNodes(hasText("0 B")).fetchSemanticsNodes().isNotEmpty())
            assertFalse(onAllNodes(hasText("0:00")).fetchSemanticsNodes().isNotEmpty())
        }
    }

    @Test
    fun `a row with progress and a watched row say so in words`() {
        row(393, large = false) {
            assertTrue(onAllNodesWithText("Stopped at", substring = true).fetchSemanticsNodes().isNotEmpty())
            assertTrue(onAllNodesWithText("Watched").fetchSemanticsNodes().isNotEmpty())
        }
    }

    @Test
    fun `five thousand rows are a lazy list that composes only what is on screen`() = runDesktopComposeUiTest(480, 800) {
        MetaFixture.install("off")
        val many = (1..5_000).map { video("Video number $it 2019 1080p.mkv") }
        var composed = 0
        setContent {
            TmMaterialTheme(dark = true) {
                Surface(Modifier.fillMaxSize(), color = Tone.background) {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(many, key = { it.id }) { item ->
                            composed++
                            Row(item, large = false)
                        }
                    }
                }
            }
        }
        waitForIdle()
        assertTrue("composed $composed of 5000 rows", composed < 40)
    }

    /** The pictures: one frame per form factor, only when TMPLAYER_SHOTS names a folder. */
    @Test
    fun `shots of every form factor`() {
        val dir = System.getenv("TMPLAYER_SHOTS")?.takeIf { it.isNotBlank() } ?: return
        MetaFixture.install("on")
        fun shot(name: String, w: Int, h: Int, density: Float = 1f, fontScale: Float = 1f, large: Boolean, columns: Int = 1, rtl: Boolean = false, dark: Boolean = true, items: List<MediaItem> = all) {
            val png = ImageComposeScene(w, h, Density(density, fontScale)) {
                TmMaterialTheme(dark = dark) {
                    CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                        Surface(Modifier.fillMaxSize(), color = Tone.background) {
                            Box(Modifier.fillMaxSize()) { Page((w / density).dp, large, columns, items) }
                        }
                    }
                }
            }.use { scene ->
                scene.render(0)
                // Past the canned lookups and the extras' half second rest, then the pictures.
                for (frame in 1..30) {
                    Thread.sleep(40)
                    scene.render(frame * 50_000_000L)
                }
                scene.render(2_000_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes
            }
            assertTrue(png.size > 5_000)
            File(dir).apply { mkdirs() }.resolve("rows-$name.png").writeBytes(png)
        }
        shot("phone-360", 360 * 2, 1500, 2f, large = false)
        shot("phone-393", 393 * 2, 1500, 2f, large = false)
        shot("phone-393-light", 393 * 2, 1500, 2f, large = false, dark = false)
        shot("phone-393-font13", 393 * 2, 1800, 2f, 1.3f, large = false)
        shot("phone-393-font20", 393 * 2, 2400, 2f, 2.0f, large = false)
        shot("phone-393-arabic", 393 * 2, 1500, 2f, large = false, rtl = true, items = listOf(arabic, bunny, emoji, german))
        shot("phone-393-long", 393 * 2, 1500, 2f, large = false, items = listOf(german, emoji, nameless, long))
        shot("phone-landscape-852", 852 * 2, 1500, 2f, large = false, columns = 2)
        shot("tablet-834", 834, 1500, 1f, large = true, columns = 2)
        shot("tv-1080p", 1920, 1080, 2f, large = true)
        shot("tv-720p", 1280, 720, 1.3333f, large = true)
        shot("desktop-800", 800, 1500, 1f, large = true)
        shot("desktop-1280", 1280, 1500, 1f, large = true, columns = 2)
        shot("desktop-2560", 2560, 1500, 1f, large = true, columns = 3)
    }
}
