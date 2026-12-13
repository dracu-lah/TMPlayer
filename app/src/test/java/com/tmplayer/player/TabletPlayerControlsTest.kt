package com.tmplayer.player

import android.graphics.Color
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
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

/**
 * WP-37: the transport's sizes on a tablet (play 88 dp, steps 64, seek 56, bar touch 56, times 15 sp,
 * row buttons 56), the phone's unchanged, the rotate button gone where Android ignores it, and the
 * lock on the right edge (HX104).
 */
@RunWith(RobolectricTestRunner::class)
class TabletPlayerControlsTest {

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

    private class Shown(val controls: PlayerControls, val root: FrameLayout, val density: Float)

    private fun open(tv: Boolean = false, onLock: () -> Unit = {}): Shown {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = FrameLayout(activity).apply {
            id = R.id.player_root
            setBackgroundColor(Color.BLACK)
        }
        LayoutInflater.from(activity).inflate(R.layout.player_controls, root, true)
        activity.setContentView(root)
        val controls = PlayerControls(
            root = root,
            isTv = tv,
            player = { player },
            onVisibility = {},
            onTogglePlay = {},
            onPickSubtitles = {},
            onPickAudio = {},
            onPickSpeed = {},
            onCycleOrientation = {},
            onPlayEpisode = {},
            onLock = onLock,
        )
        controls.show()
        return Shown(controls, root, activity.resources.displayMetrics.density)
    }

    private fun Shown.width(id: Int): Int = root.findViewById<View>(id).layoutParams.width
    private fun Shown.height(id: Int): Int = root.findViewById<View>(id).layoutParams.height

    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun aTabletGetsTheLargerTransport() {
        val s = open()
        assertEquals((100 * s.density).toInt(), s.width(R.id.center_play_pause))
        assertEquals((70 * s.density).toInt(), s.width(R.id.center_play_icon))
        assertEquals((64 * s.density).toInt(), s.width(R.id.center_previous))
        assertEquals((72 * s.density).toInt(), s.width(R.id.center_seek_back_frame))
        assertEquals((56 * s.density).toInt(), s.height(R.id.controls_timebar))
        assertEquals((56 * s.density).toInt(), s.width(R.id.control_audio))
        assertEquals(s.root.resources.getDimension(R.dimen.player_times_size), s.root.findViewById<android.widget.TextView>(R.id.times_position).textSize, 0.5f)
        assertEquals(15 * s.root.resources.configuration.fontScale * s.density, s.root.findViewById<android.widget.TextView>(R.id.times_position).textSize, 1f)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun aPhoneKeepsItsSizes() {
        val s = open()
        assertEquals((78 * s.density).toInt(), s.width(R.id.center_play_pause))
        assertEquals((48 * s.density).toInt(), s.width(R.id.center_previous))
        assertEquals((56 * s.density).toInt(), s.width(R.id.center_seek_back_frame))
        assertEquals((48 * s.density).toInt(), s.height(R.id.controls_timebar))
        assertEquals((48 * s.density).toInt(), s.width(R.id.control_audio))
    }

    /**
     * Held sideways, the discs are the reference's sizes (design/player-glass): play 1.4 times a
     * jump. The gap is 28dp and the same along the cluster (user, 2026-12-13): the reference's 60dp
     * left the jumps far from play while the steps stood against the jumps.
     */
    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun aPhoneHeldSidewaysGetsTheReferenceTransport() {
        val s = open()
        val play = s.width(R.id.center_play_pause)
        val jump = s.width(R.id.center_seek_back_frame)
        assertEquals((90 * s.density).toInt(), play)
        assertEquals((64 * s.density).toInt(), jump)
        assertEquals(1.4f, play.toFloat() / jump, 0.03f)
        val gap = (s.root.findViewById<View>(R.id.center_play_pause).layoutParams as android.view.ViewGroup.MarginLayoutParams).marginStart
        assertEquals((28 * s.density).toInt(), gap)
        val stepSide = s.width(R.id.center_previous)
        val column = s.root.findViewById<View>(R.id.center_previous).parent as View
        val stepMargin = (s.root.findViewById<View>(R.id.center_seek_back_frame).layoutParams as android.view.ViewGroup.MarginLayoutParams).marginStart
        assertEquals(gap, (column.layoutParams.width - stepSide) / 2 + stepMargin)
    }

    /** A television is wider than 600 dp and smallest width outranks the television qualifier: it must not turn into a tablet. */
    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun aTelevisionKeepsItsOwnSizes() {
        val s = open(tv = true)
        assertEquals((78 * s.density).toInt(), s.width(R.id.center_play_pause))
        assertEquals((56 * s.density).toInt(), s.width(R.id.center_seek_back_frame))
        assertEquals((26 * s.density).toInt(), s.height(R.id.controls_timebar))
        assertEquals((48 * s.density).toInt(), s.width(R.id.control_audio))
        assertEquals(14 * s.density, s.root.findViewById<android.widget.TextView>(R.id.times_position).textSize, 1f)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun theRotateButtonHidesWhereAndroidIgnoresIt() {
        val s = open()
        val slot = s.root.findViewById<View>(R.id.control_rotate).parent as View
        assertEquals(View.VISIBLE, slot.visibility)
        s.controls.setRotateAvailable(false)
        assertEquals(View.GONE, slot.visibility)
        s.controls.setRotateAvailable(true)
        assertEquals(View.VISIBLE, slot.visibility)
    }

    @Test
    fun theRotateButtonNeverShowsOnATelevision() {
        val s = open(tv = true)
        val slot = s.root.findViewById<View>(R.id.control_rotate).parent as View
        s.controls.setRotateAvailable(true)
        assertEquals(View.GONE, slot.visibility)
    }

    /** The whole table: a television and a shared window never; a large screen only from Android 16. */
    @Test
    fun honouredTruthTable() {
        for (sdk in listOf(33, 35, 36, 37)) {
            for (sw in listOf(411, 599, 600, 800)) {
                val large = sw >= 600
                val expected = !(large && sdk >= 36)
                assertEquals("sw$sw sdk$sdk", expected, ScreenOrientation.honoured(tv = false, smallestWidthDp = sw, multiWindow = false, sdk = sdk))
                assertFalse("multi sw$sw sdk$sdk", ScreenOrientation.honoured(tv = false, smallestWidthDp = sw, multiWindow = true, sdk = sdk))
                assertFalse("tv sw$sw sdk$sdk", ScreenOrientation.honoured(tv = true, smallestWidthDp = sw, multiWindow = false, sdk = sdk))
            }
        }
    }

    private fun rotateShown(smallestWidthDp: Int, sdk: Int): Boolean {
        val s = open()
        val slot = s.root.findViewById<View>(R.id.control_rotate).parent as View
        s.controls.setRotateAvailable(ScreenOrientation.honoured(tv = false, smallestWidthDp = smallestWidthDp, multiWindow = false, sdk = sdk))
        return slot.visibility == View.VISIBLE
    }

    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun theRotateButtonShowsOnATabletBeforeAndroid16() {
        assertTrue(rotateShown(smallestWidthDp = 800, sdk = android.os.Build.VERSION.SDK_INT))
    }

    @Test
    @Config(sdk = [36], qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun theRotateButtonHidesOnATabletFromAndroid16() {
        assertFalse(rotateShown(smallestWidthDp = 800, sdk = android.os.Build.VERSION.SDK_INT))
    }

    @Test
    @Config(sdk = [35, 36], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun theRotateButtonShowsOnAPhoneAtEveryLevel() {
        assertTrue(rotateShown(smallestWidthDp = 411, sdk = android.os.Build.VERSION.SDK_INT))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w320dp-h693dp-port-night-xhdpi")
    fun theLockIsInTheRowWhateverTheRowsRoom() {
        val s = open()
        assertTrue(s.controls.lockOnRow)
        assertEquals(View.VISIBLE, s.root.findViewById<View>(R.id.control_lock).visibility)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun theLockIsInTheBottomRowAndAFingerWide() {
        val s = open()
        assertTrue(s.controls.lockOnRow)
        val lock = s.root.findViewById<View>(R.id.control_lock)
        assertEquals(R.id.controls_buttons, (lock.parent.parent as View).id)
        val density = lock.resources.displayMetrics.density
        assertTrue("48dp at least", lock.layoutParams.width >= 48 * density && lock.layoutParams.height >= 48 * density)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun theRowLockPressesTheLock() {
        var locked = 0
        val s = open(onLock = { locked++ })
        s.root.findViewById<View>(R.id.control_lock).performClick()
        assertEquals(1, locked)
    }
}
