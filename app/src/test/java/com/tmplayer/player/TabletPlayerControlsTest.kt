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
        assertEquals((88 * s.density).toInt(), s.width(R.id.center_play_pause))
        assertEquals((48 * s.density).toInt(), s.width(R.id.center_play_icon))
        assertEquals((64 * s.density).toInt(), s.width(R.id.center_previous))
        assertEquals((56 * s.density).toInt(), s.width(R.id.center_seek_back_frame))
        assertEquals((56 * s.density).toInt(), s.height(R.id.controls_timebar))
        assertEquals((56 * s.density).toInt(), s.width(R.id.control_audio))
        assertEquals(s.root.resources.getDimension(R.dimen.player_times_size), s.root.findViewById<android.widget.TextView>(R.id.times_position).textSize, 0.5f)
        assertEquals(15 * s.root.resources.configuration.fontScale * s.density, s.root.findViewById<android.widget.TextView>(R.id.times_position).textSize, 1f)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun aPhoneKeepsItsSizes() {
        val s = open()
        assertEquals((72 * s.density).toInt(), s.width(R.id.center_play_pause))
        assertEquals((56 * s.density).toInt(), s.width(R.id.center_previous))
        assertEquals((48 * s.density).toInt(), s.width(R.id.center_seek_back_frame))
        assertEquals((48 * s.density).toInt(), s.height(R.id.controls_timebar))
        assertEquals((48 * s.density).toInt(), s.width(R.id.control_audio))
    }

    /** A television is wider than 600 dp and smallest width outranks the television qualifier: it must not turn into a tablet. */
    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun aTelevisionKeepsItsOwnSizes() {
        val s = open(tv = true)
        assertEquals((72 * s.density).toInt(), s.width(R.id.center_play_pause))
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
    fun theLockIsOnTheRightEdgeWhateverTheRowsRoom() {
        val s = open()
        assertTrue(s.controls.lockOnEdge)
        assertEquals(View.VISIBLE, s.root.findViewById<View>(R.id.control_lock_edge).visibility)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun theLockIsOnTheRightEdgeAtItsCentreAndAFingerWide() {
        val s = open()
        assertTrue(s.controls.lockOnEdge)
        val lock = s.root.findViewById<View>(R.id.control_lock_edge)
        val params = lock.layoutParams as android.widget.FrameLayout.LayoutParams
        val density = lock.resources.displayMetrics.density
        assertEquals(android.view.Gravity.RIGHT or android.view.Gravity.CENTER_VERTICAL, params.gravity)
        assertTrue("48dp at least", params.width >= 48 * density && params.height >= 48 * density)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun theEdgeLockPressesTheLock() {
        var locked = 0
        val s = open(onLock = { locked++ })
        s.root.findViewById<View>(R.id.control_lock_edge).performClick()
        assertEquals(1, locked)
    }
}
