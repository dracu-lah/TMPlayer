package com.tmplayer.desktop

import com.tmplayer.desktop.os.ClassArchive
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SelfTestClassSharingTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun theArchiveBesideTheJarsIsReportedAsInUseOrRefused() {
        val jar = folder.newFile("app.jar")
        val classPath = jar.path + File.pathSeparator + folder.newFile("other.jar").path
        val mapped = "7f00-7f01 r--p 00000000 00:2b 1 ${folder.root}/tmplayer.jsa\n"
        assertNull(ClassArchive.report(classPath, mapped))
        folder.newFile("tmplayer.jsa")
        assertEquals("class archive: in use", ClassArchive.report(classPath, mapped))
        assertTrue(ClassArchive.report(classPath, "")!!.startsWith("class archive: refused"))
        assertNull(ClassArchive.report(classPath, null))
        assertNull(ClassArchive.report("", mapped))
    }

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
