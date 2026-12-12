package com.tmplayer.desktop.player

import org.junit.Assert.assertNotNull
import org.junit.Test

/** The display face is on the desktop classpath at every weight, with its licence. */
class ManropeFontsTest {

    @Test
    fun everyWeightAndTheLicenceIsOnTheClasspath() {
        val names = listOf(500, 600, 700, 800).map { "/fonts/Manrope-$it.ttf" } + "/fonts/OFL-Manrope.txt"
        for (name in names) assertNotNull(name, ManropeFontsTest::class.java.getResource(name))
    }
}
