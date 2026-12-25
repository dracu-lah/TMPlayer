package com.tmplayer.player

import android.graphics.Color
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.Player
import androidx.media3.ui.DefaultTimeBar
import com.tmplayer.R
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.components.Haptic
import com.tmplayer.ui.components.HapticSeam
import com.tmplayer.ui.components.Micro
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
 * MI4: a scrub is felt taking hold and letting go. The bar's own scrub (a finger on the time bar)
 * goes through [PlayerControls.onGesture]; the sideways swipe's through [PlayerFeedback] and the
 * app's one haptic path, whose stand-in motor ([HapticSeam]) proves the settings and the gates too.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlayerScrubHapticsTest {

    private val played = mutableListOf<Haptic>()

    @Before
    fun setUp() {
        HapticSeam.motor = { played += it; true }
        Micro.haptics = true
        FormFactor.override(false)
    }

    @After
    fun tearDown() {
        HapticSeam.motor = null
        Micro.haptics = true
        FormFactor.override(false)
    }

    private val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
        when (method.name) {
            "getDuration" -> 600_000L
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

    private fun openControls(tv: Boolean, seen: MutableList<Haptic>, real: Boolean = false): Pair<FrameLayout, PlayerControls> {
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
        )
        if (!real) controls.onGesture = { _, event -> seen += event }
        controls.show()
        return root to controls
    }

    /** The scrub listeners [PlayerControls] added to the bar, called as the bar would on a finger. */
    private fun scrubListeners(root: View): List<androidx.media3.ui.TimeBar.OnScrubListener> {
        val bar = root.findViewById<DefaultTimeBar>(R.id.controls_timebar)
        val field = DefaultTimeBar::class.java.getDeclaredField("listeners").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        return (field.get(bar) as Collection<androidx.media3.ui.TimeBar.OnScrubListener>).toList()
    }

    private fun scrub(root: View, canceled: Boolean = false) {
        val bar = root.findViewById<DefaultTimeBar>(R.id.controls_timebar)
        scrubListeners(root).forEach { it.onScrubStart(bar, 1_000L) }
        scrubListeners(root).forEach { it.onScrubMove(bar, 2_000L) }
        scrubListeners(root).forEach { it.onScrubStop(bar, 2_000L, canceled) }
    }

    @Test
    fun aPhoneBarScrubFeelsTakingHoldAndLettingGo() {
        val seen = mutableListOf<Haptic>()
        val (root, _) = openControls(tv = false, seen = seen)
        scrub(root)
        assertEquals(listOf(Haptic.GestureStart, Haptic.GestureEnd), seen)
    }

    @Test
    fun aCancelledBarScrubStillFeelsLettingGo() {
        val seen = mutableListOf<Haptic>()
        val (root, _) = openControls(tv = false, seen = seen)
        scrub(root, canceled = true)
        assertEquals(listOf(Haptic.GestureStart, Haptic.GestureEnd), seen)
    }

    @Test
    fun aTelevisionBarScrubIsSilent() {
        val seen = mutableListOf<Haptic>()
        val (root, _) = openControls(tv = true, seen = seen)
        scrub(root)
        assertEquals(emptyList<Haptic>(), seen)
    }

    @Test
    fun theBarScrubGoesThroughTheAppsOneMotorGate() {
        val (root, controls) = openControls(tv = false, seen = mutableListOf(), real = true)
        scrub(root)
        assertEquals(listOf(Haptic.GestureStart, Haptic.GestureEnd), played)
        played.clear()
        controls.haptics = false
        scrub(root)
        assertEquals("Vibrate on tap off: nothing", emptyList<Haptic>(), played)
        controls.haptics = true
        FormFactor.override(true)
        scrub(root)
        assertEquals("a television has no motor", emptyList<Haptic>(), played)
    }

    @Test
    fun theFingerMeetingAnEndOfTheBarTicksOnce() {
        val seen = mutableListOf<Haptic>()
        val (root, _) = openControls(tv = false, seen = seen)
        val bar = root.findViewById<DefaultTimeBar>(R.id.controls_timebar)
        val listeners = scrubListeners(root)
        listeners.forEach { it.onScrubStart(bar, 1_000L) }
        listOf(600_000L, 600_000L, 300_000L, 0L).forEach { at -> listeners.forEach { it.onScrubMove(bar, at) } }
        assertEquals(listOf(Haptic.GestureStart, Haptic.Tick, Haptic.Tick), seen)
    }

    @Test
    fun aLongPressOnSpeedIsFelt() {
        val seen = mutableListOf<Haptic>()
        val (root, _) = openControls(tv = false, seen = seen)
        root.findViewById<View>(R.id.control_speed).performLongClick()
        assertEquals(listOf(Haptic.LongPress), seen)
    }

    // ---- the sideways swipe's scrub card -------------------------------------------------------

    private fun feedback(): PlayerFeedback {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = FrameLayout(activity)
        activity.setContentView(root)
        return PlayerFeedback(root, null)
    }

    @Test
    fun aSwipeScrubBuzzesOnceAtTheStartAndOnceAtTheEnd() {
        val feedback = feedback()
        repeat(5) { feedback.scrub(it * 1_000L, 10_000L + it * 1_000L, 600_000L) }
        assertEquals("the first step only", listOf(Haptic.GestureStart), played)
        feedback.scrubEnded()
        assertEquals(listOf(Haptic.GestureStart, Haptic.GestureEnd), played)
        feedback.scrubEnded()
        assertEquals("a second end is not a second buzz", 2, played.size)
    }

    @Test
    fun aSwipeThatNeverShowedAScrubBuzzesNothingAtTheEnd() {
        feedback().scrubEnded()
        assertEquals(emptyList<Haptic>(), played)
    }

    @Test
    fun aSwipeScrubIsSilentWithVibrateOnTapOffOrOnATelevision() {
        val feedback = feedback()
        feedback.hapticsEnabled = false
        feedback.scrub(1_000L, 10_000L, 600_000L)
        feedback.scrubEnded()
        assertEquals(emptyList<Haptic>(), played)
        feedback.hapticsEnabled = true
        FormFactor.override(true)
        feedback.scrub(1_000L, 10_000L, 600_000L)
        feedback.scrubEnded()
        assertEquals(emptyList<Haptic>(), played)
    }
}
