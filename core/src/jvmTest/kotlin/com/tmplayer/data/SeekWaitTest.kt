package com.tmplayer.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A burst of seeks (a double tap forward held down, Right pressed over and over) on a video that is
 * still arriving ended on "This video hasn't started" (group reports, Android TV 1.29.0). The wait
 * after a seek is a seek's, not the opening's.
 */
class SeekWaitTest {

    @Test
    fun `a seek past the bytes there are goes back once to where it left, never on a start (TMP-5XBU)`() {
        assertEquals(90_000L, SeekWait.backBeforePastEnd(playing = true, beforeSeekMs = 90_000, lastBackMs = -1))
        assertEquals(0L, SeekWait.backBeforePastEnd(playing = true, beforeSeekMs = 0, lastBackMs = -1))
        // Failing again at the place it went back to ends on the sheet: no loop.
        assertEquals(null, SeekWait.backBeforePastEnd(playing = true, beforeSeekMs = 90_000, lastBackMs = 90_000))
        // A start that fails there, or no seek yet.
        assertEquals(null, SeekWait.backBeforePastEnd(playing = false, beforeSeekMs = 90_000, lastBackMs = -1))
        assertEquals(null, SeekWait.backBeforePastEnd(playing = true, beforeSeekMs = -1, lastBackMs = -1))
        assertEquals(null, SeekWait.backBeforePastEnd(playing = true, beforeSeekMs = Long.MIN_VALUE, lastBackMs = -1))
    }

    @Test
    fun `a broken file is tried once more, then stops, whatever it read in between (TMP-K3EE)`() {
        var lastAt = -1L
        var attempts = 0
        var clockMs = 0L
        var tries = 0
        // The same failure at the same place, the player ready again (attempts back to 0) between some.
        while (attempts < SeekWait.brokenFileAttempts(4, lastAt, placeMs = 90_000, pictureShown = true)) {
            attempts++
            tries++
            lastAt = 90_000
            clockMs += 800L shl (attempts - 1)
            attempts = 0
            check(tries < 5) { "loops" }
        }
        assertEquals(1, tries)
        assertTrue(clockMs < 5_000)
    }

    @Test
    fun `a broken spot passed by ten seconds with a picture up gets the usual budget`() {
        assertEquals(4, SeekWait.brokenFileAttempts(4, lastAtMs = 90_000, placeMs = 100_000, pictureShown = true))
        assertEquals(0, SeekWait.brokenFileAttempts(4, lastAtMs = 90_000, placeMs = 99_999, pictureShown = true))
        assertEquals(0, SeekWait.brokenFileAttempts(4, lastAtMs = 90_000, placeMs = 200_000, pictureShown = false))
        assertEquals(0, SeekWait.brokenFileAttempts(4, lastAtMs = 90_000, placeMs = Long.MIN_VALUE, pictureShown = true))
        assertEquals(1, SeekWait.brokenFileAttempts(4, lastAtMs = -1, placeMs = 0, pictureShown = false))
    }

    @Test
    fun `a rewind past a broken spot gets one try, and a video never more than eight`() {
        assertEquals(1, SeekWait.brokenFileAttempts(4, lastAtMs = 3_000_000, placeMs = 600_000, pictureShown = true))
        assertEquals(0, SeekWait.brokenFileAttempts(4, lastAtMs = 90_000, placeMs = 80_000, pictureShown = true))
        val spot = BrokenSpot()
        var tries = 0
        // Failing at two places far apart, seeking between them for ever.
        repeat(50) { turn ->
            val place = if (turn % 2 == 0) 3_000_000L else 600_000L
            if (spot.attempts(4, place, pictureShown = true) > 0) {
                spot.tried(place)
                tries++
            }
        }
        assertEquals(SeekWait.MAX_BROKEN_TRIES, tries)
        spot.reset()
        assertEquals(1, spot.attempts(4, 600_000, pictureShown = true))
    }

    @Test
    fun `the same broken spot is tried once, as the player asks it`() {
        val spot = BrokenSpot()
        assertEquals(1, spot.attempts(4, 90_000, pictureShown = true))
        spot.tried(90_000)
        assertEquals(0, spot.attempts(4, 90_000, pictureShown = true))
    }

    private val seek = 100_000L

    @Test
    fun `a seek wait is given three times the opening's patience, a plain wait keeps it`() {
        // 12 s after the last seek with no byte: the opening's 10 s would have spoken, a seek's does not.
        assertTrue(OpeningStall.stalled(opening = true, local = false, lastProgressAtMs = seek, nowMs = seek + 12_000))
        assertFalse(SeekWait.stalled(local = false, lastProgressAtMs = seek, lastSeekAtMs = seek, nowMs = seek + 12_000))
        assertTrue(SeekWait.stalled(local = false, lastProgressAtMs = seek, lastSeekAtMs = seek, nowMs = seek + SeekWait.STALL_MS))
        // No seek in the last two minutes: the opening's count.
        val later = seek + SeekWait.GRACE_MS + 1
        assertTrue(SeekWait.stalled(local = false, lastProgressAtMs = later - 10_000, lastSeekAtMs = seek, nowMs = later))
        assertTrue(SeekWait.stalled(local = false, lastProgressAtMs = 5_000, lastSeekAtMs = 0, nowMs = 15_000))
    }

    @Test
    fun `every seek of a burst starts the count again`() {
        var now = seek
        // Ten jumps, five seconds apart: no byte arrives between them, and the sheet never comes.
        repeat(10) {
            now += 5_000
            assertFalse(SeekWait.stalled(local = false, lastProgressAtMs = seek, lastSeekAtMs = now, nowMs = now + 4_000), "jump $it")
        }
        // Bytes after the last jump count from the byte.
        assertFalse(SeekWait.stalled(local = false, lastProgressAtMs = now + 20_000, lastSeekAtMs = now, nowMs = now + 25_000))
        assertTrue(SeekWait.stalled(local = false, lastProgressAtMs = now + 20_000, lastSeekAtMs = now, nowMs = now + 50_000))
    }

    @Test
    fun `a file that is all here is never a stall`() {
        assertFalse(SeekWait.stalled(local = true, lastProgressAtMs = 0, lastSeekAtMs = seek, nowMs = seek + 10 * SeekWait.STALL_MS))
        assertFalse(SeekWait.nudgeDue(local = true, lastProgressAtMs = 0, lastSeekAtMs = seek, nowMs = seek + 10 * SeekWait.STALL_MS))
    }

    @Test
    fun `the connections are reopened later in a seek wait, so a burst does not drop the request about to be answered`() {
        assertTrue(OpeningStall.nudgeDue(local = false, lastProgressAtMs = seek, nowMs = seek + 7_000))
        assertFalse(SeekWait.nudgeDue(local = false, lastProgressAtMs = seek, lastSeekAtMs = seek, nowMs = seek + 7_000))
        assertTrue(SeekWait.nudgeDue(local = false, lastProgressAtMs = seek, lastSeekAtMs = seek, nowMs = seek + SeekWait.NUDGE_MS))
        assertTrue(SeekWait.nudgeDue(local = false, lastProgressAtMs = 0, lastSeekAtMs = 0, nowMs = OpeningStall.NUDGE_MS))
    }

    @Test
    fun `a failure in a seek wait may be tried again more often, a failure out of one may not`() {
        assertEquals(4, SeekWait.attemptsAllowed(4, lastSeekAtMs = 0, nowMs = seek, pictureShown = true))
        assertEquals(4, SeekWait.attemptsAllowed(4, lastSeekAtMs = seek, nowMs = seek + 1_000, pictureShown = false))
        assertEquals(8, SeekWait.attemptsAllowed(4, lastSeekAtMs = seek, nowMs = seek + 1_000, pictureShown = true))
        assertEquals(4, SeekWait.attemptsAllowed(4, lastSeekAtMs = seek, nowMs = seek + SeekWait.GRACE_MS + 1, pictureShown = true))
        assertEquals(4, SeekWait.attemptsAllowed(4, lastSeekAtMs = seek, nowMs = seek - 1, pictureShown = true))
        assertEquals(0, SeekWait.attemptsAllowed(-3, 0, 0, false))
    }

    @Test
    fun `a try that brought bytes in again refills the budget, up to a few times`() {
        assertTrue(SeekWait.progressed(bytesNow = 10 * 1024 * 1024L, bytesAtLastTry = 1_000L))
        assertFalse(SeekWait.progressed(bytesNow = 2_000L, bytesAtLastTry = 1_000L))
        assertFalse(SeekWait.progressed(bytesNow = 100L, bytesAtLastTry = 10 * 1024 * 1024L))
        assertFalse(SeekWait.progressed(bytesNow = 10 * 1024 * 1024L, bytesAtLastTry = -1L))
        assertTrue(SeekWait.mayRefill(0))
        assertTrue(SeekWait.mayRefill(SeekWait.MAX_REFILLS - 1))
        assertFalse(SeekWait.mayRefill(SeekWait.MAX_REFILLS))
    }

    @Test
    fun `a video that was playing is never worded as one that has not started`() {
        assertTrue(SeekWait.midPlay(pictureShown = true, alreadyMid = false))
        assertTrue(SeekWait.midPlay(pictureShown = false, alreadyMid = true))
        assertFalse(SeekWait.midPlay(pictureShown = false, alreadyMid = false))
    }

    @Test
    fun `garbage times never throw and never stall a wait that has not begun`() {
        val garbage = listOf(Long.MIN_VALUE, -1L, 0L, 1L, Long.MAX_VALUE, Long.MAX_VALUE - 1)
        for (progress in garbage) for (lastSeek in garbage) for (now in garbage) {
            SeekWait.stalled(false, progress, lastSeek, now)
            SeekWait.nudgeDue(false, progress, lastSeek, now)
            SeekWait.isSeekWait(lastSeek, now)
            SeekWait.attemptsAllowed(4, lastSeek, now, true)
        }
        // A clock that went backwards has waited no time.
        assertFalse(SeekWait.stalled(false, lastProgressAtMs = 50_000, lastSeekAtMs = 0, nowMs = 10))
        // A start from a garbage negative counts as a long wait, not a wrapped short one.
        assertTrue(SeekWait.stalled(false, lastProgressAtMs = Long.MIN_VALUE, lastSeekAtMs = 0, nowMs = 1_000_000))
        assertEquals(SeekWait.STALL_MS, SeekWait.stallMs(seek, seek))
        assertEquals(OpeningStall.STALL_MS, SeekWait.stallMs(0, seek))
    }

    // The watch's loop in miniature: seeks and samples told to an ArrivalClock, the verdict asked of SeekWait.
    private class Wait(var now: Long = 100_000L, val local: Boolean = false) {
        val arrival = ArrivalClock().also { it.begin(now) }
        var lastSeek = 0L
        fun seek() {
            lastSeek = now
            arrival.seeked(now)
        }
        fun tick(ms: Long, buffered: Long = -1L, read: Long = -1L) {
            now += ms
            if (arrival.sampleBuffered(buffered)) arrival.arrived(now)
            if (arrival.sampleRead(read)) arrival.arrived(now)
        }
        fun stalled() = SeekWait.stalled(local, arrival.lastProgressAtMs, lastSeek, now)
        fun nudge() = SeekWait.nudgeDue(local, arrival.lastProgressAtMs, lastSeek, now)
    }

    @Test
    fun `ten forward jumps in two seconds keep waiting, and the sheet only comes STALL_MS after the last one`() {
        val w = Wait()
        repeat(10) {
            w.seek()
            w.tick(200)
            assertFalse(w.stalled(), "jump $it")
        }
        w.tick(SeekWait.STALL_MS - 201 - 200)
        assertFalse(w.stalled())
        w.tick(400)
        assertTrue(w.stalled())
    }

    @Test
    fun `a held ramp of jumps every 100 ms for a minute never stalls`() {
        val w = Wait()
        repeat(600) {
            w.seek()
            w.tick(100)
            assertFalse(w.stalled(), "step $it")
        }
        assertFalse(w.nudge())
    }

    @Test
    fun `a jump then a back jump counts the bytes of the new place, though its buffered position is lower`() {
        val w = Wait()
        w.tick(1_000, buffered = 600_000)
        w.seek() // forward, far: the buffered position moves to the new place
        w.tick(1_000, buffered = 900_000)
        w.seek() // back, near the start: lower than before
        w.tick(20_000, buffered = 10_000)
        w.tick(5_000, buffered = 12_000) // bytes keep coming at the new place
        w.tick(20_000, buffered = 14_000)
        assertFalse(w.stalled(), "the back jump's bytes are progress")
    }

    @Test
    fun `a jump to the end and a seek while paused wait the same as any seek`() {
        val w = Wait()
        w.seek()
        w.tick(SeekWait.STALL_MS - 1)
        assertFalse(w.stalled())
        w.tick(1)
        assertTrue(w.stalled())
    }

    @Test
    fun `a file that is all here never stalls however many jumps`() {
        val w = Wait(local = true)
        repeat(50) {
            w.seek()
            w.tick(1_000)
        }
        w.tick(10 * SeekWait.STALL_MS)
        assertFalse(w.stalled())
        assertFalse(w.nudge())
    }

    @Test
    fun `the first look at a place is not progress, a later one that moved is`() {
        val c = ArrivalClock()
        c.begin(1)
        assertFalse(c.sampleBuffered(0))
        assertFalse(c.sampleBuffered(0))
        assertTrue(c.sampleBuffered(5))
        c.seeked(2)
        assertFalse(c.sampleBuffered(3))
        assertTrue(c.sampleBuffered(4))
        assertFalse(c.sampleRead(100))
        assertTrue(c.sampleRead(200))
        assertFalse(c.sampleRead(150))
    }
}
