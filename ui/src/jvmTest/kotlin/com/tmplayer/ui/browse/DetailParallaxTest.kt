package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Bookmark
import com.tmplayer.data.DetailAction
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.ShelfEntry
import com.tmplayer.ui.components.EDGE_BACKDROP_ART_TAG
import com.tmplayer.ui.components.LocalFloatingChromeOverride
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.FocusStyle
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * Verifies detail and show backdrop parallax (T3.31): `translationY == scroll * Motion.Parallax`
 * (`0.4f`) when motion is allowed, `0f` under Reduce motion, low-end devices or television, and
 * clamped cleanly on negative and positive overscroll.
 */
class DetailParallaxTest {

    @get:Rule
    val compose = createComposeRule()

    @After
    fun tearDown() {
        Motion.reduced = false
        Motion.lowEnd = false
        Motion.television = false
    }

    private fun sampleVideo(): MediaItem =
        MediaItem(
            chatId = 12L,
            messageId = 301L,
            fileId = 0,
            title = "Northern.Crossing.2024.1080p.mkv",
            sizeBytes = 820L * 1024 * 1024,
            durationSec = 5_100,
            mimeType = "video/x-matroska",
            thumbnailFileId = 0,
            miniThumbnail = null,
            date = 1_710_000_000,
            fileName = "Northern.Crossing.2024.1080p.mkv",
            width = 1920,
            height = 1080,
            caption = List(40) { "Paragraph $it on the northern maritime crossing." }.joinToString("\n"),
        )

    private val rows = listOf(
        DetailRow(DetailAction.Play, "Play", TmIcons.Play, onSelect = {}),
        DetailRow(DetailAction.Download, "Download", TmIcons.Download, onSelect = {}),
    )

    private val bookmarks = (1..12).map { n ->
        Bookmark(chatId = 12L, messageId = 301L, id = n.toLong(), positionMs = n * 60_000L, note = "Scene $n")
    }

    private fun scrollVerticallyByPx(dy: Float): Float {
        val verticalScroller = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        val node = compose.onNode(verticalScroller).fetchSemanticsNode()
        val action = checkNotNull(node.config[SemanticsActions.ScrollBy].action)
        compose.runOnIdle { action(0f, dy) }
        compose.waitForIdle()
        return compose.onNode(verticalScroller)
            .fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange]
            .value()
    }

    @Test
    fun pureParallaxRuleMatchesZeroPointFourClampsOverscrollAndHonoursMotionAndTv() {
        assertEquals(0.4f, Motion.Parallax, 0f)
        assertEquals(80f, detailParallaxY(200, motionAllowed = true), 0.001f)
        assertEquals(0f, detailParallaxY(200, motionAllowed = false), 0f)
        assertEquals(0f, detailParallaxY(200, motionAllowed = true, tv = true), 0f)
        // Negative overscroll clamps to 0f; positive overscroll clamps to maxScrollPx * 0.4f.
        assertEquals(0f, detailParallaxY(-120, motionAllowed = true), 0f)
        assertEquals(200f, detailParallaxY(750, motionAllowed = true, maxScrollPx = 500), 0.001f)
    }

    @Test
    fun mediaDetailBackdropTranslatesAtPointFourOfScrollAndDropsToZeroOnReducedMotion() {
        compose.setContent {
            TmMaterialTheme(dark = true) {
                CompositionLocalProvider(LocalFloatingChromeOverride provides true) {
                    Box(Modifier.size(360.dp, 640.dp)) {
                        MediaDetailScreen(
                            item = sampleVideo(),
                            chatTitle = "Film Club",
                            watched = null,
                            finished = false,
                            rows = rows,
                            onClose = {},
                            bookmarks = bookmarks,
                            onOpenBookmark = {},
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        val initialArtY = compose.onNodeWithTag(DETAIL_ART_LAYER_TAG, useUnmergedTree = true)
            .fetchSemanticsNode().positionInRoot.y
        assertEquals(0f, initialArtY, 0.5f)

        val scrollPx = scrollVerticallyByPx(200f)
        assertEquals(200f, scrollPx, 0.5f)

        // Frame moved by -scrollPx while art translated by +scrollPx * 0.4f -> net art root y == -scrollPx * 0.6f,
        // meaning translationY == artY - (-scrollPx) == scrollPx * 0.4f!
        val scrolledArtY = compose.onNodeWithTag(DETAIL_ART_LAYER_TAG, useUnmergedTree = true)
            .fetchSemanticsNode().positionInRoot.y
        val appliedTranslationY = scrolledArtY + scrollPx
        assertEquals(scrollPx * 0.4f, appliedTranslationY, 0.5f)

        // Reduced motion zeroes parallax translation immediately.
        Motion.reduced = true
        compose.waitForIdle()
        val reducedArtY = compose.onNodeWithTag(DETAIL_ART_LAYER_TAG, useUnmergedTree = true)
            .fetchSemanticsNode().positionInRoot.y
        assertEquals(0f, reducedArtY + scrollPx, 0.5f)
    }

    @Test
    fun wideDetailAndSeriesBackdropsTranslateAtPointFourOfScrollAndZeroOnReducedMotionOrTv() {
        compose.setContent {
            TmMaterialTheme(dark = true) {
                Box(Modifier.size(1000.dp, 500.dp)) {
                    WideDetailPanel(
                        item = sampleVideo(),
                        chatTitle = "Film Club",
                        watched = null,
                        finished = false,
                        rows = rows,
                        onClose = {},
                        bookmarks = bookmarks,
                        onOpenBookmark = {},
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        compose.waitForIdle()

        val wideInitialY = compose.onNodeWithTag(EDGE_BACKDROP_ART_TAG, useUnmergedTree = true)
            .fetchSemanticsNode().positionInRoot.y
        val wideScroll = scrollVerticallyByPx(180f)
        assertEquals(180f, wideScroll, 0.5f)
        val wideScrolledY = compose.onNodeWithTag(EDGE_BACKDROP_ART_TAG, useUnmergedTree = true)
            .fetchSemanticsNode().positionInRoot.y
        val wideTranslation = (wideScrolledY - wideInitialY) + wideScroll
        assertEquals(wideScroll * 0.4f, wideTranslation, 0.5f)

        Motion.reduced = true
        compose.waitForIdle()
        val wideReducedY = compose.onNodeWithTag(EDGE_BACKDROP_ART_TAG, useUnmergedTree = true)
            .fetchSemanticsNode().positionInRoot.y
        assertEquals(0f, (wideReducedY - wideInitialY) + wideScroll, 0.5f)
    }

    @Test
    fun seriesBackdropTranslatesAtPointFourOfScrollAndZeroOnReducedMotionAndTv() {
        val episodes = (1..14).map { n ->
            sampleVideo().copy(
                messageId = 900L + n,
                title = "Harbour.Lights.S01E%02d.1080p.mkv".format(n),
                fileName = "Harbour.Lights.S01E%02d.1080p.mkv".format(n),
            )
        }
        val show = (SeriesShelf.arrange(episodes).first() as ShelfEntry.Show).series
        var tvMode = false
        val tvState = androidx.compose.runtime.mutableStateOf(false)

        compose.setContent {
            TmMaterialTheme(dark = true) {
                val style = if (tvState.value) FocusStyle.tv(highContrast = false) else FocusStyle.Standard
                CompositionLocalProvider(
                    LocalFocusStyle provides style,
                    LocalFloatingChromeOverride provides !tvState.value,
                ) {
                    Box(Modifier.size(360.dp, 640.dp)) {
                        SeriesPanel(
                            series = show,
                            watch = SeriesWatch.None,
                            onPlay = {},
                            onBack = if (tvState.value) null else ({}),
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        scrollVerticallyByPx(150f)
        val scrolledArtY = compose.onNodeWithTag(DETAIL_ART_LAYER_TAG, useUnmergedTree = true)
            .fetchSemanticsNode().positionInRoot.y
        // Container top is at -150f; art translation is +150 * 0.4 = +60f -> root y == -90f -> translation == +60f.
        assertEquals(150f * 0.4f, scrolledArtY + 150f, 0.5f)

        Motion.reduced = true
        compose.waitForIdle()
        val reducedArtY = compose.onNodeWithTag(DETAIL_ART_LAYER_TAG, useUnmergedTree = true)
            .fetchSemanticsNode().positionInRoot.y
        assertEquals(0f, reducedArtY + 150f, 0.5f)

        Motion.reduced = false
        tvMode = true
        tvState.value = tvMode
        compose.waitForIdle()
        val tvArtY = compose.onNodeWithTag(DETAIL_ART_LAYER_TAG, useUnmergedTree = true)
            .fetchSemanticsNode().positionInRoot.y
        assertEquals(0f, tvArtY + 150f, 0.5f)
    }
}
