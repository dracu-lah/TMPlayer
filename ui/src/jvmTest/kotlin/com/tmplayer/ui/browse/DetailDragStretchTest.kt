package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DetailAction
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.ShelfEntry
import com.tmplayer.ui.components.COLLAPSING_TOP_BAR_TAG
import com.tmplayer.ui.components.LocalFloatingChromeOverride
import com.tmplayer.ui.components.SLIDE_UP_PAGE_TAG
import com.tmplayer.ui.components.SlideUpPage
import com.tmplayer.ui.components.SlideUpPageState
import com.tmplayer.ui.components.rememberSlideUpPageState
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Verifies gentle art over-stretch during downward sheet pull on detail and series pages (T3.29):
 * top-center anchored scale `1f + dragFraction * 0.08f` with zero recomposition during drag,
 * `1f` when motion is off, and no sheet pull when dragging on [CollapsingTopBar] mid-list.
 */
class DetailDragStretchTest {

    @get:Rule
    val compose = createComposeRule()

    @After
    fun tearDown() {
        Motion.reduced = false
        Motion.lowEnd = false
        Motion.television = false
    }

    private fun sampleVideo(captionLines: Int = 6): MediaItem =
        MediaItem(
            chatId = 5L,
            messageId = 88L,
            fileId = 0,
            title = "Harbour Morning",
            sizeBytes = 640L * 1024 * 1024,
            durationSec = 3_200,
            mimeType = "video/mp4",
            thumbnailFileId = 0,
            miniThumbnail = null,
            date = 1_710_000_000,
            fileName = "Harbour.Morning.2024.1080p.mp4",
            width = 1920,
            height = 1080,
            caption = List(captionLines) { "Note $it describing the coastal morning voyage." }.joinToString("\n"),
        )

    private val rows = listOf(
        DetailRow(DetailAction.Play, "Play", TmIcons.Play, onSelect = {}),
        DetailRow(DetailAction.Download, "Download", TmIcons.Download, onSelect = {}),
    )

    private fun currentArtScaleAndTop(): Triple<Float, Float, Float> {
        val coords = compose.onNodeWithTag(DETAIL_ART_LAYER_TAG, useUnmergedTree = true)
            .fetchSemanticsNode()
            .layoutInfo
            .coordinates
        val w = coords.size.width.toFloat()
        val h = coords.size.height.toFloat()
        val topLeft = coords.localToRoot(Offset.Zero)
        val topRight = coords.localToRoot(Offset(w, 0f))
        val topCenter = coords.localToRoot(Offset(w * 0.5f, 0f))
        val bottomCenter = coords.localToRoot(Offset(w * 0.5f, h))
        val scaleX = (topRight.x - topLeft.x) / w
        val scaleY = (bottomCenter.y - topCenter.y) / h
        return Triple(scaleX, scaleY, topCenter.y)
    }

    @Test
    fun detailBackdropOverStretchesAnchoredAtTopCenterDuringDragWithZeroRecomposition() {
        lateinit var sheetState: SlideUpPageState
        var detailCompositions = 0

        compose.setContent {
            TmMaterialTheme(dark = true) {
                CompositionLocalProvider(LocalFloatingChromeOverride provides true) {
                    Box(Modifier.size(360.dp, 640.dp)) {
                        sheetState = rememberSlideUpPageState(onDismiss = {})
                        SlideUpPage(onDismiss = {}, state = sheetState) {
                            SideEffect { detailCompositions++ }
                            MediaDetailScreen(
                                item = sampleVideo(captionLines = 40),
                                chatTitle = "Archive",
                                watched = null,
                                finished = false,
                                rows = rows,
                                onClose = {},
                                bookmarks = (1..10).map { n ->
                                    com.tmplayer.data.Bookmark(5L, 88L, n.toLong(), n * 60_000L, "Scene $n")
                                },
                                onOpenBookmark = {},
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }
        compose.waitForIdle()

        val (restScaleX, restScaleY, restTopY) = currentArtScaleAndTop()
        assertEquals(1f, restScaleX, 0.001f)
        assertEquals(1f, restScaleY, 0.001f)
        assertEquals(0f, restTopY, 0.5f)

        val compositionsBeforeDrag = detailCompositions

        // Pull down ~15% of sheet height and hold before releasing.
        compose.onNodeWithTag(SLIDE_UP_PAGE_TAG).performTouchInput {
            down(Offset(180f, 120f))
            moveTo(Offset(180f, 150f), delayMillis = 100L)
            moveTo(Offset(180f, 235f), delayMillis = 220L)
            advanceEventTime(120L)
        }

        val dragFraction = sheetState.dragFraction
        assertTrue("expected active drag fraction > 0.10, got $dragFraction", dragFraction > 0.10f)
        val expectedScale = 1f + dragFraction * ART_DRAG_OVERSTRETCH
        val (dragScaleX, dragScaleY, dragTopY) = currentArtScaleAndTop()
        assertEquals(expectedScale, dragScaleX, 0.002f)
        assertEquals(expectedScale, dragScaleY, 0.002f)
        assertEquals("art top-center stays anchored to the moving sheet top", sheetState.currentTranslationY(), dragTopY, 0.5f)
        assertEquals("drag updates graphicsLayer without recomposing detail content", compositionsBeforeDrag, detailCompositions)

        // Release below close threshold: springs back to 1f.
        compose.onNodeWithTag(SLIDE_UP_PAGE_TAG).performTouchInput { up() }
        compose.waitForIdle()
        val (settledScaleX, settledScaleY, _) = currentArtScaleAndTop()
        assertEquals(1f, settledScaleX, 0.001f)
        assertEquals(1f, settledScaleY, 0.001f)

        // Scroll mid-list until CollapsingTopBar shows; dragging down on CollapsingTopBar must not pull sheet.
        val verticalScroller = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        val scrollBy = checkNotNull(compose.onNode(verticalScroller).fetchSemanticsNode().config[SemanticsActions.ScrollBy].action)
        compose.runOnIdle { scrollBy(0f, 700f) }
        compose.waitForIdle()
        compose.onNodeWithTag(COLLAPSING_TOP_BAR_TAG).performTouchInput {
            down(Offset(180f, 28f))
            moveTo(Offset(180f, 160f), delayMillis = 180L)
            up()
        }
        compose.waitForIdle()
        assertEquals(0f, sheetState.dragFraction, 0.001f)
    }

    @Test
    fun seriesBackdropOverStretchesOnDragAndReducedMotionStaysAtScaleOne() {
        val episodes = (1..6).map { n ->
            sampleVideo().copy(
                messageId = 500L + n,
                title = "Harbour.Lights.S01E%02d.1080p.mkv".format(n),
                fileName = "Harbour.Lights.S01E%02d.1080p.mkv".format(n),
            )
        }
        val show = (SeriesShelf.arrange(episodes).first() as ShelfEntry.Show).series
        lateinit var sheetState: SlideUpPageState

        compose.setContent {
            TmMaterialTheme(dark = true) {
                CompositionLocalProvider(LocalFloatingChromeOverride provides true) {
                    Box(Modifier.size(360.dp, 640.dp)) {
                        sheetState = rememberSlideUpPageState(onDismiss = {})
                        SlideUpPage(onDismiss = {}, state = sheetState) {
                            SeriesPanel(
                                series = show,
                                watch = SeriesWatch.None,
                                onPlay = {},
                                onBack = {},
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithTag(SLIDE_UP_PAGE_TAG).performTouchInput {
            down(Offset(180f, 100f))
            moveTo(Offset(180f, 130f), delayMillis = 100L)
            moveTo(Offset(180f, 215f), delayMillis = 200L)
            advanceEventTime(120L)
        }
        val expectedSeriesScale = 1f + sheetState.dragFraction * ART_DRAG_OVERSTRETCH
        val (seriesScaleX, seriesScaleY, _) = currentArtScaleAndTop()
        assertTrue(sheetState.dragFraction > 0.10f)
        assertEquals(expectedSeriesScale, seriesScaleX, 0.002f)
        assertEquals(expectedSeriesScale, seriesScaleY, 0.002f)

        // Flip Reduce motion on while dragged: over-stretch drops immediately to 1f.
        Motion.reduced = true
        compose.waitForIdle()
        val (reducedScaleX, reducedScaleY, _) = currentArtScaleAndTop()
        assertEquals(1f, reducedScaleX, 0.001f)
        assertEquals(1f, reducedScaleY, 0.001f)

        compose.onNodeWithTag(SLIDE_UP_PAGE_TAG).performTouchInput { up() }
        compose.waitForIdle()
    }
}
