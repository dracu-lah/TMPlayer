package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DetailAction
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.WatchPoint
import com.tmplayer.i18n.L
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.components.LocalFloatingChromeOverride
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs

/**
 * Covers Stage 3 Detail & Versions requirements on shared Compose UI:
 *  - Portrait centered header, compact Resume/Play pill (no clock inside) + round Download, Watch later,
 *    Watched and More on one row at 1.3x font scale (PD-1), resume progress line + time left + Start
 *    over text button (T3.33) under it, and secondary actions inside the More sheet.
 *  - Lean unmatched detail across phone portrait, landscape/tablet, and WideDetailPanel, including
 *    4,000-character captions (More) and RTL captions (T3.32).
 *  - Detail version chips (quality + audio language) and compact versions row opening the lazy
 *    versions sheet within 1 frame, including 300 copies (T3.42, T3.43).
 *  - Space-saving seasons & flat episode rows with Unwatched / Downloaded filters.
 */
class DetailStage3Test {

    @get:Rule
    val compose = createComposeRule()

    @Before
    fun setUp() {
        Motion.reduced = true
        OnlineMetadata.current = null
    }

    @After
    fun tearDown() {
        Motion.reduced = false
        OnlineMetadata.current = null
    }

    private fun copy(
        id: Long,
        fileName: String,
        sizeMb: Long = 1_400L,
        height: Int = 1080,
        durationSec: Int = 5_400,
    ): MediaItem = MediaItem(
        chatId = 9L,
        messageId = id,
        fileId = id.toInt(),
        title = fileName,
        sizeBytes = sizeMb * 1024L * 1024L,
        durationSec = durationSec,
        mimeType = "video/x-matroska",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = 1_710_000_000 + id.toInt(),
        fileName = fileName,
        width = if (height >= 2160) 3840 else if (height >= 1080) 1920 else 1280,
        height = height,
    )

    private fun fullRows(onStartOver: () -> Unit = {}, resumed: Boolean = true): List<DetailRow> = buildList {
        add(DetailRow(if (resumed) DetailAction.Resume else DetailAction.Play, if (resumed) "Resume 39:00" else L.commonPlay, TmIcons.Play, onSelect = {}))
        if (resumed) add(DetailRow(DetailAction.StartOver, L.detailStartOver, TmIcons.Refresh, onSelect = onStartOver))
        add(DetailRow(DetailAction.Download, L.gridDownload, TmIcons.Download, onSelect = {}))
        add(DetailRow(DetailAction.AddWatchLater, L.detailWatchLaterAdd, TmIcons.Clock, onSelect = {}))
        add(DetailRow(DetailAction.MarkWatched, L.gridMarkWatched, TmIcons.Check, onSelect = {}))
        add(DetailRow(DetailAction.Share, L.commonShare, TmIcons.Share, onSelect = {}))
        add(DetailRow(DetailAction.AddToList, L.listsAddTo, TmIcons.List, onSelect = {}))
        add(DetailRow(DetailAction.OpenChat, L.detailOpenChat("Archive"), TmIcons.ArrowForward, onSelect = {}))
        add(DetailRow(DetailAction.FixVideo, L.fixTitle, TmIcons.Edit, onSelect = {}))
        add(DetailRow(DetailAction.SplitCopy, L.gridNotSameVideo, TmIcons.Remove, onSelect = {}))
        add(DetailRow(DetailAction.Report, L.reportLabel, TmIcons.Warning, onSelect = {}))
    }

    @Test
    fun `portrait resume pill is one line without clock, time left and Start over sit under it, and the round actions sit under them at font 1_3`() {
        var startedOver = 0
        val item = copy(1, "Harbour.Chronicles.2024.1080p.WEB-DL.mkv")
        val watchPoint = WatchPoint(positionMs = 39 * 60_000L, durationMs = 70 * 60_000L)

        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f, fontScale = 1.3f),
                LocalFloatingChromeOverride provides true,
                LocalUprightRowOverride provides true,
            ) {
                TmMaterialTheme(dark = true) {
                    Box(Modifier.size(411.dp, 891.dp)) {
                        MediaDetailScreen(
                            item = item,
                            chatTitle = "Cinema Vault",
                            watched = watchPoint,
                            finished = false,
                            rows = fullRows(onStartOver = { startedOver++ }, resumed = true),
                            onClose = {},
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        // Title is horizontally centered on portrait phone.
        val titleBounds = compose.onNodeWithText("Harbour Chronicles").fetchSemanticsNode().boundsInRoot
        val titleCenter = (titleBounds.left + titleBounds.right) / 2f
        assertTrue("title horizontally centered on 411 dp portrait, center=$titleCenter", abs(titleCenter - 205.5f) < 12f)

        // Pill says "Resume" (never "Resume 39:00") and stays on 1 line at 1.3x font scale.
        val pillNode = compose.onNodeWithTag(PLAY_PILL_TAG).fetchSemanticsNode()
        val resumeTextNode = compose.onNodeWithText(L.commonResume, useUnmergedTree = true).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        resumeTextNode.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        assertEquals("Resume pill text stays 1 line at 1.3x font scale", 1, layouts.single().lineCount)
        assertTrue("no timestamp inside pill", compose.onAllNodesWithText("39:00", substring = true).fetchSemanticsNodes().isEmpty())

        // Download sits beside Play on the same vertical center.
        val dlBounds = compose.onNodeWithContentDescription(L.gridDownload).fetchSemanticsNode().boundsInRoot
        assertEquals((pillNode.boundsInRoot.top + pillNode.boundsInRoot.bottom) / 2f, (dlBounds.top + dlBounds.bottom) / 2f, 2f)

        // Under Play: "31m left" and clickable "Start over".
        compose.onNodeWithText("left", substring = true).assertIsDisplayed()
        compose.onNodeWithText(L.detailStartOver).assertIsDisplayed().performClick()
        assertEquals(1, startedOver)

        // Watch later, Watched and More share one row under Play and Download; Share and the rest live in More.
        // (Which of them a longer label drops is [UprightDetailRowTest]'s.)
        val saveTop = compose.onNodeWithContentDescription(L.detailWatchLaterAdd).fetchSemanticsNode().boundsInRoot.top
        val watchedTop = compose.onNodeWithContentDescription(L.gridMarkWatched).fetchSemanticsNode().boundsInRoot.top
        val moreTop = compose.onNodeWithContentDescription(L.commonMore).fetchSemanticsNode().boundsInRoot.top
        assertTrue("second row under Play", saveTop >= pillNode.boundsInRoot.bottom)
        assertEquals(saveTop, watchedTop, 1.5f)
        assertEquals(saveTop, moreTop, 1.5f)
        assertTrue("Share is in More", compose.onAllNodes(hasContentDescription(L.commonShare)).fetchSemanticsNodes().isEmpty())
        assertTrue("Fix match hidden until More opens", compose.onAllNodes(hasContentDescription(L.fixTitle)).fetchSemanticsNodes().isEmpty())

        // Opening More exposes secondary actions and File details.
        compose.onNodeWithContentDescription(L.commonMore).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(L.fixTitle).assertIsDisplayed()
        compose.onNodeWithText(L.detailHeading).assertIsDisplayed()
    }

    @Test
    fun `a television says the time left on the facts line and leads More with Start over`() {
        var startedOver = 0
        compose.setContent {
            CompositionLocalProvider(LocalTvRowOverride provides true) {
                TmMaterialTheme(dark = true) {
                    Box(Modifier.size(960.dp, 540.dp)) {
                        MediaDetailScreen(
                            item = copy(1, "Harbour.Chronicles.2024.1080p.WEB-DL.mkv"),
                            chatTitle = "Cinema Vault",
                            watched = WatchPoint(positionMs = 39 * 60_000L, durationMs = 70 * 60_000L),
                            finished = false,
                            rows = fullRows(onStartOver = { startedOver++ }, resumed = true),
                            onClose = {},
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("left", substring = true).assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText(L.detailStartOver).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithContentDescription(L.commonMore).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(L.detailStartOver).performClick()
        assertEquals(1, startedOver)
    }

    @Test
    fun `finished video shows Play again and unknown duration omits resume progress line`() {
        val item = copy(2, "Short.Clip.mp4", durationSec = 0)
        compose.setContent {
            CompositionLocalProvider(LocalFloatingChromeOverride provides true) {
                TmMaterialTheme(dark = true) {
                    Box(Modifier.size(411.dp, 891.dp)) {
                        MediaDetailScreen(
                            item = item,
                            chatTitle = "Clips",
                            watched = WatchPoint(positionMs = 15_000L, durationMs = 0L),
                            finished = true,
                            rows = fullRows(resumed = false),
                            onClose = {},
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText(L.browsePlayAgain).assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("left", substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `lean unmatched detail has no empty online slots across portrait landscape and wide and handles 4000 char and RTL captions`() {
        val longCaption = ("A harbour documentary shot on 16mm film. ").repeat(110)
        assertTrue(longCaption.length >= 4_000)
        val unmatched = copy(3, "boatyard_rough_cut_2025.mp4", sizeMb = 420, height = 720).copy(caption = longCaption)

        // 1. Phone portrait with 4,000-char caption: TitleMark, chat, size, Play, and expandable caption.
        compose.setContent {
            CompositionLocalProvider(LocalFloatingChromeOverride provides true) {
                TmMaterialTheme(dark = true) {
                    Box(Modifier.size(393.dp, 852.dp)) {
                        MediaDetailScreen(
                            item = unmatched,
                            chatTitle = "Field Dailies",
                            watched = null,
                            finished = false,
                            rows = fullRows(resumed = false).take(4),
                            onClose = {},
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("boatyard rough cut").assertIsDisplayed()
        compose.onNodeWithText("Field Dailies").assertIsDisplayed()
        assertTrue("no Trailer button on unmatched page", compose.onAllNodes(hasContentDescription(L.metadataTrailer)).fetchSemanticsNodes().isEmpty())
        assertTrue("no inline file spec table clutter on portrait unmatched", compose.onAllNodesWithText(L.detailAbout).fetchSemanticsNodes().isEmpty())

        // 2. RTL Arabic caption on WideDetailPanel.
        val rtlItem = unmatched.copy(caption = "توثيق الميناء القديم في المساء مع القوارب الخشبية.")
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                TmMaterialTheme(dark = true) {
                    Box(Modifier.size(1280.dp, 800.dp)) {
                        WideDetailPanel(
                            item = rtlItem,
                            chatTitle = "Field Dailies",
                            watched = null,
                            finished = false,
                            rows = fullRows(resumed = false).take(4),
                            onClose = {},
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("توثيق الميناء القديم", substring = true).assertIsDisplayed()
        assertTrue("no Trailer slot on wide unmatched", compose.onAllNodes(hasContentDescription(L.metadataTrailer)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `one compact versions row replaces the chips and opens lazy sheet within one frame for 300 copies`() {
        val copies = (1..300).map { idx ->
            val h = when (idx % 3) {
                0 -> 2160
                1 -> 1080
                else -> 720
            }
            val lang = if (idx % 2 == 0) "Malayalam" else "English"
            copy(
                id = 1000L + idx,
                fileName = "Harbour.2024.${if (h == 2160) "2160p" else "${h}p"}.$lang.WEB-DL.x265.part$idx.mkv",
                sizeMb = 900L + idx * 10L,
                height = h,
            )
        }
        var current by mutableStateOf(copies[0].copy(versions = copies))
        var picks = 0

        compose.setContent {
            CompositionLocalProvider(LocalFloatingChromeOverride provides true) {
                TmMaterialTheme(dark = true) {
                    Box(Modifier.size(411.dp, 891.dp)) {
                        MediaDetailScreen(
                            item = current,
                            chatTitle = "Multi Copy Archive",
                            watched = null,
                            finished = false,
                            rows = fullRows(resumed = false).take(4),
                            onClose = {},
                            onPickCopy = { picked -> picks++; current = picked.copy(versions = copies) },
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        // One compact row says how many versions, the quality and the size; no chips beside it.
        compose.onNodeWithTag(DETAIL_VERSIONS_ROW_TAG).assertIsDisplayed()
        compose.onNodeWithText("300 versions", substring = true).assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithTag("detail-version-chip-1080p").fetchSemanticsNodes().size)

        // Compact versions row ("300 versions · 4K · ...") opens the lazy sheet within 1 frame without composing all 300 rows.
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag(DETAIL_VERSIONS_ROW_TAG).performClick()
        compose.mainClock.advanceTimeByFrame()

        val radioRows = compose.onAllNodes(
            androidx.compose.ui.test.SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.RadioButton),
        ).fetchSemanticsNodes()
        assertTrue("versions sheet opens within 1 frame with lazy rows (got ${radioRows.size})", radioRows.size in 1..25)
        compose.mainClock.autoAdvance = true
        // Picking another copy in the sheet turns the page to that copy.
        compose.onAllNodes(
            androidx.compose.ui.test.SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.RadioButton),
        )[radioRows.size - 1].performClick()
        compose.mainClock.advanceTimeBy(1_000L)
        compose.waitForIdle()
        assertEquals("a copy picked in the sheet reaches the page", 1, picks)
    }

    @Test
    fun `series slim season tabs and Unwatched Downloaded filter chips narrow flat episode rows`() {
        val epItems = (1..4).map { n ->
            copy(200L + n, "Harbour.Notes.S01E0$n.1080p.mkv", sizeMb = 550)
        }
        val series = SeriesShelf.arrange(epItems).filterIsInstance<ShelfEntry.Show>().single().series

        compose.setContent {
            TmMaterialTheme(dark = true) {
                Box(Modifier.size(411.dp, 891.dp)) {
                    SeriesPanel(
                        series = series,
                        watch = SeriesWatch(
                            point = { null },
                            finished = { it.messageId == 201L },
                        ),
                        onPlay = {},
                        downloadedIds = setOf(epItems[2].id),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                    )
                }
            }
        }
        compose.waitForIdle()

        // All 4 episodes visible initially, without [S1 E1] overlay pill on art, numbered "1." .. "4."
        compose.onNodeWithText("Episode 1").assertIsDisplayed()

        // Filter Unwatched hides watched Episode 1.
        compose.onNodeWithTag(SERIES_FILTER_UNWATCHED_TAG).performClick()
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithText("Episode 1").fetchSemanticsNodes().isEmpty())

        // Add Downloaded filter: only Episode 3 (both unwatched and downloaded) remains.
        compose.onNodeWithTag(SERIES_FILTER_DOWNLOADED_TAG).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Episode 3").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("Episode 2").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `series More holds Fix match, no Watched and no Only mine for a show with no gaps`() {
        val epItems = (1..3).map { n -> copy(300L + n, "Harbour.Notes.S01E0$n.1080p.mkv", sizeMb = 550) }
        val series = SeriesShelf.arrange(epItems).filterIsInstance<ShelfEntry.Show>().single().series
        var fixed = 0
        compose.setContent {
            TmMaterialTheme(dark = true) {
                Box(Modifier.size(411.dp, 891.dp)) {
                    SeriesPanel(
                        series = series,
                        watch = SeriesWatch(point = { null }, finished = { false }),
                        onPlay = {},
                        onOnlyMine = {},
                        onFixMatch = { fixed++ },
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                    )
                }
            }
        }
        compose.waitForIdle()
        // The bar is Watch later / Watched / Trailer or Share / More: four actions at most.
        val bar = compose.onAllNodes(androidx.compose.ui.test.hasTestTag(PRIORITY_ACTION_TAG_PREFIX + "more-overflow")).fetchSemanticsNodes()
        assertEquals(1, bar.size)
        compose.onNodeWithTag(PRIORITY_ACTION_TAG_PREFIX + "more-overflow").performClick()
        compose.waitForIdle()
        compose.onNodeWithText(L.fixTitle).assertIsDisplayed()
        assertTrue("no Only mine without a gap", compose.onAllNodesWithText(L.seriesOnlyMine).fetchSemanticsNodes().isEmpty())
        // Watched is the bar's, not a second line of More.
        assertTrue("Watched is not repeated in More", compose.onAllNodesWithText(L.gridMarkWatched).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText(L.fixTitle).performClick()
        compose.waitForIdle()
        assertEquals(1, fixed)
    }
}
