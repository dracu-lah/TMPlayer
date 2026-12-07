package com.tmplayer.ui.theme

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import com.tmplayer.ui.components.SHIMMER_SWEEP_MS
import com.tmplayer.ui.components.rememberShimmer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The motion rules of docs/agents/motion.md, held by [Motion] (UX1, 2026-12-06). */
class MotionRulesTest {

    @get:Rule
    val compose = createComposeRule()

    @After
    fun reset() {
        Motion.reduced = false
        Motion.lowEnd = false
        Motion.television = false
    }

    @Test
    fun anyOneReasonTurnsMotionOff() {
        assertTrue(Motion.allowed(appReduced = false, systemReduced = false, lowEnd = false))
        for (app in listOf(true, false)) for (system in listOf(true, false)) for (low in listOf(true, false)) {
            if (app || system || low) assertFalse("$app $system $low", Motion.allowed(app, system, low))
        }
    }

    @Test
    fun noDurationIsOverThreeHundredMilliseconds() {
        assertEquals(listOf(100, 200, 300), listOf(Motion.Fast, Motion.Normal, Motion.Slow))
        assertEquals(300, Motion.MaxMs)
        for (ms in listOf(0, 1, 99, 150, 300, 301, 400, 8_000, Int.MAX_VALUE)) {
            assertTrue("$ms", Motion.duration(ms, allowed = true) in 0..Motion.MaxMs)
        }
        assertEquals(0, Motion.duration(-50, allowed = true))
        assertEquals(Motion.MaxMs, Motion.standard<Float>(5_000).durationMillis)
    }

    @Test
    fun motionOffMakesEveryDurationInstant() {
        for (ms in listOf(Motion.Fast, Motion.Normal, Motion.Slow, 5_000)) assertEquals(0, Motion.duration(ms, allowed = false))
        Motion.reduced = true
        assertEquals(0, Motion.standard<Float>(Motion.Slow).durationMillis)
        assertEquals(0, Motion.staggerDelay(3, allowed = false))
    }

    @Test
    fun staggerStopsAtFiveItemsAndTheWholeEntranceFitsTheCeiling() {
        val delays = (0..50).map { Motion.staggerDelay(it) }
        assertEquals(Motion.StaggerMax, delays.distinct().size)
        assertEquals(delays[Motion.StaggerMax - 1], delays[Motion.StaggerMax])
        assertEquals(delays[Motion.StaggerMax - 1], delays.last())
        assertEquals(0, Motion.staggerDelay(-3))
        assertEquals(0, Motion.staggerDelay(Int.MIN_VALUE))
        assertTrue(delays.max() + Motion.Normal <= Motion.MaxMs)
    }

    @Test
    fun aGarbageAnimatorScaleNeverCrashesAndReadsAsOff() {
        for (bad in listOf(Float.NaN, -1f, -0.5f, 0f, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            assertFalse("$bad", Motion.scaleAllowsMotion(bad))
        }
        for (good in listOf(0.5f, 1f, 1.5f, 10f)) assertTrue("$good", Motion.scaleAllowsMotion(good))
    }

    @Test
    fun theSpringsAreMaterialsStandardScheme() {
        var fastSpatial: FiniteAnimationSpec<Float>? = null
        var defaultSpatial: FiniteAnimationSpec<Float>? = null
        var slowSpatial: FiniteAnimationSpec<Float>? = null
        var fastEffects: FiniteAnimationSpec<Float>? = null
        var defaultEffects: FiniteAnimationSpec<Float>? = null
        var slowEffects: FiniteAnimationSpec<Float>? = null
        compose.setContent {
            MaterialTheme {
                val scheme = MaterialTheme.motionScheme
                fastSpatial = scheme.fastSpatialSpec()
                defaultSpatial = scheme.defaultSpatialSpec()
                slowSpatial = scheme.slowSpatialSpec()
                fastEffects = scheme.fastEffectsSpec()
                defaultEffects = scheme.defaultEffectsSpec()
                slowEffects = scheme.slowEffectsSpec()
            }
        }
        compose.waitForIdle()
        fun same(theirs: FiniteAnimationSpec<Float>?, ours: SpringSpec<Float>) {
            val spring = theirs as SpringSpec<Float>
            assertEquals(ours.dampingRatio, spring.dampingRatio, 0.0001f)
            assertEquals(ours.stiffness, spring.stiffness, 0.0001f)
        }
        same(fastSpatial, Motion.Springs.fastSpatial())
        same(defaultSpatial, Motion.Springs.defaultSpatial())
        same(slowSpatial, Motion.Springs.slowSpatial())
        same(fastEffects, Motion.Springs.fastEffects())
        same(defaultEffects, Motion.Springs.defaultEffects())
        same(slowEffects, Motion.Springs.slowEffects())
    }

    @Test
    fun theShimmerStandsStillWhereverMotionIsOff() {
        val moving = mutableListOf<Boolean>()
        val phase = androidx.compose.runtime.mutableStateOf(0)
        compose.setContent {
            MaterialTheme {
                // Read so each phase composes again.
                phase.value.let { moving += rememberShimmer().moving }
            }
        }
        compose.waitForIdle()
        Motion.reduced = true
        phase.value = 1
        compose.waitForIdle()
        Motion.reduced = false
        Motion.lowEnd = true
        phase.value = 2
        compose.waitForIdle()
        Motion.lowEnd = false
        Motion.television = true
        phase.value = 3
        compose.waitForIdle()
        assertTrue(moving.first())
        assertFalse(moving[1])
        assertFalse(moving[2])
        assertFalse(moving.last())
        assertEquals(1_600, SHIMMER_SWEEP_MS)
    }

    @Test
    fun anEntranceIsClosedFromTheStartWhereMotionIsOff() {
        Motion.reduced = true
        var open: Boolean? = null
        compose.setContent { MaterialTheme { open = rememberEnterOnce().open } }
        compose.waitForIdle()
        assertEquals(false, open)
    }

    @Test
    fun anEntranceClosesAfterTheCeiling() {
        compose.mainClock.autoAdvance = false
        var once: EnterOnce? = null
        compose.setContent { MaterialTheme { once = rememberEnterOnce() } }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(true, once?.open)
        compose.mainClock.advanceTimeBy(Motion.MaxMs.toLong() + 50)
        assertEquals(false, once?.open)
    }
}
