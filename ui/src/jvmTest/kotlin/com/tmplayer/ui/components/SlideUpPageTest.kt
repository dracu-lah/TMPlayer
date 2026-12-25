package com.tmplayer.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performClick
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
@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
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
    fun aPageGoingIntoItsCardStaysWholeUntilItIsAsGoodAsTheCard() {
        assertEquals(1f, Deeper.alpha(0.2f, windowed = true, leaving = true))
        assertEquals(1f, Deeper.alpha(0.08f, windowed = true, leaving = true))
        assertEquals(0f, Deeper.alpha(0f, windowed = true, leaving = true))
        assertEquals(0.2f, Deeper.alpha(0.2f, windowed = false, leaving = true))
        assertTrue(Deeper.alpha(0.2f, windowed = true) < 1f)
    }

    @Test
    fun theCollapsedBarsGroundLetsNothingUnderItThrough() {
        var ground = Color.Unspecified
        compose.setContent {
            TmMaterialTheme(dark = true) {
                ground = com.tmplayer.ui.theme.Tone.surface
                Box(Modifier.size(200.dp, 80.dp).background(Color.Magenta).testTag("under")) {
                    CollapsingTopBar(title = "", visible = true, applyStatusInsets = false)
                }
            }
        }
        compose.waitForIdle()
        val pixels = compose.onNodeWithTag("under").captureToImage().toPixelMap()
        assertEquals(ground.toArgb(), pixels[pixels.width / 2, 8].toArgb())
    }

    @Test
    fun topClearanceMatchesFloatingPageButtonGeometry() {
        assertEquals(66.dp, FloatingChrome.TopClearance)
        assertEquals(10.dp + FloatingChrome.PageButton + FloatingChrome.Gap, FloatingChrome.TopClearance)
    }

    @Test
    fun aTouchPageStartsBelowAndLeavesDownwardsEvenWithACardPressed() {
        val stage = stage()
        stage.openFromCard()
        val state = checkNotNull(stage.state)
        val height = state.sheetHeightPx.toFloat()
        assertEquals("no window on a touch screen", null, state.windowCard())
        assertEquals("the card is not kept for the next page or menu", null, Origin.take())
        assertTrue("starts below (${pageTop()} of $height)", pageTop() > height * 0.5f)
        advanceUntil("rises") { state.openProgress >= 0.999f }
        compose.mainClock.advanceTimeBy(500L)
        assertEquals(0f, pageTop(), 0.5f)

        compose.runOnIdle { state.requestClose() }
        var last = 0f
        repeat(6) {
            compose.mainClock.advanceTimeByFrame()
            val top = state.currentTranslationY()
            assertTrue("goes on down ($last to $top)", top >= last)
            assertEquals("whole, not faded", 1f, state.currentSheetAlpha(0f), 0.001f)
            last = top
        }
        assertTrue("on its way down ($last)", last > 0f)
        advanceUntil("dismisses") { stage.dismissed == 1 }
        assertEquals(height, state.currentTranslationY(), 0.5f)
    }

    @Test
    fun frameOneHasTheTelevisionPageLaidOutWholeAndGrowingFromTheCard() {
        Motion.television = true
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
        leaveCard()
        open = true
        compose.mainClock.advanceTimeByFrame()

        val state = checkNotNull(capturedState)
        val height = state.sheetHeightPx.toFloat()
        assertTrue("measured sheet height > 0, got $height", height > 0f)
        assertEquals("laid out at its place at once", 0f, pageTop(), 0.5f)
        assertEquals(0f, state.currentTranslationY(), 0.5f)
        assertTrue("already on its way (${state.openProgress})", state.openProgress > 0f && state.openProgress < 1f)
        assertEquals(CARD, state.windowCard())
        assertEquals("words wait for half way", 0f, state.trailingProgress, 0.001f)

        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        assertEquals(1f, state.openProgress, 0.001f)
        assertEquals(1f, state.trailingProgress, 0.001f)
        assertEquals(0f, pageTop(), 0.5f)
    }

    private fun pageTop(): Float = compose.onNodeWithTag(SLIDE_UP_PAGE_TAG).fetchSemanticsNode().boundsInRoot.top

    private fun leaveCard(card: Rect = CARD, now: () -> Rect? = { card }) = Origin.leave(Origin(card, read = now))

    /** A page with a button of its own, opened from [leaveCard]'s card with the clock held. */
    private class Stage {
        var open by mutableStateOf(false)
        var generation by mutableStateOf(0)
        var dismissed = 0
        var clicks = 0
        var keys = 0
        var state: SlideUpPageState? = null
    }

    private fun stage(direction: LayoutDirection = LayoutDirection.Ltr): Stage {
        val stage = Stage()
        compose.setContent {
            TmMaterialTheme(dark = true) {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Box(Modifier.size(400.dp, 600.dp)) {
                        if (stage.open) {
                            androidx.compose.runtime.key(stage.generation) {
                                val state = rememberSlideUpPageState(onDismiss = { stage.dismissed++ })
                                stage.state = state
                                val focus = androidx.compose.runtime.remember { FocusRequester() }
                                SlideUpPage(onDismiss = { stage.dismissed++ }, state = state) {
                                    Box(Modifier.fillMaxSize().background(Color.DarkGray)) {
                                        Box(
                                            Modifier
                                                .size(120.dp)
                                                .align(Alignment.Center)
                                                .testTag("button")
                                                .focusRequester(focus)
                                                .onKeyEvent {
                                                    if (it.type == KeyEventType.KeyDown) stage.keys++
                                                    false
                                                }
                                                .clickable { stage.clicks++ },
                                        )
                                    }
                                }
                                androidx.compose.runtime.LaunchedEffect(Unit) { focus.requestFocus() }
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        return stage
    }

    private fun Stage.openFromCard() {
        leaveCard()
        open = true
        compose.mainClock.advanceTimeByFrame()
    }

    private fun advanceUntil(limit: String, done: () -> Boolean) {
        var frames = 0
        while (!done()) {
            compose.mainClock.advanceTimeByFrame()
            assertTrue(limit, ++frames < 120)
        }
    }

    @Test
    fun aKeyOnTheFirstFrameReachesThePageAndAClosingPageTakesNoClick() {
        val stage = stage()
        stage.openFromCard()
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("button").performKeyInput { pressKey(Key.DirectionDown) }
        assertEquals("focus is final while the page still rises", 1, stage.keys)
        // The sheet has to bring the button up past the bottom edge before a finger can reach it.
        advanceUntil("the button is on screen") { checkNotNull(stage.state).openProgress >= 0.7f }
        assertTrue(checkNotNull(stage.state).openProgress < 1f)
        // A tap of no length: a mouse click takes frames of its own, and the button rises out from under it.
        compose.onNodeWithTag("button").performTouchInput { down(center); up() }
        compose.mainClock.advanceTimeByFrame()
        assertEquals("no click is lost while it rises", 1, stage.clicks)

        compose.runOnIdle { checkNotNull(stage.state).requestClose() }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("button").performTouchInput { down(center); up() }
        compose.mainClock.advanceTimeByFrame()
        assertEquals("what is leaving takes no click", 1, stage.clicks)
    }

    @Test
    fun aClosingPageIsCaughtAtThirtyAndSeventyPercentAndTurnedRound() {
        val stage = stage()
        for ((turn, share) in listOf(0.7f, 0.3f).withIndex()) {
            val dismissedBefore = stage.dismissed
            stage.generation++
            stage.openFromCard()
            val state = checkNotNull(stage.state)
            advanceUntil("opens") { state.openProgress >= 0.999f }
            compose.runOnIdle { state.requestClose() }
            advanceUntil("closes to $share") { state.openProgress <= share }

            // Caught: it stands still under the finger. Touched near the page's top edge, which is
            // still on the screen with the sheet most of the way down.
            compose.onNodeWithTag(SLIDE_UP_PAGE_TAG).performTouchInput { down(Offset(200f, 20f)) }
            compose.mainClock.advanceTimeByFrame()
            val held = state.openProgress
            compose.mainClock.advanceTimeBy(100L)
            assertFalse(state.isClosing)
            assertEquals("held at $share", held, state.openProgress, 0.001f)

            // Pushed back up: it opens again from where it was, with no jump.
            compose.onNodeWithTag(SLIDE_UP_PAGE_TAG).performTouchInput {
                moveTo(Offset(200f, -100f), delayMillis = 100L)
                up()
            }
            compose.mainClock.advanceTimeByFrame()
            assertTrue("goes on from $held (${state.openProgress})", state.openProgress >= held - 0.01f)
            advanceUntil("opens again, turn $turn") { state.openProgress >= 0.999f && state.dragOffsetPx == 0f }
            assertEquals(dismissedBefore, stage.dismissed)

            // Touched and let go without a push: it goes on closing.
            compose.runOnIdle { state.requestClose() }
            advanceUntil("closes to $share") { state.openProgress <= share }
            compose.onNodeWithTag(SLIDE_UP_PAGE_TAG).performTouchInput { down(Offset(200f, 20f)); up() }
            advanceUntil("dismisses") { stage.dismissed == dismissedBefore + 1 }
        }
    }

    @Test
    fun closingHalfwayThroughTheOpeningStartsFromWhereItIs() {
        val stage = stage()
        for (share in listOf(0.3f, 0.7f)) {
            stage.generation++
            stage.openFromCard()
            val state = checkNotNull(stage.state)
            advanceUntil("opens to $share") { state.openProgress >= share }
            val from = state.openProgress
            compose.runOnIdle { state.requestClose() }
            compose.mainClock.advanceTimeByFrame()
            assertTrue("no jump from $from (${state.openProgress})", kotlin.math.abs(state.openProgress - from) < 0.25f)
            advanceUntil("closes") { state.openProgress <= 0.001f }
        }
    }

    @Test
    fun withTheCardGoneThePageOnlyFades() {
        Motion.television = true
        var there = true
        val stage = stage()
        leaveCard { CARD.takeIf { there } }
        stage.open = true
        compose.mainClock.advanceTimeByFrame()
        val state = checkNotNull(stage.state)
        advanceUntil("opens") { state.openProgress >= 0.999f }
        there = false
        compose.runOnIdle { state.requestClose() }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        assertEquals(null, state.windowCard())
        assertEquals("its alpha is the share", state.openProgress, state.currentSheetAlpha(0f), 0.001f)
        advanceUntil("dismisses") { stage.dismissed == 1 }
    }

    @Test
    fun rightToLeftTheWindowStillGrowsFromWhereTheCardIs() {
        Motion.television = true
        val stage = stage(LayoutDirection.Rtl)
        val right = Rect(230f, 40f, 390f, 130f)
        leaveCard(right)
        stage.open = true
        compose.mainClock.advanceTimeByFrame()
        assertEquals("the card's own place, not its mirror", right, checkNotNull(stage.state).windowCard())
    }

    private companion object {
        val CARD = Rect(20f, 400f, 180f, 490f)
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
        assertEquals(1f, reducedState.trailingProgress, 0.001f)

        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        // A television: at Subtle and on a weak one it only fades; at Full the window grows from the card.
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
        leaveCard()
        tvOpen = true
        compose.mainClock.advanceTimeByFrame()
        assertEquals(0f, pageTop(), 0.5f)
        assertEquals(null, checkNotNull(tvState).windowCard())
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        for ((level, weak) in listOf(com.tmplayer.data.Effects.Full to false, com.tmplayer.data.Effects.Full to true)) {
            Motion.level = level
            Motion.lowEnd = weak
            Motion.television = true
            compose.mainClock.autoAdvance = false
            tvOpen = false
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.advanceTimeByFrame()
            leaveCard()
            tvOpen = true
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.advanceTimeByFrame()
            val state = checkNotNull(tvState)
            assertEquals(0f, pageTop(), 0.5f)
            assertEquals(if (weak) null else CARD, state.windowCard())
            compose.mainClock.advanceTimeBy(200)
            assertEquals("done in the television's 160 ms", 1f, state.openProgress, 0.001f)
            compose.mainClock.autoAdvance = true
        }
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
        // closes and invokes onDismiss.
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
