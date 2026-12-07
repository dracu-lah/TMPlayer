package com.tmplayer.player

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * WP-35: drags work with the row up and hide it on their first step, a palm never starts anything,
 * the hold is not armed on the bezel, and one 35 / 30 / 35 split serves taps and levels alike.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w800dp-h360dp-land-xxhdpi")
class PlayerGesturesTest {

    private val width = 2400
    private val height = 1080
    private val levels = mutableListOf<Pair<Boolean, Float>>()
    private val holds = mutableListOf<Boolean>()
    private var dragBegins = 0
    private var scrubs = 0
    private var edges = 0 to 0
    private lateinit var gestures: PlayerGestures
    private var clock = 0L
    private var downTime = 0L

    @Before
    fun setUp() {
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        gestures = PlayerGestures(
            context = activity,
            window = activity.window,
            onSkip = {},
            onLevel = { brightness, fraction, _ -> levels += brightness to fraction },
            onScrub = { _, _, _, _ -> scrubs++ },
            durationMs = { 3_600_000L },
            onHold = { holds += it },
            systemEdges = { edges },
            onDragBegin = { dragBegins++ },
        )
        clock = SystemClock.uptimeMillis()
    }

    private fun send(action: Int, x: Float, y: Float, tool: Int = MotionEvent.TOOL_TYPE_FINGER) {
        clock += STEP_MS
        if (action == MotionEvent.ACTION_DOWN) downTime = clock
        val props = arrayOf(MotionEvent.PointerProperties().also { it.id = 0; it.toolType = tool })
        val coords = arrayOf(MotionEvent.PointerCoords().also { it.x = x; it.y = y; it.pressure = 1f; it.size = 1f })
        val event = MotionEvent.obtain(downTime, clock, action, 1, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
        gestures.onTouchEvent(event, width, height)
        event.recycle()
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(STEP_MS))
        clock = SystemClock.uptimeMillis()
    }

    /** A vertical drag of 40 steps from [fromY] up to [toY] at [x]. */
    private fun dragUp(x: Float, fromY: Float = 900f, toY: Float = 300f, tool: Int = MotionEvent.TOOL_TYPE_FINGER) {
        send(MotionEvent.ACTION_DOWN, x, fromY, tool)
        for (i in 1..40) send(MotionEvent.ACTION_MOVE, x, fromY + (toY - fromY) * i / 40f, tool)
        send(MotionEvent.ACTION_UP, x, toY, tool)
    }

    @Test
    fun aDragWorksWithTheRowUpAndHidesIt() {
        gestures.controlsVisible = true
        dragUp(x = width * 0.15f)
        assertTrue("brightness changed with the row up", levels.any { it.first })
        assertEquals("the row is told once", 1, dragBegins)
    }

    @Test
    fun volumeWorksOnTheRightWithTheRowUp() {
        gestures.controlsVisible = true
        dragUp(x = width * 0.85f)
        assertTrue(levels.any { !it.first })
        assertEquals(1, dragBegins)
    }

    @Test
    fun theSplitIsThirtyFiveThirtyThirtyFiveForLevelsToo() {
        // 40 percent in: the middle for a tap and now for a drag as well (it was brightness at 43).
        dragUp(x = width * 0.40f)
        assertTrue(levels.isEmpty())
        assertEquals(0, dragBegins)
        // 30 percent in: a side.
        dragUp(x = width * 0.30f)
        assertTrue(levels.any { it.first })
        // 60 percent: middle, 70 percent: volume.
        levels.clear()
        dragUp(x = width * 0.60f)
        assertTrue(levels.isEmpty())
        dragUp(x = width * 0.70f)
        assertTrue(levels.any { !it.first })
    }

    @Test
    fun aPalmStartsNothing() {
        dragUp(x = width * 0.15f, tool = PlayerGestures.TOOL_TYPE_PALM)
        assertTrue(levels.isEmpty())
        assertEquals(0, dragBegins)
        // The next, real touch is not stuck behind the palm.
        dragUp(x = width * 0.15f)
        assertTrue(levels.any { it.first })
    }

    @Test
    fun aHoldOnTheBezelIsNotArmed() {
        send(MotionEvent.ACTION_DOWN, 10f, 500f)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(900))
        send(MotionEvent.ACTION_UP, 10f, 500f)
        assertTrue("no hold within 16 dp of the edge", holds.isEmpty())
    }

    @Test
    fun aHoldInTheSystemGestureStripIsNotArmed() {
        edges = 120 to 120
        send(MotionEvent.ACTION_DOWN, 100f, 500f)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(900))
        send(MotionEvent.ACTION_UP, 100f, 500f)
        assertTrue(holds.isEmpty())
    }

    @Test
    fun aHoldOnThePictureStillArms() {
        send(MotionEvent.ACTION_DOWN, width / 2f, 500f)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(900))
        assertEquals(listOf(true), holds)
        send(MotionEvent.ACTION_UP, width / 2f, 500f)
        assertEquals(listOf(true, false), holds)
        assertFalse(gestures.controlsVisible)
    }

    private companion object {
        const val STEP_MS = 16L
    }

    // Merged in from PlayerGesturesVolumeBoostTest (tests moved unchanged).
    // The right edge volume drag past the device's maximum (2026-12-06, like MX Player): the device's
    // steps first, then Volume boost 100 to 200 per cent on the same finger, and back down through the
    // boost before the device is lowered. The activity's side is played by the fields below.

    private val x = width * 0.88f

    private val levelsPlayerGesturesVolumeBoost = mutableListOf<Triple<Boolean, Float, Boolean>>()
    private val boosts = mutableListOf<Int>()
    private val settled = mutableListOf<Int>()
    private var blocked = 0
    private var allowed = true
    private var boost = 100
    private lateinit var audio: AudioManager
    private var max = 15
    private lateinit var gesturesPlayerGesturesVolumeBoost: PlayerGestures
    private var clockPlayerGesturesVolumeBoost = 0L
    private var downTimePlayerGesturesVolumeBoost = 0L

    @Before
    fun setUpPlayerGesturesVolumeBoost() {
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        audio = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        gesturesPlayerGesturesVolumeBoost = PlayerGestures(
            context = activity,
            window = activity.window,
            onSkip = {},
            onLevel = { left, fraction, brightness -> levelsPlayerGesturesVolumeBoost += Triple(left, fraction, brightness) },
            boostAllowed = { allowed },
            boostPercent = { boost },
            onBoost = { boosts += it; boost = it },
            onBoostSettled = { settled += it },
            onBoostBlocked = { blocked++ },
        )
        clockPlayerGesturesVolumeBoost = SystemClock.uptimeMillis()
    }

    private fun send(action: Int, y: Float) {
        clockPlayerGesturesVolumeBoost += 12L
        if (action == MotionEvent.ACTION_DOWN) downTimePlayerGesturesVolumeBoost = clockPlayerGesturesVolumeBoost
        val props = arrayOf(MotionEvent.PointerProperties().also { it.id = 0; it.toolType = MotionEvent.TOOL_TYPE_FINGER })
        val coords = arrayOf(MotionEvent.PointerCoords().also { it.x = x; it.y = y; it.pressure = 1f; it.size = 1f })
        val event = MotionEvent.obtain(downTimePlayerGesturesVolumeBoost, clockPlayerGesturesVolumeBoost, action, 1, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
        gesturesPlayerGesturesVolumeBoost.onTouchEvent(event, width, height)
        event.recycle()
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(12))
        clockPlayerGesturesVolumeBoost = SystemClock.uptimeMillis()
    }

    /** One finger from [fromY] to [toY] (smaller is up) in 40 moves, then lifted. */
    private fun drag(fromY: Float, toY: Float) {
        send(MotionEvent.ACTION_DOWN, fromY)
        for (i in 1..40) send(MotionEvent.ACTION_MOVE, fromY + (toY - fromY) * i / 40f)
        send(MotionEvent.ACTION_UP, toY)
    }

    private fun system(steps: Int) = audio.setStreamVolume(AudioManager.STREAM_MUSIC, steps, 0)

    private fun systemNow() = audio.getStreamVolume(AudioManager.STREAM_MUSIC)

    @Test
    fun `a drag up from the maximum goes into the boost zone and reads up to 200`() {
        system(max)
        drag(900f, 200f)
        assertEquals("the device stays at its maximum", max, systemNow())
        assertTrue("boost climbed: $boosts", boosts.isNotEmpty() && boosts.last() == 200)
        assertEquals("one step is one more figure, never a jump back", boosts.sorted(), boosts)
        assertEquals(2f, levelsPlayerGesturesVolumeBoost.last().second, 0.001f)
        assertTrue("every level is on the volume side", levelsPlayerGesturesVolumeBoost.all { !it.first && !it.third })
        assertEquals(listOf(200), settled)
    }

    @Test
    fun `a drag from half volume uses the device first and the boost with what is left of the travel`() {
        system(max / 2)
        drag(900f, 100f)
        assertEquals(max, systemNow())
        assertTrue("some boost: $boosts", boosts.isNotEmpty() && boosts.last() in 101..200)
        assertTrue(levelsPlayerGesturesVolumeBoost.last().second > 1f)
        // The figures never skip from the device's steps to the boost with the device short of its top.
        assertTrue(levelsPlayerGesturesVolumeBoost.zipWithNext().all { (a, b) -> kotlin.math.abs(b.second - a.second) < 0.2f })
    }

    @Test
    fun `dragging back down leaves the boost first and then lowers the device`() {
        system(max)
        boost = 200
        drag(300f, 900f)
        assertEquals("the boost went to 100 on the way", 100, boost)
        assertTrue("then the device came down: $max to ${systemNow()}", systemNow() < max)
        // While the device is at its top the boost goes down before the device does.
        val firstBelowTop = levelsPlayerGesturesVolumeBoost.indexOfFirst { it.second < 1f }
        val lastBoost = levelsPlayerGesturesVolumeBoost.indexOfLast { it.second > 1f }
        assertTrue("boost zone ($lastBoost) before the device range ($firstBelowTop)", lastBoost < firstBelowTop)
        assertEquals(listOf(100), settled)
    }

    @Test
    fun `exactly at 100 and at 0 the figures are the device's own`() {
        system(max)
        drag(900f, 900f)
        assertEquals(max, systemNow())
        assertTrue("a tap does not touch the boost", boosts.isEmpty())
        // A whole drag down from the top reaches silence with the boost off.
        levelsPlayerGesturesVolumeBoost.clear()
        drag(100f, 1000f)
        assertEquals(0, systemNow())
        assertEquals(0f, levelsPlayerGesturesVolumeBoost.last().second, 0.001f)
        assertEquals(100, boost)
    }

    @Test
    fun `quick back and forth ends where the finger is`() {
        system(max)
        send(MotionEvent.ACTION_DOWN, 800f)
        repeat(3) {
            for (i in 1..20) send(MotionEvent.ACTION_MOVE, 800f - 700f * i / 20f)
            for (i in 1..20) send(MotionEvent.ACTION_MOVE, 100f + 700f * i / 20f)
        }
        send(MotionEvent.ACTION_UP, 800f)
        // Back where it started: the device's top, no boost.
        assertEquals(max, systemNow())
        assertEquals(100, boost)
    }

    @Test
    fun `a muted device starts from silence and never jumps into the boost`() {
        system(0)
        drag(900f, 700f)
        assertTrue(systemNow() in 1..max)
        assertTrue("short drag from silence stays on the device: $boosts", boosts.isEmpty())
        assertTrue(levelsPlayerGesturesVolumeBoost.all { it.second < 1f })
    }

    @Test
    fun `where the boost cannot act the drag ends at the device's maximum and says so`() {
        allowed = false
        system(max)
        drag(900f, 100f)
        assertEquals(max, systemNow())
        assertTrue("the switch is never moved by a drag that cannot lift: $boosts", boosts.isEmpty())
        assertTrue(levelsPlayerGesturesVolumeBoost.all { it.second <= 1f })
        assertTrue("the chip says it", blocked > 0)
        assertTrue(settled.isEmpty())
    }

    @Test
    fun `a bitstream's drag below the top says nothing and a stored boost is left alone`() {
        allowed = false
        boost = 200
        system(max / 2)
        drag(900f, 800f)
        assertEquals(0, blocked)
        assertEquals("a boost the sound cannot carry is not turned off by a swipe", 200, boost)
        assertTrue(boosts.isEmpty())
    }

    @Test
    fun `a boost parked above a device the keys lowered is dropped by the drag, not lifted by it`() {
        system(max - 5)
        boost = 150
        drag(900f, 700f)
        assertTrue("the device is moved by the finger, not jumped to its top: ${systemNow()}", systemNow() < max)
        assertEquals(100, boost)
    }

    @Test
    fun `a device with no volume steps does nothing and a missing prefs switch stays off`() {
        // The brightness side and the volume strip are unchanged when the setting is off.
        gesturesPlayerGesturesVolumeBoost.prefs = gesturesPlayerGesturesVolumeBoost.prefs.copy(volumeGesture = false)
        system(max)
        drag(900f, 100f)
        assertTrue(levelsPlayerGesturesVolumeBoost.isEmpty())
        assertTrue(boosts.isEmpty())
        assertFalse(settled.isNotEmpty())
    }
}
