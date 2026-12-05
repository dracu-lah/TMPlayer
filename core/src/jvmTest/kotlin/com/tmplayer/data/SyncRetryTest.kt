package com.tmplayer.data

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * T11: a sync that did not go through is tried again by itself, after a growing wait with jitter,
 * never before a flood wait ends, with a cause in the log that carries no names or ids. Pure
 * rules on a fake clock and a fixed random.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SyncRetryTest {

    private val epoch = 1_800_000_000_000L
    private val minute = 60_000L

    @Test
    fun `the wait doubles with each failure, from a minute to an hour, and the jitter takes off at most half`() {
        val steps = (1..10).map { n -> n to SyncRetry.delayMs(n, random = 1.0) }
        assertEquals(listOf(1, 2, 4, 8, 16, 32, 60, 60, 60, 60).map { it * minute }, steps.map { it.second })
        for (n in 1..30) {
            val top = SyncRetry.delayMs(n, random = 1.0)
            val low = SyncRetry.delayMs(n, random = 0.0)
            assertEquals(top / 2, low, "n=$n")
            assertTrue(SyncRetry.delayMs(n, random = 0.37) in low..top, "n=$n")
        }
        // Out of range randoms and counts are held to their limits.
        assertEquals(SyncRetry.delayMs(3, random = 1.0), SyncRetry.delayMs(3, random = 7.0))
        assertEquals(SyncRetry.delayMs(3, random = 0.0), SyncRetry.delayMs(3, random = -2.0))
        assertEquals(SyncRetry.delayMs(3, random = 0.0), SyncRetry.delayMs(3, random = Double.NaN))
        assertEquals(0L, SyncRetry.delayMs(0, random = 0.5))
        assertEquals(SyncRetry.CAP_MS, SyncRetry.delayMs(Int.MAX_VALUE, random = 1.0))
    }

    @Test
    fun `a flood wait is never cut short, and an absurd one is held to a day`() {
        assertEquals(2 * 3600_000L + 1_000L, SyncRetry.delayMs(1, floodWaitS = 7200, random = 0.0))
        // A short flood wait under the back off: the back off.
        assertEquals(SyncRetry.delayMs(5, random = 1.0), SyncRetry.delayMs(5, floodWaitS = 3, random = 1.0))
        assertEquals(SyncRetry.MAX_FLOOD_MS, SyncRetry.delayMs(1, floodWaitS = Int.MAX_VALUE, random = 0.5))
        assertEquals(SyncRetry.delayMs(1, random = 0.5), SyncRetry.delayMs(1, floodWaitS = -5, random = 0.5))
    }

    @Test
    fun `after a run the status carries the next try, by kind`() {
        fun at(kind: SyncStatus.Kind, before: SyncStatus? = null, flood: Int = 0) =
            SyncRetry.after(before, SyncStatus(kind, at = epoch), floodWaitS = flood, random = 1.0)
        assertEquals(epoch + minute, at(SyncStatus.Kind.Failed).retryAt)
        val third = at(SyncStatus.Kind.Failed, before = SyncStatus(SyncStatus.Kind.Failed, at = 1, failures = 2))
        assertEquals(3, third.failures)
        assertEquals(epoch + 4 * minute, third.retryAt)
        assertEquals(epoch + SyncRetry.IDLE_MS, at(SyncStatus.Kind.NoConnection).retryAt)
        assertEquals(epoch + SyncRetry.IDLE_MS, at(SyncStatus.Kind.WaitingForFile).retryAt)
        for (kind in listOf(SyncStatus.Kind.Done, SyncStatus.Kind.WaitingForUnmetered, SyncStatus.Kind.Unreadable, SyncStatus.Kind.TooNew, SyncStatus.Kind.OtherAccount)) {
            assertEquals(0L, at(kind).retryAt, "$kind")
            assertEquals(0L, at(kind).floodUntil, "$kind")
        }
        val flood = at(SyncStatus.Kind.Failed, flood = 600)
        assertEquals(epoch + 601_000L, flood.floodUntil)
        assertEquals(epoch + 601_000L, flood.retryAt)
    }

    @Test
    fun `a start waits only for a flood wait, every other run for the back off too`() {
        val status = SyncStatus(SyncStatus.Kind.Failed, at = epoch, retryAt = epoch + 30 * minute, floodUntil = epoch + 5 * minute)
        assertEquals(epoch + 5 * minute, SyncRetry.holdUntil(status, forStart = true))
        assertEquals(epoch + 30 * minute, SyncRetry.holdUntil(status, forStart = false))
        assertEquals(0L, SyncRetry.holdUntil(null, forStart = false))
    }

    @Test
    fun `the cause in the log keeps the code and drops paths, links, ids and other text`() {
        assertEquals("download: FLOOD_WAIT_#", SyncRetry.scrub("download: FLOOD_WAIT_7200"))
        assertEquals("read: Can't read file <path>", SyncRetry.scrub("read: Can't read file /home/someone/.cache/TMPlayer/tdlib-files/documents/x.gz"))
        assertEquals("edit: 400 MESSAGE_ID_INVALID chat #", SyncRetry.scrub("edit: 400 MESSAGE_ID_INVALID chat -1001735939005"))
        assertEquals("see <link>", SyncRetry.scrub("see https://t.me/somechannel/12"))
        assertEquals("IO error", SyncRetry.scrub("I/O error"))
        assertEquals("a b", SyncRetry.scrub("a\n\t b"))
        assertEquals("", SyncRetry.scrub(null))
        assertEquals("", SyncRetry.scrub("   "))
        assertTrue(SyncRetry.scrub("x".repeat(10_000)).length <= SyncRetry.CAUSE_MAX)
        // A name in another script never reaches the log.
        assertEquals("send: :", SyncRetry.scrub("send: Привет 名前:"))
    }

    @Test
    fun `a stored status keeps its next try over a restart, and garbage times are held to what a run could set`() {
        val stored = SyncStatus(SyncStatus.Kind.Failed, at = epoch, detail = "x", failures = 2, retryAt = epoch + minute, floodUntil = epoch + 10, cause = "download: no answer")
        assertEquals(stored, SyncStatus.decode(stored.encode()))
        val far = listOf("failed", "$epoch", "0", "0", "x", "2", "${Long.MAX_VALUE}", "${Long.MAX_VALUE}", "c").joinToString("\u001F")
        val held = SyncStatus.decode(far)!!
        assertEquals(epoch + SyncRetry.CAP_MS + SyncRetry.MAX_FLOOD_MS, held.retryAt)
        assertEquals(epoch + SyncRetry.MAX_FLOOD_MS, held.floodUntil)
        val negative = listOf("failed", "$epoch", "0", "0", "x", "2", "-9", "abc").joinToString("\u001F")
        assertEquals(0L, SyncStatus.decode(negative)!!.retryAt)
        assertEquals(0L, SyncStatus.decode(negative)!!.floodUntil)
        // A garbage time on a garbage line holds nothing.
        val noTime = listOf("failed", "-1", "0", "0", "x", "2", "${epoch + 5}").joinToString("\u001F")
        assertEquals(0L, SyncStatus.decode(noTime)!!.retryAt)
    }

    @Test
    fun `the scheduler tries a failed run again by itself, and a newer ask that waits is not doubled`() = runTest {
        var hold = 0L
        val ran = mutableListOf<SyncScheduler.Why>()
        var fail = 2
        val scheduler = SyncScheduler(
            scope = backgroundScope,
            clock = { testScheduler.currentTime + epoch },
            foreground = { true },
            lowEnd = false,
            lastRunAt = { 0L },
            job = { why ->
                ran += why
                hold = if (fail-- > 0) testScheduler.currentTime + epoch + 10 * minute else 0L
                true
            },
            holdUntil = { hold },
        )
        scheduler.ask(SyncScheduler.Why.Manual)
        runCurrent()
        assertEquals(listOf(SyncScheduler.Why.Manual), ran)
        advanceTimeBy(9 * minute)
        runCurrent()
        assertEquals(1, ran.size, "not before its time")
        advanceTimeBy(2 * minute)
        runCurrent()
        assertEquals(listOf(SyncScheduler.Why.Manual, SyncScheduler.Why.Retry), ran)
        advanceTimeBy(11 * minute)
        runCurrent()
        assertEquals(3, ran.size)
        // It went through: nothing more by itself.
        advanceTimeBy(5 * 60 * minute)
        runCurrent()
        assertEquals(3, ran.size)
        // retryLater with nothing held runs at once; with a run already waiting it adds none.
        hold = testScheduler.currentTime + epoch + minute
        scheduler.ask(SyncScheduler.Why.Settled)
        scheduler.retryLater()
        advanceTimeBy(SyncScheduler.PUSH_SETTLE_MS + minute)
        runCurrent()
        assertEquals(4, ran.size)
        assertEquals(SyncScheduler.Why.Settled, ran.last())
    }

    @Test
    fun `on a low end device a retry waits for the app to come back to the front`() = runTest {
        var front = false
        val ran = mutableListOf<SyncScheduler.Why>()
        var hold = epoch + minute
        val scheduler = SyncScheduler(
            scope = backgroundScope,
            clock = { testScheduler.currentTime + epoch },
            foreground = { front },
            lowEnd = true,
            lastRunAt = { 0L },
            job = { why -> ran += why; hold = 0L; true },
            holdUntil = { hold },
        )
        scheduler.retryLater()
        advanceTimeBy(30 * minute)
        runCurrent()
        assertTrue(ran.isEmpty())
        front = true
        scheduler.foregrounded()
        advanceTimeBy(minute)
        runCurrent()
        assertEquals(listOf(SyncScheduler.Why.Retry), ran)
        assertFalse(scheduler.runs > 1)
    }
}
