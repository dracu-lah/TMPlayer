package com.tmplayer.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rule behind a tap on a hidden row's old button places (T5): which buttons act, which only raise the row. */
class HiddenTapTest {

    private val spots = listOf(
        HiddenTap.Spot(HiddenTap.Target.Subtitles, 100, 800, 160, 860),
        HiddenTap.Spot(HiddenTap.Target.Audio, 170, 800, 230, 860),
        HiddenTap.Spot(HiddenTap.Target.More, 900, 40, 960, 100),
    )

    @Test
    fun `a tap inside a spot finds its button`() {
        assertEquals(HiddenTap.Target.Subtitles, HiddenTap.targetAt(spots, 130f, 830f, slop = 0f))
        assertEquals(HiddenTap.Target.More, HiddenTap.targetAt(spots, 930f, 70f, slop = 0f))
    }

    @Test
    fun `a tap just outside counts only within the slop`() {
        assertNull(HiddenTap.targetAt(spots, 95f, 830f, slop = 0f))
        assertEquals(HiddenTap.Target.Subtitles, HiddenTap.targetAt(spots, 95f, 830f, slop = 8f))
        assertNull(HiddenTap.targetAt(spots, 80f, 830f, slop = 8f))
    }

    @Test
    fun `where two reach the same point the nearer centre wins`() {
        // 164 is inside both widened spots; Subtitles' centre is 130, Audio's 200.
        assertEquals(HiddenTap.Target.Subtitles, HiddenTap.targetAt(spots, 164f, 830f, slop = 8f))
        assertEquals(HiddenTap.Target.Audio, HiddenTap.targetAt(spots, 168f, 830f, slop = 8f))
    }

    @Test
    fun `nothing remembered finds nothing, and a bare picture finds nothing`() {
        assertNull(HiddenTap.targetAt(emptyList(), 130f, 830f, slop = 8f))
        assertNull(HiddenTap.targetAt(spots, 500f, 400f, slop = 8f))
    }

    @Test
    fun `places taken in another window size are stale`() {
        assertTrue(HiddenTap.stillValid(1080 to 2400, 1080 to 2400))
        assertFalse("after a turn", HiddenTap.stillValid(1080 to 2400, 2400 to 1080))
        assertFalse("none taken", HiddenTap.stillValid(null, 1080 to 2400))
        assertFalse("not laid out", HiddenTap.stillValid(0 to 0, 0 to 0))
    }

    @Test
    fun `no seek, leave, lock or rotate button is ever a target`() {
        val targets = HiddenTap.Target.entries.map { it.name }.toSet()
        for (never in HiddenTap.neverActs) assertFalse("$never must not act on a hidden tap", never in targets)
        assertTrue("SeekBack" in HiddenTap.neverActs && "SeekForward" in HiddenTap.neverActs && "TimeBar" in HiddenTap.neverActs)
        assertTrue("Back" in HiddenTap.neverActs && "Lock" in HiddenTap.neverActs && "Rotate" in HiddenTap.neverActs)
    }
}
