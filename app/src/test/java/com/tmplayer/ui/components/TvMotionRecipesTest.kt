package com.tmplayer.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Effects
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.browse.TabHighlight
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.rememberFocusScale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The television's focus growth, arriving pages and tab fill at Full, Subtle and Off. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvMotionRecipesTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val level = Motion.level

    @After
    fun back() {
        Motion.level = level
    }

    @Test
    fun focusGrowsIn120AndLetsGoIn80AndSnapsAtOff() {
        assertEquals(120, (Motion.focus<Float>(true, Effects.Full) as TweenSpec).durationMillis)
        assertEquals(80, (Motion.focus<Float>(false, Effects.Subtle) as TweenSpec).durationMillis)
        assertTrue(Motion.focus<Float>(true, Effects.Off) is SnapSpec)
    }

    private fun grownTo(effects: Effects): Float {
        Motion.level = effects
        var seen = 0f
        compose.setContent {
            val scale by rememberFocusScale(true, 1.04f)
            seen = scale
        }
        compose.waitForIdle()
        return seen
    }

    @Test
    fun subtleKeepsTheSmallGrowth() = assertEquals(1.04f, grownTo(Effects.Subtle), 0.001f)

    @Test
    fun offGrowsNothing() = assertEquals(1f, grownTo(Effects.Off), 0.001f)

    /** Where the arriving box stands a few frames after the change, against where it rests. */
    private fun arriving(effects: Effects, direction: LayoutDirection = LayoutDirection.Ltr): Float {
        Motion.level = effects
        var page by mutableIntStateOf(0)
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                Box(Modifier.arrive(page, dx = 48.dp, ms = 180).testTag("page").size(100.dp))
            }
        }
        compose.waitForIdle()
        val rest = compose.onNodeWithTag("page").getUnclippedBoundsInRoot().left
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            page = 1
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(48)
        val early = compose.onNodeWithTag("page").getUnclippedBoundsInRoot().left
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals("it rests where it stood", rest.value, compose.onNodeWithTag("page").getUnclippedBoundsInRoot().left.value, 0.5f)
        return early.value - rest.value
    }

    @Test
    fun atFullAPageSlidesInFromTheEnd() {
        val off = arriving(Effects.Full)
        assertTrue("slides in from the end: $off", off > 1f && off <= 48f)
    }

    @Test
    fun rightToLeftSlidesTheOtherWay() {
        val off = arriving(Effects.Full, LayoutDirection.Rtl)
        assertTrue("slides in from the other side: $off", off < -1f)
    }

    @Test
    fun atSubtleAPageOnlyFades() = assertEquals(0f, arriving(Effects.Subtle), 0.5f)

    @Test
    fun atOffAPageIsSimplyThere() = assertEquals(0f, arriving(Effects.Off), 0.5f)

    @Test
    fun theTabFillCoversTheNewTabFromTheStartAndEndsOnItAlone() {
        val home = Rect(100f, 0f, 200f, 40f)
        val chats = Rect(212f, 0f, 300f, 40f)
        for ((from, to) in listOf(home to chats, chats to home)) {
            val first = TabHighlight.stretch(from, to, 0f)
            assertTrue(first.left <= to.left && first.right >= to.right)
            assertTrue(first.left <= from.left && first.right >= from.right)
            assertEquals(to, TabHighlight.stretch(from, to, 1f))
        }
    }
}
