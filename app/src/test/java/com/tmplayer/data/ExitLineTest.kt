package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExitLineTest {

    @Test fun `no description adds nothing`() = assertEquals(
        "Exit t: reason 2 (signaled), importance 125, status 9",
        exitLine("t", 2, 125, 9, null),
    )

    @Test fun `a huge description with line breaks is one short line`() {
        val line = exitLine("t", 99, 0, 0, "a\nb\r\n" + "x".repeat(10_000))
        assertFalse('\n' in line || '\r' in line)
        assertTrue(line.length < 220)
        assertTrue("unnamed" in line && ", a b xxx" in line)
    }
}
