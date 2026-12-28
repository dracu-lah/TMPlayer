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

/** A crash the viewer sent stays for their own Send logs; one they would not send is deleted. */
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
    fun `sent, it is still in the log and never asked again`() {
        crash(age = day)
        assertTrue(printed())
        CrashReports.keepSent()
        assertFalse(pending.exists())
        assertTrue(printed())
        CrashReports.review(ApplicationProvider.getApplicationContext(), enabled = false)
        assertNull(CrashReports.pending.value)
    }

    @Test
    fun `Don't send deletes it`() {
        crash(age = day)
        CrashReports.discardPending()
        assertFalse(pending.exists())
        assertFalse(printed())
        assertFalse(File(folder.root, DiagnosticFiles.LAST_CRASH).exists())
    }

    @Test
    fun `after 14 days a sent one is deleted when the log is read`() {
        crash(age = 15 * day)
        CrashReports.keepSent()
        assertFalse(printed())
        assertFalse(File(folder.root, DiagnosticFiles.LAST_CRASH).exists())
    }

    @Test
    fun `a start deletes a sent one after 14 days, with no log built`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val last = File(context.filesDir, DiagnosticFiles.LAST_CRASH)
        crash(age = day)
        pending.copyTo(last, overwrite = true)
        CrashReports.watch(context)
        assertTrue(last.exists())
        crash(age = 15 * day)
        pending.copyTo(last, overwrite = true)
        CrashReports.watch(context)
        assertFalse(last.exists())
    }

    @Test
    fun `a newer crash still waiting is the one printed`() {
        crash(age = 2 * day)
        CrashReports.keepSent()
        crash(age = day)
        assertEquals(1, CrashReports.logLines().count { it.startsWith("Last crash") })
    }

    @Test
    fun `forgetting the account removes it`() {
        crash(age = day)
        CrashReports.keepSent()
        DiagnosticFiles.forgetIn(folder.root, folder.newFolder("cache"))
        assertFalse(printed())
    }
}
