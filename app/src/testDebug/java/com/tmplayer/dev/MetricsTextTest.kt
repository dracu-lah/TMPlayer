package com.tmplayer.dev

import com.tmplayer.data.FrameStats
import com.tmplayer.data.ScreenExtras
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MetricsTextTest {
    private val b = 1000.0 / 60.0
    private val smooth = FrameStats.summarize(listOf(8.0, 9.0), b, 2000)
    private val janky = FrameStats.summarize(listOf(8.0, 90.0), b, 2000).copy(heapMb = 40, pssMb = 200, capped = true, extras = ScreenExtras(hitchMsPerS = 40.0))

    @Test fun sharedTextHoldsScreenNamesAndNumbersOnly() {
        val private = listOf("My Family Chat", "holiday.2024.mkv", "@someone", "+441234567890", "Привет", "settings.My Chat", "")
        val screens = private.associateWith { smooth } + ("browse.Home" to janky)
        val text = MetricsText.share("maker model sdk34", 60f, false, screens)
        val table = MetricsText.table(screens)
        for (name in private.filter { it.isNotEmpty() }) {
            assertFalse(name, name in text)
            assertFalse(name, name in table)
        }
        assertTrue("other" in text)
        assertTrue("browse.Home" in text)
    }

    @Test fun worstScreenComesFirstAndCapIsSaid() {
        val screens = mapOf("downloads" to smooth, "player" to janky)
        assertEquals(listOf("player", "downloads"), MetricsText.worstFirst(screens).map { it.first })
        assertTrue("capped" in MetricsText.table(screens))
        assertTrue("(capped)" in MetricsText.share("d", 60f, true, screens))
        assertTrue("native -" in MetricsText.share("d", 60f, true, screens))
    }

    @Test fun coverageAndTrustAreSaid() {
        val coverage = MetricsText.coverage(setOf("player", "My Chat"))
        assertTrue(coverage.startsWith("Visited 1 of ${MetricsText.KNOWN.size}: player"))
        assertTrue("settings.playback" in coverage)
        assertFalse("My Chat" in coverage)
        assertTrue(MetricsText.KNOWN.all { MetricsText.safeName(it) == it })
        assertTrue("Debug build" in MetricsText.header(mapOf("build" to "debug", "compiled" to "yes")))
        assertTrue("twice as slow" in MetricsText.header(emptyMap()))
        assertTrue("can be trusted" in MetricsText.header(mapOf("build" to "preview", "compiled" to "yes")))
    }

    @Test fun nothingRecordedSaysSo() {
        assertTrue("Nothing recorded" in MetricsText.table(emptyMap()))
        assertTrue("Nothing recorded" in MetricsText.share("d", Float.NaN, false, emptyMap()))
    }
}
