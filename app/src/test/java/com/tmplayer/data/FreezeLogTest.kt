package com.tmplayer.data

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.ui.settings.forgetProfile
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowActivityManager
import java.io.File

/** The freeze's stack in Send logs, and what a "Don't send" or a sign out keeps out of it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FreezeLogTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun use() = CrashReports.useFiles(context.filesDir, context)

    @After
    fun drop() = CrashReports.useFiles(null)

    private fun freeze(timestamp: Long, method: String) {
        val trace = "\"main\" prio=5 tid=1 Native\n  at a.B.$method(B.java:7)\n"
        shadowOf(context.getSystemService(ActivityManager::class.java)).addApplicationExitInfo(
            ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder()
                .setProcessName(context.packageName)
                .setReason(ApplicationExitInfo.REASON_ANR)
                .setTimestamp(timestamp)
                .setTraceInputStream(trace.byteInputStream())
                .build(),
        )
    }

    private fun logged(method: String) = CrashReports.logLines().any { "at a.B.$method(" in it }

    @Test
    fun `the newest freeze of the last 14 days is listed`() {
        freeze(System.currentTimeMillis() - 1_000, "frozen")
        assertTrue(logged("frozen"))
    }

    @Test
    fun `an old one is not`() {
        freeze(System.currentTimeMillis() - 15L * 24 * 60 * 60 * 1000, "old")
        assertFalse(logged("old"))
    }

    @Test
    fun `one answered Don't send is not`() {
        val at = System.currentTimeMillis() - 1_000
        ExitAnswers(File(context.filesDir, "crash/exits.properties")).markDeclined(at)
        CrashReports.useFiles(context.filesDir, context)
        freeze(at, "declined")
        assertFalse(logged("declined"))
    }

    @Test
    fun `signing out one of two profiles removes the crash and the earlier freeze`() {
        val crash = CrashRecord(
            System.currentTimeMillis(), "1.0", 1,
            listOf(CrashRecord.Link("java.lang.IllegalStateException", null, emptyList())),
        )
        val pending = File(context.filesDir, "crash/pending.json")
        val last = File(context.filesDir, DiagnosticFiles.LAST_CRASH)
        crash.write(last)
        crash.write(pending)
        freeze(System.currentTimeMillis() - 1_000, "before")

        runBlocking {
            forgetProfile(context, SettingsStore(context), WatchedStore(context), deleteDownloads = false, last = false)
        }

        assertFalse(pending.exists())
        assertFalse(last.exists())
        assertFalse(logged("before"))
    }
}
