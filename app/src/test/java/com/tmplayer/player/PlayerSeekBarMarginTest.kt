package com.tmplayer.player

import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import androidx.fragment.app.FragmentActivity
import com.tmplayer.R
import com.tmplayer.data.FormFactor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The track Media3 draws stands in from its view by half the dot: on a television it starts where the title does. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlayerSeekBarMarginTest {

    @After
    fun tearDown() {
        FormFactor.override(false)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `a television's seek bar begins on the title's margin`() = onMargin()

    @Test
    @Config(sdk = [35], qualifiers = "w1920dp-h1080dp-land-television-night-mdpi")
    fun `a large television's seek bar begins on the title's margin`() = onMargin()

    private fun onMargin() {
        FormFactor.override(true)
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        activity.setTheme(R.style.Theme_TMPlayer_Player)
        val root = FrameLayout(activity)
        LayoutInflater.from(activity).inflate(R.layout.player_controls, root, true)
        activity.setContentView(root)
        root.findViewById<View>(R.id.player_controls).visibility = View.VISIBLE
        shadowOf(Looper.getMainLooper()).idle()
        fun left(id: Int) = IntArray(2).also { root.findViewById<View>(id).getLocationInWindow(it) }[0]
        val dot = root.resources.getDimension(R.dimen.player_scrubber_dragged)
        val track = left(R.id.controls_timebar) + dot / 2f
        assertEquals(left(R.id.controls_title).toFloat(), track, root.resources.displayMetrics.density)
    }
}
