package com.tmplayer.desktop.os

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** What the Linux launcher and store page say, held against what the app does. */
class LinuxPackagingTest {

    private val module = File(System.getProperty("user.dir"))
    private val linux = File(module, "packaging/linux")

    @Test
    fun `the launcher matches the window class AWT takes from the main class`() {
        val main = Regex("""mainClass = "([\w.]+)"""").find(File(module, "build.gradle.kts").readText())!!.groupValues[1]
        val launcher = File(linux, "io.github.dracu_lah.TMPlayer.desktop").readLines()
        assertEquals(main.replace('.', '-'), launcher.single { it.startsWith("StartupWMClass=") }.substringAfter('='))
    }

    @Test
    fun `the store page shows pictures of the desktop app that are in the repository`() {
        val page = File(linux, "io.github.dracu_lah.TMPlayer.metainfo.xml").readText()
        val pictures = Regex("""<image>https://raw\.githubusercontent\.com/dracu-lah/TMPlayer/main/([^<]+)</image>""")
            .findAll(page).map { it.groupValues[1] }.toList()
        assertEquals(Regex("<image>").findAll(page).count(), pictures.size)
        assertTrue(pictures.isNotEmpty())
        for (path in pictures) {
            assertTrue(path, "/desktop-" in path)
            assertTrue(path, File(module, "../$path").isFile)
        }
    }

    /** The name follows the thread that makes the toolkit: nothing in `main` may get there first. */
    @Test
    fun `main makes the toolkit before it starts a thread`() {
        val source = File(module, "src/main/kotlin/com/tmplayer/desktop/Main.kt").readText()
        val before = source.substringAfter("\nfun main(").substringBefore("WindowClass.claim()", missingDelimiterValue = "")
        assertTrue("main does not call WindowClass.claim()", before.isNotEmpty())
        val code = before.lines().filterNot { it.trim().startsWith("//") }.joinToString("\n")
        for (starter in listOf("Toolkit", "Thread(", "thread {", "application(", "Background.")) {
            assertTrue("$starter before WindowClass.claim()", starter !in code)
        }
    }
}
