package com.tmplayer.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A load that failed for a reason that passes by itself is tried again quietly: waits of 1, 2, 4,
 * 8 and 16 seconds, never past 30, five tries, a flood wait honoured. Pure rules on a fake clock.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TransientRetryTest {

    private val aborted = RuntimeException("TDLib 500: Request aborted")

    @Test
    fun `the waits double from one second and stop after five tries`() {
        val retry = TransientRetry(random = { 1.0 })
        val waits = (1..5).map { retry.nextWaitMs(aborted) }
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L), waits)
        assertNull(retry.nextWaitMs(aborted), "the sixth failure is the viewer's")
    }

    @Test
    fun `the wait is capped at thirty seconds and the jitter only shortens it`() {
        assertEquals(30_000L, TransientRetry.delayMs(6, random = 1.0))
        assertEquals(30_000L, TransientRetry.delayMs(Int.MAX_VALUE, random = 1.0))
        for (n in 1..12) {
            val top = TransientRetry.delayMs(n, 1.0)
            val low = TransientRetry.delayMs(n, 0.0)
            assertTrue(low in 1..top, "n=$n")
            assertTrue(TransientRetry.delayMs(n, 0.4) in low..top, "n=$n")
        }
        assertEquals(0L, TransientRetry.delayMs(0, 0.5))
        assertEquals(TransientRetry.delayMs(2, 0.0), TransientRetry.delayMs(2, Double.NaN))
        assertEquals(TransientRetry.delayMs(2, 1.0), TransientRetry.delayMs(2, 9.0))
    }

    @Test
    fun `the count starts again when the line is back`() {
        val retry = TransientRetry(random = { 1.0 })
        repeat(4) { retry.nextWaitMs(aborted) }
        assertEquals(16_000L, retry.nextWaitMs(aborted))
        retry.reset()
        assertEquals(0, retry.failures)
        assertEquals(1_000L, retry.nextWaitMs(aborted))
    }

    @Test
    fun `a flood wait is waited out, a long one is left to the rate limit line`() {
        val retry = TransientRetry(random = { 1.0 })
        assertEquals(31_000L, retry.nextWaitMs(RuntimeException("FLOOD_WAIT_30")))
        // Shorter than the back off: the back off.
        assertEquals(2_000L, retry.nextWaitMs(RuntimeException("FLOOD_WAIT_1")))
        assertNull(retry.nextWaitMs(RuntimeException("FLOOD_WAIT_3600")))
    }

    @Test
    fun `a verdict is never retried`() {
        val retry = TransientRetry()
        assertNull(retry.nextWaitMs(RuntimeException("CHAT_NOT_FOUND")))
        assertNull(retry.nextWaitMs(RuntimeException("Unauthorized")))
        assertNull(retry.nextWaitMs(RuntimeException("TDLib 400: Bad Request")))
        assertNull(retry.nextWaitMs(CancellationException("gone")))
        assertEquals(0, retry.failures)
    }

    @Test
    fun `run waits on virtual time, awaits the line before each try and answers after the retries`() = runTest {
        val retry = TransientRetry(random = { 1.0 })
        var tries = 0
        var lines = 0
        val said = mutableListOf<Long>()
        val answer = retry.run(
            awaitConnected = { lines += 1 },
            onWait = { said += it },
            block = {
                tries += 1
                if (tries <= 3) throw aborted
                "ok"
            },
        )
        assertEquals("ok", answer)
        assertEquals(4, lines)
        assertEquals(listOf(1_000L, 2_000L, 4_000L), said)
        assertEquals(7_000L, currentTime)
    }

    @Test
    fun `run gives the last failure after five waits`() = runTest {
        val retry = TransientRetry(random = { 1.0 })
        var tries = 0
        val error = assertFailsWith<RuntimeException> {
            retry.run { tries += 1; throw aborted }
        }
        assertEquals(aborted, error)
        assertEquals(6, tries)
        assertEquals(31_000L, currentTime)
    }

    @Test
    fun `run lets a cancellation through at once`() = runTest {
        val retry = TransientRetry()
        assertFailsWith<CancellationException> { retry.run { throw CancellationException("stop") } }
        assertEquals(0L, currentTime)
    }

    @Test
    fun `isTransient says yes to the failures that pass and no to verdicts, and survives garbage`() {
        for (yes in listOf(
            "TDLib 500: Request aborted", "Request aborted", "Timeout", "TDLib 502: Bad Gateway", "Connection lost",
            "Network is unreachable", "FLOOD_WAIT_5", "", "   ", "something nobody mapped",
        )) assertTrue(TransientRetry.isTransient(yes), yes)
        for (no in listOf(
            "CHAT_NOT_FOUND", "Unauthorized", "SESSION_REVOKED", "CHANNEL_PRIVATE", "TDLib 400: Chat not found",
            "No space left on device", "{contentIsMalformed=true, dataType=1}",
        )) assertFalse(TransientRetry.isTransient(no), no)
        assertTrue(TransientRetry.isTransient(null as String?))
        assertTrue(TransientRetry.isTransient(com.tmplayer.platform.IOException("x")))
        assertFalse(TransientRetry.isTransient(CancellationException()))
        // Garbage in, an answer out, never a throw.
        for (junk in listOf("\u0000￿", "5".repeat(10_000), "TDLib 5", "TDLib 99999999999999999999 5xx", "\n\t", "FLOOD_WAIT_99999999999999999999")) {
            TransientRetry.isTransient(junk)
        }
    }
}
