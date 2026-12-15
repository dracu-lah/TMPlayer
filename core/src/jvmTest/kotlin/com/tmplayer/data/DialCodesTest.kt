package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DialCodesTest {
    @Test
    fun `known regions give their calling code`() {
        assertEquals("44", DialCodes.forIso("GB"))
        assertEquals("91", DialCodes.forIso("IN"))
        assertEquals("1", DialCodes.forIso("US"))
        assertEquals("7", DialCodes.forIso("RU"))
        assertEquals("966", DialCodes.forIso("SA"))
    }

    @Test
    fun `case and spaces do not matter, a SIM reports lower case`() {
        assertEquals("49", DialCodes.forIso("de"))
        assertEquals("49", DialCodes.forIso(" De "))
        assertEquals("DE", DialCodes.country("de")?.iso)
    }

    @Test
    fun `garbage gives nothing`() {
        for (bad in listOf("", " ", "x", "xx", "ZZ", "USA", "U1", "1", "+44", "\u0000\u0000", "🇬🇧")) {
            assertNull("'$bad'", DialCodes.forIso(bad))
            assertNull("'$bad'", DialCodes.country(bad))
        }
    }

    @Test
    fun `the table covers the world and every code is digits`() {
        val all = ('A'..'Z').flatMap { a -> ('A'..'Z').map { b -> "$a$b" } }
        val found = all.mapNotNull { DialCodes.forIso(it) }
        assertTrue(found.size > 200)
        assertTrue(found.all { code -> code.length in 1..4 && code.all { it.isDigit() } })
    }

    @Test
    fun `a country built from the table carries its code`() {
        val c = DialCodes.country("IN")
        assertEquals("91", c?.dialCode)
        assertEquals("IN", c?.iso)
    }
}
