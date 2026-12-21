package com.tmplayer.ui.components

import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

class SeasonalTest {

    private fun on(date: String) = Seasonal.hatOn(LocalDate.parse(date).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())

    @Test
    fun theWindowRunsFromDecemberFirstToJanuarySixth() {
        assertFalse(on("2026-11-30"))
        assertTrue(on("2026-12-01"))
        assertTrue(on("2026-12-25"))
        assertTrue(on("2026-12-31"))
        assertTrue(on("2027-01-01"))
        assertTrue(on("2027-01-06"))
        assertFalse(on("2027-01-07"))
        assertFalse(on("2027-06-15"))
    }

    @Test
    fun theCalendarMathAgreesWithJavaTimeOverManyYears() {
        var d = LocalDate.of(1999, 1, 1)
        while (d.year < 2060) {
            val millis = d.atTime(23, 59).toInstant(ZoneOffset.UTC).toEpochMilli()
            assertEquals("date $d", d.monthValue to d.dayOfMonth, Seasonal.monthAndDay(millis))
            d = d.plusDays(1)
        }
    }

    @Test
    fun beforeTheEpochAndGarbageStillAnswer() {
        assertEquals(12 to 31, Seasonal.monthAndDay(-1L))
        Seasonal.hatOn(Long.MIN_VALUE / 2)
        Seasonal.hatOn(Long.MAX_VALUE / 2)
    }
}
