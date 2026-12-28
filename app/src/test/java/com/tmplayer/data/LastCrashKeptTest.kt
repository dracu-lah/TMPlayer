package com.tmplayer.data

import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** A crash the viewer has answered stays for their own Send logs, and goes nowhere else. */
@RunWith(RobolectricTestRunner::class)
class LastCrashKeptTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val pending get() = File(folder.root, "crash/pending.json")
    private val day = 24L * 60 * 60 * 1000

    @Before
    fun use() = CrashReports.useFiles(folder.root)

    @After
    fun drop() = CrashReports.useFiles(null)

    private fun crash(age: Long) = CrashRecord(
        System.currentTimeMillis() - age,
        "1.0",
        1,
        listOf(CrashRecord.Link("java.lang.IllegalStateException", "boom", listOf(StackTraceElement("a.B", "c", "B.java", 7)))),
    ).write(pending)

    private fun printed() = CrashReports.logLines().any { "a.B.c" in it }

    @Test
    fun `answered, it is still in the log and never asked again`() {
        crash(age = day)
        assertTrue(printed())
        CrashReports.discardPending()
        assertFalse(pending.exists())
        assertTrue(printed())
        CrashReports.review(ApplicationProvider.getApplicationContext(), enabled = false)
        assertNull(CrashReports.pending.value)
    }

    @Test
    fun `after 14 days it is gone`() {
        crash(age = 15 * day)
        CrashReports.discardPending()
        assertFalse(printed())
    }

    @Test
    fun `a newer crash still waiting is the one printed`() {
        crash(age = 2 * day)
        CrashReports.discardPending()
        crash(age = day)
        assertEquals(1, CrashReports.logLines().count { it.startsWith("Last crash") })
    }

    @Test
    fun `forgetting the account removes it`() {
        crash(age = day)
        CrashReports.discardPending()
        DiagnosticFiles.forgetIn(folder.root, folder.newFolder("cache"))
        assertFalse(printed())
    }
}
