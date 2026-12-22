package com.tmplayer.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.theme.Motion
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The glide after the jump ([GlideState]), on a clock the test holds, and its layer. */
class GlideTest {

    @get:Rule
    val compose = createComposeRule()

    @After
    fun resetMotion() {
        Motion.reduced = false
    }

    private var clock = 0L

    /** One frame [millis] after the last. */
    private fun GlideState.after(millis: Long = 16) {
        clock += millis * 1_000_000
        frame(clock)
    }

    private fun GlideState.row(distance: Float, held: Boolean = false, ageMs: Long = 0) =
        step(distance, maxPx = 138f, durationMs = Glide.RowMs, ageMs = ageMs, held = held)

    /** Frames until at rest; how long that took. */
    private fun GlideState.settle(): Long {
        var spent = 0L
        while (running) {
            after()
            spent += 16
            check(spent < 2_000) { "never rests" }
        }
        return spent
    }

    @Test
    fun `starts at the whole distance, runs to zero and rests`() {
        val glide = GlideState()
        glide.row(100f)
        assertEquals(100f, glide.offset, 0.01f)
        glide.after()
        assertEquals(100f, glide.offset, 0.01f)
        var last = glide.offset
        repeat(4) {
            glide.after()
            assertTrue(glide.offset < last)
            last = glide.offset
        }
        glide.settle()
        assertEquals(0f, glide.offset, 0f)
        assertFalse(glide.running)
    }

    @Test
    fun `time counts from the key event`() {
        val late = GlideState()
        late.row(100f, ageMs = 80)
        assertTrue(late.offset in 1f..50f)
        val stale = GlideState()
        stale.row(100f, ageMs = 500)
        assertEquals(0f, stale.offset, 0f)
        assertFalse(stale.running)
    }

    @Test
    fun `a press during a glide adds its distance, clamped to one card`() {
        val glide = GlideState()
        glide.row(100f)
        repeat(4) { glide.after() }
        val first = glide.offset
        glide.row(20f)
        assertEquals(first + 20f, glide.offset, 0.01f)
        glide.after()
        glide.row(200f)
        assertEquals(138f, glide.offset, 0.01f)
        glide.row(-500f)
        assertEquals(-138f, glide.offset, 0.01f)
        assertTrue(glide.settle() <= Glide.RowMs + 32)
    }

    @Test
    fun `a held key glides on every other step at most and rests soon after the release`() {
        val glide = GlideState()
        glide.row(100f)
        var glided = 0
        repeat(20) {
            glide.after(32)
            glide.after(16)
            val before = glide.offset
            glide.row(100f, held = true)
            if (glide.offset != before) glided++
            assertTrue(glide.offset <= 138f)
        }
        assertEquals(10, glided)
        assertTrue(glide.settle() <= 160 + 16)
    }

    @Test
    fun `a long frame goes on from the time left, never from the start`() {
        val glide = GlideState()
        glide.row(100f)
        glide.after()
        glide.after()
        glide.after(90)
        assertTrue(glide.offset < 10f)
        glide.settle()
    }

    @Test
    fun `two slow frames end a glide, three such glides running make cuts`() {
        val gate = GlideGate()
        val glide = GlideState(gate)
        repeat(3) {
            assertFalse(gate.cut)
            glide.row(100f)
            glide.after()
            glide.after(60)
            assertTrue(glide.running)
            glide.after(60)
            assertFalse(glide.running)
            assertEquals(0f, glide.offset, 0f)
        }
        assertTrue(gate.cut)
        glide.row(100f)
        assertEquals(0f, glide.offset, 0f)
        assertFalse(glide.running)
    }

    @Test
    fun `a clean glide ends the run of slow ones`() {
        val gate = GlideGate()
        val glide = GlideState(gate)
        fun slow() {
            glide.row(100f)
            glide.after()
            glide.after(60)
            glide.after(60)
        }
        slow()
        slow()
        glide.row(100f)
        glide.settle()
        slow()
        assertFalse(gate.cut)
    }

    @Test
    fun `motion off and garbage distances leave it still`() {
        val glide = GlideState()
        glide.allowed = false
        glide.row(100f)
        assertEquals(0f, glide.offset, 0f)
        glide.allowed = true
        for (bad in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, 0f)) glide.row(bad)
        glide.step(100f, maxPx = Float.NaN, durationMs = Glide.RowMs)
        glide.step(100f, maxPx = -1f, durationMs = Glide.RowMs)
        glide.step(100f, maxPx = 138f, durationMs = 0)
        assertEquals(0f, glide.offset, 0f)
        assertFalse(glide.running)
        glide.row(100f)
        glide.allowed = false
        assertEquals(0f, glide.offset, 0f)
        assertFalse(glide.running)
    }

    private lateinit var shown: GlideState
    private var compositions = 0
    private var layouts = 0

    private fun show(direction: LayoutDirection) {
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                Box(Modifier.size(400.dp)) {
                    shown = rememberGlide()
                    SideEffect { compositions++ }
                    Box(
                        Modifier
                            .layout { measurable, constraints ->
                                layouts++
                                val placeable = measurable.measure(constraints)
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                            .glide(shown, horizontal = true),
                    ) {
                        Box(Modifier.size(100.dp).testTag("card"))
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun x() = compose.onNodeWithTag("card").fetchSemanticsNode().positionInRoot.x

    private fun moved(direction: LayoutDirection): Float {
        show(direction)
        val rest = x()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { shown.row(100f) }
        compose.mainClock.advanceTimeByFrame()
        return x() - rest
    }

    @Test
    fun `left to right, a step forward starts that far right`() {
        assertEquals(100f, moved(LayoutDirection.Ltr), 1f)
    }

    @Test
    fun `right to left, the sign turns`() {
        assertEquals(-100f, moved(LayoutDirection.Rtl), 1f)
    }

    @Test
    fun `a glide recomposes and lays out nothing, and leaves no frames behind`() {
        show(LayoutDirection.Ltr)
        val rest = x()
        val composed = compositions
        val laidOut = layouts
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { shown.row(100f) }
        repeat(30) { compose.mainClock.advanceTimeByFrame() }
        assertFalse(shown.running)
        assertEquals(rest, x(), 0f)
        assertEquals(composed, compositions)
        assertEquals(laidOut, layouts)
    }

    @Test
    fun `Reduce motion keeps the layer still`() {
        Motion.reduced = true
        assertEquals(0f, moved(LayoutDirection.Ltr), 0f)
    }
}
