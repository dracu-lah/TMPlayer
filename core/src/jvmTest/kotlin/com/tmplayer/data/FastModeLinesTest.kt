package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Test

class FastModeLinesTest {

    @Test
    fun `the mode and its reason`() {
        assertEquals(
            "Fast mode: on, chosen=automatic, reason=slow-frames, facts=5416MB/64bit/api35/normal, animations=full",
            FastModeLines.mode(true, "automatic", "slow-frames", listOf("5416MB", "64bit", "api35", "normal"), "full"),
        )
        assertEquals(
            "Fast mode: off, chosen=off, reason=hand, facts=unknown, animations=off",
            FastModeLines.mode(false, "off", "hand", emptyList(), "off"),
        )
    }

    @Test
    fun `the log scrubber leaves the numbers in`() {
        val lines = listOf(
            FastModeLines.mode(true, "automatic", "slow-frames", listOf("5416MB", "64bit", "api35", "normal"), "full"),
            "Late frames while moving: home 14% p90 41ms (4 windows), browse.Chats 9% p90 33ms (2); version 1.30.0, fast=off",
        )
        val scrubber = LogScrubber(emptyList())
        assertEquals(lines, lines.map { scrubber.scrub(it) })
    }

    @Test
    fun `screens worst first`() {
        val figures = FrameVerdict.Figures(
            version = "1.30.0",
            screens = listOf(
                FrameVerdict.Screen("browse.Chats", 600, 54, 33, 2),
                FrameVerdict.Screen("media", 900, 153, 44, 3),
                FrameVerdict.Screen("home", 1200, 168, 41, 4),
            ),
        )
        assertEquals(
            "Late frames while moving: media 17% p90 44ms (3 windows), home 14% p90 41ms (4), " +
                "browse.Chats 9% p90 33ms (2); version 1.30.0, fast=off",
            FastModeLines.frames(figures),
        )
    }

    @Test
    fun `nothing measured is said so`() {
        assertEquals(
            "Late frames while moving: not measured (first day, no scrolling)",
            FastModeLines.frames(FrameVerdict.Figures()),
        )
    }
}
