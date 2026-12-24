package com.tmplayer.ui.browse

import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DetailAction
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.ShelfEntry
import com.tmplayer.i18n.L
import com.tmplayer.ui.components.COLLAPSING_TOP_BAR_HAIRLINE_TAG
import com.tmplayer.ui.components.COLLAPSING_TOP_BAR_TAG
import com.tmplayer.ui.components.COLLAPSING_TOP_BAR_TITLE_TAG
import com.tmplayer.ui.components.LocalFloatingChromeOverride
import com.tmplayer.ui.components.LocalTopChromeInsetsOverride
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.FocusStyle
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Verifies [com.tmplayer.ui.components.CollapsingTopBar] on detail and show pages (T3.28):
 * hidden at rest, shown once scrolled past the art, single-line ellipsized, never clipped under
 * the status bar, clear of floating Back and top-end Cast/Close in LTR and RTL, and absent on TV.
 */
class DetailCollapsingTopBarTest {

    @get:Rule
    val compose = createComposeRule()

    @After
    fun tearDown() {
        Motion.reduced = false
        Motion.television = false
    }

    private fun longCaption(): String =
        List(45) { "Line $it with detailed production notes so the page scrolls well past its hero art." }.joinToString("\n")

    private fun sampleVideo(title: String): MediaItem =
        MediaItem(
            chatId = 11L,
            messageId = 201L,
            fileId = 0,
            title = title,
            sizeBytes = 920L * 1024 * 1024,
            durationSec = 5_400,
            mimeType = "video/x-matroska",
            thumbnailFileId = 0,
            miniThumbnail = null,
            date = 1_710_000_000,
            fileName = "$title.mkv",
            width = 1920,
            height = 1080,
            caption = longCaption(),
        )

    private val detailRows = listOf(
        DetailRow(DetailAction.Play, "Play", TmIcons.Play, onSelect = {}),
        DetailRow(DetailAction.MarkWatched, "Mark as watched", TmIcons.Check, onSelect = {}),
        DetailRow(DetailAction.AddWatchLater, "Add to Watch later", TmIcons.Clock, onSelect = {}),
        DetailRow(DetailAction.Download, "Download", TmIcons.Download, onSelect = {}),
    )

    private val bookmarks = (1..12).map { n ->
        com.tmplayer.data.Bookmark(
            chatId = 11L,
            messageId = 201L,
            id = n.toLong(),
            positionMs = n * 60_000L,
            note = "Chapter $n harbour sequence",
        )
    }

    private val verticalScroller = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)

    /** Taps the cut synopsis where it stands, as a finger does, and checks that it opened. */
    private fun openSynopsisByTap() {
        val words = compose.onNodeWithText("Line 0", substring = true)
        val cut = words.fetchSemanticsNode().size.height
        words.performClick()
        compose.waitForIdle()
        val whole = words.fetchSemanticsNode().size.height
        assertTrue("a tap opens the synopsis: $cut before, $whole after", whole > cut * 2)
    }

    private fun scrollVerticallyByPx(dy: Float) {
        val node = compose.onNode(verticalScroller).fetchSemanticsNode()
        val action = checkNotNull(node.config[SemanticsActions.ScrollBy].action)
        compose.runOnIdle { action(0f, dy) }
    }

    @Test
    fun mediaDetailCollapsingTopBarIsHiddenAtRestShownPastArtNeverUnderStatusBarAndClearInLtrAndRtl() {
        val longTitle = "The Extraordinary Voyage Across Seven Stormy Northern Archipelagos"
        val video = sampleVideo(longTitle)
        var direction by mutableStateOf(LayoutDirection.Ltr)
        val statusBarHeight = 28.dp

        compose.setContent {
            TmMaterialTheme(dark = true) {
                CompositionLocalProvider(
                    LocalFloatingChromeOverride provides true,
                    LocalTopChromeInsetsOverride provides WindowInsets(top = statusBarHeight),
                    LocalLayoutDirection provides direction,
                ) {
                    Box(Modifier.size(360.dp, 640.dp)) {
                        MediaDetailScreen(
                            item = video,
                            chatTitle = "Film Club",
                            watched = null,
                            finished = false,
                            rows = detailRows,
                            onClose = {},
                            bookmarks = bookmarks,
                            onOpenBookmark = {},
                            modifier = Modifier.fillMaxSize(),
                            topEndAction = {
                                PageDiscButton(
                                    TmIcons.Cast,
                                    "Cast",
                                    onClick = {},
                                    prominent = true,
                                )
                            },
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        // Hidden at rest, while floating Back and Cast are already in place below the status bar.
        compose.onNodeWithTag(COLLAPSING_TOP_BAR_TAG).assertDoesNotExist()
        val initialBackBounds = compose.onNodeWithContentDescription(L.commonBack).fetchSemanticsNode().boundsInRoot
        assertTrue("floating Back (${initialBackBounds.top}) sits below 28 dp status bar", initialBackBounds.top >= 28f)

        openSynopsisByTap()
        // The words alone are capped, so the bookmarks are what lets the page scroll past its art.
        val reach = compose.onNode(verticalScroller).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].maxValue()
        assertTrue("the page ($reach) must be able to scroll past its 324 dp art", reach > 324f)

        // Scroll past the art: CollapsingTopBar fades in while Back stays at the exact same bounds.
        scrollVerticallyByPx(700f)
        compose.waitForIdle()

        compose.onNodeWithTag(COLLAPSING_TOP_BAR_TAG).assertIsDisplayed()
        compose.onNodeWithTag(COLLAPSING_TOP_BAR_TITLE_TAG).assertIsDisplayed()
        compose.onNodeWithTag(COLLAPSING_TOP_BAR_HAIRLINE_TAG).assertIsDisplayed()

        val scrolledBackBounds = compose.onNodeWithContentDescription(L.commonBack).fetchSemanticsNode().boundsInRoot
        assertEquals("floating Back stays in place on scroll", initialBackBounds, scrolledBackBounds)

        val titleNode = compose.onNodeWithTag(COLLAPSING_TOP_BAR_TITLE_TAG).fetchSemanticsNode()
        val castBounds = compose.onNodeWithContentDescription("Cast").fetchSemanticsNode().boundsInRoot
        val titleBounds = titleNode.boundsInRoot

        // Title is never clipped under the 28 dp status bar.
        assertTrue(
            "title top (${titleBounds.top}) must sit below 28 dp status bar",
            titleBounds.top >= 28f,
        )

        // Single-line and ellipsized on overflow.
        val layouts = mutableListOf<TextLayoutResult>()
        assertEquals(true, titleNode.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts))
        assertEquals(1, layouts.single().lineCount)
        assertTrue(layouts.single().hasVisualOverflow)

        // LTR: clear of floating Back on the left and Cast on the right.
        assertFalse(titleBounds.overlaps(scrolledBackBounds))
        assertFalse(titleBounds.overlaps(castBounds))
        assertTrue(titleBounds.left >= scrolledBackBounds.right + 11.5f)
        assertTrue(titleBounds.right <= castBounds.left - 11.5f)

        // RTL: Back mirrors to right, Cast mirrors to left; title clears both without overlap.
        direction = LayoutDirection.Rtl
        compose.waitForIdle()
        val rtlBack = compose.onNodeWithContentDescription(L.commonBack).fetchSemanticsNode().boundsInRoot
        val rtlCast = compose.onNodeWithContentDescription("Cast").fetchSemanticsNode().boundsInRoot
        val rtlTitle = compose.onNodeWithTag(COLLAPSING_TOP_BAR_TITLE_TAG).fetchSemanticsNode().boundsInRoot
        assertTrue("RTL title top (${rtlTitle.top}) sits below status bar", rtlTitle.top >= 28f)
        assertFalse(rtlTitle.overlaps(rtlBack))
        assertFalse(rtlTitle.overlaps(rtlCast))
        assertTrue(rtlTitle.right <= rtlBack.left - 11.5f)
        assertTrue(rtlTitle.left >= rtlCast.right + 11.5f)

        // Scrolling back to the top hides CollapsingTopBar again.
        scrollVerticallyByPx(-1_000f)
        compose.waitForIdle()
        compose.onNodeWithTag(COLLAPSING_TOP_BAR_TAG).assertDoesNotExist()
    }

    /** Nothing of the one row (DR-1) lies over the words under it. */
    @Test
    fun synopsisOpensByTapUnderTheOneRowOnAPhoneAndADesktop() {
        var upright by mutableStateOf(true)
        compose.setContent {
            androidx.compose.runtime.key(upright) {
                TmMaterialTheme(dark = true) {
                    CompositionLocalProvider(
                        LocalFloatingChromeOverride provides true,
                        LocalUprightRowOverride provides upright,
                    ) {
                        Box(Modifier.size(360.dp, 640.dp)) {
                            MediaDetailScreen(
                                item = sampleVideo("Harbour Chronicles"),
                                chatTitle = "Film Club",
                                watched = null,
                                finished = false,
                                rows = detailRows + DetailRow(DetailAction.Share, "Share", TmIcons.Check, onSelect = {}),
                                onClose = {},
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        openSynopsisByTap()
        upright = false
        compose.waitForIdle()
        openSynopsisByTap()
    }

    private data class Shape(
        val width: Int,
        val height: Int,
        val scale: Float = 1f,
        val rtl: Boolean = false,
        val long: Boolean = false,
        val tail: Boolean = false,
        val tag: String = "en",
    )

    /**
     * On a phone the title never rests under the round Back and Cast: the bar is there from the
     * moment the title reaches their lower edge, on a page too short to scroll its art away too.
     */
    @Test
    fun barFollowsTheTitleOnShortAndLongPagesAtEveryShape() {
        var shape by mutableStateOf(Shape(360, 640))
        compose.setContent {
            androidx.compose.runtime.key(shape) {
                val s = com.tmplayer.i18n.Translator.load(shape.tag)
                TmMaterialTheme(dark = true) {
                    CompositionLocalProvider(
                        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(1f, shape.scale),
                        com.tmplayer.ui.i18n.LocalStrings provides s,
                        LocalFloatingChromeOverride provides true,
                        LocalUprightRowOverride provides true,
                        LocalTopChromeInsetsOverride provides WindowInsets(top = 28),
                        LocalLayoutDirection provides if (shape.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                    ) {
                        Box(Modifier.size(shape.width.dp, shape.height.dp).testTag("page")) {
                            MediaDetailScreen(
                                item = sampleVideo(if (shape.long) "The Extraordinary Voyage Across Seven Stormy Northern Archipelagos" else "Harbour Notes"),
                                chatTitle = "Film Club",
                                watched = null,
                                finished = false,
                                rows = detailRows,
                                onClose = {},
                                bookmarks = if (shape.tail) bookmarks else emptyList(),
                                onOpenBookmark = {},
                                modifier = Modifier.fillMaxSize(),
                                topEndAction = { PageDiscButton(TmIcons.Cast, "Cast", onClick = {}, prominent = true) },
                            )
                        }
                    }
                }
            }
        }
        val shapes = listOf(
            Shape(360, 640),
            Shape(360, 640, long = true),
            Shape(360, 640, tail = true),
            Shape(360, 640, long = true, scale = 1.3f, tag = "de"),
            Shape(360, 640, long = true, scale = 2f),
            Shape(360, 640, rtl = true, tag = "ar"),
            Shape(360, 640, tag = "de"),
            Shape(360, 800, tag = "de"),
            Shape(320, 568, scale = 2f, long = true),
            Shape(740, 360),
            Shape(740, 360, scale = 2f, long = true, rtl = true, tag = "ar"),
        )
        val pictures = mapOf(Shape(360, 640, tag = "de") to "page-end-360-de", Shape(360, 640, rtl = true, tag = "ar") to "page-end-360-ar-rtl")
        for (case in shapes) {
            shape = case
            compose.waitForIdle()
            val back = com.tmplayer.i18n.Translator.load(case.tag).commonBack
            fun bar() = compose.onAllNodes(androidx.compose.ui.test.hasTestTag(COLLAPSING_TOP_BAR_TAG)).fetchSemanticsNodes().isNotEmpty()
            fun check() {
                val button = compose.onNodeWithContentDescription(back).fetchSemanticsNode().boundsInRoot
                val title = compose.onAllNodes(
                    SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading) and
                        SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription),
                ).fetchSemanticsNodes().single().positionInRoot.y
                if (title < button.bottom - 1f) assertTrue("$case: title at $title under the buttons (${button.bottom}) with no bar", bar())
            }
            assertFalse("$case: hidden at rest", bar())
            // The synopsis opened by a tap, as when the fault was seen.
            if (case.height == 640 && case.width == 360 && !case.tail) openSynopsisByTap()
            check()
            // Every stretch of the way, then the end.
            repeat(20) {
                scrollVerticallyByPx(20f)
                compose.waitForIdle()
                check()
            }
            scrollVerticallyByPx(5_000f)
            compose.waitForIdle()
            check()
            if (case == Shape(360, 640)) {
                val reach = compose.onNode(verticalScroller).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].maxValue()
                println("short page reaches $reach")
                assertTrue("$case: the bar is there at the end ($reach)", bar())
            }
            pictures[case]?.let { name ->
                val bitmap = compose.onNodeWithTag("page").captureToImage().asSkiaBitmap()
                val data = org.jetbrains.skia.Image.makeFromBitmap(bitmap).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!
                java.io.File("../design/detail-row-2026-12-24", "$name.png").writeBytes(data.bytes)
            }
            scrollVerticallyByPx(-5_000f)
            compose.waitForIdle()
            assertFalse("$case: hidden again at the top", bar())
        }
    }

    @Test
    fun seriesShowsCollapsingTopBarPastArtClearOfBackInLtrAndRtl() {
        val episodes = (1..14).map { n ->
            sampleVideo("Chronicles.of.the.Long.Northern.Coastline.S01E%02d.1080p.WEB-DL".format(n)).copy(
                messageId = 300L + n,
                fileName = "Chronicles.of.the.Long.Northern.Coastline.S01E%02d.1080p.WEB-DL.mkv".format(n),
            )
        }
        val show = (SeriesShelf.arrange(episodes).first() as ShelfEntry.Show).series
        var direction by mutableStateOf(LayoutDirection.Ltr)

        compose.setContent {
            TmMaterialTheme(dark = true) {
                CompositionLocalProvider(
                    LocalFloatingChromeOverride provides true,
                    LocalLayoutDirection provides direction,
                ) {
                    Box(Modifier.size(360.dp, 640.dp)) {
                        SeriesPanel(
                            series = show,
                            watch = SeriesWatch.None,
                            onPlay = {},
                            onBack = {},
                            barInsets = WindowInsets(top = 24.dp),
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithTag(COLLAPSING_TOP_BAR_TAG).assertDoesNotExist()
        val seriesBackBefore = compose.onNodeWithContentDescription(L.seriesBack).fetchSemanticsNode().boundsInRoot

        scrollVerticallyByPx(800f)
        compose.waitForIdle()

        compose.onNodeWithTag(COLLAPSING_TOP_BAR_TAG).assertIsDisplayed()
        val seriesBackAfter = compose.onNodeWithContentDescription(L.seriesBack).fetchSemanticsNode().boundsInRoot
        val seriesTitle = compose.onNodeWithTag(COLLAPSING_TOP_BAR_TITLE_TAG).fetchSemanticsNode().boundsInRoot
        assertEquals(seriesBackBefore, seriesBackAfter)
        assertTrue(seriesTitle.top >= 24f)
        assertFalse(seriesTitle.overlaps(seriesBackAfter))
        assertTrue(seriesTitle.left >= seriesBackAfter.right + 11.5f)

        direction = LayoutDirection.Rtl
        compose.waitForIdle()
        val rtlSeriesBack = compose.onNodeWithContentDescription(L.seriesBack).fetchSemanticsNode().boundsInRoot
        val rtlSeriesTitle = compose.onNodeWithTag(COLLAPSING_TOP_BAR_TITLE_TAG).fetchSemanticsNode().boundsInRoot
        assertFalse(rtlSeriesTitle.overlaps(rtlSeriesBack))
        assertTrue(rtlSeriesTitle.right <= rtlSeriesBack.left - 11.5f)
    }

    @Test
    fun wideDetailShowsCollapsingTopBarOnceScrolledPastHeroArt() {
        compose.setContent {
            TmMaterialTheme(dark = true) {
                Box(Modifier.size(1000.dp, 500.dp)) {
                    WideDetailPanel(
                        item = sampleVideo("Harbour Chronicles Extended Cut"),
                        chatTitle = "Film Club",
                        watched = null,
                        finished = false,
                        rows = detailRows,
                        onClose = {},
                        bookmarks = bookmarks,
                        onOpenBookmark = {},
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag(COLLAPSING_TOP_BAR_TAG).assertDoesNotExist()
        scrollVerticallyByPx(650f)
        compose.waitForIdle()
        compose.onNodeWithTag(COLLAPSING_TOP_BAR_TAG).assertIsDisplayed()
        val backBounds = compose.onNodeWithContentDescription(L.commonBack).fetchSemanticsNode().boundsInRoot
        val titleBounds = compose.onNodeWithTag(COLLAPSING_TOP_BAR_TITLE_TAG).fetchSemanticsNode().boundsInRoot
        assertFalse(titleBounds.overlaps(backBounds))
    }

    @Test
    fun televisionNeverShowsCollapsingTopBar() {
        compose.setContent {
            TmMaterialTheme(dark = true) {
                CompositionLocalProvider(LocalFocusStyle provides FocusStyle.tv(highContrast = false)) {
                    Box(Modifier.size(960.dp, 540.dp)) {
                        MediaDetailScreen(
                            item = sampleVideo("Television Evening Feature"),
                            chatTitle = "Film Club",
                            watched = null,
                            finished = false,
                            rows = detailRows,
                            onClose = {},
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        scrollVerticallyByPx(700f)
        compose.waitForIdle()
        compose.onNodeWithTag(COLLAPSING_TOP_BAR_TAG).assertDoesNotExist()
    }
}
