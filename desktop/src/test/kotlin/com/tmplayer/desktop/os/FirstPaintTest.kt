package com.tmplayer.desktop.os

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FirstPaintTest {
    @Test
    fun `the window is uncovered once however many ask`() {
        var lifted = 0
        var after = 0
        val reveal = FirstPaint.Reveal({ lifted++ }) { after++ }
        reveal.show()
        reveal.show()
        assertEquals(1, lifted)
        assertEquals(1, after)
    }

    @Test
    fun `a veil that fails to lift still closes the splash`() {
        var after = 0
        val reveal = FirstPaint.Reveal({ error("no display") }) { after++ }
        reveal.show()
        assertTrue(reveal.shown)
        assertEquals(1, after)
    }

    @Test
    fun `a system that cannot veil is shown all the same`() {
        var after = 0
        FirstPaint.Reveal(null) { after++ }.show()
        assertEquals(1, after)
    }
}
