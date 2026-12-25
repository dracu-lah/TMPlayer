package com.tmplayer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WarmClassesTest {
    @Test
    fun `only Android 9 and older check the blend mode classes at start`() {
        assertTrue(warmsBlendModes(23))
        assertTrue(warmsBlendModes(28))
        assertFalse(warmsBlendModes(29))
        assertFalse(warmsBlendModes(36))
    }
}
