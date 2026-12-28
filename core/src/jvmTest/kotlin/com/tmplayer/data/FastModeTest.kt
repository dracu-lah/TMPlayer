package com.tmplayer.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The one weak-device rule and what Fast mode answers from it. */
class FastModeTest {

    private val gib = 1024L * 1024 * 1024

    private fun facts(
        total: Long?,
        tv: Boolean = false,
        bits64: Boolean = true,
        lowRam: Boolean = false,
        sdk: Int? = 34,
        software: Boolean = false,
    ) = FastFacts(lowRam, total, tv, bits64, sdk, software)

    @Test
    fun theDevicesOfTheReports() {
        // GM2B Philco, RZ9D Fire TV, 9VCK Chromecast, 8H4B TCL (all 32-bit) and 5XBU Xiaomi.
        assertTrue(facts(907L * 1024 * 1024, tv = true, bits64 = false).weak)
        assertTrue(facts(1_700_000_000L, tv = true, bits64 = false).weak)
        assertTrue(facts(1_900_000_000L, tv = true, bits64 = false).weak)
        assertTrue(facts(2 * gib, tv = true, bits64 = false).weak)
        assertFalse(facts(5416L * 1024 * 1024).weak)
    }

    @Test
    fun everyFactAndEveryPair() {
        assertEquals(FastReason.Memory, facts(8 * gib, lowRam = true).reason)
        assertEquals(FastReason.Memory, facts(1_900_000_000L).reason)
        assertEquals(FastReason.Memory, facts(1_400_000_000L, tv = true).reason)
        assertEquals(FastReason.Memory, facts(2 * gib, bits64 = false).reason)
        assertEquals(FastReason.OldSystem, facts(8 * gib, sdk = 25).reason)
        assertEquals(FastReason.Renderer, facts(8 * gib, software = true).reason)
        // Two facts at once name the first: memory, then the system, then the renderer.
        assertEquals(FastReason.Memory, facts(1_000_000_000L, sdk = 23).reason)
        assertEquals(FastReason.Memory, facts(1_000_000_000L, software = true).reason)
        assertEquals(FastReason.OldSystem, facts(8 * gib, sdk = 23, software = true).reason)
    }

    @Test
    fun whatIsNotAFact() {
        assertFalse(facts(2 * gib, tv = true).weak, "a 64-bit 2 GB television")
        assertFalse(facts(2_900_000_000L, bits64 = false).weak, "a 32-bit system with more memory")
        assertFalse(facts(8 * gib, sdk = 26).weak)
        assertFalse(facts(3 * gib, sdk = null).weak)
    }

    @Test
    fun unknownOrNonsenseMemoryIsNotWeak() {
        for (total in listOf(null, 0L, -1L, Long.MIN_VALUE)) {
            for (tv in listOf(true, false)) {
                for (bits in listOf(true, false)) assertFalse(facts(total, tv = tv, bits64 = bits).weak, "$total $tv $bits")
            }
        }
    }

    @Test
    fun theOrderOfTheRule() {
        val weak = facts(1_000_000_000L)
        val strong = facts(8 * gib)
        fun answer(choice: FastChoice, facts: FastFacts, slow: Boolean = false, effects: String? = null) =
            FastMode.resolve(choice, facts, slow, effects)
        assertEquals(FastVerdict(true, FastReason.Hand), answer(FastChoice.On, strong, effects = "full"))
        assertEquals(FastVerdict(false, FastReason.Hand), answer(FastChoice.Off, weak, slow = true))
        assertEquals(FastVerdict(false, FastReason.FullByHand), answer(FastChoice.Automatic, weak, slow = true, effects = "full"))
        assertEquals(FastVerdict(true, FastReason.Memory), answer(FastChoice.Automatic, weak, slow = true))
        assertEquals(FastVerdict(true, FastReason.SlowFrames), answer(FastChoice.Automatic, strong, slow = true))
        assertEquals(FastVerdict(false, FastReason.None), answer(FastChoice.Automatic, strong))
        // Only a stored "full" is a choice made by hand against it.
        for (stored in listOf("subtle", "off", "", "FULL", "rubbish")) {
            assertEquals(FastVerdict(true, FastReason.Memory), answer(FastChoice.Automatic, weak, effects = stored), stored)
        }
    }

    @Test
    fun garbageReadsAsAutomatic() {
        for (stored in listOf(null, "", "ON", "true", "x".repeat(10_000))) assertEquals(FastChoice.Automatic, FastChoice.of(stored))
        for (choice in FastChoice.entries) assertEquals(choice, FastChoice.of(choice.stored))
    }
}
