package com.tmplayer.player

import android.app.Activity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.media3.common.Player
import com.tmplayer.R
import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.Motion
import java.lang.reflect.Proxy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Subtle (the "Reduce animations" switch) only fades (docs/agents/motion.md): nothing in the player
 * starts away from its place or at another size. Values are read before the looper runs, where a
 * slide would still stand at its start.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlayerSubtleMotionTest {
    private lateinit var root: FrameLayout

    @Before
    fun setUp() {
        Motion.level = Effects.Subtle
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        root = FrameLayout(activity).apply { id = R.id.player_root }
        activity.setContentView(root)
    }

    @After
    fun reset() {
        Motion.level = Effects.Full
    }

    private fun assertStill(view: View) {
        assertEquals(0f, view.translationX, 0f)
        assertEquals(0f, view.translationY, 0f)
        assertEquals(1f, view.scaleX, 0f)
        assertEquals(1f, view.scaleY, 0f)
    }

    private fun press(view: View) {
        val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 1f, 1f, 0)
        view.dispatchTouchEvent(down)
        down.recycle()
    }

    @Test
    fun `the offers come in where they stand and do not sink under a finger`() {
        val below = View(root.context).also { root.addView(it) }
        val undo = UndoSeekChip(root, below, tv = false) {}
        undo.show(60_000L)
        assertStill(undo.view)
        press(undo.view)
        assertStill(undo.view)
        undo.hide(taken = true)
        assertStill(undo.view)
        val offer = SubtitleOfferChip(root, below, tv = false) {}
        offer.show("a", "b")
        assertStill(offer.view)
        press(offer.view)
        assertStill(offer.view)
    }

    @Test
    fun `travel and growth are their end at once`() {
        val view = View(root.context)
        assertEquals(0f, view.travel(40f), 0f)
        assertEquals(1f, view.growFrom(0.6f), 0f)
        view.riseTo(-30f, Motion.Role.Part, entering = true)
        assertEquals(-30f, view.translationY, 0f)
    }

    @Test
    fun `the controls come up with their edges in place and the shape button does not pop`() {
        LayoutInflater.from(root.context).inflate(R.layout.player_controls, root, true)
        val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
            when (method.returnType) {
                java.lang.Boolean.TYPE -> false
                Integer.TYPE -> 0
                java.lang.Long.TYPE -> 0L
                java.lang.Float.TYPE -> 0f
                else -> null
            }
        } as Player
        val controls = PlayerControls(
            root = root,
            isTv = false,
            player = { player },
            onVisibility = {},
            onTogglePlay = {},
            onPickSubtitles = {},
            onPickAudio = {},
            onPickSpeed = {},
            onCycleOrientation = {},
            onPlayEpisode = {},
        )
        controls.show()
        assertStill(root.findViewById(R.id.controls_topbar))
        controls.setShape(VideoScale.Crop, animate = true)
        assertStill(root.findViewById(R.id.control_shape))
        assertStill(root.findViewById(R.id.control_shape_top))
    }
}
