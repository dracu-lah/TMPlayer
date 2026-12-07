package com.tmplayer.player

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.widget.FrameLayout
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.components.Haptic
import com.tmplayer.ui.components.HapticSeam
import com.tmplayer.ui.components.Micro
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * MI4: a brightness or volume drag ticks once at each stop (0 per cent, 100 per cent, the boost's
 * entry), never again while the finger stays there, and only through the app's one haptic path.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w800dp-h360dp-land-xxhdpi")
class LevelEdgesTest {

    // ---- the rule, pure -----------------------------------------------------------------------

    @Test
    fun `each stop reports once per drag and a held finger stays quiet`() {
        val edges = LevelEdges()
        assertNull(edges.observe(0.5f, top = 1f))
        assertEquals(LevelEdge.Ceiling, edges.observe(1f, top = 1f))
        repeat(10) { assertNull(edges.observe(1f, top = 1f)) }
        assertEquals(LevelEdge.Floor, edges.observe(0f, top = 1f))
        repeat(10) { assertNull(edges.observe(0f, top = 1f)) }
        // Wobbling off the top and back on is still the same drag.
        assertNull(edges.observe(0.95f, top = 1f))
        assertNull(edges.observe(1f, top = 1f))
    }

    @Test
    fun `a new drag reports its stops again`() {
        val edges = LevelEdges()
        assertEquals(LevelEdge.Floor, edges.observe(0f, top = 1f))
        edges.reset()
        assertEquals(LevelEdge.Floor, edges.observe(0f, top = 1f))
    }

    @Test
    fun `the boost reports its entry once, then its ceiling`() {
        val edges = LevelEdges()
        assertNull(edges.observe(0.99f, top = 2f, boostFrom = 1f))
        assertNull(edges.observe(1f, top = 2f, boostFrom = 1f))
        assertEquals(LevelEdge.BoostEntry, edges.observe(1.2f, top = 2f, boostFrom = 1f))
        assertNull(edges.observe(1.5f, top = 2f, boostFrom = 1f))
        assertEquals(LevelEdge.Ceiling, edges.observe(2f, top = 2f, boostFrom = 1f))
    }

    @Test
    fun `without a boost the level passing 1 is no entry`() {
        val edges = LevelEdges()
        assertNull(edges.observe(0.6f, top = 1f, boostFrom = null))
        assertEquals(LevelEdge.Ceiling, edges.observe(1f, top = 1f, boostFrom = null))
    }

    @Test
    fun `brightness's floor is the dimmest it allows`() {
        val edges = LevelEdges()
        assertNull(edges.observe(0.3f, top = 1f, floorAt = 0.02f))
        assertEquals(LevelEdge.Floor, edges.observe(0.01f, top = 1f, floorAt = 0.02f))
    }

    @Test
    fun `garbage reads as no stop`() {
        val edges = LevelEdges()
        assertNull(edges.observe(Float.NaN, top = 1f))
        assertNull(edges.observe(0.5f, top = Float.NaN))
        assertNull(edges.observe(0.5f, top = 0f))
        assertNull(edges.observe(0.5f, top = -3f))
    }

    // ---- through the gestures ------------------------------------------------------------------

    private val width = 2400
    private val height = 1080
    private val seen = mutableListOf<LevelEdge>()
    private var allowed = true
    private var boost = 100
    private lateinit var audio: AudioManager
    private lateinit var gestures: PlayerGestures
    private var max = 15
    private var clock = 0L
    private var downTime = 0L

    @Before
    fun setUp() {
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        audio = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        gestures = PlayerGestures(
            context = activity,
            window = activity.window,
            onSkip = {},
            boostAllowed = { allowed },
            boostPercent = { boost },
            onBoost = { boost = it },
            onLevelEdge = { seen += it },
        )
        clock = SystemClock.uptimeMillis()
        HapticSeam.motor = null
        Micro.haptics = true
        FormFactor.override(false)
    }

    @After
    fun tearDown() {
        HapticSeam.motor = null
        Micro.haptics = true
        FormFactor.override(false)
    }

    private fun send(action: Int, x: Float, y: Float) {
        clock += 12L
        if (action == MotionEvent.ACTION_DOWN) downTime = clock
        val props = arrayOf(MotionEvent.PointerProperties().also { it.id = 0; it.toolType = MotionEvent.TOOL_TYPE_FINGER })
        val coords = arrayOf(MotionEvent.PointerCoords().also { it.x = x; it.y = y; it.pressure = 1f; it.size = 1f })
        val event = MotionEvent.obtain(downTime, clock, action, 1, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
        gestures.onTouchEvent(event, width, height)
        event.recycle()
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(12))
        clock = SystemClock.uptimeMillis()
    }

    /** One finger from [fromY] to [toY], then held where it is for [holdMoves] more moves, then lifted. */
    private fun drag(x: Float, fromY: Float, toY: Float, holdMoves: Int = 0) {
        send(MotionEvent.ACTION_DOWN, x, fromY)
        for (i in 1..40) send(MotionEvent.ACTION_MOVE, x, fromY + (toY - fromY) * i / 40f)
        repeat(holdMoves) { send(MotionEvent.ACTION_MOVE, x, toY) }
        send(MotionEvent.ACTION_UP, x, toY)
    }

    private val right = width * 0.88f
    private val left = width * 0.12f

    @Test
    fun `a volume drag to silence ticks once at the floor, held or not`() {
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, max, 0)
        drag(right, 0f, height.toFloat(), holdMoves = 20)
        assertEquals(listOf(LevelEdge.Floor), seen)
    }

    @Test
    fun `a volume drag into the boost ticks at its entry and at 200`() {
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, max, 0)
        drag(right, 900f, 0f, holdMoves = 20)
        assertEquals(listOf(LevelEdge.BoostEntry, LevelEdge.Ceiling), seen)
    }

    @Test
    fun `where the boost cannot act the top of the drag is 100 and there is no entry`() {
        allowed = false
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, max / 2, 0)
        drag(right, 900f, 0f, holdMoves = 20)
        assertEquals(listOf(LevelEdge.Ceiling), seen)
    }

    @Test
    fun `a short volume drag in the middle of the range ticks nothing`() {
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, max / 2, 0)
        drag(right, 600f, 520f)
        assertEquals(emptyList<LevelEdge>(), seen)
    }

    @Test
    fun `a brightness drag ticks at the top and at the floor, once each`() {
        drag(left, 1000f, 0f, holdMoves = 20)
        assertEquals(listOf(LevelEdge.Ceiling), seen)
        seen.clear()
        drag(left, 0f, height.toFloat(), holdMoves = 20)
        assertEquals(listOf(LevelEdge.Floor), seen)
    }

    @Test
    fun `the next drag ticks its stop again`() {
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, max, 0)
        allowed = false
        drag(right, 900f, 0f)
        drag(right, 900f, 0f)
        assertEquals(listOf(LevelEdge.Ceiling, LevelEdge.Ceiling), seen)
    }

    // ---- through the feedback and the motor ------------------------------------------------------

    private fun feedback(): PlayerFeedback {
        val activity = Robolectric.buildActivity(androidx.fragment.app.FragmentActivity::class.java).setup().get()
        val root = FrameLayout(activity)
        activity.setContentView(root)
        return PlayerFeedback(root, null)
    }

    @Test
    fun `a stop is one light tick, silent with the setting off or on a television`() {
        val played = mutableListOf<Haptic>()
        HapticSeam.motor = { played += it; true }
        val feedback = feedback()
        feedback.levelEdge(LevelEdge.Floor)
        feedback.levelEdge(LevelEdge.Ceiling)
        assertEquals(listOf(Haptic.Tick, Haptic.Tick), played)
        played.clear()
        feedback.hapticsEnabled = false
        feedback.levelEdge(LevelEdge.Floor)
        assertEquals(emptyList<Haptic>(), played)
        feedback.hapticsEnabled = true
        FormFactor.override(true)
        feedback.levelEdge(LevelEdge.Ceiling)
        assertEquals(emptyList<Haptic>(), played)
    }

    @Test
    fun `the boost entry ticks on its own where the warning is off, and not twice where the warning ticked`() {
        val played = mutableListOf<Haptic>()
        HapticSeam.motor = { played += it; true }
        // The warning off: the entry's own tick.
        val quiet = feedback()
        quiet.volumeWarningEnabled = false
        quiet.volumeLevelStart(0.9f)
        quiet.volumeLevelChanged(1.2f)
        quiet.levelEdge(LevelEdge.BoostEntry)
        assertEquals(listOf(Haptic.Tick), played)
        played.clear()
        // The warning on, and it ticked as the level passed 100: no second buzz for the same crossing.
        val loud = feedback()
        loud.volumeBoostApplied = { true }
        loud.volumeLevelStart(0.9f)
        loud.volumeLevelChanged(1.2f)
        assertEquals("the warning's own tick", listOf(Haptic.Tick), played)
        loud.levelEdge(LevelEdge.BoostEntry)
        assertEquals(listOf(Haptic.Tick), played)
        // A new drag forgets it.
        loud.volumeLevelStart(0.9f)
        loud.levelEdge(LevelEdge.BoostEntry)
        assertEquals(2, played.size)
    }
}
