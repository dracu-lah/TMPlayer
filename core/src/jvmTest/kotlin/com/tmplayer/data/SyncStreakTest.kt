package com.tmplayer.data

import com.tmplayer.i18n.L
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The failure count (WP-97, WP-100, T11): three runs in a row that failed put a line in the corner,
 * with Try again and Send logs, while it keeps trying by itself; a run that goes through clears it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SyncStreakTest {

    private fun status(kind: SyncStatus.Kind, failures: Int = 0, detail: String = "") = SyncStatus(kind, at = 1L, detail = detail, failures = failures)

    /** What the store would hold after [kinds] ran one after the other. */
    private fun after(vararg kinds: SyncStatus.Kind): SyncStatus? {
        var held: SyncStatus? = null
        for (kind in kinds) {
            val now = status(kind)
            held = now.copy(failures = SyncStreak.next(held, now))
        }
        return held
    }

    @Test
    fun `three failed runs in a row show the line, two do not`() {
        val failed = SyncStatus.Kind.Failed
        assertFalse(SyncStreak.failing(after(failed, failed)))
        assertTrue(SyncStreak.failing(after(failed, failed, failed)))
        assertEquals(4, after(failed, failed, failed, failed)?.failures)
    }

    @Test
    fun `a run that went through puts the count back`() {
        val failed = SyncStatus.Kind.Failed
        val held = after(failed, failed, SyncStatus.Kind.Done, failed, failed)
        assertEquals(2, held?.failures)
        assertFalse(SyncStreak.failing(held))
    }

    @Test
    fun `a run that did not try neither adds nor clears`() {
        val failed = SyncStatus.Kind.Failed
        val held = after(failed, failed, SyncStatus.Kind.NoConnection, SyncStatus.Kind.WaitingForUnmetered, SyncStatus.Kind.WaitingForFile, failed)
        assertEquals(3, held?.failures)
        assertTrue(SyncStreak.failing(held))
        // And stays up through an offline try of the viewer's, until one goes through.
        val offline = after(failed, failed, failed, SyncStatus.Kind.NoConnection)
        assertTrue(SyncStreak.failing(offline))
    }

    @Test
    fun `a file that needs the viewer is its own line and starts the count again`() {
        val failed = SyncStatus.Kind.Failed
        assertEquals(0, after(failed, failed, SyncStatus.Kind.Unreadable)?.failures)
        assertEquals(0, after(failed, SyncStatus.Kind.TooNew)?.failures)
        assertEquals(0, after(failed, SyncStatus.Kind.OtherAccount)?.failures)
    }

    @Test
    fun `no status yet is not failing, and a garbage count is capped`() {
        assertFalse(SyncStreak.failing(null))
        assertEquals(1, SyncStreak.next(null, status(SyncStatus.Kind.Failed)))
        assertEquals(SyncStreak.COUNT_MAX, SyncStreak.next(status(SyncStatus.Kind.Failed, failures = 5_000), status(SyncStatus.Kind.Failed)))
    }

    @Test
    fun `the count survives the stored line, and an older line reads as no failures`() {
        val line = status(SyncStatus.Kind.Failed, failures = 3, detail = "no room").encode()
        assertEquals(3, SyncStatus.decode(line)?.failures)
        // A line written before the count existed: five parts.
        val old = line.split('\u001F').take(5).joinToString("\u001F")
        assertEquals(0, SyncStatus.decode(old)?.failures)
        // Wrong type or negative or absurd: no failures, or the cap.
        assertEquals(0, SyncStatus.decode("$old\u001Fnot a number")?.failures)
        assertEquals(0, SyncStatus.decode("$old\u001F-4")?.failures)
        assertEquals(SyncStreak.COUNT_MAX, SyncStatus.decode("$old\u001F99999")?.failures)
        assertNull(SyncStatus.decode(""))
    }

    @Test
    fun `the corner says Sync keeps failing with the way out, once per day, and only after the third`() {
        fun decide(stopped: Boolean, dismissed: Boolean = false, kind: SyncStatus.Kind? = SyncStatus.Kind.Failed) =
            GlobalStatusRules.decide(TelegramLink.Ready, 0, 0, kind, dismissed, syncFailing = stopped)
        assertEquals(GlobalLine.Idle, decide(stopped = false))
        assertEquals(GlobalLine.SyncNeedsYou(SyncStatus.Kind.Failed), decide(stopped = true))
        // Whatever the last run said (the viewer's own try found no connection), it stays up.
        assertEquals(GlobalLine.SyncNeedsYou(SyncStatus.Kind.Failed), decide(stopped = true, kind = SyncStatus.Kind.NoConnection))
        // Closed today: it stays closed.
        assertEquals(GlobalLine.Idle, decide(stopped = true, dismissed = true))
        // Filed as Failed for the once a day registry, whatever the last run said.
        assertEquals(SyncStatus.Kind.Failed, GlobalStatusRules.hintKind(status(SyncStatus.Kind.NoConnection, failures = 3)))
        assertEquals(SyncStatus.Kind.NoConnection, GlobalStatusRules.hintKind(status(SyncStatus.Kind.NoConnection, failures = 1)))
        assertNull(GlobalStatusRules.hintKind(null))
    }

    @Test
    fun `the words say it keeps failing, why, and when it tries again by itself`() {
        val now = 1_800_000_000_000L
        val failing = SyncWords.status(status(SyncStatus.Kind.Failed, failures = 3, detail = "channel refuses").copy(retryAt = now + 60_000), 0L, false, now)
        assertTrue(failing.startsWith(L.settingsResumeSyncFailing("channel refuses")), failing)
        assertTrue(failing.contains(L.settingsResumeSyncRetryAt(L.messages.formatter.dateTime(now + 60_000))), failing)
        val plain = SyncWords.status(status(SyncStatus.Kind.Failed, failures = 2, detail = "x"), 0L, false, now)
        assertEquals(L.settingsResumeSyncFailed("x") + " " + L.settingsResumeSyncRetrySoon, plain)
        // The last good sync is still said after a failure.
        val withLast = SyncWords.status(status(SyncStatus.Kind.Failed, failures = 1, detail = "x"), now - 3_600_000, false, now)
        assertTrue(withLast.endsWith(L.settingsResumeSyncLast(L.messages.formatter.dateTime(now - 3_600_000))), withLast)
    }

    @Test
    fun `the scheduler holds what nobody pressed for until the back off ends, and still runs the viewer's own at once`() = runTest {
        val epoch = 1_800_000_000_000L
        var hold = epoch + 10 * 60_000L
        val ran = mutableListOf<SyncScheduler.Why>()
        val scheduler = SyncScheduler(
            scope = backgroundScope,
            clock = { testScheduler.currentTime + epoch },
            foreground = { true },
            lowEnd = false,
            lastRunAt = { 0L },
            job = { why -> ran += why; hold = 0L; false },
            holdUntil = { why -> if (why == SyncScheduler.Why.Start) 0L else hold },
        )
        scheduler.ask(SyncScheduler.Why.Settled)
        advanceTimeBy(5 * 60_000L)
        runCurrent()
        assertTrue(ran.isEmpty(), "held by the back off: $ran")
        scheduler.ask(SyncScheduler.Why.Manual)
        runCurrent()
        assertEquals(listOf(SyncScheduler.Why.Manual), ran)
        // A start (or Telegram back) does not wait for the back off.
        hold = testScheduler.currentTime + epoch + 60 * 60_000L
        scheduler.ask(SyncScheduler.Why.Start)
        advanceTimeBy(SyncScheduler.START_DELAY_MS + 1)
        runCurrent()
        assertEquals(2, ran.size)
    }
}
