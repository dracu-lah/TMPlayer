package com.tmplayer.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.FocusStyle
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.displayFamily
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Checks [SlideUpPage], [CollapsingTopBar] and [FloatingChrome.TopClearance] across normal phone
 * motion, Reduce motion, television, inner vertical and horizontal lists, predictive back, TalkBack
 * dismiss, and both LTR and RTL layouts.
 */
class SlideUpPageTest {

    @get:Rule
    val compose = createComposeRule()

    @After
    fun resetMotion() {
        Motion.reduced = false
        Motion.lowEnd = false
        Motion.television = false
    }

    @Test
    fun topClearanceMatchesFloatingPageButtonGeometry() {
        assertEquals(66.dp, FloatingChrome.TopClearance)
        assertEquals(10.dp + FloatingChrome.PageButton + FloatingChrome.Gap, FloatingChrome.TopClearance)
    }

    @Test
    fun frameOneAfterOpenHasSheetInMotionAndSettlesAtZeroWithTrailingArtLead() {
        var open by mutableStateOf(false)
        var capturedState: SlideUpPageState? = null
        compose.setContent {
            TmMaterialTheme(dark = true) {
                Box(Modifier.size(400.dp, 600.dp)) {
                    if (open) {
                        val state = rememberSlideUpPageState(onDismiss = {})
                        capturedState = state
                        SlideUpPage(onDismiss = {}, state = state) {
                            Box(Modifier.fillMaxSize().background(Color.DarkGray)) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(200.dp)
                                        .testTag("art")
                                        .background(Color.Blue),
                                )
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(120.dp)
                                        .align(Alignment.BottomCenter)
                                        .slideUpTrailing()
                                        .testTag("trailing")
                                        .background(Color.Green),
                                )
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

        val state = checkNotNull(capturedState)
        val sheetHeight = state.sheetHeightPx.toFloat()
        assertTrue("measured sheet height > 0, got $sheetHeight", sheetHeight > 0f)

        val frame1Top = compose.onNodeWithTag(SLIDE_UP_PAGE_TAG).fetchSemanticsNode().boundsInRoot.top
        assertTrue("frame 1 offset ($frame1Top) must be > 0", frame1Top > 0f)
        assertTrue("frame 1 offset ($frame1Top) must be < height ($sheetHeight)", frame1Top < sheetHeight)
        assertEquals(state.currentTranslationY(), frame1Top, 0.5f)

        // Advance one more frame into entrance: art leads trailing content during the ArtLeadMs window.
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        val earlyTop = compose.onNodeWithTag(SLIDE_UP_PAGE_TAG).fetchSemanticsNode().boundsInRoot.top
        assertTrue("sheet moving upward ($earlyTop < $frame1Top)", earlyTop < frame1Top)
        assertTrue(
            "trailing content lags behind art during entrance",
            state.currentTrailingOffsetPx() > 0f,
        )

        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        val settledTop = compose.onNodeWithTag(SLIDE_UP_PAGE_TAG).fetchSemanticsNode().boundsInRoot.top
        assertEquals(0f, settledTop, 0.5f)
        assertEquals(0f, state.currentTranslationY(), 0.5f)
        assertEquals(0f, state.currentTrailingOffsetPx(), 0.5f)
    }

    @Test
    fun reducedMotionAndTelevisionHaveZeroVerticalOffsetFromFrameOne() {
        Motion.reduced = true
        var open by mutableStateOf(false)
        var capturedState: SlideUpPageState? = null
        compose.setContent {
            TmMaterialTheme(dark = true) {
                Box(Modifier.size(400.dp, 600.dp)) {
                    if (open) {
                        val state = rememberSlideUpPageState(onDismiss = {})
                        capturedState = state
                        SlideUpPage(onDismiss = {}, state = state) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .slideUpTrailing()
                                    .testTag("body")
                                    .background(Color.DarkGray),
                            )
                        }
                    }
                }
            }
        }
        compose.waitForIdle()

        compose.mainClock.autoAdvance = false
        open = true
        compose.mainClock.advanceTimeByFrame()

        val reducedState = checkNotNull(capturedState)
        val reducedTop = compose.onNodeWithTag(SLIDE_UP_PAGE_TAG).fetchSemanticsNode().boundsInRoot.top
        assertEquals(0f, reducedTop, 0.5f)
        assertEquals(0f, reducedState.currentTranslationY(), 0.5f)
        assertEquals(0f, reducedState.currentTrailingOffsetPx(), 0.5f)

        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        // A television at Subtle also stays at 0 vertical offset from frame 1; only Full rises (24 dp).
        Motion.level = com.tmplayer.data.Effects.Subtle
        var tvOpen by mutableStateOf(false)
        var tvState: SlideUpPageState? = null
        compose.setContent {
            TmMaterialTheme(dark = true) {
                CompositionLocalProvider(LocalFocusStyle provides FocusStyle.tv(highContrast = false)) {
                    Box(Modifier.size(400.dp, 600.dp)) {
                        if (tvOpen) {
                            val state = rememberSlideUpPageState(onDismiss = {})
                            tvState = state
                            SlideUpPage(onDismiss = {}, state = state) {
                                Box(Modifier.fillMaxSize().background(Color.DarkGray))
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()

        compose.mainClock.autoAdvance = false
        tvOpen = true
        compose.mainClock.advanceTimeByFrame()
        val tvTop = compose.onNodeWithTag(SLIDE_UP_PAGE_TAG).fetchSemanticsNode().boundsInRoot.top
        assertEquals(0f, tvTop, 0.5f)
        assertEquals(0f, checkNotNull(tvState).currentTranslationY(), 0.5f)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        // At Full the page stands where focus needs it, its layer alone coming up the last 24 dp.
        Motion.level = com.tmplayer.data.Effects.Full
        compose.mainClock.autoAdvance = false
        tvOpen = false
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        tvOpen = true
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        val rising = compose.onNodeWithTag(SLIDE_UP_PAGE_TAG).fetchSemanticsNode().boundsInRoot.top
        assertTrue("rises a little: $rising", rising > 0f && rising <= with(compose.density) { 24.dp.toPx() })
        assertEquals(0f, checkNotNull(tvState).currentTranslationY(), 0.5f)
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(0f, compose.onNodeWithTag(SLIDE_UP_PAGE_TAG).fetchSemanticsNode().boundsInRoot.top, 0.5f)
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun dragAtListTopClosesPastThresholdSpringsBackUnderThresholdAndScrollsMidList() {
        var dismissed = 0
        lateinit var scrollState: ScrollState
        lateinit var horizontalState: ScrollState
        lateinit var sheetState: SlideUpPageState
        var generation by mutableStateOf(0)

        compose.setContent {
            TmMaterialTheme(dark = true) {
                Box(Modifier.size(400.dp, 600.dp)) {
                    androidx.compose.runtime.key(generation) {
                        scrollState = rememberScrollState()
                        horizontalState = rememberScrollState()
                        sheetState = rememberSlideUpPageState(onDismiss = { dismissed++ })
                        SlideUpPage(
                            onDismiss = { dismissed++ },
                            state = sheetState,
                            atTop = { scrollState.value == 0 },
                        ) {
                            Column(
                                Modifier
                                    .fillMaxSize()
                                    .testTag("list")
                                    .verticalScroll(scrollState)
                                    .background(Color.DarkGray),
                            ) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(120.dp)
                                        .testTag("carousel")
                                        .horizontalScroll(horizontalState),
                                ) {
                                    repeat(8) {
                                        Box(Modifier.size(160.dp, 120.dp).background(Color.Blue))
                                    }
                                }
                                repeat(15) {
                                    Box(Modifier.fillMaxWidth().height(120.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()

        // 1. Horizontal swipe inside the carousel scrolls horizontally without moving the sheet.
        compose.onNodeWithTag("carousel").performTouchInput {
            down(Offset(320f, 60f))
            moveTo(Offset(80f, 60f), delayMillis = 160L)
            up()
        }
        compose.waitForIdle()
        assertTrue("carousel scrolled horizontally", horizontalState.value > 0)
        assertEquals(0f, sheetState.currentTranslationY(), 0.5f)
        assertEquals(0, dismissed)

        // 2. Dragging upward at list top clamps sheet offset to 0 (no negative gap at bottom) and scrolls list.
        compose.onNodeWithTag("list").performTouchInput {
            down(Offset(200f, 450f))
            moveTo(Offset(200f, 150f), delayMillis = 200L)
            up()
        }
        compose.waitForIdle()
        assertTrue("list scrolled into mid-list (${scrollState.value})", scrollState.value > 200)
        assertEquals(0f, sheetState.currentTranslationY(), 0.5f)
        assertEquals(0, dismissed)

        // 3. Mid-list downward drag scrolls the inner list and keeps sheet offset at 0.
        val beforeMidDrag = scrollState.value
        compose.onNodeWithTag("list").performTouchInput {
            down(Offset(200f, 150f))
            moveTo(Offset(200f, 270f), delayMillis = 300L)
            up()
        }
        compose.waitForIdle()
        assertTrue(
            "inner list scrolled toward top ($beforeMidDrag -> ${scrollState.value})",
            scrollState.value in 1 until beforeMidDrag,
        )
        assertEquals(0f, sheetState.currentTranslationY(), 0.5f)
        assertEquals(0, dismissed)

        // 3b. Fast mid-list downward flick that overshoots past scroll 0 stops at top without pulling
        // or dismissing the sheet.
        compose.runOnIdle {
            kotlinx.coroutines.runBlocking { scrollState.scrollTo(80) }
        }
        compose.waitForIdle()
        assertEquals(80, scrollState.value)
        compose.onNodeWithTag("list").performTouchInput {
            down(Offset(200f, 100f))
            moveTo(Offset(200f, 210f), delayMillis = 16L)
            moveTo(Offset(200f, 330f), delayMillis = 16L)
            moveTo(Offset(200f, 450f), delayMillis = 16L)
            up()
        }
        compose.waitForIdle()
        assertEquals(0, scrollState.value)
        assertEquals(0f, sheetState.dragOffsetPx, 0.5f)
        assertEquals(0f, sheetState.currentTranslationY(), 0.5f)
        assertEquals(0, dismissed)

        // 4. Drag down 10% of height (60 px net after ~18 px touch slop) slowly and pause before release:
        // springs back to 0 without invoking onDismiss.
        compose.onNodeWithTag("list").performTouchInput {
            down(Offset(200f, 100f))
            moveTo(Offset(200f, 125f), delayMillis = 100L)
            moveTo(Offset(200f, 178f), delayMillis = 250L)
            advanceEventTime(120L)
        }
        val midSmallDrag = sheetState.dragFraction
        assertTrue("10% pull active ($midSmallDrag)", midSmallDrag in 0.05f..0.20f)
        assertTrue(
            "top corners round while dragged",
            sheetState.currentCornerFraction(sheetState.sheetHeightPx.toFloat(), 0f) > 0f,
        )
        compose.onNodeWithTag("list").performTouchInput {
            up()
        }
        compose.waitForIdle()
        assertEquals(0, dismissed)
        assertEquals(0f, sheetState.currentTranslationY(), 0.5f)
        assertEquals(0f, sheetState.dragFraction, 0.001f)

        // 5. Drag down >= 30% of height (>= 180 px net on 600 px sheet) slowly and pause before release:
        // closes on PageExit and invokes onDismiss.
        compose.onNodeWithTag("list").performTouchInput {
            down(Offset(200f, 100f))
            moveTo(Offset(200f, 130f), delayMillis = 100L)
            moveTo(Offset(200f, 340f), delayMillis = 350L)
            advanceEventTime(120L)
        }
        assertTrue("dragged >= 30% (${sheetState.dragFraction})", sheetState.dragFraction >= 0.30f)
        compose.onNodeWithTag("list").performTouchInput {
            up()
        }
        compose.waitForIdle()
        assertEquals(1, dismissed)

        // 6. Multi-frame fast downward fling on "list" under 25% distance closes via stationary velocity tracking.
        generation = 1
        compose.waitForIdle()
        compose.onNodeWithTag("list").performTouchInput { down(Offset(200f, 100f)) }
        compose.waitForIdle()
        compose.onNodeWithTag("list").performTouchInput { moveTo(Offset(200f, 130f), delayMillis = 16L) }
        compose.waitForIdle()
        compose.onNodeWithTag("list").performTouchInput { moveTo(Offset(200f, 160f), delayMillis = 16L) }
        compose.waitForIdle()
        compose.onNodeWithTag("list").performTouchInput { moveTo(Offset(200f, 190f), delayMillis = 16L) }
        compose.waitForIdle()
        assertTrue(
            "drag distance (${sheetState.dragFraction}) stays below 25% threshold",
            sheetState.dragFraction in 0.05f..<SlideUpDefaults.CloseDragFraction,
        )
        compose.onNodeWithTag("list").performTouchInput {
            moveTo(Offset(200f, 220f), delayMillis = 16L)
            up()
        }
        compose.waitForIdle()
        assertEquals(2, dismissed)

        // 7. Accessibility dismiss action (TalkBack) also closes and invokes onDismiss without dragging.
        generation = 2
        compose.waitForIdle()
        compose.onNodeWithTag(SLIDE_UP_PAGE_TAG).performSemanticsAction(SemanticsActions.Dismiss)
        compose.waitForIdle()
        assertEquals(3, dismissed)

        // 8. Predictive back progress shifts the sheet proportionally, and tapping exposed scrim closes it.
        var backProgress by mutableFloatStateOf(0f)
        var backDismissed = 0
        var backGeneration by mutableStateOf(0)
        var stageHeight by mutableStateOf(600.dp)
        lateinit var backSheetState: SlideUpPageState
        compose.setContent {
            TmMaterialTheme(dark = true) {
                Box(Modifier.size(400.dp, stageHeight).testTag("back-stage")) {
                    androidx.compose.runtime.key(backGeneration) {
                        backSheetState = rememberSlideUpPageState(onDismiss = { backDismissed++ })
                        SlideUpPage(
                            onDismiss = { backDismissed++ },
                            state = backSheetState,
                            backProgress = backProgress,
                        ) {
                            Box(Modifier.fillMaxSize().testTag("plain-header").background(Color.DarkGray))
                        }
                    }
                }
            }
        }
        compose.waitForIdle()

        // Direct drag on a non-scrollable area clamps safely when container height shrinks mid-drag.
        compose.onNodeWithTag("plain-header").performTouchInput {
            down(Offset(200f, 80f))
            moveTo(Offset(200f, 450f), delayMillis = 200L)
        }
        stageHeight = 300.dp
        compose.waitForIdle()
        assertTrue(backSheetState.dragOffsetPx in 1f..300f)
        compose.onNodeWithTag("back-stage").performTouchInput {
            moveTo(Offset(200f, 90f), delayMillis = 200L)
            advanceEventTime(120L)
            up()
        }
        stageHeight = 600.dp
        backGeneration = 1
        compose.waitForIdle()
        val beforeScrimDismiss = backDismissed

        backProgress = 0.4f
        compose.waitForIdle()
        assertEquals(600f * 0.4f, backSheetState.currentTranslationY(), 1f)
        compose.onNodeWithTag(SLIDE_UP_SCRIM_TAG).performTouchInput {
            down(Offset(200f, 80f))
            up()
        }
        compose.waitForIdle()
        assertEquals(beforeScrimDismiss + 1, backDismissed)
    }

    @Test
    fun collapsingTopBarIsHiddenAtRestShownWhenVisibleSingleLineAndClearOfBackInLtrAndRtl() {
        val longTitle = "A Very Long Video Title That Easily Overfloweth Any Single Phone Header Width"
        var visible by mutableStateOf(false)
        var direction by mutableStateOf(LayoutDirection.Ltr)
        var expectedDisplay: androidx.compose.ui.text.font.FontFamily? = null

        compose.setContent {
            TmMaterialTheme(dark = true) {
                expectedDisplay = displayFamily()
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Box(Modifier.size(360.dp, 640.dp)) {
                        CollapsingTopBar(
                            title = longTitle,
                            visible = visible,
                            applyStatusInsets = false,
                            modifier = Modifier.align(Alignment.TopCenter),
                        )
                        FloatingBackButton(
                            icon = TmIcons.ArrowBack,
                            label = "Back",
                            onClick = {},
                            modifier = Modifier.align(Alignment.TopStart).testTag("floating-back"),
                            size = FloatingChrome.PageButton,
                            iconSize = FloatingChrome.PageButtonIcon,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        // Hidden at rest: neither bar nor title semantics are exposed.
        compose.onNodeWithTag(COLLAPSING_TOP_BAR_TAG).assertDoesNotExist()
        compose.onNodeWithText(longTitle).assertDoesNotExist()

        // Shown when visible = true (fades over Motion.Fast).
        visible = true
        compose.waitForIdle()
        compose.onNodeWithTag(COLLAPSING_TOP_BAR_TAG).assertIsDisplayed()
        compose.onNodeWithTag(COLLAPSING_TOP_BAR_TITLE_TAG).assertIsDisplayed()
        compose.onNodeWithTag(COLLAPSING_TOP_BAR_HAIRLINE_TAG).assertIsDisplayed()

        val barBounds = compose.onNodeWithTag(COLLAPSING_TOP_BAR_TAG).fetchSemanticsNode().boundsInRoot
        assertEquals(56f, barBounds.height, 0.5f)

        // Single-line ellipsized Manrope title.
        val layouts = mutableListOf<TextLayoutResult>()
        val titleNode = compose.onNodeWithTag(COLLAPSING_TOP_BAR_TITLE_TAG).fetchSemanticsNode()
        val fetched = titleNode.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        assertEquals(true, fetched)
        val layout = layouts.single()
        assertEquals(1, layout.lineCount)
        assertTrue("long title overflows with ellipsis", layout.hasVisualOverflow)
        assertEquals(expectedDisplay, layout.layoutInput.style.fontFamily)

        // LTR: Back is on the left; title starts cleanly to the right of Back with >= 12 dp gap.
        val ltrBack = compose.onNodeWithTag("floating-back").fetchSemanticsNode().boundsInRoot
        val ltrTitle = titleNode.boundsInRoot
        assertFalse("LTR title ($ltrTitle) must not overlap Back ($ltrBack)", ltrTitle.overlaps(ltrBack))
        assertTrue(
            "LTR title left (${ltrTitle.left}) >= Back right (${ltrBack.right}) + 12",
            ltrTitle.left >= ltrBack.right + 11.5f,
        )

        // RTL: Back mirrors to the right; title ends cleanly to the left of Back with >= 12 dp gap.
        direction = LayoutDirection.Rtl
        compose.waitForIdle()
        val rtlBack = compose.onNodeWithTag("floating-back").fetchSemanticsNode().boundsInRoot
        val rtlTitle = compose.onNodeWithTag(COLLAPSING_TOP_BAR_TITLE_TAG).fetchSemanticsNode().boundsInRoot
        assertFalse("RTL title ($rtlTitle) must not overlap Back ($rtlBack)", rtlTitle.overlaps(rtlBack))
        assertTrue(
            "RTL title right (${rtlTitle.right}) <= Back left (${rtlBack.left}) - 12",
            rtlTitle.right <= rtlBack.left - 11.5f,
        )

        // Hiding again removes semantics once faded out.
        visible = false
        compose.waitForIdle()
        compose.onNodeWithTag(COLLAPSING_TOP_BAR_TAG).assertDoesNotExist()
        compose.onNodeWithText(longTitle).assertDoesNotExist()
    }
}
