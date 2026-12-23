package com.tmplayer.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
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

    private fun row(effects: Effects) {
        Motion.level = effects
        compose.setContent {
            val room = rememberGlideRoom()
            Box(Modifier.width(400.dp).height(100.dp)) {
                EdgeStep(start = room, end = room) {
                    LazyRow(
                        modifier = Modifier.glideJumps(horizontal = true).overhang(room),
                        contentPadding = PaddingValues(horizontal = room),
                    ) {
                        items(10) { i -> Box(Modifier.testTag("card-$i").width(120.dp).height(80.dp).background(Color.Gray).focusable()) }
                    }
                }
            }
        }
        compose.onNodeWithTag("card-0").requestFocus()
        compose.waitForIdle()
    }

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
    }

    private fun left(tag: String): Dp = compose.onNodeWithTag(tag).getUnclippedBoundsInRoot().left

    private fun top(tag: String): Dp = compose.onNodeWithTag(tag).getUnclippedBoundsInRoot().top

    /**
     * How far from its resting place [tag] stands shortly after [key]. The list's own scroll is
     * itself still moving then, so the glide is measured against the same step without it.
     */
    private fun behind(key: Key, tag: String, read: (String) -> Dp): Float {
        compose.mainClock.autoAdvance = false
        press(key)
        compose.mainClock.advanceTimeBy(48)
        val early = read(tag)
        compose.mainClock.advanceTimeBy(1_000)
        val rest = read(tag)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        return (early - rest).value
    }

    @Test
    fun atFullARowStandsFurtherBackThanTheSameStepWithoutAGlide() {
        row(Effects.Off)
        repeat(3) { press(Key.DirectionRight); compose.waitForIdle() }
        val plain = behind(Key.DirectionRight, "card-4", ::left)
        compose.runOnUiThread { Motion.level = Effects.Full }
        compose.waitForIdle()
        val glided = behind(Key.DirectionRight, "card-5", ::left)
        compose.onNodeWithTag("card-5").assertIsFocused()
        assertTrue("plain $plain, glided $glided", glided > plain + 4f)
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
        row(Effects.Full)
        assertEquals(0f, left("card-0").value, 0.5f)
    }

    @Test
    fun atFullAPageStandsFurtherBackByNoMoreThanItsOwnStep() {
        Motion.level = Effects.Off
        compose.setContent {
            Box(Modifier.width(200.dp).height(300.dp)) {
                EdgeStep(start = 0.dp, end = 0.dp) {
                    LazyColumn(Modifier.glideJumps(horizontal = false)) {
                        items(20) { i -> Box(Modifier.testTag("line-$i").width(200.dp).height(100.dp).focusable()) }
                    }
                }
            }
        }
        compose.onNodeWithTag("line-0").requestFocus()
        compose.waitForIdle()
        repeat(3) { press(Key.DirectionDown); compose.waitForIdle() }
        val plain = behind(Key.DirectionDown, "line-4", ::top)
        compose.runOnUiThread { Motion.level = Effects.Full }
        compose.waitForIdle()
        val glided = behind(Key.DirectionDown, "line-5", ::top)
        compose.onNodeWithTag("line-5").assertIsFocused()
        assertTrue("plain $plain, glided $glided", glided > plain + 1f && glided - plain <= Glide.PageMax.value + 1f)
    }

    @Test
    fun aHeldArrowGlidesOnEveryOtherStepAndAReleasedOneStartsAfresh() {
        val keys = HeldArrow()
        val shown = (0 until 4).map { keys.heard(true); keys.glides }
        assertEquals(listOf(true, false, true, false), shown)
        assertTrue(keys.held)
        keys.heard(false)
        keys.heard(true)
        assertTrue(keys.glides && !keys.held)
    }
}
