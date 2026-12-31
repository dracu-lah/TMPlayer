package com.tmplayer.player

import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import com.tmplayer.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * A running number keeps its width while its digits change. Measured in Manrope, whose own digits
 * differ by up to half in width; Android's Roboto is even already.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RunningNumbersTest {

    private val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
    private val manrope = Typeface.createFromAsset(activity.assets, "fonts/Manrope-600.ttf")

    private fun assertStill(view: TextView) {
        view.typeface = manrope
        assertEquals(view.paint.measureText("1:11:11"), view.paint.measureText("8:48:48"), 0.01f)
    }

    @Test
    fun `the font's own digits are not one width, so the test can fail`() {
        val view = TextView(activity).apply { typeface = manrope }
        assertNotEquals(view.paint.measureText("1:11:11"), view.paint.measureText("8:48:48"), 1f)
    }

    @Test
    fun `clock, position, length and the television's time hold still`() {
        val controls = LayoutInflater.from(activity).inflate(R.layout.player_controls, FrameLayout(activity), false)
        for (id in intArrayOf(R.id.controls_clock, R.id.times_position, R.id.times_duration, R.id.controls_time)) {
            assertStill(controls.findViewById(id))
        }
    }

    @Test
    fun `the next video countdown and the way back hold still`() {
        val root = FrameLayout(activity)
        val below = View(activity).also(root::addView)
        assertStill(NextUpCard(root, below, false, {}, {}).view.getChildAt(0) as TextView)
        assertStill(UndoSeekChip(root, below).view.getChildAt(0) as TextView)
    }
}
