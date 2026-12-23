package com.tmplayer.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.CompositionLocalProvider
import kotlin.math.abs
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.Motion
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.test.isFocused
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

/** The television's row and page slide: it follows the list's own jump, only at Full. */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class GlideScrollTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val tv = Motion.television
    private val level = Motion.level

    @Before
    fun television() {
        Motion.television = true
    }

    @After
    fun back() {
        Motion.television = tv
        Motion.level = level
    }

    private lateinit var column: LazyListState
    private lateinit var row: LazyListState

    /** The gate the first row of [rows] glides by. */
    private var firstGate: GlideGate? = null

    /** A list of rows as Home has them, each scrolling on one step Down and one step Right. */
    private fun rows(effects: Effects) {
        Motion.level = effects
        compose.setContent {
            val room = rememberGlideRoom()
            column = rememberLazyListState()
            Box(Modifier.width(400.dp).height(200.dp)) {
                EdgeStep(start = 0.dp, end = 0.dp) {
                    StepList(column) {
                        LazyColumn(Modifier.glideJumps(horizontal = false), state = column) {
                            items(10) { y ->
                                val state = rememberLazyListState()
                                if (y == 1) row = state
                                EdgeStep(start = room, end = room) {
                                    StepList(state) {
                                        if (y == 0) firstGate = LocalGlideGate.current
                                        LazyRow(
                                            Modifier.glideJumps(horizontal = true).overhang(room),
                                            state = state,
                                            contentPadding = PaddingValues(horizontal = room),
                                        ) {
                                            items(10) { x ->
                                                Box(Modifier.testTag("card-$y-$x").width(300.dp).height(150.dp).background(Color.Gray).focusable())
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        compose.onNodeWithTag("card-0-0").requestFocus()
        compose.waitForIdle()
    }

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
    }

    private fun place(state: LazyListState) = state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset

    private fun left(tag: String): Float = compose.onNodeWithTag(tag).getUnclippedBoundsInRoot().left.value

    /** One Down, then one Right: each list has its final offset on the next frame. */
    private fun stepsInOneFrame(effects: Effects) {
        rows(effects)
        compose.mainClock.autoAdvance = false
        for ((key, list) in listOf(Key.DirectionDown to { column }, Key.DirectionRight to { row })) {
            val before = place(list())
            press(key)
            compose.mainClock.advanceTimeByFrame()
            val next = place(list())
            compose.mainClock.advanceTimeBy(1_000)
            assertTrue("$key scrolled", next != before)
            assertEquals("$key was done on the next frame", place(list()), next)
        }
        compose.onNodeWithTag("card-1-1").assertIsFocused()
        compose.mainClock.autoAdvance = true
        // Returns only once nothing asks for another frame.
        compose.waitForIdle()
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun aStepUnderAPixelIsNoStep() {
        var wanted = 0f
        var spec: BringIntoViewSpec? = null
        compose.setContent {
            column = rememberLazyListState()
            CompositionLocalProvider(
                LocalBringIntoViewSpec provides object : BringIntoViewSpec {
                    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = wanted
                },
            ) {
                StepList(column) {
                    spec = LocalBringIntoViewSpec.current
                    LazyColumn(Modifier.height(200.dp), state = column) {
                        items(10) { Box(Modifier.width(100.dp).height(150.dp)) }
                    }
                }
            }
        }
        compose.waitForIdle()
        val container = column.layoutInfo.viewportSize.height.toFloat()
        fun asked(distance: Float): Float {
            wanted = distance
            return compose.runOnIdle { spec!!.calculateScrollDistance(0f, 10f, container) }
        }
        // Under half a pixel the list moves nothing by itself, so the distance is handed on.
        assertEquals(0.4f, asked(0.4f), 0f)
        for (distance in listOf(0.6f, -0.6f, 0.99f)) assertEquals(0f, asked(distance), 0f)
        compose.waitForIdle()
        assertEquals(0 to 0, place(column))
        // A pixel and more is still stepped.
        asked(20f)
        compose.waitForIdle()
        assertEquals(0 to 20, place(column))
    }

    @Test
    fun atFullEachListStepsInOneFrame() = stepsInOneFrame(Effects.Full)

    @Test
    fun atSubtleEachListStepsInOneFrame() = stepsInOneFrame(Effects.Subtle)

    @Test
    fun atOffEachListStepsInOneFrame() = stepsInOneFrame(Effects.Off)

    /** How far the focused card stands from its resting place two frames after the step Right. */
    private fun behind(effects: Effects): Float {
        rows(effects)
        press(Key.DirectionDown)
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        press(Key.DirectionRight)
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        val early = left("card-1-1")
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithTag("card-1-1").assertIsFocused()
        return early - left("card-1-1")
    }

    @Test
    fun atFullTheLayerAloneSlidesAfterTheStep() {
        val behind = behind(Effects.Full)
        assertTrue("still on its way: $behind", behind > 4f && behind <= Glide.RowMax.value + 1f)
    }

    @Test
    fun atSubtleTheStepIsACut() = assertEquals(0f, behind(Effects.Subtle), 0.5f)

    @Test
    fun atOffTheStepIsACut() = assertEquals(0f, behind(Effects.Off), 0.5f)

    @Test
    fun aHeldArrowLosesNoStep() {
        rows(Effects.Full)
        compose.onRoot().performKeyInput {
            keyDown(Key.DirectionRight)
            advanceEventTime(1_200)
            keyUp(Key.DirectionRight)
        }
        compose.waitForIdle()
        press(Key.DirectionLeft)
        press(Key.DirectionRight)
        compose.waitForIdle()
        assertTrue(compose.onAllNodes(isFocused()).fetchSemanticsNodes().size == 1)
    }

    private fun top(tag: String): Float = compose.onNodeWithTag(tag).getUnclippedBoundsInRoot().top.value

    /** A list with a plain sideways row for its first item, as the series page has its season tabs. */
    @Test
    fun aPlainRowInAListLeavesTheListsGlideToTheList() {
        Motion.level = Effects.Full
        compose.setContent {
            column = rememberLazyListState()
            Box(Modifier.width(400.dp).height(200.dp)) {
                EdgeStep(start = 0.dp, end = 0.dp) {
                    StepList(column) {
                        LazyColumn(Modifier.glideJumps(horizontal = false), state = column) {
                            item {
                                Row(Modifier.glideJumps(horizontal = true).horizontalScroll(rememberScrollState())) {
                                    repeat(5) { Box(Modifier.testTag("tab-$it").width(100.dp).height(48.dp).focusable()) }
                                }
                            }
                            items(10) { Box(Modifier.testTag("line-$it").width(300.dp).height(100.dp).focusable()) }
                        }
                    }
                }
            }
        }
        compose.onNodeWithTag("line-0").requestFocus()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        press(Key.DirectionDown)
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        val early = top("line-1") to left("line-1")
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithTag("line-1").assertIsFocused()
        assertTrue("the list is still on its way down", abs(early.first - top("line-1")) > 4f)
        assertEquals("nothing slid sideways", left("line-1"), early.second, 0.5f)
    }

    @Test
    fun aRowLeftWithTheArrowDownGlidesAgainOnTheNextPress() {
        rows(Effects.Full)
        // Down leaves the row, so its release is heard by the row below.
        press(Key.DirectionDown)
        compose.waitForIdle()
        compose.onNodeWithTag("card-0-0").requestFocus()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        press(Key.DirectionRight)
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        val early = left("card-0-1")
        compose.mainClock.advanceTimeBy(1_000)
        assertTrue("glides", early - left("card-0-1") > 4f)
    }

    /** Three slow glides seen by one row, and the screen's next glide is a cut, in any row. */
    @Test
    fun oneSlowRowTurnsTheGlideOffForTheWholeScreen() {
        rows(Effects.Full)
        // The test clock cannot make a long frame, so the slow ones are told to the first row's gate.
        compose.runOnIdle { repeat(GlideGate.SlowFrames * GlideGate.SlowGlides) { firstGate?.frame(GlideGate.SlowMs + 1) } }
        press(Key.DirectionDown)
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        press(Key.DirectionRight)
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        val early = left("card-1-1")
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithTag("card-1-1").assertIsFocused()
        assertEquals("a cut", left("card-1-1"), early, 0.5f)
    }

    /** The player's episode list: its season chips stay at the top, and the step is still one frame. */
    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun aListWithAStickyHeaderStepsInOneFrame() {
        Motion.level = Effects.Full
        compose.setContent {
            column = rememberLazyListState()
            Box(Modifier.width(400.dp).height(300.dp)) {
                StepList(column, stuck = { column.stuckSize("head") }) {
                    LazyColumn(state = column) {
                        stickyHeader(key = "head") { Box(Modifier.width(300.dp).height(60.dp).background(Color.Black)) }
                        items(20) { Box(Modifier.testTag("line-$it").width(300.dp).height(80.dp).focusable()) }
                    }
                }
            }
        }
        compose.onNodeWithTag("line-0").requestFocus()
        compose.waitForIdle()
        repeat(3) {
            compose.mainClock.autoAdvance = false
            press(Key.DirectionDown)
            compose.mainClock.advanceTimeByFrame()
            val next = place(column)
            compose.mainClock.advanceTimeBy(1_000)
            assertEquals("step $it was done on the next frame", place(column), next)
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
        }
        assertTrue("scrolled", place(column) != 0 to 0)
        compose.onNodeWithTag("line-3").assertIsFocused()
    }

    private fun slidesAt(effects: Effects): Boolean {
        Motion.level = effects
        var slides = true
        compose.setContent { slides = rememberSlides() }
        compose.waitForIdle()
        return slides
    }

    @Test
    fun atSubtleNothingSlides() = assertEquals(false, slidesAt(Effects.Subtle))

    @Test
    fun atOffNothingSlides() = assertEquals(false, slidesAt(Effects.Off))

    @Test
    fun aPhoneNeverSlides() {
        Motion.television = false
        assertEquals(false, slidesAt(Effects.Full))
    }

    @Test
    fun theOverhangLeavesEveryCardWhereItStood() {
        rows(Effects.Full)
        assertEquals(0f, left("card-0-0"), 0.5f)
    }

    @Test
    fun aHeldArrowGlidesOnEveryOtherStepAndAReleasedOneStartsAfresh() {
        val keys = HeldArrow()
        val shown = (0 until 4).map { keys.heard(it); keys.glides }
        assertEquals(listOf(true, false, true, false), shown)
        assertTrue(keys.held)
        keys.heard(0)
        assertTrue(keys.glides && !keys.held)
    }
}
