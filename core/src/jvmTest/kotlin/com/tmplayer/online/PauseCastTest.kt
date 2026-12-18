package com.tmplayer.online

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PauseCastTest {
    @Test
    fun namesWithRolesCappedAtSix() {
        val cast = (1..9).map { MetaPerson("Actor $it", if (it == 2) "The Baker" else "") }
        assertEquals(
            "Actor 1, Actor 2 (The Baker), Actor 3, Actor 4, Actor 5, Actor 6",
            PauseCast.line(MetaExtras(cast = cast)),
        )
    }

    @Test
    fun unmatchedOrEmptyShowsNothing() {
        assertNull(PauseCast.line(null))
        assertNull(PauseCast.line(MetaExtras()))
        assertNull(PauseCast.line(MetaExtras(cast = listOf(MetaPerson("  ")))))
    }

    @Test
    fun repeatedNamesCountOnce() {
        val cast = listOf(MetaPerson("Ann"), MetaPerson("ann"), MetaPerson("Bo"))
        assertEquals("Ann, Bo", PauseCast.line(MetaExtras(cast = cast)))
    }

    @Test
    fun synopsisIsClampedAtAWordAndFlattened() {
        assertNull(PauseCast.synopsis(null))
        assertNull(PauseCast.synopsis("  \n "))
        assertEquals("A short plot.", PauseCast.synopsis("A  short\nplot. "))
        val long = "word ".repeat(100)
        val out = PauseCast.synopsis(long)!!
        assertEquals(true, out.length <= PauseCast.SYNOPSIS_MAX + 1)
        assertEquals(true, out.endsWith("word\u2026"))
        // No spaces at all: still cut, never throws.
        assertEquals(PauseCast.SYNOPSIS_MAX + 1, PauseCast.synopsis("x".repeat(500))!!.length)
    }

    @Test
    fun composePutsSynopsisAboveNames() {
        assertEquals("Plot\nAnn, Bo", PauseCast.compose("Plot", "Ann, Bo"))
        assertEquals("Plot", PauseCast.compose("Plot", null))
        assertEquals("Ann", PauseCast.compose("", "Ann"))
        assertNull(PauseCast.compose(null, " "))
    }
}
