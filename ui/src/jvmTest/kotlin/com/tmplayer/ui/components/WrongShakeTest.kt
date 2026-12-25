package com.tmplayer.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WrongShakeTest {
    @Test
    fun theShakeStartsAndEndsAtRestAndSwingsBothWays() {
        assertEquals(0f, shakeAt(0f), 0f)
        assertEquals(0f, shakeAt(1f), 0f)
        val swings = (1..99).map { shakeAt(it / 100f) }
        assertTrue(swings.any { it > 0.3f } && swings.any { it < -0.3f })
        assertTrue(swings.all { it in -1f..1f })
    }
}
