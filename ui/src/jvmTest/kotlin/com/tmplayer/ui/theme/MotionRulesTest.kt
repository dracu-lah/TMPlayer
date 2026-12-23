package com.tmplayer.ui.theme

import com.tmplayer.data.Effects
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.VectorConverter
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import com.tmplayer.ui.components.SHIMMER_PULSE_MS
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

    @Test
    fun `heavy effects at Full everywhere, at Subtle on a strong device only, never at Off`() {
        for (lowEnd in listOf(false, true)) {
            assertEquals(true, Motion.heavyAllowed(Effects.Full, lowEnd))
            assertEquals(!lowEnd, Motion.heavyAllowed(Effects.Subtle, lowEnd))
            assertEquals(false, Motion.heavyAllowed(Effects.Off, lowEnd))
        }
    }

    @Test
    fun `a low-end device at Subtle keeps motion and drops only the heavy effects`() {
        val before = Motion.lowEnd
        try {
            Motion.lowEnd = true
            Motion.level = Effects.Subtle
            assertEquals(false, Motion.reduced)
            assertEquals(false, Motion.heavy)
            assertEquals(Motion.Fast, Motion.duration(Motion.Fast))
            assertTrue(Motion.allowed(appReduced = Motion.reduced, systemReduced = false))
        } finally {
            Motion.lowEnd = before
            Motion.level = Effects.Full
        }
    }

    @get:Rule
    val compose = createComposeRule()

    @After
    fun reset() {
        Motion.reduced = false
        Motion.lowEnd = false
        Motion.television = false
    }

    @Test
    fun onlyTheViewersChoiceOrTheSystemTurnsMotionOff() {
        assertTrue(Motion.allowed(appReduced = false, systemReduced = false))
        for (app in listOf(true, false)) for (system in listOf(true, false)) {
            if (app || system) assertFalse("$app $system", Motion.allowed(app, system))
        }
    }

    @Test
    fun aWeakGpuAndATelevisionDoNotTurnMotionOff() {
        Motion.lowEnd = true
        Motion.television = true
        var allowed = false
        compose.setContent { allowed = rememberMotionAllowed() }
        compose.waitForIdle()
        assertTrue(allowed)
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
    fun pageAndHeroTokensAreSpringsWithNoOvershootAndTweensStayUnderTheCeiling() {
        for (spring in listOf(Motion.PageEnter, Motion.HeroTurn, Motion.PillSlide)) {
            assertTrue(spring.dampingRatio >= 0.9f)
        }
        assertEquals(Motion.Springs.SlowSpatialStiffness, Motion.PageEnter.stiffness, 0f)
        assertEquals(Motion.Springs.SlowSpatialStiffness, Motion.HeroTurn.stiffness, 0f)
        assertEquals(Motion.Springs.FastSpatialStiffness, Motion.PillSlide.stiffness, 0f)
        assertTrue(Motion.PageExit.durationMillis <= Motion.MaxMs)
        assertEquals(0.4f, Motion.Parallax, 0f)
        assertEquals(50, Motion.ArtLeadMs)
        assertEquals(7_000L, Motion.HeroAdvanceMs)
        assertTrue(Motion.HeroFirstAdvanceMs > Motion.HeroAdvanceMs)
    }

    @Test
    fun aPageEnterFromOneIsMostlyDoneBy250AndAtRestBy500() {
        val spec = Motion.PageEnter.vectorize(Float.VectorConverter)
        fun at(ms: Int): Float {
            val v = spec.getValueFromNanos(ms * 1_000_000L, AnimationVector1D(1f), AnimationVector1D(0f), AnimationVector1D(0f))
            return v.value
        }
        assertTrue("250 ms ${at(250)}", at(250) <= 0.1f)
        assertTrue("500 ms ${at(500)}", at(500) <= 0.01f)
        for (ms in 0..600 step 10) assertTrue("no overshoot at $ms", at(ms) >= -0.005f)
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
    fun theShimmerStandsStillOnlyWhereMotionIsOff() {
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
        Motion.level = Effects.Subtle
        phase.value = 2
        compose.waitForIdle()
        Motion.lowEnd = false
        Motion.level = Effects.Full
        Motion.television = true
        phase.value = 3
        compose.waitForIdle()
        assertTrue(moving.first())
        assertFalse(moving[1])
        // A weak device at Subtle stands still (a heavy effect); a television that is not one pulses.
        assertFalse(moving[2])
        assertTrue(moving.last())
        assertEquals(1_600, SHIMMER_SWEEP_MS)
        assertEquals(1_200, SHIMMER_PULSE_MS)
    }
}
