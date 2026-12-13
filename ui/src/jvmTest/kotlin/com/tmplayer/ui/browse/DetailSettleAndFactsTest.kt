package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DetailAction
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.ShelfEntry
import com.tmplayer.online.MetaExtras
import com.tmplayer.online.MetaScore
import com.tmplayer.online.ScoreSource
import com.tmplayer.ui.components.LocalFloatingChromeOverride
import com.tmplayer.ui.components.SlideUpPage
import com.tmplayer.ui.components.SlideUpPageState
import com.tmplayer.ui.components.rememberSlideUpPageState
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.online.MetaState
import com.tmplayer.ui.theme.FocusStyle
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Verifies staggered settle and in-place late fact crossfades on detail and show pages (T3.30):
 * art lands first while foreground text and actions trail by [Motion.ArtLeadMs] (still on TV and
 * Reduce motion), late-arriving facts and synopsis fade in place with zero vertical y shift, and
 * hung placeholders collapse after [HOLD_CAP_MS].
 */
class DetailSettleAndFactsTest {

    @get:Rule
    val compose = createComposeRule()

    @After
    fun tearDown() {
        Motion.reduced = false
        Motion.lowEnd = false
        Motion.television = false
    }

    private fun sampleItem(id: Long = 77L, title: String = "Harbour.Lights.2024.1080p.mkv"): MediaItem =
        MediaItem(
            chatId = 9L,
            messageId = id,
            fileId = 0,
            title = title,
            sizeBytes = 750L * 1024 * 1024,
            durationSec = 4_800,
            mimeType = "video/x-matroska",
            thumbnailFileId = 0,
            miniThumbnail = null,
            date = 1_710_000_000,
            fileName = title,
            width = 1920,
            height = 1080,
        )

    private val detailRows = listOf(
        DetailRow(DetailAction.Play, "Play", TmIcons.Play, onSelect = {}),
        DetailRow(DetailAction.Download, "Download", TmIcons.Download, onSelect = {}),
    )

    @Test
    fun detailArtLeadsForegroundTextAndActionsByArtLeadMsDuringSlideUpEntrance() {
        var open by mutableStateOf(false)
        var capturedState: SlideUpPageState? = null

        compose.setContent {
            TmMaterialTheme(dark = true) {
                CompositionLocalProvider(LocalFloatingChromeOverride provides true) {
                    Box(Modifier.size(360.dp, 640.dp)) {
                        if (open) {
                            val state = rememberSlideUpPageState(onDismiss = {})
                            capturedState = state
                            SlideUpPage(onDismiss = {}, state = state) {
                                MediaDetailScreen(
                                    item = sampleItem(),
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
            }
        }
        compose.waitForIdle()

        // Measure settled Play y relative to art top first under reduced motion? Instead, step through
        // entrance and compare playTop - artTop during the ArtLeadMs window vs at rest.
        compose.mainClock.autoAdvance = false
        open = true
        // Advance past FIRST_PAINT_HOLD_MS? Note: without OnlineMetadata.current, metaState & extrasState
        // are settled on frame 1, so firstPaint is true immediately on frame 1!
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(32L)

        val state = checkNotNull(capturedState)
        val artMidTop = compose.onNodeWithTag(DETAIL_ART_LAYER_TAG, useUnmergedTree = true)
            .fetchSemanticsNode().positionInRoot.y
        val playMidTop = compose.onNodeWithTag(PLAY_PILL_TAG).fetchSemanticsNode().positionInRoot.y
        val midDistance = playMidTop - artMidTop
        val trailingOffset = state.currentTrailingOffsetPx()
        assertTrue("foreground trails art during entrance (offset=$trailingOffset)", trailingOffset > 0f)

        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        val artSettledTop = compose.onNodeWithTag(DETAIL_ART_LAYER_TAG, useUnmergedTree = true)
            .fetchSemanticsNode().positionInRoot.y
        val playSettledTop = compose.onNodeWithTag(PLAY_PILL_TAG).fetchSemanticsNode().positionInRoot.y
        val settledDistance = playSettledTop - artSettledTop
        assertEquals(0f, state.currentTrailingOffsetPx(), 0.5f)
        assertEquals(settledDistance + trailingOffset, midDistance, 1.5f)
    }

    @Test
    fun seriesForegroundTrailsArtOnPhoneAndStaysAtZeroLagOnTelevisionAndReducedMotion() {
        val episodes = (1..4).map { n ->
            sampleItem(
                id = 800L + n,
                title = "Harbour.Lights.S01E%02d.1080p.mkv".format(n),
            )
        }
        val show = (SeriesShelf.arrange(episodes).first() as ShelfEntry.Show).series
        var mode by mutableStateOf("phone")
        var open by mutableStateOf(false)
        var capturedState: SlideUpPageState? = null

        compose.setContent {
            TmMaterialTheme(dark = true) {
                val focusStyle = if (mode == "tv") FocusStyle.tv(highContrast = false) else FocusStyle.Standard
                CompositionLocalProvider(
                    LocalFocusStyle provides focusStyle,
                    LocalFloatingChromeOverride provides (mode != "tv"),
                ) {
                    Box(Modifier.size(400.dp, 640.dp)) {
                        if (open) {
                            androidx.compose.runtime.key(mode) {
                                val state = rememberSlideUpPageState(onDismiss = {})
                                capturedState = state
                                SlideUpPage(onDismiss = {}, state = state) {
                                    SeriesPanel(
                                        series = show,
                                        watch = SeriesWatch.None,
                                        onPlay = {},
                                        onBack = if (mode == "tv") null else ({}),
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()

        compose.mainClock.autoAdvance = false
        open = true
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(32L)
        assertTrue("series foreground trails art on phone", checkNotNull(capturedState).currentTrailingOffsetPx() > 0f)

        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(0f, checkNotNull(capturedState).currentTrailingOffsetPx(), 0.5f)

        // Television: zero trailing offset on entrance.
        open = false
        mode = "tv"
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        open = true
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(32L)
        assertEquals(0f, checkNotNull(capturedState).currentTrailingOffsetPx(), 0.5f)

        // Reduced motion on phone: zero trailing offset on entrance.
        compose.mainClock.autoAdvance = true
        open = false
        mode = "phone"
        Motion.reduced = true
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        open = true
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(32L)
        assertEquals(0f, checkNotNull(capturedState).currentTrailingOffsetPx(), 0.5f)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    @Test
    fun lateArrivingFactsAndSynopsisFadeInPlaceWithIdenticalYFromPlaceholderToContent() {
        var extrasState by mutableStateOf(MetaState<MetaExtras>(value = null, settled = false))
        var synopsisText by mutableStateOf<String?>(null)
        var synopsisWaiting by mutableStateOf(true)

        compose.mainClock.autoAdvance = false
        compose.setContent {
            TmMaterialTheme(dark = true) {
                Column(Modifier.size(380.dp, 500.dp).padding(16.dp)) {
                    DetailMetaLines(
                        extras = extrasState,
                        year = 2024,
                        hold = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SynopsisSlot(
                        text = synopsisText,
                        waiting = synopsisWaiting,
                        hold = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                    )
                }
            }
        }
        compose.mainClock.advanceTimeByFrame()

        // Record placeholder y positions (slot top and placeholder center y) before late facts arrive.
        val line0Before = compose.onNodeWithTag("${DETAIL_META_LINE_TAG_PREFIX}0").fetchSemanticsNode().boundsInRoot
        val line1Before = compose.onNodeWithTag("${DETAIL_META_LINE_TAG_PREFIX}1").fetchSemanticsNode().boundsInRoot
        val placeholder1CenterY = compose.onNodeWithTag("${DETAIL_META_PLACEHOLDER_TAG_PREFIX}1", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.center.y
        val synopsisBefore = compose.onNodeWithTag(DETAIL_SYNOPSIS_SLOT_TAG).fetchSemanticsNode().boundsInRoot
        assertEquals(line1Before.center.y, placeholder1CenterY, 0.5f)

        // Late facts, scores, and overview arrive while full motion is ON (no riseIn vertical jump!).
        extrasState = MetaState(
            value = MetaExtras(
                genres = listOf("Drama", "Mystery"),
                runtimeMin = 112,
                scores = listOf(MetaScore(ScoreSource.Tmdb, 7.9)),
            ),
            settled = true,
        )
        synopsisText = "A harbour lighthouse keeper uncovers an old maritime logbook after a winter storm."
        synopsisWaiting = false

        // Step frame-by-frame across the entire 200 ms fade: y must never shift on any frame.
        repeat(15) {
            compose.mainClock.advanceTimeBy(16L)
            val line0Now = compose.onNodeWithTag("${DETAIL_META_LINE_TAG_PREFIX}0").fetchSemanticsNode().boundsInRoot
            val line1Now = compose.onNodeWithTag("${DETAIL_META_LINE_TAG_PREFIX}1").fetchSemanticsNode().boundsInRoot
            val synopsisNow = compose.onNodeWithTag(DETAIL_SYNOPSIS_SLOT_TAG).fetchSemanticsNode().boundsInRoot
            assertEquals("facts line 0 top y never jumps during fade", line0Before.top, line0Now.top, 0.5f)
            assertEquals("facts line 0 center y never jumps during fade", line0Before.center.y, line0Now.center.y, 0.5f)
            assertEquals("scores line 1 top y never jumps during fade", line1Before.top, line1Now.top, 0.5f)
            assertEquals("scores line 1 center y matches placeholder center y", placeholder1CenterY, line1Now.center.y, 0.5f)
            assertEquals("synopsis slot top y never jumps during fade", synopsisBefore.top, synopsisNow.top, 0.5f)
        }

        val factTextBounds = compose.onNodeWithText("Drama", substring = true, useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertEquals("arrived fact text sits centered on placeholder y", line0Before.center.y, factTextBounds.center.y, 1.5f)
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun hungFactPlaceholderCollapsesCleanlyAfterHoldCap() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            TmMaterialTheme(dark = true) {
                Column(Modifier.size(380.dp, 300.dp).padding(16.dp)) {
                    DetailMetaLines(
                        extras = MetaState(value = null, settled = false),
                        year = null,
                        hold = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(2, compose.onAllNodesWithTag("${DETAIL_META_PLACEHOLDER_TAG_PREFIX}0", useUnmergedTree = true).fetchSemanticsNodes().size +
            compose.onAllNodesWithTag("${DETAIL_META_PLACEHOLDER_TAG_PREFIX}1", useUnmergedTree = true).fetchSemanticsNodes().size)

        compose.mainClock.advanceTimeBy(HOLD_CAP_MS + 100L)
        compose.mainClock.advanceTimeByFrame()
        assertTrue(compose.onAllNodesWithTag("${DETAIL_META_LINE_TAG_PREFIX}0").fetchSemanticsNodes().isEmpty())
        compose.mainClock.autoAdvance = true
    }
}
