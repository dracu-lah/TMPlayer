package com.tmplayer.player

import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.graphics.Insets
import androidx.fragment.app.FragmentActivity
import com.tmplayer.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Round 22: on an upright phone the top bar's card ran off the edge and took More with it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class PlayerTopBarFitTest {

    @Test
    fun `upright, the name and every button are whole`() {
        for (dir in listOf("ldltr", "ldrtl")) {
            for (width in listOf(320, 360, 393, 412)) {
                for (font in listOf(1.0f, 1.3f, 2.0f)) check("$dir-w${width}dp-h800dp-port-xhdpi", font, upright = true)
            }
        }
    }

    @Test
    fun `sideways, the name stays beside back`() {
        for (dir in listOf("ldltr", "ldrtl")) check("$dir-w800dp-h360dp-land-xhdpi", 1.0f, upright = false)
    }

    @Test
    fun `an upright phone drops a one sided inset and keeps a curved edge`() {
        assertEquals(Insets.of(0, 90, 0, 40), SideInsets.upright(Insets.of(0, 90, 102, 40)))
        assertEquals(Insets.of(20, 90, 20, 40), SideInsets.upright(Insets.of(20, 90, 20, 40)))
    }

    private fun check(qualifiers: String, font: Float, upright: Boolean) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        RuntimeEnvironment.setFontScale(font)
        val case = "$qualifiers font $font"
        val controller = Robolectric.buildActivity(FragmentActivity::class.java)
        controller.get().setTheme(R.style.Theme_TMPlayer_Player)
        val activity = controller.setup().get()
        val root = FrameLayout(activity)
        LayoutInflater.from(activity).inflate(R.layout.player_controls, root, true)
        activity.setContentView(root)
        fun view(id: Int): View = root.findViewById(id)
        // As the phone's controls have it (PlayerControls.titleOnTop), with everything the bar can carry.
        val names = view(R.id.controls_top_titles) as android.view.ViewGroup
        val title = view(R.id.controls_title) as TextView
        (title.parent as android.view.ViewGroup).removeView(title)
        names.addView(title)
        title.text = "A long name of a video that goes on"
        title.visibility = View.VISIBLE
        val chip = view(R.id.control_engine) as TextView
        chip.text = "1080p · Malayalam"
        val buttons = listOf(R.id.control_back, R.id.control_cast, R.id.control_shape_top, R.id.control_more)
        (buttons.map(::view) + chip + view(R.id.controls_topbar) + view(R.id.player_controls)).forEach { it.visibility = View.VISIBLE }
        shadowOf(Looper.getMainLooper()).idle()

        fun box(v: View) = IntArray(2).also { v.getLocationInWindow(it) }.let { android.graphics.Rect(it[0], it[1], it[0] + v.width, it[1] + v.height) }
        val screen = box(root)
        val side = (48 * activity.resources.displayMetrics.density).toInt()
        val pieces = buttons.map(::view) + chip + title
        for (piece in pieces) assertTrue("$case: cut ${box(piece)} in $screen", screen.contains(box(piece)))
        for (id in buttons) assertEquals("$case: squeezed", side, view(id).width)
        assertTrue("$case: chip gone", chip.width >= side)
        assertTrue("$case: no room for the name", title.width >= 120 * activity.resources.displayMetrics.density)
        for (i in pieces.indices) for (j in i + 1 until pieces.size) {
            assertTrue("$case: overlap ${box(pieces[i])} ${box(pieces[j])} $i $j", !android.graphics.Rect.intersects(box(pieces[i]), box(pieces[j])))
        }
        if (!upright) assertTrue("$case: moved under", box(title).top < box(view(R.id.control_back)).bottom)
        controller.pause().stop().destroy()
    }
}
