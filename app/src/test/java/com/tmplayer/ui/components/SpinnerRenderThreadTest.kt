package com.tmplayer.ui.components

import android.widget.ProgressBar
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The loading circle is the platform's indeterminate ProgressBar (animated on the RenderThread, so
 * it keeps turning while the main thread stalls), and a still arc, with no view, under Reduce motion.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class SpinnerRenderThreadTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun reset() {
        Motion.reduced = false
    }

    private fun bars(): List<ProgressBar> {
        val found = mutableListOf<ProgressBar>()
        fun walk(v: android.view.View) {
            if (v is ProgressBar) found += v
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(rule.activity.window.decorView)
        return found
    }

    @Test
    fun theTelevisionSpinnerIsAnIndeterminateProgressBar() {
        rule.setContent { Spinner() }
        rule.waitForIdle()
        val bar = bars().firstOrNull()
        assertNotNull("a ProgressBar view", bar)
        assertTrue(bar!!.isIndeterminate)
    }

    @Test
    fun underReduceMotionItIsAStillArcWithNoView() {
        Motion.reduced = true
        rule.setContent { Spinner() }
        rule.waitForIdle()
        assertNull(bars().firstOrNull())
        assertEquals(0, bars().size)
    }
}
