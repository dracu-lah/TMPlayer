package com.tmplayer.player

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.Player
import com.tmplayer.R
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The cast line under the play disc while paused (T15): shown on a pause, gone on play, nothing when unmatched, the remote unmoved. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PauseCastLineTest {
    private var playing = true

    private val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
        when (method.name) {
            "isPlaying", "getPlayWhenReady" -> playing
            else -> when (method.returnType) {
                java.lang.Boolean.TYPE -> false
                Integer.TYPE -> 0
                java.lang.Long.TYPE -> 0L
                java.lang.Float.TYPE -> 0f
                else -> null
            }
        }
    } as Player

    private fun row(tv: Boolean, cast: String?): Pair<PlayerControls, FrameLayout> {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = FrameLayout(activity).apply { id = R.id.player_root }
        LayoutInflater.from(activity).inflate(R.layout.player_controls, root, true)
        activity.setContentView(root)
        val controls = PlayerControls(
            root = root,
            isTv = tv,
            player = { player },
            onVisibility = {},
            onTogglePlay = { playing = !playing },
            onPickSubtitles = {},
            onPickAudio = {},
            onPickSpeed = {},
            onCycleOrientation = {},
            onPlayEpisode = {},
            pauseCast = { deliver -> deliver(cast) },
        )
        return controls to root
    }

    private fun castView(root: ViewGroup, text: String): TextView? {
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i)
            if (child is TextView && child.text.toString() == text) return child
            if (child is ViewGroup) castView(child, text)?.let { return it }
        }
        return null
    }

    @Test
    fun `a matched title shows its names on pause and hides them on play`() {
        playing = true
        val (controls, root) = row(tv = false, cast = "Ann (Lead), Bo")
        controls.show()
        assertNull(castView(root, "Ann (Lead), Bo"))
        playing = false
        controls.paused()
        val line = castView(root, "Ann (Lead), Bo")!!
        assertEquals(View.VISIBLE, line.visibility)
        playing = true
        controls.resumed(1_000)
        assertEquals(View.GONE, line.visibility)
    }

    @Test
    fun `an unmatched title shows nothing`() {
        playing = false
        val (controls, root) = row(tv = false, cast = null)
        controls.paused()
        assertNull(castView(root, "null"))
        assertTrue((0 until root.childCount).none { (root.getChildAt(it) as? TextView)?.visibility == View.VISIBLE })
    }

    @Test
    fun `on a television the names take no focus and the disc keeps the remote`() {
        playing = false
        val (controls, root) = row(tv = true, cast = "Ann")
        controls.paused()
        val line = castView(root, "Ann")!!
        assertFalse(line.isFocusable)
        assertTrue(root.findViewById<View>(R.id.center_play_pause).isFocused)
    }

    @Test
    fun `a synopsis over the names shows as one block of up to four lines`() {
        playing = false
        val text = "A baker finds a map.\nAnn, Bo"
        val (controls, root) = row(tv = false, cast = text)
        controls.paused()
        val line = castView(root, text)!!
        assertEquals(View.VISIBLE, line.visibility)
        assertEquals(4, line.maxLines)
        assertFalse(line.isFocusable)
    }
}

/** One quality control (MarkS, 2026-12-18): the bottom copy pill is never shown, the top chip carries quality and audio. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MergedQualityPillTest {
    @Test
    fun `setCopy never brings back the bottom pill and the chip is the one control`() {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = FrameLayout(activity).apply { id = R.id.player_root }
        LayoutInflater.from(activity).inflate(R.layout.player_controls, root, true)
        activity.setContentView(root)
        var opened = 0
        val controls = PlayerControls(
            root = root, isTv = false, player = { null }, onVisibility = {}, onTogglePlay = {},
            onPickSubtitles = {}, onPickAudio = {}, onPickSpeed = {}, onCycleOrientation = {}, onPlayEpisode = {},
        )
        controls.setCopy("1080p \u00B7 4 copies", "1080p", choice = true)
        val copy = root.findViewById<View>(R.id.control_copy)
        assertEquals(View.GONE, copy.visibility)
        assertFalse(copy.isFocusable)
        controls.setEngineChip("1080p \u00B7 Tamil", "change", { opened++ })
        val chip = root.findViewById<TextView>(R.id.control_engine)
        assertEquals(View.VISIBLE, chip.visibility)
        assertEquals("1080p \u00B7 Tamil", chip.text.toString())
        chip.performClick()
        assertEquals(1, opened)
    }
}
