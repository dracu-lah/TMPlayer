package com.tmplayer.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.theme.Motion
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** [Origin]: a pressed part leaves its window bounds on the press, for what opens to grow from. */
class OriginTest {

    @get:Rule
    val compose = createComposeRule()

    private val source = MutableInteractionSource()
    private var shown by mutableStateOf(true)
    private var left by mutableStateOf(20)
    private var density = 1f

    @Before
    fun clear() {
        Origin.take()
    }

    @After
    fun reset() {
        Motion.reduced = false
    }

    private fun show() {
        compose.setContent {
            density = LocalDensity.current.density
            Box(Modifier.size(200.dp)) {
                if (shown) {
                    Box(
                        Modifier
                            .offset(x = left.dp, y = 30.dp)
                            .size(50.dp, 40.dp)
                            .testTag("card")
                            .pressScale(source)
                            .clickable(source, indication = null) {},
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun press() {
        compose.onNodeWithTag("card").performTouchInput { click() }
        compose.waitForIdle()
    }

    private fun rect(x: Int) = Rect(x * density, 30 * density, (x + 50) * density, 70 * density)

    @Test
    fun aPressLeavesWhereThePartStoodOnce() {
        show()
        press()
        val origin = Origin.take()
        assertNotNull(origin)
        assertEquals(rect(20), origin!!.pressed)
        assertNull("given out once", Origin.take())
    }

    @Test
    fun theWayBackReadsWhereThePartStandsNow() {
        show()
        press()
        val origin = Origin.take()!!
        compose.runOnIdle { left = 100 }
        compose.waitForIdle()
        assertEquals(rect(100), origin.now())
        assertEquals("the press is remembered as it was", rect(20), origin.pressed)
        compose.runOnIdle { shown = false }
        compose.waitForIdle()
        assertNull("gone: only a fade", origin.now())
    }

    @Test
    fun itIsLeftWithLessMotionToo() {
        Motion.reduced = true
        show()
        press()
        assertNotNull(Origin.take())
    }

    @Test
    fun anOldPressOpensNothing() {
        val clock = TestTimeSource()
        val mark = clock.markNow()
        Origin.leave(Origin(Rect(0f, 0f, 10f, 10f)) { null }, mark)
        clock += 2.seconds
        assertNull(Origin.take())
    }

    @Test
    fun nothingIsNoPlace() {
        Origin.leave(Origin(Rect.Zero) { null })
        assertNull(Origin.take())
    }
}
