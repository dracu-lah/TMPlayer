package com.tmplayer.player

import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.widget.FrameLayout
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.Player
import com.tmplayer.R
import org.junit.Assert.assertEquals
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
 * TMPLAYER-ANDROID-4Z and -55: the main thread of a Mi Box 4 was caught in the row's half second
 * tick. A tick whose readouts did not change sets no text, so it asks the row for no layout pass,
 * and the TV's clock is formatted once a minute, not twice a second.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlayerControlsTickTest {

    @Volatile private var position = 1_260_000L

    private val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
        when (method.name) {
            "getDuration" -> 2_634_000L
            "getCurrentPosition" -> position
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

    private fun idleFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun counting(view: TextView): IntArray {
        val sets = IntArray(1)
        view.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                sets[0]++
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        return sets
    }

    @Test
    fun `a paused readout and the clock are not set again on every tick`() {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = FrameLayout(activity).apply { id = R.id.player_root }
        LayoutInflater.from(activity).inflate(R.layout.player_controls, root, true)
        activity.setContentView(root)
        val controls = PlayerControls(
            root = root,
            isTv = true,
            player = { player },
            onVisibility = {},
            onTogglePlay = {},
            onPickSubtitles = {},
            onPickAudio = {},
            onPickSpeed = {},
            onCycleOrientation = {},
            onPlayEpisode = {},
        )
        val time = counting(root.findViewById(R.id.controls_time))
        val clock = counting(root.findViewById(R.id.controls_clock))
        controls.show()
        // A remote held on the row keeps it up while the ticks run.
        controls.poke()
        idleFor(1_000)
        val timeSets = time[0]
        val clockSets = clock[0]
        assertTrue("the readout was drawn once", timeSets >= 1)
        // Twenty ticks with the position still: nothing set again.
        repeat(5) {
            controls.poke()
            idleFor(2_000)
        }
        assertEquals("the readout set again while it said the same", timeSets, time[0])
        assertTrue("the clock set at most once more (a minute may turn)", clock[0] - clockSets <= 1)
        // The position moves: the readout follows on the next tick.
        position += 1_000
        controls.poke()
        idleFor(600)
        assertTrue("the readout follows the position", time[0] > timeSets)
    }
}
