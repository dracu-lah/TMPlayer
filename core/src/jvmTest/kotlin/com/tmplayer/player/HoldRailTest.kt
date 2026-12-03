package com.tmplayer.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HoldRailTest {

    @Test
    fun `the rail is 1,5x to 4x and a hold starts on the setting, 2x by default`() {
        assertEquals(listOf(1.5f, 2f, 3f, 4f), HoldRail.SPEEDS)
        assertEquals(1, HoldRail.startIndex(TouchPrefs.HOLD_DEFAULT))
        assertEquals(0, HoldRail.startIndex(1.5f))
        assertEquals(2, HoldRail.startIndex(3f))
        // Off is no rail at all.
        assertEquals(-1, HoldRail.startIndex(0f))
        // Every choice in Settings is on the rail.
        TouchPrefs.HOLD_CHOICES.filter { it > 0f }.forEach { assertTrue(it in HoldRail.SPEEDS) }
    }

    @Test
    fun `the hold arms sooner than the system's long press`() {
        assertTrue(HoldRail.ARM_MS < 400L)
        assertTrue(HoldRail.ARM_MS >= 200L)
    }

    private fun arms(
        holdSpeed: Float = 2f,
        heldMs: Long = HoldRail.ARM_MS,
        movedDp: Float = 0f,
        busy: Boolean = false,
        inEdge: Boolean = false,
        tapRun: Boolean = false,
    ) = HoldRail.arms(holdSpeed, heldMs, movedDp, slopDp = 8f, busy = busy, inEdge = inEdge, tapRun = tapRun)

    @Test
    fun `a still finger arms the hold, anything else does not`() {
        assertTrue(arms())
        assertTrue("a resting thumb wobbles a little", arms(movedDp = 6f))
        assertFalse("too early", arms(heldMs = HoldRail.ARM_MS - 1))
        assertFalse("hold off in Settings", arms(holdSpeed = 0f))
        assertFalse("moved past the slop: a drag", arms(movedDp = 9f))
        assertFalse("a pinch or a drag has the touch", arms(busy = true))
        assertFalse("on the bezel", arms(inEdge = true))
        assertFalse("inside a run of double taps", arms(tapRun = true))
    }

    @Test
    fun `one step per 48 dp, up is faster`() {
        val t = HoldRail.Tracker(1)
        assertFalse(t.move(47f))
        assertEquals(2f, t.speed)
        assertTrue(t.move(48f))
        assertEquals(3f, t.speed)
        assertTrue(t.move(96f))
        assertEquals(4f, t.speed)
        // Back down needs a full step from where the last one was taken: no flicker at the line.
        assertFalse(t.move(60f))
        assertTrue(t.move(48f))
        assertEquals(3f, t.speed)
        assertTrue(t.move(-48f))
        assertEquals(1.5f, t.speed)
    }

    @Test
    fun `travel past either end is not owed back`() {
        val t = HoldRail.Tracker(1)
        t.move(400f)
        assertEquals(4f, t.speed)
        // The first step back is a step's travel from the furthest point, not from the end of the rail.
        assertFalse(t.move(360f))
        assertTrue(t.move(352f))
        assertEquals(3f, t.speed)
        t.move(-400f)
        assertEquals(1.5f, t.speed)
        assertTrue(t.move(-352f))
        assertEquals(2f, t.speed)
    }

    @Test
    fun `a fast flick takes several steps at once and stops at the end`() {
        val t = HoldRail.Tracker(0)
        assertTrue(t.move(100f))
        assertEquals(3f, t.speed)
        val top = HoldRail.Tracker(3)
        assertFalse("already at the top", top.move(100f))
        assertEquals(4f, top.speed)
    }

    @Test
    fun `a start off the rail is held to it`() {
        assertEquals(0, HoldRail.Tracker(-1).index)
        assertEquals(3, HoldRail.Tracker(9).index)
    }
}
