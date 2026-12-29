package com.tmplayer.desktop.os

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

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

    @Test
    fun `the runtime still keeps the splash's switch where holdSplash looks`() {
        val field = java.awt.Window::class.java.getDeclaredField("beforeFirstWindowShown")
        assertEquals(java.util.concurrent.atomic.AtomicBoolean::class.java, field.type)
    }
}
