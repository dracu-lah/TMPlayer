package com.tmplayer.ui.browse

import com.tmplayer.data.ChatReportOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** What a step of the report dialogue may retry: only what cannot have been filed (CP35 DM14). */
class ReportFlowStepTest {

    private val pick = byteArrayOf(1)

    @Test
    fun `a first ask that times out may be retried`() = runTest {
        val end = runReportStep(ByteArray(0), timeoutMs = 100) { delay(1_000); ChatReportOutcome.Reported }
        end as StepEnd.NoAnswer
        assertFalse(end.maybeFiled)
    }

    @Test
    fun `a pick that times out may have been filed, so it is not retried`() = runTest {
        val end = runReportStep(pick, timeoutMs = 100) { delay(1_000); ChatReportOutcome.Reported }
        end as StepEnd.NoAnswer
        assertTrue(end.maybeFiled)
    }

    @Test
    fun `an answer in time comes back as it is`() = runTest {
        val end = runReportStep(pick, timeoutMs = 100) { ChatReportOutcome.Reported }
        assertSame(ChatReportOutcome.Reported, (end as StepEnd.Answer).outcome)
    }

    @Test
    fun `an error is returned, not thrown, and a cancel still is`() = runTest {
        val boom = IllegalStateException("boom")
        val end = runReportStep(pick) { throw boom }
        assertEquals("boom", (end as StepEnd.Error).error.message)
        try {
            runReportStep(pick) { throw CancellationException("gone") }
            fail("cancellation must pass through")
        } catch (expected: CancellationException) {
        }
    }

    @Test
    fun `Cancel waits only while a pick is in flight`() {
        assertFalse(cancelAllowed(busy = true, optionId = pick))
        assertTrue(cancelAllowed(busy = true, optionId = ByteArray(0)))
        assertTrue(cancelAllowed(busy = false, optionId = pick))
        assertTrue(cancelAllowed(busy = true, optionId = null))
    }
}
