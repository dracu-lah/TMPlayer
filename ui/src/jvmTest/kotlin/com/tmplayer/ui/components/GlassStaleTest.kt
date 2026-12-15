package com.tmplayer.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

class GlassStaleTest {
    private val box = Size(100f, 50f)

    @Test
    fun staleOnFirstDrawThenQuiet() {
        val glass = Glass()
        assertTrue(glass.stale(1, Offset.Zero, 20f, box))
        assertFalse(glass.stale(1, Offset.Zero, 20f, box))
    }

    @Test
    fun staleWhenSizeChangesAtTheSameCorner() {
        val glass = Glass()
        glass.stale(1, Offset.Zero, 20f, box)
        assertTrue(glass.stale(1, Offset.Zero, 20f, Size(180f, 50f)))
    }

    @Test
    fun recordsRiseAfterAnOffsetChange() {
        val glass = Glass()
        glass.stale(1, Offset.Zero, 20f, box)
        glass.stale(1, Offset.Zero, 20f, box)
        assertEquals(1, glass.records)
        glass.stale(1, Offset(0f, 40f), 20f, box)
        assertEquals(2, glass.records)
    }
}
