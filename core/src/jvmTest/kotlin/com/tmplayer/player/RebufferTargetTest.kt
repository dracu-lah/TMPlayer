package com.tmplayer.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RebufferTargetTest {

    private val video = 1_000_000L

    @Test
    fun theTable() {
        fun row(line: Long) = (0..3).map { RebufferTarget.ms(line, video, it) }
        assertEquals(listOf(1_500L, 4_000L, 8_000L, 8_000L), row(2 * video))
        assertEquals(listOf(2_500L, 4_000L, 8_000L, 8_000L), row(2 * video - 1))
        assertEquals(listOf(2_500L, 4_000L, 8_000L, 8_000L), row(video * 13 / 10))
        assertEquals(listOf(4_000L, 4_000L, 8_000L, 8_000L), row(video * 13 / 10 - 1))
    }

    @Test
    fun unknownAndWildReadingsWaitAsBefore() {
        for (bad in listOf(0L, -1L, Long.MIN_VALUE, Long.MAX_VALUE)) {
            assertEquals(4_000L, RebufferTarget.ms(bad, video, 0), "line $bad")
            assertEquals(4_000L, RebufferTarget.ms(video, bad, 0), "video $bad")
            assertEquals(4_000L, RebufferTarget.ms(bad, bad, 0), "both $bad")
        }
        assertEquals(4_000L, RebufferTarget.ms(video, video, -1))
        assertEquals(8_000L, RebufferTarget.ms(video, video, Int.MAX_VALUE))
    }

    @Test
    fun stallsAreCountedOverOneMinute() {
        val stalls = RebufferTarget.Stalls()
        assertEquals(0, stalls.add(1_000))
        assertEquals(1, stalls.add(2_000))
        assertEquals(2, stalls.add(3_000))
        assertEquals(2, stalls.add(4_000))
        assertEquals(0, stalls.add(64_000))
        stalls.clear()
        assertEquals(0, stalls.add(64_001))
    }

    @Test
    fun onlyAWaitThatInterruptsPlayingIsAStall() {
        val gate = RebufferTarget.StallGate()
        assertFalse(gate.isStall(10_000), "nothing has played")
        gate.playing()
        assertTrue(gate.isStall(10_000))
        assertFalse(gate.isStall(11_000), "not played again since")

        gate.playing()
        gate.clear()
        assertFalse(gate.isStall(20_000), "another source, a new prepare or a pause")

        gate.playing()
        gate.tracksChanged(30_000)
        assertFalse(gate.isStall(30_500), "the track switch's own wait")
        gate.playing()
        assertTrue(gate.isStall(40_000))
    }

    /**
     * A made up line, in steps of 100 ms: [rate] seconds of video arrive per second, none while
     * [dip] holds. Returns the stalls and the ms waited in them over [lengthMs].
     */
    private fun play(rate: Double, dip: LongRange, lengthMs: Long, target: (stalls: Int) -> Long): Pair<Int, Long> {
        val stalls = RebufferTarget.Stalls()
        var buffered = 1_000.0
        var waitFor = 0L
        var count = 0
        var waited = 0L
        for (now in 0L until lengthMs step 100) {
            if (now !in dip) buffered += 100 * rate
            if (waitFor > 0 && buffered >= waitFor) waitFor = 0
            if (waitFor > 0) {
                waited += 100
            } else if (buffered >= 100) {
                buffered = minOf(buffered - 100, 30_000.0)
            } else {
                count++
                waitFor = target(stalls.add(now))
            }
        }
        return count to waited
    }

    @Test
    fun aFastLineWithOneDipWaitsLessAndDoesNotStallAgain() {
        val dip = 0L until 3_000L
        val new = play(2.0, dip, 60_000) { RebufferTarget.ms(2 * video, video, it) }
        val old = play(2.0, dip, 60_000) { RebufferTarget.USUAL_MS }
        assertEquals(1, new.first)
        assertEquals(1, old.first)
        assertTrue(new.second < old.second, "$new against $old")
    }

    @Test
    fun aLineSlowerThanTheVideoNeverStallsMoreThanBefore() {
        val none = LongRange.EMPTY
        val line = video * 8 / 10
        val new = play(0.8, none, 600_000) { RebufferTarget.ms(line, video, it) }
        val old = play(0.8, none, 600_000) { RebufferTarget.USUAL_MS }
        assertTrue(new.first <= old.first, "$new against $old")
    }
}
