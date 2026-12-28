package com.tmplayer.desktop.os

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** TDLib's raw log goes with a sign out, even when the file cannot be deleted. */
class DesktopLogTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun logs(): List<File> =
        listOf("tdlib.log", "tdlib.log.old").map { File(folder.root, it).apply { writeText("raw") } }

    private val marker get() = File(folder.root, "tdlib.forget")

    @Test
    fun `both files are deleted`() {
        val files = logs()
        DesktopLog.forgetTdlib(folder.root)
        assertTrue(files.none { it.exists() })
        assertFalse(marker.exists())
    }

    @Test
    fun `a file held open is emptied`() {
        val files = logs()
        DesktopLog.forgetTdlib(folder.root, delete = { false })
        assertEquals(listOf(0L, 0L), files.map { it.length() })
        assertFalse(marker.exists())
    }

    @Test
    fun `a file that can be neither is tried again at the next start`() {
        val files = logs()
        DesktopLog.forgetTdlib(folder.root, delete = { false }, empty = { error("locked") })
        assertTrue(marker.exists())
        DesktopLog.forgetTdlib(folder.root)
        assertTrue(files.none { it.exists() })
        assertFalse(marker.exists())
    }
}
