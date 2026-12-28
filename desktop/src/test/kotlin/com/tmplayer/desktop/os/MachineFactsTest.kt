package com.tmplayer.desktop.os

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MachineFactsTest {
    @Test
    fun readsTheProcessorAndTheMemory() {
        assertEquals("Intel(R) Core(TM) i3-4005U", MachineFacts.cpuModel("processor\t: 0\nmodel name\t: Intel(R) Core(TM) i3-4005U\n"))
        assertEquals(3915L, MachineFacts.memTotalMb("MemTotal:        4009312 kB\nMemFree: 1 kB\n"))
    }

    @Test
    fun garbageReadsAsUnknown() {
        for (text in listOf("", "model name", "MemTotal:", "MemTotal: many kB", "MemTotal: -5 kB", "\u0000\u0001", "x".repeat(100_000))) {
            assertNull(MachineFacts.cpuModel(text))
            assertNull(MachineFacts.memTotalMb(text))
        }
    }
}
