package com.tmplayer.ui.theme

import com.tmplayer.data.Effects
import org.junit.After
import org.junit.Test
import org.junit.Assert.assertEquals

/** A really weak television: every move is at once, whatever the level says. */
class MotionStillTest {

    @After
    fun back() {
        Motion.still = false
    }

    @Test
    fun `no role takes any time`() {
        Motion.still = true
        Motion.Role.entries.forEach { role ->
            Effects.entries.forEach { shown ->
                assertEquals("$role in at $shown", 0, Motion.length(role, shown, entering = true, tv = true))
                assertEquals("$role out at $shown", 0, Motion.length(role, shown, entering = false, tv = true))
            }
        }
        assertEquals(0, Motion.duration(Motion.Normal, allowed = true))
    }
}
