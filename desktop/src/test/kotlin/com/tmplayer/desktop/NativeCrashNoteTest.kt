package com.tmplayer.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.random.Random

class NativeCrashNoteTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun report(frame: String = "# C  [skiko-windows-x64.dll+0x7075]", command: String = "com.tmplayer.desktop.MainKt") = """
        #
        # A fatal error has been detected by the Java Runtime Environment:
        #
        #  EXCEPTION_ACCESS_VIOLATION (0xc0000005) at pc=0x00007ffd0a1b7075, pid=4242, tid=17
        #
        # Problematic frame:
        $frame
        #
        ---------------  S U M M A R Y ------------
        Command Line: -Duser.home=C:\Users\Someone $command C:\Users\Someone\Videos\clip.mkv
        RAX=0x000001f2 is pointing into the stack
    """.trimIndent()

    @Test
    fun saysTheCodeAndTheFrameAndNothingElse() {
        val line = NativeCrashNote.line(report())
        assertEquals(
            "An earlier run ended in a native crash: EXCEPTION_ACCESS_VIOLATION (0xc0000005), C [skiko-windows-x64.dll+0x7075]",
            line,
        )
    }

    @Test
    fun aFrameWithAPathOrFromJavaIsNotCopied() {
        for (frame in listOf("# C  [C:\\Users\\Someone\\x.dll+0x1]", "# J 12 c2 com.tmplayer.Secret.play()V")) {
            val line = NativeCrashNote.line(report(frame))!!
            assertTrue(line.endsWith("no native frame"))
            assertFalse("Someone" in line)
        }
    }

    @Test
    fun anotherProgramsCrashIsLeftAlone() {
        assertNull(NativeCrashNote.line(report(command = "org.gradle.launcher.GradleMain")))
    }

    @Test
    fun garbageGivesNothing() {
        val whole = report()
        val inputs = listOf("", "\u0000".repeat(10_000), "# ".repeat(100_000), "Command Line: com.tmplayer.\n# Problematic frame:") +
            (0..200).map { whole.take(Random(it).nextInt(whole.length)) } +
            (0..50).map { String(CharArray(500) { _ -> Random.nextInt(0, 300).toChar() }) }
        for (input in inputs) {
            val line = NativeCrashNote.line(input)
            assertTrue(line == null || line.startsWith("An earlier run ended in a native crash: "))
        }
        assertNull(NativeCrashNote.line(""))
    }

    @Test
    fun otherProgramsNewerCrashesDoNotHideOurs() {
        val dir = folder.root
        dir.resolve("hs_err_pid1.log").apply { writeText(report()) }.setLastModified(1_000_000)
        for (pid in 2..7) dir.resolve("hs_err_pid$pid.log").writeText(report(command = "org.gradle.launcher.GradleMain"))
        val said = mutableListOf<String>()
        NativeCrashNote.report(listOf(dir), said::add)
        assertEquals(1, said.size)
    }

    @Test
    fun saysEachCrashOnce() {
        val dir = folder.root
        dir.resolve("hs_err_pid1.log").writeText(report())
        dir.resolve("hs_err_pid2.log").writeText("")
        dir.resolve("notes.log").writeText(report())
        val said = mutableListOf<String>()
        repeat(2) { NativeCrashNote.report(listOf(dir, dir.resolve("missing")), said::add) }
        assertEquals(1, said.size)
        assertTrue(dir.resolve("hs_err_pid1.log.seen").isFile)
    }
}
