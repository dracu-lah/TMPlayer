package com.tmplayer.desktop.profiles

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SuspendClockTest {
    private var wall = 1_000_000L
    private var mono = 5_000L
    private var boot: Long? = null

    private fun clock() = SuspendClock({ wall }, { mono }, { boot })

    /** Time passing with the machine awake ([ran]) and asleep ([slept]). */
    private fun pass(ran: Long, slept: Long = 0L) {
        mono += ran
        wall += ran + slept
        boot = boot?.plus(ran + slept)
    }

    @Test
    fun `sleep counts, by the boot time and by the wall clock`() {
        for (start in listOf<Long?>(9_000L, null)) {
            boot = start
            val clock = clock()
            pass(ran = 1_000L, slept = 600_000L)
            assertEquals(601_000L, clock.now())
        }
    }

    @Test
    fun `the clock set back over a sleep does not hide it where there is a boot time`() {
        boot = 9_000L
        val clock = clock()
        pass(ran = 1_000L, slept = 600_000L)
        wall -= 600_000L
        assertEquals(601_000L, clock.now())
    }

    @Test
    fun `without a boot time a clock set back counts as a long absence`() {
        val clock = clock()
        pass(ran = 1_000L)
        wall -= 3_600_000L
        assertTrue(clock.now() > 300_000L)
    }

    @Test
    fun `a time server's small correction is not an absence`() {
        val clock = clock()
        pass(ran = 1_000L)
        wall -= 500L
        assertEquals(1_000L, clock.now())
    }
}
