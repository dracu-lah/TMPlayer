package com.tmplayer.player

import android.graphics.Color
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.Player
import com.tmplayer.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.time.Duration

/**
 * T5: the row waits 5 s, and a tap on the hidden place of a safe button brings the row back and
 * presses it, while seek, play, lock, rotate and leave buttons only raise the row. The clock is
 * Robolectric's looper, so the timing is exact.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
class PlayerControlsHiddenTapTest {

    private val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
        when (method.name) {
            "getDuration" -> 2_634_000L
            "getCurrentPosition" -> 1_260_000L
            "isPlaying", "getPlayWhenReady" -> true
            else -> when (method.returnType) {
                java.lang.Boolean.TYPE -> false
                Integer.TYPE -> 0
                java.lang.Long.TYPE -> 0L
                java.lang.Float.TYPE -> 0f
                else -> null
            }
        }
    } as Player

    private class Counts {
        var subtitles = 0
        var audio = 0
        var speed = 0
        var seeks = 0
        var back = 0
        var plays = 0
        var rotations = 0
        var lock = 0
    }

    private class Shown(val controls: PlayerControls, val root: FrameLayout, val counts: Counts)

    private fun idleFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun open(): Shown {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = FrameLayout(activity).apply {
            id = R.id.player_root
            setBackgroundColor(Color.BLACK)
        }
        LayoutInflater.from(activity).inflate(R.layout.player_controls, root, true)
        activity.setContentView(root)
        val counts = Counts()
        val controls = PlayerControls(
            root = root,
            isTv = false,
            player = { player },
            onVisibility = {},
            onTogglePlay = { counts.plays++ },
            onPickSubtitles = { counts.subtitles++ },
            onPickAudio = { counts.audio++ },
            onPickSpeed = { counts.speed++ },
            onCycleOrientation = { counts.rotations++ },
            onPlayEpisode = {},
            onBack = { counts.back++ },
            onLock = { counts.lock++ },
            onSeekButton = { counts.seeks++ },
        )
        controls.show()
        idleFor(1_000)
        return Shown(controls, root, counts)
    }

    /** The middle of a button, in window pixels, while the row is up. */
    private fun centreOf(shown: Shown, id: Int): Pair<Float, Float> {
        val view = shown.root.findViewById<View>(id)
        val at = IntArray(2)
        view.getLocationInWindow(at)
        return (at[0] + view.width / 2f) to (at[1] + view.height / 2f)
    }

    @Test
    fun `the row waits five seconds, not three and a half`() {
        val shown = open()
        // open() has run 1 s of the 5.
        idleFor(3_500)
        assertTrue("still up at 4.5 s", shown.controls.visible)
        idleFor(400)
        assertTrue("still up at 4.9 s", shown.controls.visible)
        idleFor(700)
        assertFalse("gone after 5 s", shown.controls.visible)
    }

    @Test
    fun `a press buys the row its five seconds again`() {
        val shown = open()
        idleFor(3_000)
        shown.root.findViewById<View>(R.id.control_audio).performClick()
        idleFor(4_500)
        assertTrue("the press restarted the clock", shown.controls.visible)
        idleFor(1_000)
        assertFalse(shown.controls.visible)
    }

    @Test
    fun `a tap where subtitles stood brings the row back and opens them`() {
        val shown = open()
        val (x, y) = centreOf(shown, R.id.control_subtitles)
        shown.controls.hideAnimated()
        idleFor(1_000)
        assertFalse(shown.controls.visible)
        assertTrue(shown.controls.actOnHiddenTap(x, y))
        assertEquals(1, shown.counts.subtitles)
        assertTrue("the row is back", shown.controls.visible)
    }

    @Test
    fun `a tap where audio or speed stood presses that button`() {
        val shown = open()
        val audio = centreOf(shown, R.id.control_audio)
        val speed = centreOf(shown, R.id.control_speed)
        shown.controls.hideAnimated()
        idleFor(1_000)
        assertTrue(shown.controls.actOnHiddenTap(audio.first, audio.second))
        assertEquals(1, shown.counts.audio)
        shown.controls.hideAnimated()
        idleFor(1_000)
        assertTrue(shown.controls.actOnHiddenTap(speed.first, speed.second))
        assertEquals(1, shown.counts.speed)
    }

    @Test
    fun `a tap where a seek, play, lock, rotate or back button stood presses nothing`() {
        val shown = open()
        val places = listOf(
            R.id.center_seek_back, R.id.center_seek_forward, R.id.center_play_pause,
            R.id.control_rotate, R.id.control_back, R.id.control_lock_top,
        ).associateWith { centreOf(shown, it) }
        shown.controls.hideAnimated()
        idleFor(1_000)
        for ((id, at) in places) {
            assertFalse("button $id must only raise the row", shown.controls.actOnHiddenTap(at.first, at.second))
        }
        val c = shown.counts
        assertEquals(0, c.seeks + c.plays + c.rotations + c.back + c.lock)
        assertFalse("and the row was left for the usual tap", shown.controls.visible)
    }

    @Test
    fun `a tap on the bare picture presses nothing`() {
        val shown = open()
        shown.controls.hideAnimated()
        idleFor(1_000)
        assertFalse(shown.controls.actOnHiddenTap(205f, 450f))
        assertEquals(0, shown.counts.subtitles + shown.counts.audio + shown.counts.speed)
    }

    @Test
    fun `with the row up the tap is the picture's, not a button's`() {
        val shown = open()
        val (x, y) = centreOf(shown, R.id.control_subtitles)
        assertFalse(shown.controls.actOnHiddenTap(x, y))
        assertEquals(0, shown.counts.subtitles)
    }

}
