package com.tmplayer.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** The phone's sheet under a finger: one to one, whatever its content does, with a firm stop at the top. */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h873dp-port-night-440dpi")
class PhoneSheetDragTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val late = mutableStateOf(0.dp)
    private var closed = 0
    private var pressed = 0

    private fun top(): Float = sheet().boundsInRoot.top

    private fun sheet() = rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle)).fetchSemanticsNode()

    private fun open(height: Dp, half: Boolean) {
        rule.setContent {
            TMPlayerTheme {
                val body: @androidx.compose.runtime.Composable () -> Unit = {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                        Text("A line", Modifier.testTag("line").clickable { pressed++ })
                        Spacer(Modifier.height(height + late.value))
                    }
                }
                if (half) PhoneSheetHost.Sheet({ closed++ }, false) { body() } else PhoneSheet({ closed++ }) { body() }
            }
        }
        rule.waitForIdle()
        rule.runOnUiThread {
            val bars = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS, 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, 44))
                .build()
            ViewCompat.dispatchApplyWindowInsets(ShadowDialog.getLatestDialog()!!.window!!.decorView, bars)
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
    }

    private fun window() = rule.onAllNodes(isRoot()).let { it[it.fetchSemanticsNodes().size - 1] }

    /** Down, a hold, then one of [steps] a frame; how far the sheet went in each. The finger stays down. */
    private fun drag(from: Float, steps: List<Float>, hold: Long = 600, each: (Int) -> Unit = {}): List<Float> {
        var y = from
        window().performTouchInput { down(Offset(500f, y)) }
        if (hold > 0) rule.mainClock.advanceTimeBy(hold)
        var last = top()
        return steps.mapIndexed { i, step ->
            each(i)
            y += step
            window().performTouchInput { moveTo(Offset(500f, y), delayMillis = 16) }
            rule.mainClock.advanceTimeByFrame()
            val now = top()
            (now - last).also { last = now }
        }
    }

    private fun letGo(frames: Int = 60): List<Float> {
        window().performTouchInput { up() }
        return buildList {
            repeat(frames) {
                rule.mainClock.advanceTimeByFrame()
                if (closed > 0) return@buildList
                add(top())
            }
        }
    }

    /** Every step after the slop is the finger's own. */
    private fun assertFollows(moved: List<Float>, step: Float) {
        val from = moved.indexOfFirst { it != 0f } + 1
        assertTrue("never moved: $moved", from in 1..12)
        assertEquals(List(moved.size - from) { step }, moved.drop(from))
    }

    @Test
    fun aSteadyFingerIsFollowedOneToOne() {
        open(560.dp, half = true)
        assertFollows(drag(1_700f, List(40) { -10f }), -10f)
    }

    @Test
    fun theHandleIsFollowedOneToOne() {
        open(300.dp, half = false)
        assertFollows(drag(top() + 60f, List(30) { 5f }), 5f)
    }

    @Test
    fun aSheetNearlyAsTallAsTheScreenIsNotThrownBack() {
        open(760.dp, half = false)
        assertFollows(drag(top() + 600f, List(30) { 6f }), 6f)
    }

    @Test
    fun aTallSheetStopsUnderTheStatusBar() {
        open(1_200.dp, half = true)
        val moved = drag(1_700f, List(130) { -10f })
        assertTrue("went back: $moved", moved.all { it <= 0f })
        assertEquals(STATUS.toFloat(), top(), 0.5f)
        val after = letGo()
        assertTrue("moved on: $after", after.all { it == STATUS.toFloat() })
    }

    @Test
    fun whatArrivesDuringADragWaitsForTheSheetToRest() {
        open(560.dp, half = true)
        val height = sheet().size.height
        assertFollows(drag(1_700f, List(40) { -10f }) { if (it == 12) late.value = 80.dp }, -10f)
        assertEquals(height, sheet().size.height)
        val after = letGo(90)
        assertEquals(height + 220, sheet().size.height)
        assertEquals((2_400 - height - 220).toFloat(), after.last(), 1f)
        assertTrue("jumped: $after", after.zipWithNext { a, b -> a - b }.all { it in -1f..90f })
    }

    @Test
    fun anOpenSheetFlickedUpKeepsStill() {
        open(300.dp, half = false)
        val rest = top()
        val _ = drag(1_800f, List(8) { -60f }, hold = 0)
        assertEquals(List(60) { rest }, letGo())
    }

    @Test
    fun aListThrownBackToItsTopLeavesTheSheetStill() {
        open(1_200.dp, half = true)
        val _ = drag(1_700f, List(20) { -60f }, hold = 0)
        val _ = letGo()
        val _ = drag(1_700f, List(10) { -30f }, hold = 0)
        val _ = letGo()
        val _ = drag(900f, List(4) { 70f }, hold = 0)
        assertEquals(List(60) { STATUS.toFloat() }, letGo())
    }

    @Test
    fun aPullAndAFlickStillCloseItAndAPressStillPresses() {
        open(300.dp, half = false)
        rule.onNodeWithTag("line").performTouchInput { click() }
        rule.mainClock.advanceTimeBy(100)
        assertEquals(1, pressed)
        val _ = drag(1_800f, List(4) { 40f }, hold = 0)
        val _ = letGo()
        assertEquals(1, closed)
    }

    @Test
    fun aSlowPullPastTheThresholdCloses() {
        open(300.dp, half = false)
        val _ = drag(1_800f, List(50) { 8f })
        val _ = letGo()
        assertEquals(1, closed)
    }

    private companion object {
        const val STATUS = 96
    }
}
