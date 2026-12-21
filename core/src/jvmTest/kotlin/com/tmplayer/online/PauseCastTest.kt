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
}
