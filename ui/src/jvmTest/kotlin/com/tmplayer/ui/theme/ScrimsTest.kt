package com.tmplayer.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The named scrims of the design system (T0.9): one soft foot, three lengths, a capped hero top. */
class ScrimsTest {

    private val stops = listOf(0f to 0f, 0.20f to 0.10f, 0.38f to 0.30f, 0.52f to 0.52f, 0.66f to 0.72f, 0.78f to 0.86f, 0.90f to 0.95f, 1f to 1f)

    @Test
    fun theSoftFootKeepsAllEightStops() {
        for ((at, alpha) in stops) {
            val kept = Scrims.SoftFootCurve.firstOrNull { it.first == at }
            assertEquals("stop $at", alpha, kept?.second ?: Float.NaN, 0.0001f)
        }
    }

    @Test
    fun alphaOnlyRisesAlongTheFoot() {
        assertTrue(Scrims.SoftFootCurve.zipWithNext().all { (a, b) -> b.first > a.first && b.second >= a.second })
    }

    @Test
    fun theLastTenthChangesByNoMoreThanFiveHundredths() {
        val tail = Scrims.SoftFootCurve.filter { it.first >= 0.9f }.map { it.second }
        assertTrue(tail.max() - tail.min() <= 0.05f + 0.0001f)
    }

    @Test
    fun heroAndDetailFeetRunPastTheArtByAQuarterOfItsHeight() {
        val art = 1000f
        assertEquals(800f, Scrims.heroFootLength(art), 0.01f)
        assertEquals(0.45f * art + Scrims.heroFootLength(art), art * (1f + Scrims.FOOT_OVERHANG), 0.01f)
        assertEquals(800f, Scrims.detailFootLength(art), 0.01f)
        assertEquals((1f - Scrims.DETAIL_FOOT_SHARE) * art + Scrims.detailFootLength(art), art * (1f + Scrims.FOOT_OVERHANG), 0.01f)
        assertEquals(0.45f, Scrims.CARD_FOOT_SHARE, 0f)
    }

    @Test
    fun theHeroTopNeverGoesAboveFortyFiveHundredths() {
        assertTrue(Scrims.HeroTopCurve.all { it.second <= 0.45f })
        assertEquals(0f, Scrims.HeroTopCurve.last().second, 0f)
    }
}
