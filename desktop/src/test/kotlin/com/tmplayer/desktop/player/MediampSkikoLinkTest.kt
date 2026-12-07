package com.tmplayer.desktop.player

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * mediamp's picture path links against the Skiko on the classpath. A Compose bump that brought a
 * Skiko without an internal mediamp reflects on (Compose 1.13, Skiko 0.156, mediamp 0.5.2) left
 * every Play press crashing with ExceptionInInitializerError while all other tests passed.
 */
class MediampSkikoLinkTest {

    @Test
    fun mediampSurfaceClassesInitialiseAgainstThisSkiko() {
        val report = MediampSkikoLink.check()
        assertTrue(report, report.contains("redrawer lookup ok"))
    }
}
