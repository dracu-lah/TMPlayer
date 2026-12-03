package com.tmplayer.player

import com.tmplayer.player.GestureTuning.Drag
import org.junit.Assert.assertEquals
import org.junit.Test

class GestureTuningTest {

    @Test
    fun `a drag is read after 12 dp, the same upright and sideways`() {
        assertEquals(Drag.Undecided, GestureTuning.classify(0f, 0f))
        assertEquals("a resting thumb's wobble", Drag.Undecided, GestureTuning.classify(5f, -7f))
        assertEquals(Drag.Undecided, GestureTuning.classify(11.9f, 11.9f))
        assertEquals(Drag.Vertical, GestureTuning.classify(2f, -12f))
        assertEquals(Drag.Sideways, GestureTuning.classify(12f, 2f))
    }

    @Test
    fun `vertical needs twice the height of the width, the diagonal is a scrub`() {
        assertEquals(Drag.Vertical, GestureTuning.classify(10f, 21f))
        assertEquals(Drag.Sideways, GestureTuning.classify(10f, 20f))
        assertEquals(Drag.Sideways, GestureTuning.classify(-30f, 30f))
    }

    @Test
    fun `a full height drag is the whole range, half is half`() {
        assertEquals(1f, GestureTuning.levelChange(1080f, 1080), 0.0001f)
        assertEquals(-0.5f, GestureTuning.levelChange(-540f, 1080), 0.0001f)
        assertEquals("no picture yet", 0f, GestureTuning.levelChange(100f, 0), 0f)
    }

    @Test
    fun `the scrub moves the same per dp in both orientations`() {
        assertEquals(10_000L, GestureTuning.seekMs(50f))
        assertEquals(-200L, GestureTuning.seekMs(-1f))
        // A landscape phone (about 870 dp across) covers close to the old three minutes.
        assertEquals(174_000L, GestureTuning.seekMs(870f))
    }
}
