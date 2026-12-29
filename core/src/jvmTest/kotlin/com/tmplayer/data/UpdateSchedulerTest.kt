package com.tmplayer.data

import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the update check runs and when the popup opens, against a clock the test moves by hand. */
class UpdateSchedulerTest {

    private class FakePrefs : UpdatePrefs {
        var notify = true
        var last = 0L
        var skipped = ""
        var snoozed = 0L
        var shown = ""
        var found = ""
        override suspend fun foundVersion() = found
        override suspend fun setFoundVersion(version: String) { found = version }
        override suspend fun notify() = notify
        override suspend fun lastCheck() = last
        override suspend fun setLastCheck(at: Long) { last = at }
        override suspend fun skippedVersion() = skipped
        override suspend fun setSkippedVersion(version: String) { skipped = version }
        override suspend fun snoozedUntil() = snoozed
        override suspend fun setSnoozedUntil(at: Long) { snoozed = at }
        override suspend fun popupShownFor() = shown
        override suspend fun setPopupShownFor(version: String) { shown = version }
    }

    private val prefs = FakePrefs()
    private var clock = 100 * HOUR
    private var answers = true
    private val checks = mutableListOf<Pair<Boolean, String>>()
    private var skippedState = 0

    /** What the feed names, what is installed, and what memory holds of the answer. */
    private var newest = "1.0.0"
    private var installed = "1.0.0"
    private var offer: String? = null
    private val noted = mutableListOf<Long>()

    private fun scheduler(now: () -> Long = { clock }) = UpdateScheduler(
        prefs = prefs,
        now = now,
        check = { quiet, skipped ->
            checks += quiet to skipped
            if (answers) offer = newest.takeIf { UpdateFeed.isNewer(it, installed) && !(quiet && it == skipped) }
            answers
        },
        onSkip = { skippedState++ },
        offered = { offer },
        installed = { installed },
        noteAnswered = { noted += it },
    )

    @Test
    fun `the first launch checks, and a second within six hours does not`() = runTest {
        assertTrue(scheduler().checkIfDue())
        assertEquals(clock, prefs.last)
        clock += 5 * HOUR
        assertFalse(scheduler().checkIfDue())
        assertEquals(1, checks.size)
        clock += HOUR
        assertTrue(scheduler().checkIfDue())
        assertEquals(2, checks.size)
    }

    @Test
    fun `a failed check writes nothing, so the next launch tries again`() = runTest {
        answers = false
        assertFalse(scheduler().checkIfDue())
        assertEquals(0L, prefs.last)
        clock += 1
        scheduler().checkIfDue()
        assertEquals(2, checks.size)
    }

    @Test
    fun `the setting off stops the scheduled checks but not the button`() = runTest {
        prefs.notify = false
        scheduler().checkIfDue()
        assertTrue(checks.isEmpty())
        scheduler().checkNow()
        assertEquals(listOf(false to ""), checks)
    }

    @Test
    fun `the button ignores the throttle and passes the skipped version to be re-offered`() = runTest {
        prefs.skipped = "1.20.0"
        scheduler().checkIfDue()
        scheduler().checkNow()
        assertEquals(listOf(true to "1.20.0", false to "1.20.0"), checks)
    }

    @Test
    fun `a clock set back before the last check counts as due`() = runTest {
        prefs.last = clock + 10 * HOUR
        assertTrue(scheduler().checkIfDue())
    }

    @Test
    fun `runs ten seconds after launch and every six hours after that`() = runTest {
        val time = testScheduler
        val job = launch { scheduler(now = { time.currentTime }).run() }
        advanceTimeBy(UpdateScheduler.FIRST_CHECK_DELAY_MS - 1)
        runCurrent()
        assertTrue(checks.isEmpty())
        advanceTimeBy(2)
        runCurrent()
        assertEquals(1, checks.size)
        advanceTimeBy(UpdateScheduler.REPEAT_MS)
        runCurrent()
        assertEquals(2, checks.size)
        job.cancel()
    }

    @Test
    fun `the popup opens once per version`() = runTest {
        val s = scheduler()
        assertTrue(s.shouldPopUp("1.20.0"))
        s.popupShown("1.20.0")
        assertFalse(s.shouldPopUp("1.20.0"))
        assertTrue(s.shouldPopUp("1.21.0"))
    }

    @Test
    fun `remind me later brings the popup back after a day`() = runTest {
        val s = scheduler()
        s.popupShown("1.20.0")
        s.remindLater()
        assertFalse(s.shouldPopUp("1.20.0"))
        clock += UpdateScheduler.SNOOZE_MS - 1
        assertFalse(s.shouldPopUp("1.20.0"))
        clock += 1
        assertTrue(s.shouldPopUp("1.20.0"))
    }

    @Test
    fun `a skipped version never pops up, a newer one does`() = runTest {
        val s = scheduler()
        s.skip("1.20.0")
        assertEquals(1, skippedState)
        assertFalse(s.shouldPopUp("1.20.0"))
        assertTrue(s.shouldPopUp("1.20.1"))
        // The scheduled check is told, so it passes over it.
        s.checkIfDue()
        assertEquals("1.20.0", checks.single().second)
    }

    /** A check found 1.1.0, then the app was closed: memory is gone, [prefs] stays. */
    private suspend fun foundThenClosed() {
        newest = "1.1.0"
        scheduler().checkIfDue()
        offer = null
        clock += HOUR
        checks.clear()
    }

    /** One launch of [UpdateScheduler.run], up to and past its first check. */
    private fun TestScope.launchApp() {
        val job = launch { scheduler().run() }
        advanceTimeBy(UpdateScheduler.FIRST_CHECK_DELAY_MS + 1)
        runCurrent()
        job.cancel()
    }

    /** What the version line says, from the offer in memory and what was noted. */
    private fun footer(): VersionState {
        val state = offer?.let { UpdateState.Available(Release(it, pageUrl = "p")) } ?: UpdateState.Idle
        return VersionLine.state(state, true, noted.maxOrNull() ?: 0L)
    }

    @Test
    fun `a launch inside six hours offers the found release again`() = runTest {
        foundThenClosed()
        launchApp()
        assertEquals(1, checks.size)
        assertEquals("1.1.0", offer)
    }

    @Test
    fun `the version line never says up to date while a found release is not installed`() = runTest {
        foundThenClosed()
        answers = false
        launchApp()
        assertEquals(VersionState.None, footer())
        // The feed did not answer, so it is still to be asked for.
        assertEquals("1.1.0", prefs.found)
    }

    @Test
    fun `with tell me off nothing is asked and the version line claims nothing`() = runTest {
        foundThenClosed()
        prefs.notify = false
        launchApp()
        assertTrue(checks.isEmpty())
        assertEquals(VersionState.None, footer())
        // The automatic install was turned on by itself and still asks.
        assertTrue(scheduler().checkIfDue(requireNotify = false))
    }

    @Test
    fun `an offer already in memory is not asked for again`() = runTest {
        foundThenClosed()
        assertTrue(scheduler().checkIfDue())
        clock += 1
        assertFalse(scheduler().checkIfDue())
        assertEquals(1, checks.size)
    }

    @Test
    fun `once installed the found release is forgotten and offers nothing`() = runTest {
        foundThenClosed()
        installed = "1.1.0"
        launchApp()
        assertTrue(checks.isEmpty())
        assertEquals(null, offer)
        assertEquals("", prefs.found)
        assertEquals(VersionState.UpToDate, footer())
    }

    @Test
    fun `an answer that names nothing newer forgets the found release`() = runTest {
        foundThenClosed()
        newest = "1.0.0"
        launchApp()
        assertEquals(1, checks.size)
        assertEquals("", prefs.found)
    }

    @Test
    fun `a skipped release is not asked for again at launch`() = runTest {
        foundThenClosed()
        prefs.skipped = "1.1.0"
        launchApp()
        assertTrue(checks.isEmpty())
        assertEquals(VersionState.UpToDate, footer())
    }

    @Test
    fun `the button remembers what it found`() = runTest {
        newest = "1.1.0"
        scheduler().checkNow()
        assertEquals("1.1.0", prefs.found)
    }

    @Test
    fun `garbage in the stored version offers nothing and does no harm`() = runTest {
        for (junk in listOf(" ", "\u0000junk", "-1.-1", "v".repeat(100_000), "99999999999999999999")) {
            prefs.found = junk
            prefs.last = clock
            noted.clear()
            launchApp()
            assertEquals(null, offer)
            assertEquals(VersionState.UpToDate, footer())
        }
        assertTrue(checks.isEmpty())
        // One that does read as newer costs one check, whose answer drops it.
        prefs.found = "999.0"
        launchApp()
        assertEquals(1, checks.size)
        assertEquals("", prefs.found)
    }

    private companion object {
        const val HOUR = 60 * 60_000L
    }
}
