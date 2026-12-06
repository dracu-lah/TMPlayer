package com.tmplayer.player

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The step the back and forward buttons beside play jump, and name on their glyph (user, 2026-12-06:
 * "the glyph must show the REAL step"). On a phone or tablet it is the "Double tap to jump" choice
 * (the setting's own line says the jump buttons follow it); a television remote has no such
 * setting and keeps its ten seconds.
 */
class SkipButtonStepTest {

    @Test
    fun aPhoneFollowsTheChoiceForEveryOfferedStep() {
        for (ms in TouchPrefs.DOUBLE_TAP_CHOICES_MS) assertEquals(ms, Skip.buttonMs(ms, tv = false))
        assertEquals(listOf(5L, 10L, 15L, 30L), TouchPrefs.DOUBLE_TAP_CHOICES_MS.map { it / 1000 })
    }

    @Test
    fun aTelevisionKeepsTenWhateverIsStored() {
        for (ms in TouchPrefs.DOUBLE_TAP_CHOICES_MS) assertEquals(Skip.BUTTON_MS, Skip.buttonMs(ms, tv = true))
    }

    @Test
    fun aDamagedStoredStepFallsBackToTheDefaultNotToZeroOrHuge() {
        for (bad in listOf(0L, -1L, 7_000L, Long.MAX_VALUE, Long.MIN_VALUE)) {
            assertEquals(TouchPrefs.DOUBLE_TAP_DEFAULT_MS, Skip.buttonMs(bad, tv = false))
        }
    }

    @Test
    fun theFigureIsWholeSecondsOfTheStep() {
        for (ms in TouchPrefs.DOUBLE_TAP_CHOICES_MS) assertEquals((ms / 1000).toInt(), Skip.buttonSeconds(ms, tv = false))
        assertEquals(10, Skip.buttonSeconds(30_000L, tv = true))
    }
}
