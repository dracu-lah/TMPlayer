package com.tmplayer.desktop

import org.junit.Assert.assertThrows
import org.junit.Test

class SelfTestClassSharingTest {

    @Test
    fun aRuntimeWithAnArchiveInUsePasses() {
        SelfTest.classSharing("mixed mode, sharing")
        SelfTest.classSharing("mixed mode, emulated-client, sharing")
    }

    @Test
    fun aRuntimeWithoutOneFailsAndSoDoesAnEmptyOrStrangeValue() {
        for (info in listOf("mixed mode", "", "interpreted mode", "\u0000")) {
            assertThrows(IllegalStateException::class.java) { SelfTest.classSharing(info) }
        }
    }
}
