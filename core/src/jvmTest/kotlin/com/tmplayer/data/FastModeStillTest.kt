package com.tmplayer.data

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FastModeStillTest {

    private val gb = 1024L * 1024 * 1024
    private val weak = FastFacts(totalMemoryBytes = gb, tv = true, process64Bit = false)
    private val twoGb = FastFacts(totalMemoryBytes = 2 * gb, tv = true, process64Bit = false)
    private val strong = FastFacts(totalMemoryBytes = 4 * gb, tv = true)

    private fun still(facts: FastFacts, choice: FastChoice = FastChoice.Automatic, slow: Boolean = false, effects: Effects? = null) =
        FastMode.still(choice, facts, slow, effects?.stored)

    @Test
    fun `only a really weak television stands still`() {
        assertTrue(still(weak))
        assertTrue(still(FastFacts(lowRamDevice = true, tv = true)))
        // Fast mode is on for it (32 bit, 2 GB), yet it keeps its motion.
        assertTrue(twoGb.weak)
        assertFalse(still(twoGb))
        assertFalse(still(strong))
    }

    @Test
    fun `measured slow or Fast mode on by hand stands still`() {
        assertTrue(still(twoGb, slow = true))
        assertTrue(still(strong, choice = FastChoice.On))
    }

    @Test
    fun `Fast mode off or Full by hand keeps the motion`() {
        assertFalse(still(weak, choice = FastChoice.Off, slow = true))
        assertFalse(still(weak, effects = Effects.Full))
        assertFalse(still(strong, choice = FastChoice.On, effects = Effects.Full))
        assertTrue(still(weak, effects = Effects.Subtle))
    }

    @Test
    fun `a weak box that 1_29_11 set to no motion stands still, unless a choice says otherwise`() {
        fun setup(facts: FastFacts, choice: FastChoice = FastChoice.Automatic, effects: Effects? = null) =
            FastMode.still(choice, facts, false, effects?.stored, setupLight = true)
        assertTrue(setup(twoGb))
        assertFalse(setup(twoGb, choice = FastChoice.Off))
        assertFalse(setup(twoGb, effects = Effects.Full))
        assertFalse(setup(FastFacts(totalMemoryBytes = 2 * gb)))
    }

    @Test
    fun `a phone is never made still here`() {
        assertFalse(still(FastFacts(lowRamDevice = true, totalMemoryBytes = gb), choice = FastChoice.On, slow = true))
    }
}
